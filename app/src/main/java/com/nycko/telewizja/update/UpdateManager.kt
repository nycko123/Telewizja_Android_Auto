package com.nycko.telewizja.update

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val RELEASE_API = "https://gitlab.com/api/v4/projects/89985281/releases/permalink/latest"
private const val PREFS = "telewizja_update_preferences"
private const val KEY_AUTO_CHECK = "auto_check"
private const val KEY_AUTO_DOWNLOAD = "auto_download"
private const val KEY_AUTO_INSTALL = "auto_install"

/** Ustawienia automatyzacji aktualizacji dołączane do kopii zapasowej JSON. */
internal fun exportUpdateSettings(context: Context): JSONObject {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    return JSONObject().apply {
        put("autoCheck", prefs.getBoolean(KEY_AUTO_CHECK, true))
        put("autoDownload", prefs.getBoolean(KEY_AUTO_DOWNLOAD, true))
        put("autoInstall", prefs.getBoolean(KEY_AUTO_INSTALL, false))
    }
}

/**
 * Przywraca tylko pola faktycznie obecne w kopii. Dzięki temu stare pliki JSON
 * bez ustawień aktualizacji nie nadpisują bieżących preferencji użytkownika.
 */
internal fun restoreUpdateSettings(context: Context, settings: JSONObject) {
    val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
    var hasChanges = false

    (settings.opt("autoCheck") as? Boolean)?.let {
        editor.putBoolean(KEY_AUTO_CHECK, it)
        hasChanges = true
    }
    (settings.opt("autoDownload") as? Boolean)?.let {
        editor.putBoolean(KEY_AUTO_DOWNLOAD, it)
        hasChanges = true
    }
    (settings.opt("autoInstall") as? Boolean)?.let {
        editor.putBoolean(KEY_AUTO_INSTALL, it)
        hasChanges = true
    }

    if (hasChanges) editor.apply()
}

private data class ReleaseInfo(val version: String, val url: String, val fileName: String)

private fun hasUnmeteredConnection(context: Context): Boolean {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}

private fun compareVersions(left: String, right: String): Int {
    fun parts(value: String) = value.trim().removePrefix("v").substringBefore('-')
        .split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(left); val b = parts(right)
    for (i in 0 until maxOf(a.size, b.size)) {
        val diff = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
        if (diff != 0) return diff
    }
    return 0
}

private suspend fun fetchLatestRelease(): ReleaseInfo = withContext(Dispatchers.IO) {
    val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000; readTimeout = 20000; requestMethod = "GET"
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "Telewizja-Android-Auto")
    }
    try {
        if (connection.responseCode !in 200..299) error("GitLab zwrócił HTTP ${connection.responseCode}")
        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val tag = json.optString("tag_name").removePrefix("v")
        require(Regex("^\\d+\\.\\d+\\.\\d+$").matches(tag)) { "Nieprawidłowy numer wersji wydania: $tag" }
        val links = json.optJSONObject("assets")?.optJSONArray("links")
            ?: error("Wydanie GitLab nie zawiera linków do plików APK")
        var selected: JSONObject? = null
        for (i in 0 until links.length()) {
            val item = links.optJSONObject(i) ?: continue
            val name = item.optString("name")
            val url = item.optString("direct_asset_url").ifBlank { item.optString("url") }
            if (name.endsWith(".apk", true) || url.substringBefore('?').endsWith(".apk", true)) {
                selected = item; break
            }
        }
        val asset = selected ?: error("Brak pliku APK w zasobach najnowszego wydania GitLab")
        val downloadUrl = asset.optString("direct_asset_url").ifBlank { asset.optString("url") }
        require(downloadUrl.startsWith("https://")) { "Nieprawidłowy adres pobierania APK" }
        ReleaseInfo(tag, downloadUrl, "Telewizja_Android_Auto_$tag.apk")
    } finally { connection.disconnect() }
}

private suspend fun downloadApk(context: Context, release: ReleaseInfo): File = withContext(Dispatchers.IO) {
    val directory = File(context.getExternalFilesDir(null) ?: context.filesDir, "updates")
    if (!directory.exists() && !directory.mkdirs()) error("Nie można utworzyć katalogu pobierania")
    val target = File(directory, release.fileName)
    val temporary = File(directory, release.fileName + ".part")
    val connection = (URL(release.url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20000; readTimeout = 60000; instanceFollowRedirects = true
        setRequestProperty("User-Agent", "Telewizja-Android-Auto")
    }
    try {
        if (connection.responseCode !in 200..299) error("Pobieranie nie powiodło się: HTTP ${connection.responseCode}")
        connection.inputStream.use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
        require(temporary.length() > 100_000L) { "Pobrany plik jest zbyt mały lub uszkodzony" }
        // Kontrola kontenera APK (ZIP). Nie zastępuje porównania sumy SHA-256 publikowanej przez wydawcę.
        java.util.zip.ZipFile(temporary).use { zip ->
            require(zip.getEntry("AndroidManifest.xml") != null) { "Pobrany plik nie wygląda na poprawny APK" }
        }
        if (target.exists()) target.delete()
        if (!temporary.renameTo(target)) error("Nie można zapisać pobranego pliku APK")
        target
    } finally { connection.disconnect(); if (temporary.exists()) temporary.delete() }
}

private fun launchInstaller(context: Context, apk: File) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
        val permissionIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(permissionIntent)
        error("Zezwól aplikacji na instalowanie nieznanych aplikacji, a następnie ponów instalację")
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
    val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
        data = uri
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, false)
        putExtra(Intent.EXTRA_RETURN_RESULT, true)
    }
    context.startActivity(intent)
}

@Composable
fun UpdateManagerDialog(visible: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var autoCheck by remember { mutableStateOf(prefs.getBoolean(KEY_AUTO_CHECK, true)) }
    var autoDownload by remember { mutableStateOf(prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)) }
    var autoInstall by remember { mutableStateOf(prefs.getBoolean(KEY_AUTO_INSTALL, false)) }
    var status by remember { mutableStateOf("Gotowy") }
    var latest by remember { mutableStateOf<ReleaseInfo?>(null) }
    var downloaded by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var updateAvailable by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(visible) {
        if (visible) {
            autoCheck = prefs.getBoolean(KEY_AUTO_CHECK, true)
            autoDownload = prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)
            autoInstall = prefs.getBoolean(KEY_AUTO_INSTALL, false)
        }
    }

    fun saveOptions() { prefs.edit().putBoolean(KEY_AUTO_CHECK, autoCheck)
        .putBoolean(KEY_AUTO_DOWNLOAD, autoDownload).putBoolean(KEY_AUTO_INSTALL, autoInstall).apply() }

    suspend fun checkAndMaybeDownload(automatic: Boolean) {
        if (busy) return
        busy = true
        try {
            status = "Sprawdzanie wydania w GitLab…"
            val release = fetchLatestRelease()
            latest = release
            val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "2.11.0"
            updateAvailable = compareVersions(release.version, current) > 0
            if (!updateAvailable) { status = "Masz aktualną wersję ($current)."; return }
            status = "Dostępna wersja ${release.version} (obecna: $current)."
            if (automatic && autoDownload) {
                if (!hasUnmeteredConnection(context)) {
                    status = "Aktualizacja ${release.version} jest dostępna. Automatyczne pobieranie wymaga sieci bez limitu danych (zwykle Wi-Fi); możesz pobrać ręcznie."
                    return
                }
                status = "Automatyczne pobieranie wersji ${release.version}…"
                val file = downloadApk(context, release)
                downloaded = file
                status = "Pobrano: ${file.name}"
                if (autoInstall) {
                    status = "Uruchamianie instalatora systemowego…"
                    launchInstaller(context, file)
                }
            }
        } catch (e: Exception) {
            status = "Błąd: ${e.localizedMessage ?: "nieznany problem"}"
        } finally { busy = false }
    }

    LaunchedEffect(Unit) {
        if (prefs.getBoolean(KEY_AUTO_CHECK, true)) checkAndMaybeDownload(automatic = true)
    }

    if (visible) AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aktualizacje aplikacji") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(status)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row { Checkbox(autoCheck, { autoCheck = it; saveOptions() }); Text("Automatycznie sprawdzaj przy uruchomieniu") }
                Row { Checkbox(autoDownload, { autoDownload = it; saveOptions() }); Text("Automatycznie pobieraj nowe wersje") }
                Row { Checkbox(autoInstall, { autoInstall = it; saveOptions() }); Text("Automatycznie otwieraj instalator po pobraniu") }
                if (downloaded != null) Text("Plik APK: ${downloaded!!.absolutePath}")
                if (latest != null && updateAvailable) Text("Najnowsza wersja: ${latest!!.version}")
            }
        },
        confirmButton = {
            Column {
                Button(onClick = { scope.launch { checkAndMaybeDownload(automatic = false) } }, enabled = !busy) {
                    Text("Sprawdź aktualizacje")
                }
                Spacer(Modifier.height(4.dp))
                Button(onClick = {
                    val release = latest
                    if (release != null) scope.launch {
                        busy = true
                        try {
                            status = "Pobieranie wersji ${release.version}…"
                            val file = downloadApk(context, release); downloaded = file
                            status = "Pobrano: ${file.name}"
                            if (autoInstall) {
                                status = "Uruchamianie instalatora systemowego…"
                                launchInstaller(context, file)
                            }
                        } catch (e: Exception) { status = "Błąd pobierania: ${e.localizedMessage}" }
                        finally { busy = false }
                    } else status = "Najpierw sprawdź dostępność aktualizacji."
                }, enabled = !busy && updateAvailable) { Text("Pobierz APK") }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = {
                    downloaded?.let { file -> try { launchInstaller(context, file); status = "Przekazano APK do instalatora systemowego." }
                    catch (e: Exception) { status = e.localizedMessage ?: "Nie można uruchomić instalatora" } }
                        ?: run { status = "Najpierw pobierz plik APK." }
                }, enabled = !busy && downloaded != null) { Text("Zainstaluj pobraną wersję") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zamknij") } }
    )
}
