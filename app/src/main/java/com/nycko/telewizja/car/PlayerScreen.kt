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

        return NavigationTemplate.Builder()
            .setNavigationInfo(navigationInfo)
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(
                        Action.Builder()
                            .setTitle("Lista")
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
