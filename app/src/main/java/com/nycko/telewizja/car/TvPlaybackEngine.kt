package com.nycko.telewizja.car

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * Jeden odtwarzacz współdzielony przez interfejs telefonu, Car App i sesję Media3.
 * Dzięki temu przyciski Android Auto sterują dokładnie tym samym strumieniem,
 * który jest wyświetlany na powierzchni samochodowej.
 */
@OptIn(UnstableApi::class)
object TvPlaybackEngine {
    @Volatile private var sharedPlayer: ExoPlayer? = null
    @Volatile private var activeChannels: List<CarChannel> = emptyList()

    @Synchronized
    fun player(context: Context): ExoPlayer {
        return sharedPlayer ?: ExoPlayer.Builder(context.applicationContext).build()
            .also { sharedPlayer = it }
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
        // Media3 zarządza powiadomieniem i sesją jako usługą odtwarzania
        // pierwszoplanowego. Zwykłe startService() nie uruchamia poprawnie
        // ścieżki FGS wymaganej dla odtwarzania w tle na nowszych Androidach.
        ContextCompat.startForegroundService(
            appContext,
            Intent(appContext, TvMediaLibraryService::class.java)
        )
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
        player.setMediaSources(sources, selectedIndex, 0L)
        player.prepare()
        player.playWhenReady = true
    }

    fun stop() {
        sharedPlayer?.apply {
            stop()
            clearMediaItems()
        }
        activeChannels = emptyList()
    }

    fun next() {
        sharedPlayer?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    }

    fun previous() {
        sharedPlayer?.let { if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem() }
    }
}
