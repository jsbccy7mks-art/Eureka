package com.zapp.tv.data

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Checks the project's GitHub releases for a newer build and installs it.
 * Each successful build is published as release "build-N", where N is also the app's version code.
 */
class Updater(private val context: Context, private val http: OkHttpClient) {

    data class Release(val build: Int, val apkUrl: String, val notes: String, val sizeBytes: Long, /** This Android's speed file, if the release has one. */ val speedUrl: String? = null)

    /**
     * What came down: the app, and its speed file (Android's "dex metadata"), the list of what to compile while installing.
     * Without one, a new version runs uncompiled, and so slower, until the box has been idle for long enough.
     */
    data class Download(val apk: File, val speed: File? = null)

    enum class InstallResult { Started, NeedsPermission, NoInstaller, Cancelled }

    /** Returns the latest release, or throws with a readable message. */
    suspend fun latest(): Release = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        val body = http.newCall(request).execute().use { response ->
            if (response.code == 404) error("No releases have been published yet.")
            if (!response.isSuccessful) error("GitHub answered with HTTP ${response.code}. Try again later.")
            response.body?.string() ?: error("GitHub sent an empty answer.")
        }
        val json = JSONObject(body)
        val build = json.optString("tag_name").removePrefix("build-").toIntOrNull()
            ?: error("The latest release isn't a Axon build.")
        val assets = json.optJSONArray("assets")
        var url: String? = null
        var size = 0L
        val links = HashMap<String, String>()
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                links[a.optString("name")] = a.optString("browser_download_url")
                if (a.optString("name") == APK_NAME) {
                    url = a.optString("browser_download_url")
                    size = a.optLong("size")
                }
            }
        }
        Release(
            build = build,
            apkUrl = url ?: error("The latest release has no APK attached."),
            notes = json.optString("body"),
            sizeBytes = size,
            speedUrl = speedFile(links.keys, Build.VERSION.SDK_INT)?.let { links[it] },
        )
    }

    /** Downloads the APK into the app's cache, reporting progress from 0 to 1. */
    suspend fun download(release: Release, onProgress: (Float) -> Unit): Download = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "zapp-tv-${release.build}.apk")
        val request = Request.Builder().url(release.apkUrl).header("User-Agent", USER_AGENT).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("The download failed with HTTP ${response.code}.")
            val body = response.body ?: error("The download was empty.")
            val total = body.contentLength().takeIf { it > 0 } ?: release.sizeBytes
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        // The speed file is a help, not a need: without it the update installs all the same.
        val speed = release.speedUrl?.let { link ->
            try {
                http.newCall(Request.Builder().url(link).header("User-Agent", USER_AGENT).build()).execute().use { r ->
                    val bytes = if (r.isSuccessful) r.body?.bytes() else null
                    // (It's a zip file.)
                    bytes?.takeIf { it.size > 4 && it[0] == 'P'.code.toByte() && it[1] == 'K'.code.toByte() }
                        ?.let { b -> File(dir, "zapp-tv-${release.build}.dm").apply { writeBytes(b) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        Download(target, speed)
    }

    /**
     * Installs an update. With its speed file it goes through an install session, the only way to hand one over: Android
     * compiles Axon while installing it, without asking first on Android 12 and up, and closes the app when it's done.
     * If that isn't possible or doesn't work, the system's own installer screen opens instead.
     */
    suspend fun install(download: Download): InstallResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e: ActivityNotFoundException) {
                // Some TVs (Fire TV) have no such screen; the message in Settings explains where to look.
            }
            return InstallResult.NeedsPermission
        }
        val speed = download.speed?.takeIf { it.exists() }
        fault = null
        if (speed != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            when (inSession(download.apk, speed)) {
                Ended.Installed -> return InstallResult.Started
                Ended.Cancelled -> return InstallResult.Cancelled
                Ended.Failed -> Unit
            }
        }
        return onScreen(download.apk)
    }

    private val notes = context.getSharedPreferences("updater", Context.MODE_PRIVATE)

    /** Why the last update couldn't go the fast way, for the Diagnostics page (the app has been restarted by then). */
    var fault: String?
        get() = notes.getString("fault", null)
        private set(value) = notes.edit().putString("fault", value?.take(200)).apply()

    internal enum class Ended { Installed, Cancelled, Failed }

    private suspend fun inSession(apk: File, speed: File): Ended {
        val answers = Channel<Intent>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                answers.trySend(intent)
            }
        }
        val installer = context.packageManager.packageInstaller
        var session = -1
        var ended = Ended.Failed
        try {
            ContextCompat.registerReceiver(context, receiver, IntentFilter(ANSWER), ContextCompat.RECEIVER_NOT_EXPORTED)
            withContext(Dispatchers.IO) {
                // Anything left behind by one that was broken off.
                installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(apk.length() + speed.length())
                    // Stays where the app is, if it was moved to other storage.
                    setInstallLocation(PackageInfo.INSTALL_LOCATION_AUTO)
                    // You've already pressed Install in Axon.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                session = installer.createSession(params)
                installer.openSession(session).use { s ->
                    // The two go together by name.
                    for ((name, file) in listOf("base.apk" to apk, "base.dm" to speed)) {
                        s.openWrite(name, 0, file.length()).use { out ->
                            file.inputStream().use { it.copyTo(out) }
                            s.fsync(out)
                        }
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                    s.commit(PendingIntent.getBroadcast(context, session, Intent(ANSWER).setPackage(context.packageName), flags).intentSender)
                }
            }
            ended = follow(answers)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fault = "${e.javaClass.simpleName}: ${e.message}"
            ended = Ended.Failed
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
            if (ended != Ended.Installed && session >= 0) runCatching { installer.abandonSession(session) }
        }
        return ended
    }

    /** What Android says about the session, until it's over. */
    internal suspend fun follow(answers: ReceiveChannel<Intent>): Ended {
        var asked = false
        while (true) {
            // (Compiling takes a while on a small box. While it's you being asked, there's no hurry.)
            val answer = (if (asked) answers.receive() else withTimeoutOrNull(INSTALL_WAIT_MS) { answers.receive() })
                ?: return Ended.Failed.also { fault = "No answer" }
            if (!answer.hasExtra(PackageInstaller.EXTRA_STATUS)) continue
            val status = answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                val question = IntentCompat.getParcelableExtra(answer, Intent.EXTRA_INTENT, Intent::class.java)
                    ?: return Ended.Failed.also { fault = "Nothing to ask with" }
                asked = true
                context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                continue
            }
            return when {
                status == PackageInstaller.STATUS_SUCCESS -> Ended.Installed
                status == PackageInstaller.STATUS_FAILURE_ABORTED && asked -> Ended.Cancelled
                else -> Ended.Failed.also { fault = "$status: ${answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}" }
            }
        }
    }

    /** Hands the APK to the system installer, which asks first and can open the new version afterwards. */
    private fun onScreen(file: File): InstallResult {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            InstallResult.Started
        } catch (e: ActivityNotFoundException) {
            InstallResult.NoInstaller
        }
    }

    companion object {
        const val REPO = "jsbccy7mks-art/Eureka"
        const val APK_NAME = "zapp-tv.apk"
        internal const val ANSWER = "com.zapp.tv.UPDATE_ANSWER"
        private const val INSTALL_WAIT_MS = 4 * 60_000L
        private val SPEED_NAME = Regex("^zapp-tv-api(\\d+)\\.dm$")

        /** Of a release's files, the speed file made for this [sdk]: each is for its own Android version and up, until the next. */
        internal fun speedFile(names: Collection<String>, sdk: Int): String? = names
            .mapNotNull { n -> SPEED_NAME.find(n)?.groupValues?.get(1)?.toIntOrNull()?.let { it to n } }
            .filter { it.first <= sdk }
            .maxByOrNull { it.first }?.second
    }
}
