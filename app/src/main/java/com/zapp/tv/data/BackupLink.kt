package com.zapp.tv.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Fetches a backup file from a link, so a backup (or a copy made for someone else) can be passed on as
 * a link to a file on Google Drive or Dropbox, or any link that goes straight to the file. Share links
 * for Drive and Dropbox are turned into direct downloads. The file is still locked with its passphrase,
 * so the link alone opens nothing.
 */
class BackupLink(private val http: OkHttpClient) {

    companion object {
        private const val MAGIC = "AXONBAK1"
        private const val MAX_BYTES = 32L * 1024 * 1024

        /**
         * The addresses to try for a [link], best first, with Drive and Dropbox share links turned into
         * direct downloads. Null when it isn't a link to a file.
         */
        fun candidates(link: String): List<String>? {
            var text = link.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() }) return null
            if (!text.startsWith("http://", ignoreCase = true) && !text.startsWith("https://", ignoreCase = true)) text = "https://$text"
            val url = text.toHttpUrlOrNull() ?: return null
            val host = url.host.lowercase().removePrefix("www.")
            if (host == "drive.google.com" || host == "docs.google.com") {
                val segments = url.pathSegments
                val d = segments.indexOf("d")
                val id = (if (d >= 0 && d + 1 < segments.size) segments[d + 1] else url.queryParameter("id")).orEmpty()
                if (!Regex("[A-Za-z0-9_-]{10,}").matches(id)) return null
                return listOf(
                    "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t",
                    "https://drive.google.com/uc?export=download&id=$id&confirm=t",
                )
            }
            if (host == "dropbox.com") return listOf(url.newBuilder().setQueryParameter("dl", "1").build().toString())
            return listOf(url.toString())
        }
    }

    /** Downloads the backup file a [link] points to. Blocking: call off the main thread. */
    fun download(link: String): ByteArray {
        val urls = candidates(link)
            ?: throw BackupException("That doesn't look like a link to a file. In Drive, open the file, tap Share and copy the link.")
        var problem: BackupException? = null
        for (url in urls) {
            try {
                return fetch(url)
            } catch (e: BackupException) {
                problem = e
            }
        }
        throw problem ?: BackupException("That link didn't work.")
    }

    private fun fetch(url: String): ByteArray {
        val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 12) Axon").build()
        return try {
            http.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw BackupException("The link answered ${r.code}. Check it's shared with anyone who has the link.")
                val body = r.body ?: throw BackupException("The link sent nothing.")
                if (body.contentLength() > MAX_BYTES) throw BackupException("That file is too big to be a backup.")
                val bytes = body.bytes()
                if (bytes.size > MAX_BYTES) throw BackupException("That file is too big to be a backup.")
                if (!String(bytes, 0, minOf(bytes.size, MAGIC.length), Charsets.ISO_8859_1).startsWith(MAGIC)) {
                    val start = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1).trimStart()
                    throw BackupException(
                        if (start.startsWith("<")) "That link opens a web page, not the backup file. Share the file with Anyone with the link."
                        else "That link isn't an Axon backup file.",
                    )
                }
                bytes
            }
        } catch (e: IOException) {
            throw BackupException("Couldn't reach the link. Check this TV's internet and try again.")
        }
    }
}
