package com.nycko.telewizja.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Header

class ChannelListScreen(
    carContext: CarContext,
    private val session: TvSession
) : Screen(carContext) {

    private val channels: List<CarChannel> by lazy {
        CarPlaylist.load(carContext)
    }

    override fun onGetTemplate(): Template {
        val maxItems = try {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
        } catch (_: Exception) {
            6
        }

        val items = ItemList.Builder()
        val displayChannels = channels.take(maxItems)

        displayChannels.forEach { channel ->
            items.addItem(
                Row.Builder()
                    .setTitle(channel.name)
                    .addText(channel.group)
                    .setOnClickListener {
                        screenManager.push(PlayerScreen(carContext, session, channel))
                    }
                    .build()
            )
        }

        return ListTemplate.Builder()
            .setHeader(
                Header.Builder()
                    .setTitle("Telewizja (${channels.size})")
                    .setStartHeaderAction(Action.BACK)
                    // Akcja odświeżania jest przy nagłówku, zamiast w osobnym
                    // pasku akcji, dzięki czemu nie konkuruje z treścią listy.
                    .addEndHeaderAction(
                        Action.Builder()
                            .setTitle("Odśwież")
                            .setOnClickListener { invalidate() }
                            .build()
                    )
                    .apply {
                        session.currentChannel?.let { activeChannel ->
                            addEndHeaderAction(
                                Action.Builder()
                                    .setTitle("Wróć do obrazu")
                                    .setOnClickListener {
                                        screenManager.push(PlayerScreen(carContext, session, activeChannel))
                                    }
                                    .build()
                            )
                        }
                    }
                    .build()
            )
            .setSingleList(items.build())
            .build()
    }
}
