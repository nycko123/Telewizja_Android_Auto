package com.nycko.telewizja.car

import android.content.Intent
import androidx.annotation.OptIn
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

@OptIn(UnstableApi::class)
class TvCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    }

    override fun onCreateSession(sessionInfo: SessionInfo): Session {
        return TvSession()
    }
}

@OptIn(UnstableApi::class)
class TvSession : Session(), DefaultLifecycleObserver {

    init {
        lifecycle.addObserver(this)
    }

    val player: ExoPlayer
        get() = TvPlaybackEngine.player(carContext)

    val currentChannel: CarChannel?
        get() = TvPlaybackEngine.currentChannel()

    private var videoSurfaceAvailable = false
    private var restoreVideoWhenSurfaceReturns = false

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) {
            // Android Auto może odebrać powierzchnię podczas jazdy i przekazać
            // ją ponownie po zatrzymaniu. Ponowne przypięcie powierzchni pozwala
            // dekoderowi wznowić obraz bez ponownego wybierania kanału.
            videoSurfaceAvailable = true
            player.setVideoSurface(container.surface)

            // Ponowne udostępnienie powierzchni przez gospodarza Android Auto
            // jest wiarygodnym sygnałem, że obraz może być ponownie renderowany.
            // Nie uruchamiamy aktywności z tła ani nie obchodzimy ograniczeń systemu.
            if (restoreVideoWhenSurfaceReturns &&
                player.playWhenReady &&
                player.playbackState != Player.STATE_IDLE
            ) {
                player.play()
            }
            restoreVideoWhenSurfaceReturns = false
        }

        override fun onSurfaceDestroyed(container: SurfaceContainer) {
            videoSurfaceAvailable = false
            // Zachowujemy informację, że obraz trzeba ponownie podłączyć.
            // Nie zatrzymujemy strumienia audio ani nie zmieniamy wybranego kanału.
            restoreVideoWhenSurfaceReturns = player.playWhenReady &&
                player.playbackState != Player.STATE_IDLE
            player.setVideoSurface(null)
        }
    }

    override fun onCreateScreen(intent: Intent): Screen {
        carContext.getCarService(AppManager::class.java)
            .setSurfaceCallback(surfaceCallback)
        return ChannelListScreen(carContext, this)
    }

    override fun onStart(owner: LifecycleOwner) {
        // Powrót sesji na pierwszy plan jest dodatkowym sygnałem cyklu życia.
        // Jeśli gospodarz pozostawił powierzchnię dostępną, przywracamy obraz
        // bez tworzenia nowego odtwarzacza i bez ponownego ładowania kanału.
        if (restoreVideoWhenSurfaceReturns &&
            videoSurfaceAvailable &&
            player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE
        ) {
            player.play()
            restoreVideoWhenSurfaceReturns = false
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        // Zachowujemy stan do chwili, gdy Android Auto ponownie pokaże sesję
        // i udostępni powierzchnię obrazu.
        restoreVideoWhenSurfaceReturns = player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE
    }

    override fun onDestroy(owner: LifecycleOwner) {
        // Odtwarzacz należy do wspólnego TvPlaybackEngine i jest używany również
        // przez MediaLibrarySession. Zwalnianie go tutaj zerwałoby sesję multimediów.
    }

    fun play(channel: CarChannel) {
        TvPlaybackEngine.play(carContext, channel)
    }

    fun stop() {
        TvPlaybackEngine.stop()
    }

    fun isPlaying(): Boolean = player.isPlaying

    fun togglePlayback() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun nextChannel() {
        TvPlaybackEngine.next()
    }

    fun previousChannel() {
        TvPlaybackEngine.previous()
    }

    fun hasVideoSurface(): Boolean = videoSurfaceAvailable
}

typealias Screen = androidx.car.app.Screen
typealias AppManager = androidx.car.app.AppManager
