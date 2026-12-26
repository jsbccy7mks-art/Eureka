package com.zapp.tv.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Threads for work nobody is waiting for: the page you're looking at always goes first. */
object Quiet {
    val io: CoroutineDispatcher by lazy {
        val pool = ThreadPoolExecutor(6, 6, 20, TimeUnit.SECONDS, LinkedBlockingQueue()) { work ->
            Thread({
                // (Just short of Android's own "background", which can leave a thread with next to nothing.)
                runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND + android.os.Process.THREAD_PRIORITY_MORE_FAVORABLE) }
                work.run()
            }, "quiet").apply { isDaemon = true }
        }
        pool.allowCoreThreadTimeOut(true)
        pool.asCoroutineDispatcher()
    }
}
