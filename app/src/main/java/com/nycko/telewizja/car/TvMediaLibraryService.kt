package com.nycko.telewizja.car

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.nycko.telewizja.MainActivity

/**
 * Publikuje listę kanałów i aktywną sesję odtwarzania w standardzie Media3.
 * Android Auto może dzięki temu wyświetlać kartę multimediów i udostępniać
 * systemowe polecenia odtwarzania, pauzy oraz poprzedni/następny kanał.
 */
@UnstableApi
class TvMediaLibraryService : MediaLibraryService() {

    private var librarySession: MediaLibrarySession? = null

    private val callback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ) = Futures.immediateFuture(
            LibraryResult.ofItem(
                MediaItem.Builder()
                    .setMediaId(ROOT_ID)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Telewizja")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .build()
                    )
                    .build(),
                params
            )
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ) = Futures.immediateFuture(
            LibraryResult.ofItemList(
                if (parentId == ROOT_ID) {
                    val channels = CarPlaylist.load(this@TvMediaLibraryService)
                    ImmutableList.copyOf(
                        channels.drop(page * pageSize).take(pageSize).map { channel ->
                            MediaItem.Builder()
                                .setMediaId("channel:${channel.index}")
                                .setUri(channel.url)
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle(channel.name)
                                        .setArtist(channel.group)
                                        .setIsBrowsable(false)
                                        .setIsPlayable(true)
                                        .build()
                                )
                                .build()
                        }
                    )
                } else {
                    ImmutableList.of()
                },
                params
            )
        )
    }

    override fun onCreate() {
        super.onCreate()
        val player = TvPlaybackEngine.player(this)
        val activityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            1001,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        librarySession = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return librarySession
    }

    override fun onDestroy() {
        librarySession?.release()
        librarySession = null
        // Odtwarzacz jest współdzielony z TvSession. Nie zwalniamy go tutaj,
        // ponieważ ekran samochodowy może nadal z niego korzystać.
        super.onDestroy()
    }

    companion object {
        private const val ROOT_ID = "telewizja-root"
    }
}
