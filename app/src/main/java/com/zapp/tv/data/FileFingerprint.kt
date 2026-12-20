package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * What identifies the file being played, so subtitle add-ons can pick the subtitles made for that
 * very release (a subtitle for another cut or frame rate starts right and drifts): its OpenSubtitles
 * hash, its size in bytes and its file name. Any part can be missing.
 */
data class FileFingerprint(val hash: String?, val size: Long?, val filename: String?) {
    val any: Boolean get() = hash != null || size != null || !filename.isNullOrBlank()

    /**
     * The extra part of a Stremio subtitles address, e.g. `filename=Film.mkv&videoHash=8e245d9679d31e12&videoSize=652174912`
     * (each value encoded). Add-ons that don't use a part simply ignore it.
     */
    val extra: String
        get() = listOfNotNull(
            filename?.takeIf { it.isNotBlank() }?.let { "filename=" + encode(it) },
            hash?.let { "videoHash=$it" },
            size?.let { "videoSize=$it" },
        ).joinToString("&")

    private fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

object FileFingerprints {
    /** The hash reads this much from the start of the file and from its end. */
    const val CHUNK = 65_536

    /**
     * The OpenSubtitles hash: the file's size plus every 64-bit little-endian word in its first and
     * last 64 KB, wrapped to 64 bits, as 16 hex digits. Null for a file too small to have one.
     */
    fun openSubtitlesHash(size: Long, head: ByteArray, tail: ByteArray): String? {
        if (size < CHUNK || head.size < CHUNK || tail.size < CHUNK) return null
        val h = size + words(head) + words(tail)
        return String.format(java.util.Locale.US, "%016x", h)
    }

    private fun words(b: ByteArray): Long {
        var sum = 0L
        var i = 0
        while (i + 8 <= CHUNK) {
            var v = 0L
            for (k in 7 downTo 0) v = (v shl 8) or (b[i + k].toLong() and 0xFF)
            sum += v
            i += 8
        }
        return sum
    }

    private val videoName = Regex("""[^/\\]+\.(mkv|mp4|m4v|avi|mov|wmv|ts|m2ts|mpg|mpeg|webm|flv)""", RegexOption.IGNORE_CASE)

    /** A file name from the end of a link, when it looks like one (the stream's own is better). */
    fun nameFromUrl(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
        val last = path.substringAfterLast('/')
        val decoded = runCatching { java.net.URLDecoder.decode(last.replace("+", "%2B"), "UTF-8") }.getOrDefault(last)
        return decoded.takeIf { videoName.matches(it) }
    }

    /**
     * Works out the file's size and hash with two small range requests (the start and the end), never
     * the whole file. [filename] is the stream's own file name if it gave one. Slow or unhelpful links
     * just leave the parts out.
     */
    suspend fun read(http: OkHttpClient, url: String, headers: Map<String, String>, filename: String?): FileFingerprint = withContext(Dispatchers.IO) {
        val name = filename?.takeIf { it.isNotBlank() } ?: nameFromUrl(url)
        if (!url.startsWith("http")) return@withContext FileFingerprint(null, null, name)
        val client = http.newBuilder().callTimeout(3, TimeUnit.SECONDS).build()
        val parts = runCatching { hashParts(client, url, headers) }.getOrNull()
        FileFingerprint(parts?.first, parts?.second, name)
    }

    /** (hash or null, size or null) */
    private fun hashParts(client: OkHttpClient, url: String, headers: Map<String, String>): Pair<String?, Long?>? {
        val first = range(client, url, headers, "bytes=0-${CHUNK - 1}") ?: return null
        val size = first.size ?: return Pair(null, null)
        val headBytes = first.bytes
        if (headBytes == null || size < CHUNK) return Pair(null, size)
        val tailBytes = range(client, url, headers, "bytes=${size - CHUNK}-${size - 1}")?.bytes
        val hash = if (tailBytes != null) openSubtitlesHash(size, headBytes, tailBytes) else null
        return Pair(hash, size)
    }

    private class Piece(val size: Long?, val bytes: ByteArray?)

    private fun range(client: OkHttpClient, url: String, headers: Map<String, String>, range: String): Piece? {
        val b = Request.Builder().url(url).header("Range", range)
        headers.forEach { (k, v) -> if (!k.equals("Range", true)) b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            val body = r.body ?: return null
            if (r.code == 206) {
                val total = r.header("Content-Range")?.substringAfter('/', "")?.trim()?.toLongOrNull()
                val bytes = runCatching { body.source().readByteArray(CHUNK.toLong()) }.getOrNull()
                return Piece(total, bytes)
            }
            // A link that ignores ranges answers with the whole file: its length is still worth having,
            // but none of it is read.
            if (r.code == 200) return Piece(body.contentLength().takeIf { it > 0 }, null)
            return null
        }
    }
}
