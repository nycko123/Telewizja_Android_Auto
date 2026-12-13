package com.nycko.telewizja.car

import android.content.Context

data class CarChannel(
    val index: Int,
    val name: String,
    val group: String,
    val url: String,
    val userAgent: String = "",
    val referer: String = ""
)

object CarPlaylist {

    fun favoriteKey(channel: CarChannel): String =
        channel.name.trim() + "||" + channel.url.trim()

    fun load(context: Context): List<CarChannel> {
        val saved = context.getFileStreamPath("playlist_current.m3u")
        val text = if (saved.exists()) {
            saved.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } else {
            context.assets.open("polaczona_lista_uporzadkowana.m3u")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

        return parse(text)
    }

    private fun findExtinfSeparator(line: String): Int {
        var insideQuotes = false
        var escaped = false
        for (index in line.indices) {
            val char = line[index]
            if (char == '"' && !escaped) insideQuotes = !insideQuotes
            if (char == ',' && !insideQuotes) return index
            escaped = char == '\\' && !escaped
            if (char != '\\') escaped = false
        }
        return -1
    }

    fun parse(m3u: String): List<CarChannel> {
        val channels = mutableListOf<CarChannel>()
        var name = ""
        var group = "Bez kategorii"
        var userAgent = ""
        var referer = ""
        var pending = false

        for (raw in m3u.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val comma = findExtinfSeparator(line)
                    val meta = if (comma >= 0) line.substring(0, comma) else line
                    val display = if (comma >= 0) line.substring(comma + 1).trim() else ""
                    fun attr(key: String): String {
                        val regex = Regex("(?:^|\\s)${Regex.escape(key)}=\"([^\"]*)\"")
                        return regex.find(meta)?.groupValues?.getOrNull(1).orEmpty()
                    }
                    name = display.ifBlank { attr("tvg-name").ifBlank { "Kanał bez nazwy" } }
                    group = attr("group-title").ifBlank { "Bez kategorii" }
                    userAgent = attr("http-user-agent").ifBlank { attr("user-agent") }
                    referer = attr("http-referrer").ifBlank { attr("referer") }
                    pending = true
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val option = line.substringAfter(':')
                    val key = option.substringBefore('=').trim().lowercase()
                    val value = option.substringAfter('=', "")
                    if (key == "http-user-agent") userAgent = value
                    if (key == "http-referrer" || key == "http-referer") referer = value
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    group = line.substringAfter(':').trim().ifBlank { "Bez kategorii" }
                }
                line.startsWith("#") -> Unit
                pending -> {
                    channels.add(
                        CarChannel(
                            index = channels.size + 1,
                            name = name.ifBlank { "Kanał ${channels.size + 1}" },
                            group = group,
                            url = line,
                            userAgent = userAgent,
                            referer = referer
                        )
                    )
                    pending = false
                }
            }
        }

        return channels
    }
}
