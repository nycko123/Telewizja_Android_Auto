package com.nycko.telewizja

import android.app.Activity
import androidx.annotation.OptIn
import android.content.pm.ActivityInfo
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.app.PictureInPictureParams
import android.util.Rational
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.nycko.telewizja.update.ACTION_OPEN_UPDATE_DIALOG
import com.nycko.telewizja.update.ACTION_INSTALL_UPDATE
import com.nycko.telewizja.update.EXTRA_INSTALL_ACTION_TOKEN
import com.nycko.telewizja.update.EXTRA_UPDATE_VERSION
import com.nycko.telewizja.update.installDownloadedUpdateFromNotification
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import org.json.JSONArray
import org.json.JSONObject
import com.nycko.telewizja.car.CarChannel
import com.nycko.telewizja.car.TvPlaybackEngine
import com.nycko.telewizja.car.TvMediaLibraryService
import com.nycko.telewizja.car.TvPlaybackStatus
import com.nycko.telewizja.car.TvPlaybackUiState
import com.nycko.telewizja.update.exportUpdateSettings
import com.nycko.telewizja.update.restoreUpdateSettings

data class TvChannel(
    val index: Int,
    val name: String,
    val group: String,
    val url: String,
    val userAgent: String = "",
    val referer: String = "",
    val tvgId: String = ""
)

// Zwraca przecinek oddzielający metadane #EXTINF od nazwy kanału.
// Przecinki wewnątrz wartości w cudzysłowie (np. User-Agent: "KHTML, like Gecko")
// nie są separatorami pól M3U.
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

private fun parseM3u(text: String): List<TvChannel> {
    val result = mutableListOf<TvChannel>()
    var name = ""
    var group = "Bez kategorii"
    var userAgent = ""
    var referer = ""
    var tvgId = ""
    var pending = false

    for (raw in text.removePrefix("\uFEFF").lineSequence()) {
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
                userAgent = attr("http-user-agent")
                referer = attr("http-referrer")
                tvgId = attr("tvg-id")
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
                result += TvChannel(
                    index = result.size + 1,
                    name = name.ifBlank { "Kanał ${result.size + 1}" },
                    group = group,
                    url = line,
                    userAgent = userAgent,
                    referer = referer,
                    tvgId = tvgId
                )
                pending = false
            }
        }
    }
    return result
}


private data class ImportedSettings(
    val favorites: Set<String>,
    val channels: List<TvChannel>?,
    val updateSettings: JSONObject?
)

private fun channelsToM3u(channels: List<TvChannel>): String = buildString {
    appendLine("#EXTM3U")
    channels.forEach { channel ->
        fun attr(value: String) = value.replace("&", "&amp;").replace("\"", "&quot;")
        append("#EXTINF:-1")
        if (channel.tvgId.isNotBlank()) append(" tvg-id=\"${attr(channel.tvgId)}\"")
        append(" group-title=\"${attr(channel.group)}\",${channel.name.replace("\n", " ")}\n")
        if (channel.userAgent.isNotBlank()) appendLine("#EXTVLCOPT:http-user-agent=${channel.userAgent}")
        if (channel.referer.isNotBlank()) appendLine("#EXTVLCOPT:http-referrer=${channel.referer}")
        appendLine(channel.url)
    }
}

private fun channelsFromJson(array: JSONArray): List<TvChannel> {
    if (array.length() > 20000) throw IllegalStateException("Lista kanałów jest zbyt duża.")
    return buildList {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val url = item.optString("url", "").trim()
            if (url.isBlank() || url.length > 16384) continue
            add(TvChannel(
                index = size + 1,
                name = item.optString("name", "Kanał ${size + 1}").take(512),
                group = item.optString("group", "Bez kategorii").take(512),
                url = url,
                userAgent = item.optString("userAgent", "").take(4096),
                referer = item.optString("referer", "").take(4096),
                tvgId = item.optString("tvgId", "").take(1024)
            ))
        }
    }
}

class MainActivity : ComponentActivity() {
    private var pipMode by mutableStateOf(false)
    private var updateDialogRequested by mutableStateOf(false)
    private var appResumeGeneration by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateDialogRequested = intent?.action == ACTION_OPEN_UPDATE_DIALOG
        if (intent?.action == ACTION_INSTALL_UPDATE) {
            val version = intent?.getStringExtra(EXTRA_UPDATE_VERSION).orEmpty()
            val token = intent?.getStringExtra(EXTRA_INSTALL_ACTION_TOKEN).orEmpty()
            if (token.isNotBlank() &&
                runCatching { installDownloadedUpdateFromNotification(this, version, token) }.isFailure
            ) {
                updateDialogRequested = true
            }
        }
        // Pozwala klawiaturze ekranowej zmniejszać obszar treści zamiast
        // zasłaniać pole wyszukiwania i powodować utratę fokusu.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContent {
            TvHome(
                pipMode = pipMode,
                openUpdateDialogRequested = updateDialogRequested,
                appResumeGeneration = appResumeGeneration,
                onUpdateDialogRequestConsumed = { updateDialogRequested = false }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when (intent.action) {
            ACTION_OPEN_UPDATE_DIALOG -> updateDialogRequested = true
            ACTION_INSTALL_UPDATE -> {
                val version = intent.getStringExtra(EXTRA_UPDATE_VERSION).orEmpty()
                val token = intent.getStringExtra(EXTRA_INSTALL_ACTION_TOKEN).orEmpty()
                if (token.isNotBlank() &&
                    runCatching { installDownloadedUpdateFromNotification(this, version, token) }.isFailure
                ) {
                    updateDialogRequested = true
                }
            }
            else -> updateDialogRequested = false
        }
    }

    override fun onResume() {
        super.onResume()
        appResumeGeneration += 1
        updatePictureInPictureParams()
    }

    /** Aktualizuje parametry automatycznego PiP, gdy zmienia się stan odtwarzacza. */
    fun updatePictureInPictureParams() {
        val active = TvPlaybackEngine.hasActivePlayback()
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setAutoEnterEnabled(active)
            params.setSeamlessResizeEnabled(true)
        }
        setPictureInPictureParams(params.build())
    }

    @Suppress("DEPRECATION")
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 8–11 nie obsługuje automatycznego wejścia w PiP.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            TvPlaybackEngine.hasActivePlayback() && !isInPictureInPictureMode
        ) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode = isInPictureInPictureMode
    }

    /** Kończy zadanie aplikacji bez uruchamiania PiP i bez pozostawiania dźwięku w tle. */
    fun closeApplication() {
        // Najpierw zatrzymujemy wspólny odtwarzacz, z którego korzysta także Android Auto.
        TvPlaybackEngine.stop()
        stopService(Intent(this, TvMediaLibraryService::class.java))
        updatePictureInPictureParams()
        finishAndRemoveTask()
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TvHome(
    pipMode: Boolean,
    openUpdateDialogRequested: Boolean,
    appResumeGeneration: Int,
    onUpdateDialogRequestConsumed: () -> Unit
) {
    val context = LocalContext.current
    var channels by remember { mutableStateOf<List<TvChannel>>(emptyList()) }
    var selected by remember { mutableStateOf<TvChannel?>(null) }
    var category by remember { mutableStateOf("Wszystkie") }
    var search by remember { mutableStateOf("") }
    var searchInput by remember { mutableStateOf(TextFieldValue("")) }
    val keyboardController = LocalSoftwareKeyboardController.current
    var playlistLabel by remember { mutableStateOf("Lista wbudowana") }
    var error by remember { mutableStateOf("") }
    var isFullscreen by remember { mutableStateOf(false) }
    var previousRequestedOrientation by remember {
        mutableIntStateOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
    }
    val activity = context as? Activity
    val preferences = remember {
        context.getSharedPreferences("telewizja_preferences", Context.MODE_PRIVATE)
    }
    var favoriteKeys by remember {
        mutableStateOf(preferences.getStringSet("favorite_channels", mutableSetOf<String>())?.toSet() ?: emptySet())
    }
    var settingsMenuExpanded by remember { mutableStateOf(false) }
    var pendingImportedSettings by remember { mutableStateOf<ImportedSettings?>(null) }
    var showRestoreChannelsDialog by remember { mutableStateOf(false) }
    var settingsStatus by remember { mutableStateOf("") }
    var showUpdateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(openUpdateDialogRequested) {
        if (openUpdateDialogRequested) {
            showUpdateDialog = true
            onUpdateDialogRequestConsumed()
        }
    }

    com.nycko.telewizja.update.UpdateManagerDialog(
        visible = showUpdateDialog,
        appResumeGeneration = appResumeGeneration,
        onDismiss = { showUpdateDialog = false }
    )

    // Wersja bez EPG: jednorazowo usuń bazę ramówki i ustawienia EPG po starszych wersjach.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            context.deleteDatabase("telewizja_epg.db")
            preferences.edit()
                .remove("epg_last_success").remove("epg_source").remove("epg_channel_ids")
                .apply()
        }
    }

    fun toggleFavorite(channel: TvChannel) {
        val key = favoriteKey(channel)
        val updated = if (key in favoriteKeys) favoriteKeys - key else favoriteKeys + key
        favoriteKeys = updated
        preferences.edit().putStringSet("favorite_channels", updated).apply()
    }

    fun enterFullscreen() {
        if (isFullscreen) return
        activity?.let { host ->
            previousRequestedOrientation = host.requestedOrientation
            host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            WindowInsetsControllerCompat(host.window, host.window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        isFullscreen = true
    }

    fun exitFullscreen() {
        if (!isFullscreen) return
        isFullscreen = false
        activity?.let { host ->
            WindowInsetsControllerCompat(host.window, host.window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
            host.requestedOrientation = previousRequestedOrientation
        }
    }

    // Wstecz zawsze zamyka aplikację. PiP pozostaje zarezerwowany dla Home/
    // gestu opuszczenia aplikacji, a wspólny odtwarzacz jest jawnie zatrzymywany.
    BackHandler(enabled = true) {
        (activity as? MainActivity)?.closeApplication()
            ?: run {
                TvPlaybackEngine.stop()
                context.stopService(Intent(context, TvMediaLibraryService::class.java))
                activity?.finishAndRemoveTask()
            }
    }

    // Telefon i Android Auto korzystają z jednego odtwarzacza. Dzięki temu
    // MediaLibraryService widzi także kanały uruchamiane z głównego interfejsu
    // aplikacji i może publikować systemowe powiadomienie multimedialne.
    val player = remember {
        TvPlaybackEngine.player(context)
    }
    val playbackUiState by TvPlaybackEngine.playbackUiState.collectAsState()

    // Android 12+ wymaga aktualnych parametrów przed gestem przejścia do ekranu
    // głównego, aby system mógł automatycznie umieścić aktywne wideo w PiP.
    DisposableEffect(player, activity) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                (activity as? MainActivity)?.updatePictureInPictureParams()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                (activity as? MainActivity)?.updatePictureInPictureParams()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                (activity as? MainActivity)?.updatePictureInPictureParams()
            }
        }
        player.addListener(listener)
        (activity as? MainActivity)?.updatePictureInPictureParams()
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(Unit) {
        val loadedChannels = withContext(Dispatchers.IO) {
            val saved = context.getFileStreamPath("playlist_current.m3u")
            if (saved.exists()) saved.bufferedReader(Charsets.UTF_8).use { parseM3u(it.readText()) }
            else context.assets.open("polaczona_lista_uporzadkowana.m3u")
                .bufferedReader(Charsets.UTF_8).use { parseM3u(it.readText()) }
        }
        channels = loadedChannels
        if (loadedChannels.any { favoriteKey(it) in favoriteKeys }) {
            category = FAVORITES_CATEGORY
        }
        playlistLabel = if (context.getFileStreamPath("playlist_current.m3u").exists()) "Lista własna + domyślna" else "Lista wbudowana"
    }

    LaunchedEffect(selected?.url, selected?.userAgent, selected?.referer) {
        val channel = selected ?: return@LaunchedEffect
        try {
            TvPlaybackEngine.play(
                context,
                CarChannel(
                    index = channel.index,
                    name = channel.name,
                    group = channel.group,
                    url = channel.url,
                    userAgent = channel.userAgent,
                    referer = channel.referer
                )
            )
            error = ""
        } catch (e: Exception) {
            error = "Nie udało się uruchomić kanału: ${e.localizedMessage ?: "błąd odtwarzania"}"
        }
    }

    val categories = remember(channels) {
        listOf("Wszystkie", FAVORITES_CATEGORY) + channels.map { it.group }.distinct()
            .filter { it != "Wszystkie" && it != FAVORITES_CATEGORY }.sorted()
    }
    val visible = remember(channels, category, search, favoriteKeys) {
        channels.filter { channel ->
            val isFavorite = favoriteKey(channel) in favoriteKeys
            (category == "Wszystkie" ||
                    (category == FAVORITES_CATEGORY && isFavorite) ||
                    (category != FAVORITES_CATEGORY && channel.group == category)) &&
            (search.isBlank() || channel.name.contains(search, true) ||
                    channel.group.contains(search, true) || channel.url.contains(search, true))
        }
    }

    val exportSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val json = JSONObject().apply {
                    put("format", "telewizja-auto-settings")
                    put("schemaVersion", 3)
                    put("appVersion", context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "nieznana")
                    put("updateSettings", exportUpdateSettings(context))
                    put("exportedAt", System.currentTimeMillis())
                    put("favorites", JSONArray().apply {
                        favoriteKeys.sorted().forEach { put(it) }
                    })
                    put("channels", JSONArray().apply {
                        channels.forEach { channel ->
                            put(JSONObject().apply {
                                put("name", channel.name); put("group", channel.group); put("url", channel.url)
                                put("userAgent", channel.userAgent); put("referer", channel.referer); put("tvgId", channel.tvgId)
                            })
                        }
                    })
                }
                context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(json.toString(2))
                } ?: throw IllegalStateException("Nie można zapisać pliku ustawień.")
                settingsStatus = "Ustawienia wyeksportowane"
            } catch (e: Exception) {
                settingsStatus = "Błąd eksportu: ${e.localizedMessage ?: "nieznany błąd"}"
            }
        }
    }

    val importSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val jsonText = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalStateException("Nie można odczytać pliku ustawień.")
                if (jsonText.toByteArray(Charsets.UTF_8).size > 16_777_216) {
                    throw IllegalStateException("Plik ustawień jest zbyt duży.")
                }
                val json = JSONObject(jsonText)
                if (json.optString("format") != "telewizja-auto-settings") {
                    throw IllegalStateException("To nie jest plik ustawień Telewizja Auto.")
                }
                val schemaVersion = json.optInt("schemaVersion", -1)
                if (schemaVersion !in 1..3) throw IllegalStateException("Nieobsługiwana wersja formatu ustawień.")
                val array = json.optJSONArray("favorites")
                    ?: throw IllegalStateException("Plik nie zawiera listy ulubionych.")
                if (array.length() > 10000) throw IllegalStateException("Lista ulubionych jest nieprawidłowo duża.")
                val imported = buildSet {
                    for (i in 0 until array.length()) {
                        val value = array.optString(i, "")
                        if (value.isNotBlank() && value.length <= 8192) add(value)
                    }
                }
                val importedChannels = if (schemaVersion >= 2) {
                    val channelArray = json.optJSONArray("channels")
                        ?: throw IllegalStateException("Plik nie zawiera listy kanałów.")
                    channelsFromJson(channelArray).also {
                        if (it.isEmpty()) throw IllegalStateException("Kopia nie zawiera prawidłowych kanałów.")
                    }
                } else null
                // Brak updateSettings oznacza starszą kopię: nie zmieniaj bieżących preferencji aktualizacji.
                val importedUpdateSettings = json.optJSONObject("updateSettings")
                pendingImportedSettings = ImportedSettings(imported, importedChannels, importedUpdateSettings)
            } catch (e: Exception) {
                settingsStatus = "Błąd importu: ${e.localizedMessage ?: "nieprawidłowy plik"}"
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalStateException("Nie można odczytać wybranego pliku.")
                val parsed = parseM3u(text)
                if (parsed.isEmpty()) throw IllegalStateException("Nie znaleziono wpisów kanałów w pliku.")
                // Dopisuj nowe pozycje na końcu. Duplikaty tego samego adresu
                // strumienia są pomijane, a lista wbudowana pozostaje nienaruszona.
                val knownUrls = channels.map { it.url.trim() }.toHashSet()
                val additions = parsed.filter { knownUrls.add(it.url.trim()) }
                val merged = (channels + additions).mapIndexed { index, channel -> channel.copy(index = index + 1) }
                if (additions.isEmpty()) throw IllegalStateException("Ta playlista nie zawiera nowych kanałów.")
                val mergedM3u = channelsToM3u(merged)
                context.openFileOutput("playlist_current.m3u", Context.MODE_PRIVATE).use { it.write(mergedM3u.toByteArray(Charsets.UTF_8)) }
                // Zachowaj też zgodność z ewentualnym czytnikiem playlisty użytkownika.
                context.openFileOutput("playlist_user.m3u", Context.MODE_PRIVATE).use { it.write(mergedM3u.toByteArray(Charsets.UTF_8)) }
                channels = merged
                selected = null
                category = "Wszystkie"
                search = ""
                searchInput = TextFieldValue("")
                playlistLabel = "Lista domyślna + ${additions.size} nowych"
                error = "Dodano ${additions.size} nowych kanałów. Pominięto ${parsed.size - additions.size} duplikatów."
            } catch (e: Exception) {
                error = e.localizedMessage ?: "Nie udało się wczytać playlisty."
            }
        }
    }

    val useDarkTheme = isSystemInDarkTheme()
    val appColorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDarkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }

    MaterialTheme(colorScheme = appColorScheme) {
        pendingImportedSettings?.let { imported ->
            AlertDialog(
                onDismissRequest = { pendingImportedSettings = null },
                title = { Text("Import ustawień") },
                text = { Text("Zastąpić ulubione oraz aktualną listę kanałów? ${imported.channels?.size?.let { "Kopia zawiera $it kanałów." } ?: "To starsza kopia i zawiera tylko ulubione."} Bieżąca lista zostanie zastąpiona listą z kopii. ${if (imported.updateSettings != null) "Ustawienia aktualizacji również zostaną przywrócone." else "Kopia nie zawiera ustawień aktualizacji — bieżące pozostaną bez zmian."}") },
                confirmButton = {
                    TextButton(onClick = {
                        favoriteKeys = imported.favorites
                        preferences.edit().putStringSet("favorite_channels", imported.favorites).apply()
                        imported.updateSettings?.let { restoreUpdateSettings(context, it) }
                        imported.channels?.let { restored ->
                            val normalized = restored.mapIndexed { index, channel -> channel.copy(index = index + 1) }
                            val m3u = channelsToM3u(normalized)
                            context.openFileOutput("playlist_current.m3u", Context.MODE_PRIVATE).use { it.write(m3u.toByteArray(Charsets.UTF_8)) }
                            context.openFileOutput("playlist_user.m3u", Context.MODE_PRIVATE).use { it.write(m3u.toByteArray(Charsets.UTF_8)) }
                            channels = normalized
                            selected = null
                            playlistLabel = "Lista z kopii zapasowej"
                        }
                        pendingImportedSettings = null
                        settingsStatus = "Ustawienia zaimportowane"
                    }) { Text("Zastąp") }
                },
                dismissButton = { TextButton(onClick = { pendingImportedSettings = null }) { Text("Anuluj") } }
            )
        }
        if (showRestoreChannelsDialog) {
            AlertDialog(
                onDismissRequest = { showRestoreChannelsDialog = false },
                title = { Text("Przywrócić listę pierwotną?") },
                text = { Text("Usunięte zostaną wszystkie kanały dodane z zewnętrznych playlist. Zostanie przywrócona wbudowana lista kanałów. Ulubione pozostaną bez zmian.") },
                confirmButton = {
                    TextButton(onClick = {
                        context.deleteFile("playlist_current.m3u")
                        context.deleteFile("playlist_user.m3u")
                        channels = context.assets.open("polaczona_lista_uporzadkowana.m3u").bufferedReader(Charsets.UTF_8).use { parseM3u(it.readText()) }
                        selected = null
                        category = "Wszystkie"
                        search = ""
                        searchInput = TextFieldValue("")
                        playlistLabel = "Lista wbudowana"
                        showRestoreChannelsDialog = false
                        settingsStatus = "Przywrócono pierwotną listę kanałów"
                    }) { Text("Przywróć") }
                },
                dismissButton = { TextButton(onClick = { showRestoreChannelsDialog = false }) { Text("Anuluj") } }
            )
        }
        Surface(Modifier.fillMaxSize()) {
            if (pipMode) {
                // W trybie PiP pozostaje wyłącznie obraz; lista i pozostałe
                // elementy interfejsu nie zajmują małego okna systemowego.
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    PlayerVideoSurface(
                        player = player,
                        modifier = Modifier.fillMaxSize(),
                        onDoubleTap = {}
                    )
                }
            } else if (isFullscreen && selected != null) {
                FullscreenPlayer(
                    player = player,
                    playbackUiState = playbackUiState,
                    onRetryPlayback = { TvPlaybackEngine.retry() },
                    onExitFullscreen = { exitFullscreen() }
                )
            } else BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    // Interfejs pozostaje w bezpiecznym obszarze ekranu.
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding()
            ) {
                val configuration = LocalConfiguration.current
                // W trybie poziomym nie przełączaj na układ telefonu, gdy klawiatura
                // ekranowa chwilowo zmniejszy szerokość dostępnego okna.
                val wide = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE || maxWidth >= 680.dp
                // Zachowaj szerokość dostępną z BoxWithConstraints przed wejściem
                // do ColumnScope, aby nie odwoływać się do maxWidth z niewłaściwego odbiorcy.
                val availableWidth = maxWidth
                Box(Modifier.fillMaxSize()) {
                  Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = if (wide) 4.dp else 8.dp)) {
                    // W poziomie rezygnujemy z dużego nagłówka. Całą wysokość
                    // oddajemy listom kanałów, kategoriom i odtwarzaczowi.
                    if (!wide) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Tytuł ma własną, elastyczną szerokość. Status importu
                        // nie może wypchnąć go do wąskiej kolumny znaków.
                        Column(Modifier.weight(1f).widthIn(min = 0.dp)) {
                            Text(
                                "Telewizja",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${channels.size} wpisów • $playlistLabel",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(
                            modifier = Modifier.widthIn(max = 230.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            // W pionie wybór kategorii zajmuje miejsce dawnego
                            // przycisku wczytywania listy M3U.
                            CategoryDropdown(
                                categories = categories,
                                selected = category,
                                onSelect = { category = it },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Box {
                                TextButton(onClick = { settingsMenuExpanded = true }) {
                                    Text("Ustawienia ▾", maxLines = 1, softWrap = false)
                                }
                                DropdownMenu(
                                    expanded = settingsMenuExpanded,
                                    onDismissRequest = { settingsMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Aktualizacje aplikacji") },
                                        onClick = {
                                            settingsMenuExpanded = false
                                            showUpdateDialog = true
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Wczytaj M3U") },
                                        onClick = {
                                            settingsMenuExpanded = false
                                            importLauncher.launch(arrayOf("*/*"))
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Eksportuj ustawienia") },
                                        onClick = {
                                            settingsMenuExpanded = false
                                            exportSettingsLauncher.launch("telewizja_auto_ustawienia.json")
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Importuj ustawienia") },
                                        onClick = {
                                            settingsMenuExpanded = false
                                            importSettingsLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Przywróć pierwotną listę kanałów") },
                                        onClick = {
                                            settingsMenuExpanded = false
                                            showRestoreChannelsDialog = true
                                        }
                                    )
                                }
                            }
                            if (settingsStatus.isNotBlank()) {
                                Text(
                                    settingsStatus,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    }

                    if (wide) {
                        // Układ poziomy: lista kanałów po lewej, odtwarzacz po prawej.
                        // Wybór kategorii i ustawienia znajdują się nad odtwarzaczem.
                        val channelPanelWidth = (availableWidth * 0.29f).coerceIn(260.dp, 430.dp)

                        Row(
                            Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                Modifier.width(channelPanelWidth).fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchInput,
                                    onValueChange = { searchInput = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("Szukaj kanału") },
                                    placeholder = { Text("Wpisz nazwę stacji") },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Text,
                                        imeAction = ImeAction.Search
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            search = searchInput.text.trim()
                                            keyboardController?.hide()
                                        }
                                    ),
                                    trailingIcon = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (searchInput.text.isNotEmpty()) {
                                                IconButton(onClick = {
                                                    searchInput = TextFieldValue("")
                                                    search = ""
                                                }) {
                                                    Icon(Icons.Filled.Clear, contentDescription = "Wyczyść wyszukiwanie")
                                                }
                                            }
                                            IconButton(onClick = {
                                                search = searchInput.text.trim()
                                                keyboardController?.hide()
                                            }) {
                                                Icon(Icons.Filled.Search, contentDescription = "Szukaj")
                                            }
                                        }
                                    }
                                )
                                Text("Kanały (${visible.size})", fontWeight = FontWeight.Bold)
                                ChannelList(
                                    channels = visible,
                                    selected = selected,
                                    favoriteKeys = favoriteKeys,
                                    onSelect = { selected = it },
                                    onToggleFavorite = { toggleFavorite(it) },
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                )
                            }

                            Column(
                                Modifier.weight(1f).fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CategoryDropdown(
                                        categories = categories,
                                        selected = category,
                                        onSelect = { category = it },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box {
                                        IconButton(
                                            onClick = { settingsMenuExpanded = true },
                                            modifier = Modifier.background(
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
                                                CircleShape
                                            )
                                        ) {
                                            Icon(Icons.Filled.MoreVert, contentDescription = "Menu aplikacji")
                                        }
                                        DropdownMenu(
                                            expanded = settingsMenuExpanded,
                                            onDismissRequest = { settingsMenuExpanded = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Aktualizacje aplikacji") },
                                                onClick = {
                                                    settingsMenuExpanded = false
                                                    showUpdateDialog = true
                                                }
                                            )
                                            HorizontalDivider()
                                            DropdownMenuItem(
                                                text = { Text("Wczytaj M3U") },
                                                onClick = {
                                                    settingsMenuExpanded = false
                                                    importLauncher.launch(arrayOf("*/*"))
                                                }
                                            )
                                            HorizontalDivider()
                                            DropdownMenuItem(
                                                text = { Text("Eksportuj ustawienia") },
                                                onClick = {
                                                    settingsMenuExpanded = false
                                                    exportSettingsLauncher.launch("telewizja_auto_ustawienia.json")
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Importuj ustawienia") },
                                                onClick = {
                                                    settingsMenuExpanded = false
                                                    importSettingsLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Przywróć pierwotną listę kanałów") },
                                                onClick = {
                                                    settingsMenuExpanded = false
                                                    showRestoreChannelsDialog = true
                                                }
                                            )
                                        }
                                    }
                                }
                                PlayerPanel(
                                    selected = selected,
                                    player = player,
                                    error = error,
                                    playbackUiState = playbackUiState,
                                    onRetryPlayback = { TvPlaybackEngine.retry() },
                                    onEnterFullscreen = { enterFullscreen() },
                                    fitToAvailableSpace = true,
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                )
                            }
                        }
                    } else {
                        // Układ pionowy zachowuje dotychczasową strukturę, z rozwijanym wyborem kategorii.
                        OutlinedTextField(
                            value = searchInput,
                            onValueChange = {
                                searchInput = it
                                search = it.text
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Szukaj kanału") },
                            placeholder = { Text("Nazwa, kategoria lub adres") }
                        )
                        Spacer(Modifier.height(8.dp))
                        if (selected != null) {
                            PlayerPanel(
                                selected, player, error,
                                playbackUiState,
                                onRetryPlayback = { TvPlaybackEngine.retry() },
                                onEnterFullscreen = { enterFullscreen() },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                        } else if (error.isNotBlank()) {
                            Text(error, color = MaterialTheme.colorScheme.error)
                        }
                        Text("Kanały (${visible.size})", fontWeight = FontWeight.Bold)
                        ChannelList(
                            channels = visible,
                            selected = selected,
                            favoriteKeys = favoriteKeys,
                            onSelect = { selected = it },
                            onToggleFavorite = { toggleFavorite(it) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                  }
                }
            }
        }
    }
}


@Composable
private fun CategoryDropdown(
    categories: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Button(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                selected,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text("▾")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            categories.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item) },
                    onClick = {
                        onSelect(item)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun CategoryList(
    categories: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(categories) { _, item ->
            Surface(
                color = if (selected == item) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().clickable { onSelect(item) }
            ) {
                Text(
                    item,
                    Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2
                )
            }
        }
    }
}

private const val FAVORITES_CATEGORY = "★ Ulubione"

private fun favoriteKey(channel: TvChannel): String =
    channel.name.trim() + "||" + channel.url.trim()

@Composable
private fun ChannelList(
    channels: List<TvChannel>,
    selected: TvChannel?,
    favoriteKeys: Set<String>,
    onSelect: (TvChannel) -> Unit,
    onToggleFavorite: (TvChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(channels, key = { _, c -> c.index }) { _, channel ->
            Surface(
                color = if (selected?.index == channel.index) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().clickable { onSelect(channel) }
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${channel.index}.", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(38.dp))
                    Column(Modifier.weight(1f)) {
                        Text(channel.name, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                        Text(channel.group, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onToggleFavorite(channel) }) {
                        val isFavorite = favoriteKey(channel) in favoriteKeys
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = if (isFavorite) "Usuń z ulubionych" else "Dodaj do ulubionych",
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected?.index == channel.index) Text("▶", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerPanel(
    selected: TvChannel?,
    player: ExoPlayer,
    error: String,
    playbackUiState: TvPlaybackUiState,
    onRetryPlayback: () -> Unit,
    onEnterFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    fitToAvailableSpace: Boolean = false
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (selected != null) {
            Text(
                selected.name,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth()
            )
            if (fitToAvailableSpace) {
                // Ogranicz obraz jednocześnie szerokością i wysokością kolumny,
                // aby odtwarzacz nie wypychał list kanałów poza ekran.
                BoxWithConstraints(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color.Black)
                ) {
                    val videoWidth = minOf(maxWidth, maxHeight * (16f / 9f))
                    val videoHeight = videoWidth * (9f / 16f)
                    Box(
                        Modifier
                            .width(videoWidth)
                            .height(videoHeight)
                            .align(Alignment.Center)
                    ) {
                        PlayerVideoSurface(
                            player = player,
                            modifier = Modifier.fillMaxSize(),
                            onDoubleTap = onEnterFullscreen
                        )
                        IconButton(
                            onClick = onEnterFullscreen,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.62f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Fullscreen,
                                contentDescription = "Włącz pełny ekran",
                                tint = Color.White
                            )
                        }
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                ) {
                    PlayerVideoSurface(
                        player = player,
                        modifier = Modifier.fillMaxSize(),
                        onDoubleTap = onEnterFullscreen
                    )
                    IconButton(
                        onClick = onEnterFullscreen,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.62f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Fullscreen,
                            contentDescription = "Włącz pełny ekran",
                            tint = Color.White
                        )
                    }
                }
            }
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = if (fitToAvailableSpace) {
                    Modifier.fillMaxWidth().weight(1f)
                } else {
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("Wybierz kanał, aby rozpocząć odtwarzanie")
                }
            }
        }
        if (selected != null) {
            PlaybackStatusLabel(
                state = playbackUiState,
                onRetry = onRetryPlayback,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (error.isNotBlank() && playbackUiState.status != TvPlaybackStatus.ERROR) {
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FullscreenPlayer(
    player: ExoPlayer,
    playbackUiState: TvPlaybackUiState,
    onRetryPlayback: () -> Unit,
    onExitFullscreen: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        PlayerVideoSurface(
            player = player,
            modifier = Modifier.fillMaxSize(),
            onDoubleTap = onExitFullscreen
        )
        if (playbackUiState.status != TvPlaybackStatus.PLAYING &&
            playbackUiState.status != TvPlaybackStatus.READY &&
            playbackUiState.status != TvPlaybackStatus.PAUSED
        ) {
            PlaybackStatusLabel(
                state = playbackUiState,
                onRetry = onRetryPlayback,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp),
                fullscreen = true
            )
        }
        IconButton(
            onClick = onExitFullscreen,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .background(Color.Black.copy(alpha = 0.62f), CircleShape)
        ) {
            Icon(
                imageVector = Icons.Filled.FullscreenExit,
                contentDescription = "Wyjdź z pełnego ekranu",
                tint = Color.White
            )
        }
    }
}

@Composable
private fun PlaybackStatusLabel(
    state: TvPlaybackUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false
) {
    val message = when (state.status) {
        TvPlaybackStatus.IDLE -> "Odtwarzacz gotowy"
        TvPlaybackStatus.PREPARING -> "Łączenie ze strumieniem…"
        TvPlaybackStatus.BUFFERING -> "Buforowanie…"
        TvPlaybackStatus.PLAYING -> "Odtwarzanie"
        TvPlaybackStatus.READY -> "Połączono"
        TvPlaybackStatus.PAUSED -> "Wstrzymano"
        TvPlaybackStatus.WAITING_FOR_NETWORK -> "Brak internetu — wznowię po odzyskaniu połączenia."
        TvPlaybackStatus.RECONNECTING -> "Ponawiam połączenie (${state.retryAttempt}/5)…"
        TvPlaybackStatus.ERROR -> state.message ?: "Nie udało się wznowić odtwarzania."
        TvPlaybackStatus.ENDED -> "Strumień zakończył się."
    }
    val isError = state.status == TvPlaybackStatus.ERROR

    Row(
        modifier = modifier
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .then(
                if (fullscreen) {
                    Modifier.background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(12.dp))
                } else {
                    Modifier
                }
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            message,
            modifier = Modifier.weight(1f),
            color = if (fullscreen) Color.White else if (isError) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (isError) {
            TextButton(onClick = onRetry) { Text("Spróbuj ponownie") }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerVideoSurface(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
    onDoubleTap: () -> Unit
) {
    val latestOnDoubleTap by rememberUpdatedState(onDoubleTap)

    AndroidView(
        factory = { ctx ->
            val gestureDetector = GestureDetector(
                ctx,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        latestOnDoubleTap()
                        return true
                    }
                }
            )
            PlayerView(ctx).apply {
                this.player = player
                useController = true
                // W transmisjach na żywo cofanie i przewijanie o 15 sekund
                // nie ma zastosowania, dlatego ukrywamy te dwa przyciski.
                setShowRewindButton(false)
                setShowFastForwardButton(false)
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                keepScreenOn = true
                // Przechwytujemy jedynie rozpoznanie dwukliku; zwykłe dotknięcia
                // nadal obsługują wbudowane kontrolki PlayerView.
                setOnTouchListener { _, event ->
                    gestureDetector.onTouchEvent(event)
                    false
                }
            }
        },
        update = { view ->
            view.player = player
            view.keepScreenOn = true
        },
        modifier = modifier
    )
}
