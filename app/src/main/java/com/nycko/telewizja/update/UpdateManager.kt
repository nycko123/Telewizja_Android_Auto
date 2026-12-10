package com.nycko.telewizja.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import com.nycko.telewizja.MainActivity
import com.nycko.telewizja.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile

private const val RELEASE_API = "https://gitlab.com/api/v4/projects/89985281/releases/permalink/latest"
private const val PREFS = "telewizja_update_preferences"
private const val KEY_AUTO_CHECK = "auto_check"
private const val KEY_NOTIFIED_UPDATE_VERSION = "notified_update_version"
private const val KEY_IGNORED_UPDATE_VERSION = "ignored_update_version"
private const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "notification_permission_requested"
private const val KEY_AUTO_DOWNLOAD = "auto_download"
private const val KEY_AUTO_INSTALL = "auto_install"
private const val KEY_DOWNLOAD_ID = "download_id"
private const val KEY_DOWNLOAD_VERSION = "download_version"
private const val KEY_DOWNLOAD_FILE = "download_file"
private const val KEY_AUTO_INSTALL_ATTEMPTED_ID = "auto_install_attempted_id"
private const val KEY_INSTALL_ACTION_TOKEN = "install_action_token"
private const val UPDATE_CHANNEL_ID = "telewizja_app_updates"
private const val UPDATE_NOTIFICATION_ID = 2130
internal const val ACTION_OPEN_UPDATE_DIALOG = "com.nycko.telewizja.action.OPEN_UPDATE_DIALOG"
private const val ACTION_DOWNLOAD_UPDATE = "com.nycko.telewizja.action.DOWNLOAD_UPDATE"
internal const val ACTION_INSTALL_UPDATE = "com.nycko.telewizja.action.INSTALL_UPDATE"
private const val ACTION_IGNORE_UPDATE = "com.nycko.telewizja.action.IGNORE_UPDATE"
internal const val EXTRA_UPDATE_VERSION = "com.nycko.telewizja.extra.UPDATE_VERSION"
internal const val EXTRA_INSTALL_ACTION_TOKEN = "com.nycko.telewizja.extra.INSTALL_ACTION_TOKEN"
private const val EXTRA_UPDATE_URL = "com.nycko.telewizja.extra.UPDATE_URL"
private const val EXTRA_UPDATE_NOTES = "com.nycko.telewizja.extra.UPDATE_NOTES"

private fun hasUpdateNotificationPermission(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

private fun ensureUpdateNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    manager.createNotificationChannel(
        NotificationChannel(
            UPDATE_CHANNEL_ID,
            "Aktualizacje aplikacji",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Informacje o nowych wersjach aplikacji Telewizja"
        }
    )
}

private fun updateNotificationContentIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = ACTION_OPEN_UPDATE_DIALOG
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return PendingIntent.getActivity(
        context,
        UPDATE_NOTIFICATION_ID,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

private fun updateNotificationActionIntent(
    context: Context,
    action: String,
    release: ReleaseInfo
): PendingIntent {
    val intent = Intent(context, UpdateNotificationActionReceiver::class.java).apply {
        this.action = action
        putExtra(EXTRA_UPDATE_VERSION, release.version)
        putExtra(EXTRA_UPDATE_URL, release.url)
        putExtra(EXTRA_UPDATE_NOTES, release.notes)
    }
    return PendingIntent.getBroadcast(
        context,
        "$action:${release.version}".hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

private fun updateInstallActionIntent(context: Context, version: String, token: String): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = ACTION_INSTALL_UPDATE
        putExtra(EXTRA_UPDATE_VERSION, version)
        putExtra(EXTRA_INSTALL_ACTION_TOKEN, token)
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return PendingIntent.getActivity(
        context,
        "$ACTION_INSTALL_UPDATE:$version".hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

private fun postUpdateNotification(context: Context, release: ReleaseInfo): Boolean {
    if (!hasUpdateNotificationPermission(context)) return false
    return runCatching {
        ensureUpdateNotificationChannel(context)
        val fullText = buildString {
            append("Dostępna wersja ${release.version}.")
            if (release.notes.isNotBlank()) append("\n\nCo nowego:\n${release.notes}")
        }
        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Dostępna aktualizacja Telewizji")
            .setContentText("Nowa wersja ${release.version} jest gotowa do pobrania.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(fullText))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(updateNotificationContentIntent(context))
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_launcher_monochrome,
                    "Pobierz",
                    updateNotificationActionIntent(context, ACTION_DOWNLOAD_UPDATE, release)
                ).build()
            )
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_launcher_monochrome,
                    "Ignoruj",
                    updateNotificationActionIntent(context, ACTION_IGNORE_UPDATE, release)
                ).build()
            )
            .build()
        NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
        true
    }.getOrDefault(false)
}

private fun cancelUpdateNotification(context: Context) {
    NotificationManagerCompat.from(context).cancel(UPDATE_NOTIFICATION_ID)
}

private fun postInstallReadyNotification(context: Context, version: String): Boolean {
    if (!hasUpdateNotificationPermission(context)) return false
    return runCatching {
        ensureUpdateNotificationChannel(context)
        val token = UUID.randomUUID().toString()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_NOTIFIED_UPDATE_VERSION, version)
            .putString(KEY_INSTALL_ACTION_TOKEN, token)
            .apply()
        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Aktualizacja gotowa do instalacji")
            .setContentText("Pobrano wersję $version.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Pobrano wersję $version. Dotknij „Zainstaluj”, aby otworzyć instalator Androida."
                )
            )
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(updateNotificationContentIntent(context))
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_launcher_monochrome,
                    "Zainstaluj",
                    updateInstallActionIntent(context, version, token)
                ).build()
            )
            .build()
        NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
        true
    }.getOrDefault(false)
}

private fun postDownloadActionFailure(context: Context, version: String, message: String?) {
    if (!hasUpdateNotificationPermission(context)) return
    runCatching {
        ensureUpdateNotificationChannel(context)
        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Nie udało się pobrać wersji $version")
            .setContentText(message ?: "Otwórz ekran aktualizacji i spróbuj ponownie.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    message ?: "Otwórz ekran aktualizacji i spróbuj ponownie."
                )
            )
            .setAutoCancel(true)
            .setContentIntent(updateNotificationContentIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
    }
}

class UpdateNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == DownloadManager.ACTION_DOWNLOAD_COMPLETE) {
            val downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (downloadId <= 0 || prefs.getLong(KEY_DOWNLOAD_ID, -1L) != downloadId) return
            val version = prefs.getString(KEY_DOWNLOAD_VERSION, "").orEmpty()
            val fileName = prefs.getString(KEY_DOWNLOAD_FILE, "").orEmpty()
            if (version.isBlank() || fileName.isBlank()) return

            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    val snapshot = queryDownload(context, downloadId)
                    when {
                        snapshot != null && snapshot.status == DownloadManager.STATUS_SUCCESSFUL &&
                            isValidApk(updateFile(context, fileName)) ->
                            postInstallReadyNotification(context, version)

                        snapshot != null && snapshot.status == DownloadManager.STATUS_SUCCESSFUL ->
                            postDownloadActionFailure(context, version, "Pobrany plik APK jest nieprawidłowy.")

                        snapshot != null && snapshot.status == DownloadManager.STATUS_FAILED ->
                            postDownloadActionFailure(context, version, downloadStatusText(snapshot, version))
                    }
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        val version = intent.getStringExtra(EXTRA_UPDATE_VERSION).orEmpty()
        if (!Regex("^\\d+\\.\\d+\\.\\d+$").matches(version)) return

        when (intent.action) {
            ACTION_IGNORE_UPDATE -> {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (prefs.getString(KEY_DOWNLOAD_VERSION, null) == version) {
                    val downloadId = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
                    if (downloadId > 0) {
                        (context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager)
                            ?.remove(downloadId)
                    }
                    prefs.edit()
                        .remove(KEY_DOWNLOAD_ID)
                        .remove(KEY_DOWNLOAD_VERSION)
                        .remove(KEY_DOWNLOAD_FILE)
                        .remove(KEY_AUTO_INSTALL_ATTEMPTED_ID)
                        .remove(KEY_INSTALL_ACTION_TOKEN)
                        .apply()
                }
                prefs.edit()
                    .putString(KEY_IGNORED_UPDATE_VERSION, version)
                    .apply()
                cancelUpdateNotification(context)
            }

            ACTION_DOWNLOAD_UPDATE -> {
                val url = intent.getStringExtra(EXTRA_UPDATE_URL).orEmpty()
                if (!url.startsWith("https://", ignoreCase = true)) return
                val release = ReleaseInfo(
                    version = version,
                    url = url,
                    fileName = "Telewizja_Android_Auto_$version.apk",
                    notes = intent.getStringExtra(EXTRA_UPDATE_NOTES).orEmpty()
                )
                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val downloadId = enqueueApk(context, release, allowMetered = true)
                        cancelUpdateNotification(context)
                        val snapshot = queryDownload(context, downloadId)
                        if (snapshot?.status == DownloadManager.STATUS_SUCCESSFUL &&
                            isValidApk(updateFile(context, release.fileName))
                        ) {
                            postInstallReadyNotification(context, version)
                        }
                    } catch (e: Exception) {
                        postDownloadActionFailure(context, version, e.localizedMessage)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}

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
    var autoCheckDisabled = false

    (settings.opt("autoCheck") as? Boolean)?.let {
        editor.putBoolean(KEY_AUTO_CHECK, it)
        autoCheckDisabled = !it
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

    if (autoCheckDisabled) {
        editor.remove(KEY_NOTIFIED_UPDATE_VERSION).remove(KEY_IGNORED_UPDATE_VERSION)
    }
    if (hasChanges) editor.apply()
    if (autoCheckDisabled) cancelUpdateNotification(context)
}

private data class ReleaseInfo(
    val version: String,
    val url: String,
    val fileName: String,
    val notes: String
)

private data class DownloadSnapshot(
    val status: Int,
    val reason: Int,
    val downloadedBytes: Long,
    val totalBytes: Long
)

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
    val a = parts(left)
    val b = parts(right)
    for (i in 0 until maxOf(a.size, b.size)) {
        val diff = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
        if (diff != 0) return diff
    }
    return 0
}

private fun installedVersion(context: Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "nieznana"

private suspend fun fetchLatestRelease(): ReleaseInfo = withContext(Dispatchers.IO) {
    val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 20000
        requestMethod = "GET"
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "Telewizja-Android-Auto")
    }
    try {
        if (connection.responseCode !in 200..299) error("GitLab zwrócił HTTP ${connection.responseCode}")
        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val tag = json.optString("tag_name").removePrefix("v")
        require(Regex("^\\d+\\.\\d+\\.\\d+$").matches(tag)) {
            "Nieprawidłowy numer wersji wydania: $tag"
        }
        val links = json.optJSONObject("assets")?.optJSONArray("links")
            ?: error("Wydanie GitLab nie zawiera linków do plików APK")
        var selected: JSONObject? = null
        for (i in 0 until links.length()) {
            val item = links.optJSONObject(i) ?: continue
            val name = item.optString("name")
            val url = item.optString("direct_asset_url").ifBlank { item.optString("url") }
            if (name.endsWith(".apk", true) || url.substringBefore('?').endsWith(".apk", true)) {
                selected = item
                break
            }
        }
        val asset = selected ?: error("Brak pliku APK w zasobach najnowszego wydania GitLab")
        val downloadUrl = asset.optString("direct_asset_url").ifBlank { asset.optString("url") }
        require(downloadUrl.startsWith("https://", ignoreCase = true)) {
            "Nieprawidłowy adres pobierania APK"
        }
        ReleaseInfo(
            version = tag,
            url = downloadUrl,
            fileName = "Telewizja_Android_Auto_$tag.apk",
            notes = json.optString("description").trim()
        )
    } finally {
        connection.disconnect()
    }
}

private fun updateDirectory(context: Context): File =
    File(context.getExternalFilesDir(null) ?: context.filesDir, "updates")

private fun updateFile(context: Context, fileName: String): File =
    File(updateDirectory(context), fileName)

private fun clearInstalledDownload(
    context: Context,
    version: String,
    downloadId: Long,
    fileName: String
): Boolean {
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
    val downloadEntryRemoved = downloadId <= 0 ||
        (manager != null && runCatching { manager.remove(downloadId) }.isSuccess)
    val fileRemoved = fileName.isBlank() || runCatching {
        val directory = updateDirectory(context).canonicalFile
        val file = File(directory, fileName).canonicalFile
        file.parentFile == directory && (!file.exists() || file.delete())
    }.getOrDefault(false)
    val cleanupSucceeded = downloadEntryRemoved && fileRemoved

    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val stateStillMatches = prefs.getLong(KEY_DOWNLOAD_ID, -1L) == downloadId &&
        prefs.getString(KEY_DOWNLOAD_VERSION, null) == version
    val notifiedVersion = prefs.getString(KEY_NOTIFIED_UPDATE_VERSION, null)
    val ignoredVersion = prefs.getString(KEY_IGNORED_UPDATE_VERSION, null)
    if (cleanupSucceeded && stateStillMatches) {
        prefs.edit()
            .remove(KEY_DOWNLOAD_ID)
            .remove(KEY_DOWNLOAD_VERSION)
            .remove(KEY_DOWNLOAD_FILE)
            .remove(KEY_AUTO_INSTALL_ATTEMPTED_ID)
            .remove(KEY_INSTALL_ACTION_TOKEN)
            .apply()
    }
    if (notifiedVersion == version || ignoredVersion == version) {
        val editor = prefs.edit()
        if (notifiedVersion == version) editor.remove(KEY_NOTIFIED_UPDATE_VERSION)
        if (ignoredVersion == version) editor.remove(KEY_IGNORED_UPDATE_VERSION)
        editor.apply()
    }
    if (notifiedVersion == version) {
        cancelUpdateNotification(context)
    }
    return cleanupSucceeded
}

private fun queryDownload(context: Context, downloadId: Long): DownloadSnapshot? {
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return null
    val cursor = manager.query(DownloadManager.Query().setFilterById(downloadId)) ?: return null
    return cursor.use {
        if (!it.moveToFirst()) {
            null
        } else {
            DownloadSnapshot(
                status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
                downloadedBytes = it.getLong(
                    it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                ),
                totalBytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            )
        }
    }
}

/**
 * Zleca pobranie systemowemu menadżerowi. VISIBILITY_VISIBLE pokazuje jego
 * powiadomienie postępu, a aplikacja po zakończeniu publikuje osobne powiadomienie instalacji.
 */
private suspend fun enqueueApk(
    context: Context,
    release: ReleaseInfo,
    allowMetered: Boolean
): Long = withContext(Dispatchers.IO) {
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        ?: error("Systemowy menadżer pobierania jest niedostępny")
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val previousId = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
    val previousVersion = prefs.getString(KEY_DOWNLOAD_VERSION, "").orEmpty()

    if (previousId > 0) {
        val previous = queryDownload(context, previousId)
        val sameRelease = previousVersion == release.version
        val stillActive = previous?.status == DownloadManager.STATUS_PENDING ||
            previous?.status == DownloadManager.STATUS_RUNNING ||
            previous?.status == DownloadManager.STATUS_PAUSED
        val completedFileExists = previous?.status == DownloadManager.STATUS_SUCCESSFUL &&
            isValidApk(updateFile(context, release.fileName))
        if (sameRelease && (stillActive || completedFileExists)) return@withContext previousId

        manager.remove(previousId)
    }

    val externalFiles = context.getExternalFilesDir(null)
        ?: error("Pamięć aplikacji jest niedostępna")
    val directory = File(externalFiles, "updates")
    if (!directory.exists() && !directory.mkdirs()) error("Nie można utworzyć katalogu aktualizacji")
    val target = File(directory, release.fileName)
    if (target.exists() && !target.delete()) error("Nie można zastąpić poprzedniego pliku aktualizacji")

    val request = DownloadManager.Request(Uri.parse(release.url))
        .setTitle("Telewizja ${release.version}")
        .setDescription("Pobieranie aktualizacji")
        .setMimeType("application/vnd.android.package-archive")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
        .setAllowedOverMetered(allowMetered)
        .setAllowedOverRoaming(false)
        .setDestinationInExternalFilesDir(context, null, "updates/${release.fileName}")
        .addRequestHeader("User-Agent", "Telewizja-Android-Auto")

    val id = manager.enqueue(request)
    prefs.edit()
        .putLong(KEY_DOWNLOAD_ID, id)
        .putString(KEY_DOWNLOAD_VERSION, release.version)
        .putString(KEY_DOWNLOAD_FILE, release.fileName)
        .apply()
    id
}

private fun isValidApk(file: File): Boolean {
    if (!file.isFile || file.length() <= 100_000L) return false
    return runCatching {
        ZipFile(file).use { it.getEntry("AndroidManifest.xml") != null }
    }.getOrDefault(false)
}

private fun launchInstaller(context: Context, apk: File) {
    if (!context.packageManager.canRequestPackageInstalls()) {
        val permissionIntent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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

internal fun installDownloadedUpdateFromNotification(context: Context, version: String, token: String) {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    require(token.isNotBlank() && prefs.getString(KEY_INSTALL_ACTION_TOKEN, null) == token) {
        "To działanie nie pochodzi z bieżącego powiadomienia aktualizacji."
    }
    require(prefs.getString(KEY_DOWNLOAD_VERSION, null) == version) {
        "Pobrany plik nie odpowiada wersji $version."
    }
    val fileName = prefs.getString(KEY_DOWNLOAD_FILE, "").orEmpty()
    require(fileName.isNotBlank()) { "Nie znaleziono pliku aktualizacji." }
    val apk = updateFile(context, fileName)
    require(isValidApk(apk)) { "Pobrany plik APK jest nieprawidłowy." }
    prefs.edit().remove(KEY_INSTALL_ACTION_TOKEN).apply()
    cancelUpdateNotification(context)
    launchInstaller(context, apk)
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    return String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
}

private fun downloadStatusText(snapshot: DownloadSnapshot, version: String): String =
    when (snapshot.status) {
        DownloadManager.STATUS_PENDING -> "Oczekiwanie na rozpoczęcie pobierania wersji $version."
        DownloadManager.STATUS_RUNNING -> "Pobieranie wersji $version przez systemowy menadżer."
        DownloadManager.STATUS_PAUSED -> when (snapshot.reason) {
            DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Pobieranie czeka na połączenie Wi-Fi."
            DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Pobieranie czeka na połączenie z internetem."
            DownloadManager.PAUSED_WAITING_TO_RETRY -> "Pobieranie zostanie wznowione automatycznie."
            else -> "Pobieranie jest wstrzymane."
        }
        DownloadManager.STATUS_SUCCESSFUL -> "Wersja $version jest gotowa do instalacji."
        DownloadManager.STATUS_FAILED -> when (snapshot.reason) {
            DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Brak miejsca na zapisanie aktualizacji."
            DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "Plik aktualizacji już istnieje."
            DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Serwer przekierował pobieranie zbyt wiele razy."
            DownloadManager.ERROR_UNHANDLED_HTTP_CODE,
            DownloadManager.ERROR_HTTP_DATA_ERROR -> "Serwer nie udostępnił poprawnego pliku APK."
            else -> "Pobieranie nie powiodło się (kod ${snapshot.reason})."
        }
        else -> "Stan pobierania jest niedostępny."
    }

private fun isDownloadActive(snapshot: DownloadSnapshot?): Boolean =
    snapshot?.status == DownloadManager.STATUS_PENDING ||
        snapshot?.status == DownloadManager.STATUS_RUNNING ||
        snapshot?.status == DownloadManager.STATUS_PAUSED

@Composable
private fun UpdateOptionRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun UpdateManagerDialog(
    visible: Boolean,
    appResumeGeneration: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var autoCheck by remember { mutableStateOf(prefs.getBoolean(KEY_AUTO_CHECK, true)) }
    var autoDownload by remember { mutableStateOf(prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)) }
    var autoInstall by remember { mutableStateOf(prefs.getBoolean(KEY_AUTO_INSTALL, false)) }
    var settingsExpanded by remember { mutableStateOf(false) }
    var latest by remember { mutableStateOf<ReleaseInfo?>(null) }
    var pendingNotificationRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var notificationPermissionDialogVisible by remember { mutableStateOf(false) }
    var currentVersion by remember { mutableStateOf(installedVersion(context)) }
    var updateAvailable by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Sprawdź, czy jest dostępna nowa wersja.") }
    var errorMessage by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showReleaseNotes by remember { mutableStateOf(false) }
    var downloadId by remember { mutableLongStateOf(prefs.getLong(KEY_DOWNLOAD_ID, -1L)) }
    var downloadVersion by remember {
        mutableStateOf(prefs.getString(KEY_DOWNLOAD_VERSION, "").orEmpty())
    }
    var downloadFileName by remember {
        mutableStateOf(prefs.getString(KEY_DOWNLOAD_FILE, "").orEmpty())
    }
    var downloadSnapshot by remember { mutableStateOf<DownloadSnapshot?>(null) }
    var downloadVerified by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val release = pendingNotificationRelease
        if (granted && release != null && postUpdateNotification(context, release)) {
            prefs.edit().putString(KEY_NOTIFIED_UPDATE_VERSION, release.version).apply()
            pendingNotificationRelease = null
            notificationPermissionDialogVisible = false
        } else {
            notificationPermissionDialogVisible = true
        }
    }

    fun saveOptions() {
        prefs.edit()
            .putBoolean(KEY_AUTO_CHECK, autoCheck)
            .putBoolean(KEY_AUTO_DOWNLOAD, autoDownload)
            .putBoolean(KEY_AUTO_INSTALL, autoInstall)
            .apply()
    }

    fun dismissUpdateDialog() {
        onDismiss()
    }

    val dialogVisible = visible

    suspend fun checkAndMaybeDownload(automatic: Boolean) {
        if (busy) return
        busy = true
        errorMessage = ""
        try {
            statusMessage = "Sprawdzam najnowsze wydanie w GitLab…"
            val release = fetchLatestRelease()
            latest = release
            currentVersion = installedVersion(context)
            updateAvailable = compareVersions(release.version, currentVersion) > 0
            if (!updateAvailable) {
                if (automatic) {
                    prefs.edit()
                        .remove(KEY_NOTIFIED_UPDATE_VERSION)
                        .remove(KEY_IGNORED_UPDATE_VERSION)
                        .apply()
                    cancelUpdateNotification(context)
                }
                statusMessage = "Masz aktualną wersję ($currentVersion)."
                return
            }

            if (automatic &&
                prefs.getBoolean(KEY_AUTO_CHECK, true) &&
                prefs.getString(KEY_IGNORED_UPDATE_VERSION, null) != release.version &&
                prefs.getString(KEY_NOTIFIED_UPDATE_VERSION, null) != release.version
            ) {
                pendingNotificationRelease = release
                val permissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                if (permissionMissing &&
                    !prefs.getBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, false)
                ) {
                    prefs.edit().putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true).apply()
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else if (postUpdateNotification(context, release)) {
                    prefs.edit().putString(KEY_NOTIFIED_UPDATE_VERSION, release.version).apply()
                    pendingNotificationRelease = null
                } else {
                    notificationPermissionDialogVisible = true
                }
            }

            statusMessage = "Dostępna jest wersja ${release.version}."
            if (automatic && autoDownload) {
                if (!hasUnmeteredConnection(context)) {
                    statusMessage = "Wersja ${release.version} jest dostępna. Automatyczne pobieranie ruszy po połączeniu bez limitu danych."
                    return
                }
                val id = enqueueApk(context, release, allowMetered = false)
                downloadId = id
                downloadVersion = release.version
                downloadFileName = release.fileName
                downloadSnapshot = withContext(Dispatchers.IO) { queryDownload(context, id) }
                downloadVerified = downloadSnapshot?.status == DownloadManager.STATUS_SUCCESSFUL &&
                    withContext(Dispatchers.IO) { isValidApk(updateFile(context, release.fileName)) }
                statusMessage = "Pobieranie aktualizacji działa w tle."
            }
        } catch (e: Exception) {
            errorMessage = e.localizedMessage ?: "Nieznany problem podczas sprawdzania aktualizacji."
        } finally {
            busy = false
        }
    }

    fun beginDownload(release: ReleaseInfo) {
        scope.launch {
            busy = true
            errorMessage = ""
            try {
                statusMessage = "Przekazuję pobieranie systemowemu menadżerowi…"
                val id = enqueueApk(context, release, allowMetered = true)
                downloadId = id
                downloadVersion = release.version
                downloadFileName = release.fileName
                downloadSnapshot = withContext(Dispatchers.IO) { queryDownload(context, id) }
                downloadVerified = downloadSnapshot?.status == DownloadManager.STATUS_SUCCESSFUL &&
                    withContext(Dispatchers.IO) { isValidApk(updateFile(context, release.fileName)) }
                statusMessage = "Pobieranie wersji ${release.version} działa w tle."
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "Nie udało się rozpocząć pobierania."
            } finally {
                busy = false
            }
        }
    }

    fun installDownloaded() {
        scope.launch {
            busy = true
            errorMessage = ""
            try {
                val apk = updateFile(context, downloadFileName)
                val valid = withContext(Dispatchers.IO) { isValidApk(apk) }
                if (!valid) error("Pobrany plik nie jest poprawnym pakietem APK.")
                launchInstaller(context, apk)
                statusMessage = "Przekazano aktualizację do instalatora Androida."
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "Nie można uruchomić instalatora."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            autoCheck = prefs.getBoolean(KEY_AUTO_CHECK, true)
            autoDownload = prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)
            autoInstall = prefs.getBoolean(KEY_AUTO_INSTALL, false)
            currentVersion = installedVersion(context)
            if (latest == null && !busy) checkAndMaybeDownload(automatic = false)
        }
    }

    LaunchedEffect(appResumeGeneration) {
        val installed = installedVersion(context)
        currentVersion = installed
        val storedVersion = prefs.getString(KEY_DOWNLOAD_VERSION, "").orEmpty()
        if (storedVersion.isBlank() || compareVersions(installed, storedVersion) < 0) return@LaunchedEffect

        val storedId = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
        val storedFileName = prefs.getString(KEY_DOWNLOAD_FILE, "").orEmpty()
        val cleanupSucceeded = withContext(Dispatchers.IO) {
            clearInstalledDownload(context, storedVersion, storedId, storedFileName)
        }
        val localDownloadMatches = downloadId == storedId && downloadVersion == storedVersion
        if (cleanupSucceeded && localDownloadMatches) {
            downloadId = -1L
            downloadVersion = ""
            downloadFileName = ""
            downloadSnapshot = null
            downloadVerified = false
        }
        if (localDownloadMatches) errorMessage = ""
        updateAvailable = latest?.let { compareVersions(it.version, installed) > 0 } ?: false
        statusMessage = if (updateAvailable) {
            "Dostępna jest nowsza wersja aplikacji."
        } else {
            "Masz aktualną wersję ($installed)."
        }
    }

    LaunchedEffect(dialogVisible, downloadId) {
        if (!dialogVisible || downloadId <= 0) return@LaunchedEffect
        while (true) {
            val snapshot = withContext(Dispatchers.IO) { queryDownload(context, downloadId) }
            downloadSnapshot = snapshot
            if (snapshot == null) {
                downloadVerified = false
                break
            }
            if (snapshot.status == DownloadManager.STATUS_SUCCESSFUL) {
                downloadVerified = withContext(Dispatchers.IO) {
                    isValidApk(updateFile(context, downloadFileName))
                }
                if (!downloadVerified) errorMessage = "Pobrany plik nie jest poprawnym pakietem APK."
                break
            }
            if (snapshot.status == DownloadManager.STATUS_FAILED) break
            delay(700)
        }
    }

    LaunchedEffect(Unit) {
        if (prefs.getBoolean(KEY_AUTO_CHECK, true)) checkAndMaybeDownload(automatic = true)
    }

    val downloadedReleaseInstalled = downloadVersion.isNotBlank() &&
        compareVersions(downloadVersion, currentVersion) <= 0
    val downloadActive = !downloadedReleaseInstalled && isDownloadActive(downloadSnapshot)
    val downloadedReady = !downloadedReleaseInstalled &&
        downloadSnapshot?.status == DownloadManager.STATUS_SUCCESSFUL &&
        downloadVerified && downloadVersion.isNotBlank() &&
        compareVersions(downloadVersion, currentVersion) > 0 &&
        (latest == null || latest?.version == downloadVersion)
    val progressTotal = downloadSnapshot?.totalBytes ?: -1L
    val progressDownloaded = downloadSnapshot?.downloadedBytes ?: 0L
    val progressFraction = if (progressTotal > 0) {
        (progressDownloaded.toFloat() / progressTotal).coerceIn(0f, 1f)
    } else {
        0f
    }

    LaunchedEffect(dialogVisible, downloadId, downloadSnapshot?.status, downloadVerified, autoInstall) {
        if (!dialogVisible || !autoInstall || !downloadedReady || downloadId <= 0) return@LaunchedEffect
        if (prefs.getLong(KEY_AUTO_INSTALL_ATTEMPTED_ID, -1L) == downloadId) return@LaunchedEffect
        prefs.edit().putLong(KEY_AUTO_INSTALL_ATTEMPTED_ID, downloadId).apply()
        try {
            statusMessage = "Otwieram instalator systemowy…"
            launchInstaller(context, updateFile(context, downloadFileName))
        } catch (e: Exception) {
            errorMessage = e.localizedMessage ?: "Nie można uruchomić instalatora."
        }
    }

    if (dialogVisible) {
        val headline = when {
            busy -> "Sprawdzam aktualizacje"
            downloadActive -> "Pobieranie aktualizacji"
            downloadedReady -> "Aktualizacja gotowa do instalacji"
            !downloadedReleaseInstalled &&
                downloadSnapshot?.status == DownloadManager.STATUS_FAILED -> "Nie udało się pobrać aktualizacji"
            updateAvailable -> "Dostępna aktualizacja Telewizji"
            latest != null -> "Masz aktualną wersję"
            else -> "Aktualizacje Telewizji"
        }
        val detail = when {
            errorMessage.isNotBlank() -> errorMessage
            !downloadedReleaseInstalled && downloadSnapshot != null && downloadId > 0 -> downloadStatusText(
                downloadSnapshot!!,
                downloadVersion.ifBlank { latest?.version ?: "" }
            )
            updateAvailable && latest != null -> "Zainstalowana: $currentVersion  ·  Dostępna: ${latest!!.version}"
            latest != null -> "Zainstalowana wersja $currentVersion jest najnowsza."
            else -> statusMessage
        }
        val primaryLabel = when {
            busy -> "Proszę czekać…"
            downloadActive -> "Pobieranie w toku"
            downloadedReady -> "Zainstaluj aktualizację"
            updateAvailable -> "Pobierz aktualizację"
            else -> "Sprawdź aktualizacje"
        }
        val primaryEnabled = !busy && !downloadActive

        Dialog(
            onDismissRequest = { dismissUpdateDialog() },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 520.dp).heightIn(max = 760.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.padding(22.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("Aktualizacje aplikacji", style = MaterialTheme.typography.headlineSmall)

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Icon(
                                        Icons.Filled.SystemUpdate,
                                        contentDescription = null,
                                        modifier = Modifier.padding(12.dp).size(28.dp),
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(headline, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (downloadActive && progressTotal > 0) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LinearProgressIndicator(
                                        progress = progressFraction,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        "${formatBytes(progressDownloaded)} / ${formatBytes(progressTotal)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else if (downloadActive) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }

                            Button(
                                onClick = {
                                    when {
                                        downloadedReady -> installDownloaded()
                                        updateAvailable && latest != null -> beginDownload(latest!!)
                                        else -> scope.launch { checkAndMaybeDownload(automatic = false) }
                                    }
                                },
                                enabled = primaryEnabled,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(primaryLabel, fontWeight = FontWeight.SemiBold)
                            }

                            if (latest != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TextButton(
                                        onClick = { showReleaseNotes = true },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Co nowego") }
                                    TextButton(
                                        onClick = { dismissUpdateDialog() },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Później") }
                                }
                            } else {
                                TextButton(
                                    onClick = { dismissUpdateDialog() },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Zamknij") }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { settingsExpanded = !settingsExpanded },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (settingsExpanded) "Ukryj ustawienia automatyzacji" else "Automatyczne aktualizacje",
                                modifier = Modifier.weight(1f)
                            )
                            Text(if (settingsExpanded) "−" else "+")
                        }
                        if (settingsExpanded) {
                            HorizontalDivider()
                            UpdateOptionRow(
                                title = "Sprawdzaj przy uruchomieniu",
                                description = "Sprawdź wydanie przy otwarciu i powiadom systemowo o nowej wersji.",
                                checked = autoCheck
                            ) {
                                autoCheck = it
                                saveOptions()
                                if (it) {
                                    scope.launch { checkAndMaybeDownload(automatic = true) }
                                } else {
                                    cancelUpdateNotification(context)
                                    prefs.edit()
                                        .remove(KEY_NOTIFIED_UPDATE_VERSION)
                                        .remove(KEY_IGNORED_UPDATE_VERSION)
                                        .apply()
                                    pendingNotificationRelease = null
                                    notificationPermissionDialogVisible = false
                                }
                            }
                            UpdateOptionRow(
                                title = "Pobieraj automatycznie",
                                description = "Pobieraj tylko przez połączenie bez limitu danych.",
                                checked = autoDownload
                            ) {
                                autoDownload = it
                                saveOptions()
                            }
                            UpdateOptionRow(
                                title = "Otwórz instalator po pobraniu",
                                description = "Instalator otworzy się, gdy ekran aktualizacji jest widoczny.",
                                checked = autoInstall
                            ) {
                                autoInstall = it
                                saveOptions()
                            }
                        }
                    }
                }
            }
        }
    }

    if (showReleaseNotes && latest != null) {
        AlertDialog(
            onDismissRequest = { showReleaseNotes = false },
            title = { Text("Co nowego w wersji ${latest!!.version}") },
            text = {
                Text(
                    latest!!.notes.ifBlank { "To wydanie nie zawiera opisu zmian." },
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { showReleaseNotes = false }) { Text("Wróć") }
            }
        )
    }

    if (notificationPermissionDialogVisible) {
        AlertDialog(
            onDismissRequest = { notificationPermissionDialogVisible = false },
            title = { Text("Włącz powiadomienia systemowe") },
            text = {
                Text("Android nie zezwala Telewizji na pokazywanie aktualizacji. Włącz powiadomienia aplikacji, aby otrzymać dostępne wersje w systemowym centrum powiadomień.")
            },
            confirmButton = {
                TextButton(onClick = {
                    if (hasUpdateNotificationPermission(context)) {
                        pendingNotificationRelease?.let { release ->
                            if (postUpdateNotification(context, release)) {
                                prefs.edit().putString(KEY_NOTIFIED_UPDATE_VERSION, release.version).apply()
                                pendingNotificationRelease = null
                                notificationPermissionDialogVisible = false
                            }
                        }
                    } else {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }
                }) { Text("Ustawienia powiadomień") }
            },
            dismissButton = {
                TextButton(onClick = { notificationPermissionDialogVisible = false }) { Text("Później") }
            }
        )
    }
}
