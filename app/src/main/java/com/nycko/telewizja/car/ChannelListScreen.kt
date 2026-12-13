package com.nycko.telewizja.car

import android.content.Context
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template

private const val FAVORITES_CATEGORY = "★ Ulubione"
private const val ALL_CHANNELS_CATEGORY = "Wszystkie"

class ChannelListScreen(
    carContext: CarContext,
    private val session: TvSession
) : Screen(carContext) {

    private val channels: List<CarChannel> by lazy { CarPlaylist.load(carContext) }
    private val favoriteKeys: Set<String> by lazy {
        carContext.getSharedPreferences("telewizja_preferences", Context.MODE_PRIVATE)
            .getStringSet("favorite_channels", emptySet())
            ?.toSet()
            ?: emptySet()
    }

    private var selectedCategory = if (
        channels.any { CarPlaylist.favoriteKey(it) in favoriteKeys }
    ) FAVORITES_CATEGORY else ALL_CHANNELS_CATEGORY
    private var page = 0

    private val categories: List<String>
        get() = listOf(ALL_CHANNELS_CATEGORY, FAVORITES_CATEGORY) +
            channels.map { it.group }.distinct()
                .filter { it != ALL_CHANNELS_CATEGORY && it != FAVORITES_CATEGORY }
                .sorted()

    private val filteredChannels: List<CarChannel>
        get() = channels.filter { channel ->
            when (selectedCategory) {
                ALL_CHANNELS_CATEGORY -> true
                FAVORITES_CATEGORY -> CarPlaylist.favoriteKey(channel) in favoriteKeys
                else -> channel.group == selectedCategory
            }
        }

    override fun onGetTemplate(): Template {
        val maxItems = listContentLimit()
        val pageSize = (maxItems - 3).coerceAtLeast(1)
        val visible = filteredChannels
        val pageCount = ((visible.size + pageSize - 1) / pageSize).coerceAtLeast(1)
        page = page.coerceIn(0, pageCount - 1)

        val start = page * pageSize
        val pageChannels = visible.drop(start).take(pageSize)
        val items = ItemList.Builder()

        session.currentChannel?.let { active ->
            items.addItem(
                Row.Builder()
                    .setTitle("Wróć do obrazu")
                    .addText(active.name)
                    .setOnClickListener {
                        screenManager.push(PlayerScreen(carContext, session, active))
                    }
                    .build()
            )
        }

        if (page > 0) {
            items.addItem(
                Row.Builder()
                    .setTitle("Poprzednia strona")
                    .addText("Strona $page z $pageCount")
                    .setOnClickListener {
                        page--
                        invalidate()
                    }
                    .build()
            )
        }

        pageChannels.forEach { channel ->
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

        if (page < pageCount - 1) {
            items.addItem(
                Row.Builder()
                    .setTitle("Następna strona")
                    .addText("Strona ${page + 1} z $pageCount")
                    .setOnClickListener {
                        page++
                        invalidate()
                    }
                    .build()
            )
        }

        return ListTemplate.Builder()
            .setHeader(
                Header.Builder()
                    .setTitle("${selectedCategory} (${visible.size})")
                    .setStartHeaderAction(Action.BACK)
                    .addEndHeaderAction(
                        Action.Builder()
                            .setTitle("Kategorie")
                            .setOnClickListener {
                                screenManager.push(
                                    CategoryListScreen(carContext, categories, selectedCategory) {
                                        selectedCategory = it
                                        page = 0
                                        invalidate()
                                    }
                                )
                            }
                            .build()
                    )
                    .addEndHeaderAction(
                        Action.Builder()
                            .setTitle("Szukaj")
                            .setOnClickListener {
                                screenManager.push(SearchChannelsScreen(carContext, session, channels))
                            }
                            .build()
                    )
                    .build()
            )
            .setSingleList(items.build())
            .build()
    }

    private fun listContentLimit(): Int = try {
        carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
            .coerceAtLeast(1)
    } catch (_: Exception) {
        6
    }
}

private class CategoryListScreen(
    carContext: CarContext,
    private val categories: List<String>,
    private val selectedCategory: String,
    private val onSelected: (String) -> Unit
) : Screen(carContext) {

    private var page = 0

    override fun onGetTemplate(): Template {
        val maxItems = try {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
                .coerceAtLeast(1)
        } catch (_: Exception) {
            6
        }
        val pageSize = (maxItems - 2).coerceAtLeast(1)
        val pageCount = ((categories.size + pageSize - 1) / pageSize).coerceAtLeast(1)
        page = page.coerceIn(0, pageCount - 1)
        val visible = categories.drop(page * pageSize).take(pageSize)
        val items = ItemList.Builder()

        if (page > 0) {
            items.addItem(
                Row.Builder()
                    .setTitle("Poprzednia strona")
                    .setOnClickListener {
                        page--
                        invalidate()
                    }
                    .build()
            )
        }

        visible.forEach { category ->
            items.addItem(
                Row.Builder()
                    .setTitle(category)
                    .apply {
                        if (category == selectedCategory) addText("Wybrana")
                    }
                    .setOnClickListener {
                        onSelected(category)
                        screenManager.pop()
                    }
                    .build()
            )
        }

        if (page < pageCount - 1) {
            items.addItem(
                Row.Builder()
                    .setTitle("Następna strona")
                    .addText("Strona ${page + 1} z $pageCount")
                    .setOnClickListener {
                        page++
                        invalidate()
                    }
                    .build()
            )
        }

        return ListTemplate.Builder()
            .setHeader(
                Header.Builder()
                    .setTitle("Kategorie")
                    .setStartHeaderAction(Action.BACK)
                    .build()
            )
            .setSingleList(items.build())
            .build()
    }
}

private class SearchChannelsScreen(
    carContext: CarContext,
    private val session: TvSession,
    private val channels: List<CarChannel>
) : Screen(carContext) {

    private var query = ""

    override fun onGetTemplate(): Template {
        val maxItems = try {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
                .coerceIn(1, 6)
        } catch (_: Exception) {
            6
        }

        val builder = SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchTextChanged(searchText: String) {
                query = searchText
                invalidate()
            }

            override fun onSearchSubmitted(searchText: String) {
                query = searchText
                invalidate()
            }
        })
            .setSearchHint("Nazwa kanału lub kategorii")
            .setHeaderAction(Action.BACK)

        if (query.isNotBlank()) {
            val matches = channels.filter { channel ->
                channel.name.contains(query, ignoreCase = true) ||
                    channel.group.contains(query, ignoreCase = true) ||
                    channel.url.contains(query, ignoreCase = true)
            }.take(maxItems)

            if (matches.isNotEmpty()) {
                val items = ItemList.Builder()
                matches.forEach { channel ->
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
                builder.setItemList(items.build())
            }
        }

        return builder.build()
    }
}
