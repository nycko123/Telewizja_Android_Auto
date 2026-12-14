package com.nycko.telewizja.car

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class TvPlaybackStatus {
    IDLE,
    PREPARING,
    BUFFERING,
    PLAYING,
    READY,
    PAUSED,
    WAITING_FOR_NETWORK,
    RECONNECTING,
    ERROR,
    ENDED
}

data class TvPlaybackUiState(
    val status: TvPlaybackStatus = TvPlaybackStatus.IDLE,
    val retryAttempt: Int = 0,
    val message: String? = null
)

/**
 * Jeden odtwarzacz współdzielony przez interfejs telefonu, Car App i sesję Media3.
 * Dzięki temu przyciski Android Auto sterują dokładnie tym samym strumieniem,
 * który jest wyświetlany na powierzchni samochodowej.
 */
@OptIn(UnstableApi::class)
object TvPlaybackEngine {
    private const val MAX_RECONNECT_ATTEMPTS = 5

    @Volatile private var sharedPlayer: ExoPlayer? = null
    @Volatile private var activeChannels: List<CarChannel> = emptyList()
    private val reconnectScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutablePlaybackUiState = MutableStateFlow(TvPlaybackUiState())
    val playbackUiState = mutablePlaybackUiState.asStateFlow()

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var networkAvailable = true
    private var shouldResumeAfterFailure = false
    private var retryAttempt = 0
    private var lastPlaybackError = ""
    private var retryJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = sharedPlayer ?: return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    mutablePlaybackUiState.value = if (networkAvailable) {
                        TvPlaybackUiState(TvPlaybackStatus.BUFFERING)
                    } else {
                        TvPlaybackUiState(TvPlaybackStatus.WAITING_FOR_NETWORK)
                    }
                }

                Player.STATE_READY -> {
                    when {
                        player.isPlaying -> playbackRecovered()
                        !player.playWhenReady -> mutablePlaybackUiState.value =
                            TvPlaybackUiState(TvPlaybackStatus.PAUSED)
                        else -> mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.READY)
                    }
                }

                Player.STATE_IDLE -> if (player.mediaItemCount == 0) {
                    mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.IDLE)
                }

                Player.STATE_ENDED -> {
                    shouldResumeAfterFailure = false
                    mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.ENDED)
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = sharedPlayer ?: return
            if (isPlaying) {
                playbackRecovered()
            } else if (player.playbackState == Player.STATE_READY && !player.playWhenReady) {
                mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.PAUSED)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val player = sharedPlayer ?: return
            if (playWhenReady) {
                shouldResumeAfterFailure = true
                if (player.playbackState == Player.STATE_BUFFERING) {
                    mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.BUFFERING)
                } else if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                    scheduleReconnect(immediate = true)
                }
            } else {
                retryJob?.cancel()
                retryJob = null
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE
                ) {
                    shouldResumeAfterFailure = false
                    retryAttempt = 0
                }
                if (player.mediaItemCount > 0) {
                    mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.PAUSED)
                }
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            val player = sharedPlayer ?: return
            lastPlaybackError = error.localizedMessage ?: "Połączenie ze strumieniem zostało przerwane."
            if (player.mediaItemCount > 0 && shouldResumeAfterFailure) {
                if (player.playWhenReady) {
                    scheduleReconnect()
                } else {
                    mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.PAUSED)
                }
            } else {
                mutablePlaybackUiState.value = TvPlaybackUiState(
                    status = TvPlaybackStatus.ERROR,
                    message = lastPlaybackError
                )
            }
        }
    }

    @Synchronized
    fun player(context: Context): ExoPlayer {
        ensureNetworkMonitor(context.applicationContext)
        return sharedPlayer ?: ExoPlayer.Builder(context.applicationContext)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* Żądaj dostępu do toru audio przed rozpoczęciem odtwarzania. */
                true
            )
            .build()
            .also {
                it.addListener(playerListener)
                sharedPlayer = it
            }
    }

    @Synchronized
    private fun ensureNetworkMonitor(context: Context) {
        if (networkCallback != null) return
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkAvailable = hasValidatedNetwork(manager)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handleNetworkAvailability(hasValidatedNetwork(manager))
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                handleNetworkAvailability(isValidatedInternet(capabilities))
            }

            override fun onLost(network: Network) {
                handleNetworkAvailability(hasValidatedNetwork(manager))
            }
        }
        networkCallback = callback
        manager.registerDefaultNetworkCallback(callback)
    }

    private fun hasValidatedNetwork(manager: ConnectivityManager): Boolean {
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return isValidatedInternet(capabilities)
    }

    private fun isValidatedInternet(capabilities: NetworkCapabilities): Boolean =
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    private fun handleNetworkAvailability(available: Boolean) {
        reconnectScope.launch {
            if (networkAvailable == available) return@launch
            networkAvailable = available
            val player = sharedPlayer ?: return@launch
            if (!available) {
                if (player.mediaItemCount > 0 && player.playWhenReady) {
                    shouldResumeAfterFailure = true
                    retryJob?.cancel()
                    retryJob = null
                    mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.WAITING_FOR_NETWORK)
                }
            } else if (shouldResumeAfterFailure && player.mediaItemCount > 0) {
                retryAttempt = 0
                scheduleReconnect(immediate = true)
            }
        }
    }

    private fun scheduleReconnect(immediate: Boolean = false) {
        if (retryJob?.isActive == true) return
        val player = sharedPlayer ?: return
        if (!shouldResumeAfterFailure || player.mediaItemCount == 0) return
        if (!networkAvailable) {
            mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.WAITING_FOR_NETWORK)
            return
        }
        if (retryAttempt >= MAX_RECONNECT_ATTEMPTS) {
            mutablePlaybackUiState.value = TvPlaybackUiState(
                status = TvPlaybackStatus.ERROR,
                retryAttempt = retryAttempt,
                message = lastPlaybackError.ifBlank { "Nie udało się wznowić odtwarzania." }
            )
            return
        }

        retryAttempt += 1
        val attempt = retryAttempt
        val waitMillis = if (immediate) 0L else 1_000L * (1 shl (attempt - 1))
        mutablePlaybackUiState.value = TvPlaybackUiState(
            status = TvPlaybackStatus.RECONNECTING,
            retryAttempt = attempt,
            message = lastPlaybackError
        )
        retryJob = reconnectScope.launch {
            delay(waitMillis)
            val currentPlayer = sharedPlayer ?: return@launch
            if (!shouldResumeAfterFailure || currentPlayer.mediaItemCount == 0) return@launch
            if (!networkAvailable) {
                mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.WAITING_FOR_NETWORK)
                return@launch
            }
            retryJob = null
            if (!currentPlayer.playWhenReady) {
                mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.PAUSED)
                return@launch
            }
            currentPlayer.prepare()
            currentPlayer.playWhenReady = true
        }
    }

    private fun playbackRecovered() {
        retryJob?.cancel()
        retryJob = null
        retryAttempt = 0
        lastPlaybackError = ""
        shouldResumeAfterFailure = true
        mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.PLAYING)
    }

    fun channels(): List<CarChannel> = activeChannels

    /** Informuje, czy istnieje aktywna pozycja, którą można pokazać w PiP. */
    fun hasActivePlayback(): Boolean {
        val player = sharedPlayer ?: return false
        return player.mediaItemCount > 0 && player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
    }

    fun currentChannel(): CarChannel? {
        val p = sharedPlayer ?: return null
        return activeChannels.getOrNull(p.currentMediaItemIndex)
    }

    @Synchronized
    fun play(context: Context, channel: CarChannel) {
        // Uruchamiamy usługę sesji multimedialnej także przy odtwarzaniu
        // rozpoczętym z głównego ekranu telefonu. Media3 przejmie obsługę
        // powiadomienia i przeniesie usługę na pierwszy plan podczas odtwarzania.
        val appContext = context.applicationContext
        appContext.startService(Intent(appContext, TvMediaLibraryService::class.java))
        val player = player(appContext)
        val loaded = CarPlaylist.load(context)
        val playlist = loaded.ifEmpty { listOf(channel) }
        val selectedIndex = playlist.indexOfFirst { it.url == channel.url }
            .takeIf { it >= 0 } ?: 0

        val sources = playlist.map { item ->
            val headers = buildMap {
                if (item.referer.isNotBlank()) put("Referer", item.referer)
            }
            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setUserAgent(item.userAgent.ifBlank { "TelewizjaAndroid/2.5.2" })
                .setDefaultRequestProperties(headers)
            val sourceFactory = DefaultMediaSourceFactory(appContext)
                .setDataSourceFactory(dataSourceFactory)
            val mediaItem = MediaItem.Builder()
                .setUri(item.url)
                .setMediaId("channel:${item.index}")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.name)
                        .setArtist(item.group)
                        .setDisplayTitle(item.name)
                        .build()
                )
                .build()
            sourceFactory.createMediaSource(mediaItem)
        }

        activeChannels = playlist
        retryJob?.cancel()
        retryJob = null
        retryAttempt = 0
        lastPlaybackError = ""
        shouldResumeAfterFailure = true
        mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.PREPARING)
        player.setMediaSources(sources, selectedIndex, 0L)
        player.prepare()
        player.playWhenReady = true
    }

    fun retry() {
        val player = sharedPlayer ?: return
        if (player.mediaItemCount == 0) return
        retryJob?.cancel()
        retryJob = null
        retryAttempt = 0
        shouldResumeAfterFailure = true
        player.playWhenReady = true
        if (!networkAvailable) {
            mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.WAITING_FOR_NETWORK)
            return
        }
        scheduleReconnect(immediate = true)
    }

    fun stop() {
        retryJob?.cancel()
        retryJob = null
        shouldResumeAfterFailure = false
        retryAttempt = 0
        sharedPlayer?.apply {
            stop()
            clearMediaItems()
        }
        activeChannels = emptyList()
        mutablePlaybackUiState.value = TvPlaybackUiState(TvPlaybackStatus.IDLE)
    }

    fun next() {
        sharedPlayer?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    }

    fun previous() {
        sharedPlayer?.let { if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem() }
    }
}
