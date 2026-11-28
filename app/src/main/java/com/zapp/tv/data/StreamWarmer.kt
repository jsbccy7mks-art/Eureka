@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.zapp.tv.data

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/**
 * Warms a film or episode up before Play: once its link is ready (from the details page), the first
 * few seconds of the video are fetched into a small cache on the box. The player reads from that
 * cache first, then carries on from the internet where it ends, so the picture shows straight away.
 * Only what this loads is ever kept (the player never writes to it), and the oldest goes first.
 */
object StreamWarmer {
    /** About the first few seconds of a 4K file, or most of a minute of a small one. */
    private const val WARM_BYTES = 24L * 1024 * 1024
    private const val MAX_BYTES = 200L * 1024 * 1024

    @Volatile private var cache: SimpleCache? = null

    private fun cache(context: Context): SimpleCache? = cache ?: synchronized(this) {
        cache ?: runCatching {
            SimpleCache(
                File(context.applicationContext.cacheDir, "film-start"),
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(context.applicationContext),
            )
        }.getOrNull().also { cache = it }
    }

    /** The player's sources: from the warm cache when there is some, otherwise straight from [upstream]. */
    fun playerSource(context: Context, upstream: DataSource.Factory): DataSource.Factory {
        val c = cache(context) ?: return upstream
        return CacheDataSource.Factory()
            .setCache(c)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private var job: Job? = null
    private var current: String? = null

    /** Starts loading the beginning of [url] (once per link; a new one replaces the last). */
    fun warm(context: Context, scope: CoroutineScope, url: String, headers: Map<String, String> = emptyMap()) {
        synchronized(this) {
            if (current == url) return
            current = url
            job?.cancel()
        }
        val c = cache(context) ?: return
        job = scope.launch(Dispatchers.IO) {
            var writer: CacheWriter? = null
            try {
                val upstream = DefaultHttpDataSource.Factory()
                    .setUserAgent(USER_AGENT)
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(10_000)
                    .setReadTimeoutMs(15_000)
                    .setDefaultRequestProperties(headers)
                val source = CacheDataSource(c, upstream.createDataSource())
                writer = CacheWriter(source, DataSpec.Builder().setUri(url).setPosition(0).setLength(WARM_BYTES).build(), null, null)
                kotlinx.coroutines.currentCoroutineContext()[Job]?.invokeOnCompletion { writer?.cancel() }
                writer.cache()
            } catch (e: Exception) {
                // Nothing to do: Play simply loads it as usual.
            }
        }
    }
}
