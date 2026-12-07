package com.nycko.telewizja.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate

class PlayerScreen(
    carContext: CarContext,
    private val session: TvSession,
    private val channel: CarChannel
) : Screen(carContext) {

    init {
        if (session.currentChannel?.url != channel.url) {
            session.play(channel)
        }
    }

    override fun onGetTemplate(): Template {
        val activeChannel = session.currentChannel ?: channel
        val navigationInfo = MessageInfo.Builder(activeChannel.name)
            .build()

        val playbackAction = if (session.isPlaying()) {
            Action.Builder().setTitle("Pauza").setOnClickListener {
                session.togglePlayback()
                invalidate()
            }.build()
        } else {
            Action.Builder().setTitle("Odtwórz").setOnClickListener {
                session.togglePlayback()
                invalidate()
            }.build()
        }

        return NavigationTemplate.Builder()
            .setNavigationInfo(navigationInfo)
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(
                        Action.Builder().setTitle("Poprzedni").setOnClickListener {
                            session.previousChannel()
                            invalidate()
                        }.build()
                    )
                    .addAction(playbackAction)
                    .addAction(
                        Action.Builder().setTitle("Następny").setOnClickListener {
                            session.nextChannel()
                            invalidate()
                        }.build()
                    )
                    .addAction(
                        Action.Builder()
                            .setTitle("Stop")
                            .setOnClickListener {
                                session.stop()
                                screenManager.pop()
                            }
                            .build()
                    )
                    .build()
            )
            .build()
    }
}
