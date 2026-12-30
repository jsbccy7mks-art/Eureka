package com.zapp.tv.ui

import com.zapp.tv.ZappApp
import com.zapp.tv.data.RECENT
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Recently watched can be taken off the top of the channel lists, and put back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecentListTest {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).also { ss ->
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val c = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching {
                    c.use {
                        val r = it.getInputStream().bufferedReader()
                        while (r.readLine().isNotEmpty()) Unit
                        val body = "#EXTM3U\n#EXTINF:-1 group-title=\"UK\",UK: BBC One\nhttp://x/1\n#EXTINF:-1 group-title=\"UK\",UK: BBC Two\nhttp://x/2\n".toByteArray()
                        it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body)
                    }
                }
            }
        }
    }

    private fun wait(what: String, until: () -> Boolean) {
        repeat(200) {
            ShadowLooper.idleMainLooper()
            if (until()) return
            Thread.sleep(25)
        }
        throw AssertionError(what)
    }

    @Test
    fun recentlyWatchedCanGo() {
        val app = RuntimeEnvironment.getApplication() as ZappApp
        runBlocking { app.repository.addM3u("Mine", "http://127.0.0.1:${server.localPort}/a.m3u", null) }
        val vm = AppViewModel(app)
        fun there() = vm.categories.value.any { it.id == RECENT }
        for (tidy in listOf(true, false)) {
            vm.setTidy(tidy)
            wait("the list, tidy $tidy") { there() && vm.categories.value.any { if (tidy) com.zapp.tv.data.Tidy.isId(it.id) else it.id == null } }
            val all = vm.categories.value.map { it.id }
            vm.selectCategory(RECENT)
            wait("on it") { vm.scope.value?.recent == true }
            vm.setRecentList(false)
            wait("gone") { !there() }
            assertEquals(all.count { it != RECENT }, vm.categories.value.size)
            // And you're not left in a list that isn't there.
            assertTrue(vm.scope.value?.recent == false)
            vm.setRecentList(true)
            wait("back") { there() }
        }
        server.close()
    }
}
