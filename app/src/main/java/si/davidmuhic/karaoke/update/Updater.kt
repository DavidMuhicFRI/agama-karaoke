package si.davidmuhic.karaoke.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Self-updates from the GitHub releases of this repo. Every CI build is published as
 * release "build-N" and N is also the app's versionCode, so "newer" is a number comparison.
 * Installing still needs one tap: Android never lets sideloaded apps update silently.
 *
 * Shared between the head unit and phone apps (keep both copies in sync); the HTTP functions
 * are passed in so the head unit can route them through the phone link.
 */
class Updater(
    context: Context,
    private val assetName: String,
    private val getText: (url: String, headers: Map<String, String>) -> Pair<Int, String>,
    private val getBytes: (url: String, headers: Map<String, String>) -> Pair<Int, ByteArray>,
) {

    data class Release(val build: Int, val apkUrl: String, val size: Long)

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("updater", Context.MODE_PRIVATE)

    val installedBuild: Int
        get() = PackageInfoCompat.getLongVersionCode(
            appContext.packageManager.getPackageInfo(appContext.packageName, 0),
        ).toInt()

    /** Latest published release, or null if it has no APK for this app. Blocking. */
    fun latestRelease(): Release? {
        val (code, body) = getText(LATEST_URL, HEADERS)
        if (code != 200) throw IOException("GitHub returned $code")
        val json = JSONObject(body)
        val build = json.optString("tag_name").removePrefix("build-").toIntOrNull() ?: return null
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.optString("name") == assetName) {
                return Release(build, asset.getString("browser_download_url"), asset.optLong("size"))
            }
        }
        return null
    }

    /** Returns a newer release, or null when up to date. Blocking. */
    fun checkForUpdate(): Release? = latestRelease()?.takeIf { it.build > installedBuild }

    /** Downloads the APK into the cache (shared with the installer via FileProvider). Blocking. */
    fun download(release: Release): File {
        val (code, bytes) = getBytes(release.apkUrl, HEADERS)
        if (code != 200) throw IOException("Download failed ($code)")
        if (release.size > 0 && bytes.size.toLong() != release.size) throw IOException("Download incomplete")
        val dir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, "update-${release.build}.apk").apply { writeBytes(bytes) }
    }

    /** Android 8+ asks once per app whether it may install updates. */
    fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || appContext.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}"))
        appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Opens the system installer for a downloaded APK; the user confirms with one tap. */
    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
    }

    /** Background check: posts a notification once per new build. Blocking; errors are ignored. */
    fun notifyIfUpdateAvailable(appName: String, smallIcon: Int, openOnTap: Intent) {
        val release = try {
            checkForUpdate()
        } catch (_: Exception) {
            null
        } ?: return
        if (prefs.getInt("notified_build", 0) >= release.build) return
        prefs.edit().putInt("notified_build", release.build).apply()

        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Updates", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val tap = PendingIntent.getActivity(
            appContext,
            0,
            openOnTap.putExtra(EXTRA_INSTALL_UPDATE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle("$appName update available")
            .setContentText("Build ${release.build} is ready — tap to install")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notifications not allowed; the update still shows in the app.
        }
    }

    companion object {
        const val EXTRA_INSTALL_UPDATE = "install_update"
        const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
        private const val LATEST_URL = "https://api.github.com/repos/DavidMuhicFRI/agama-karaoke/releases/latest"
        private const val CHANNEL_ID = "updates"
        private const val NOTIFICATION_ID = 42
        private val HEADERS = mapOf(
            "User-Agent" to "AgamaKaraoke-Updater",
            "Accept" to "application/vnd.github+json",
        )
    }
}
