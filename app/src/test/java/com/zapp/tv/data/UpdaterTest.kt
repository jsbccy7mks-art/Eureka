package com.zapp.tv.data

import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Updates go through a session with their speed file, and through the system's installer when that can't be done. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdaterTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val updater by lazy { Updater(app, OkHttpClient()) }

    @Before
    fun clean() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        while (shadowOf(app).nextStartedActivity != null) Unit
        // It remembers the folders of the test before.
        androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.let { (it.get(null) as MutableMap<*, *>).clear() }
    }

    private fun file(name: String) = File(File(app.cacheDir, "updates").apply { mkdirs() }, name).apply { writeText("PK test") }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun <T> wait(during: () -> Unit = {}, block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.Main).async { block() }
        for (i in 0 until 400) {
            shadowOf(Looper.getMainLooper()).idle()
            if (job.isCompleted) break
            during()
            Thread.sleep(20)
        }
        assertTrue("It never finished", job.isCompleted)
        return job.getCompleted()
    }

    private fun answer(status: Int, question: Intent? = null) = Intent(Updater.ANSWER).setPackage(app.packageName)
        .putExtra(PackageInstaller.EXTRA_STATUS, status).apply { question?.let { putExtra(Intent.EXTRA_INTENT, it) } }

    private fun follow(vararg answers: Intent): Updater.Ended = wait {
        updater.follow(Channel<Intent>(Channel.UNLIMITED).also { c -> answers.forEach { c.trySend(it) } })
    }

    @Test
    fun theSpeedFileIsTheOneForThisAndroid() {
        val names = listOf("zapp-tv.apk", "zapp-tv-api28.dm", "zapp-tv-api31.dm", "other-api33.dm")
        assertNull(Updater.speedFile(names, 27))
        assertEquals("zapp-tv-api28.dm", Updater.speedFile(names, 28))
        assertEquals("zapp-tv-api28.dm", Updater.speedFile(names, 30))
        assertEquals("zapp-tv-api31.dm", Updater.speedFile(names, 31))
        assertEquals("zapp-tv-api31.dm", Updater.speedFile(names, 36))
        assertNull(Updater.speedFile(listOf("zapp-tv.apk"), 34))
    }

    @Test
    fun whatAndroidAnswers() {
        assertEquals(Updater.Ended.Installed, follow(answer(PackageInstaller.STATUS_SUCCESS)))
        // Turned down without you having been asked: that's Android's doing, so the other way is tried.
        assertEquals(Updater.Ended.Failed, follow(answer(PackageInstaller.STATUS_FAILURE_ABORTED)))
        assertEquals(Updater.Ended.Failed, follow(answer(PackageInstaller.STATUS_FAILURE_INVALID).putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, "Bad file")))
        assertEquals("4: Bad file", updater.fault)
        assertNull(shadowOf(app).nextStartedActivity)
        // Asked first (before Android 12): the question is shown. Saying no is an answer, not a fault.
        val question = Intent("test.question")
        assertEquals(Updater.Ended.Cancelled, follow(answer(PackageInstaller.STATUS_PENDING_USER_ACTION, question), answer(PackageInstaller.STATUS_FAILURE_ABORTED)))
        assertEquals("test.question", shadowOf(app).nextStartedActivity?.action)
        assertEquals(Updater.Ended.Installed, follow(answer(PackageInstaller.STATUS_PENDING_USER_ACTION, question), answer(PackageInstaller.STATUS_SUCCESS)))
    }

    @Test
    fun withASpeedFileItInstallsByItself() {
        val d = Updater.Download(file("a.apk"), file("a.dm"))
        var n = 0
        val r = wait(during = { if (++n == 60) app.sendBroadcast(answer(PackageInstaller.STATUS_SUCCESS)) }) { updater.install(d) }
        assertEquals(Updater.InstallResult.Started, r)
        assertNull(updater.fault)
        assertNull("The installer's own screen shouldn't open", shadowOf(app).nextStartedActivity)
    }

    @Test
    fun withoutOneTheUsualInstallerOpens() {
        val r = wait { updater.install(Updater.Download(file("b.apk"), null)) }
        assertEquals(Updater.InstallResult.Started, r)
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened?.action)
        assertEquals("application/vnd.android.package-archive", opened?.type)
    }

    @Test
    fun withoutPermissionItAsksForItFirst() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val r = wait { updater.install(Updater.Download(file("c.apk"), file("c.dm"))) }
        assertEquals(Updater.InstallResult.NeedsPermission, r)
    }
}
