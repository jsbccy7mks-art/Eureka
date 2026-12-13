package com.zapp.tv.data

import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom

/**
 * A copy of your setup for someone else (see [Backup.snapshot] with forSomeoneElse), handed over as a
 * code instead of a file.
 *
 * The copy is sealed on this TV with a random secret and uploaded to a free temporary file host: first
 * Litterbox (kept 72 hours, short code), and if that refuses, tfLink (kept 7 days, longer code). The
 * code is where the file is plus that secret. The host only ever holds the locked file; whoever has the
 * code can open it, so share the code only with the person it's for. The other TV downloads the file,
 * opens it with the secret from the code, and restores it the normal way.
 */
class ShareCode(private val backup: Backup, private val http: OkHttpClient) {

    /** A copy that's been uploaded: the code to give them, and how many hours the host keeps it. */
    data class Made(val code: String, val hours: Int)

    companion object {
        private const val LITTER_UPLOAD = "https://litterbox.catbox.moe/resources/internals/api.php"
        private const val LITTER_BASE = "https://litter.catbox.moe/"
        private const val LITTER_HOURS = 72
        private const val TF_UPLOAD = "https://tmpfile.link/api/upload"
        private const val TF_BASE = "https://d.tmpfile.link/public/"
        private const val TF_HOURS = 7 * 24
        private const val EXT = ".bin"
        /** No 0/O/1/I/L, so the secret is easy to read out and type. */
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private const val SECRET_LENGTH = 10
        private const val MAX_BYTES = 20L * 1024 * 1024
        private val ID = Regex("[a-z0-9]{4,16}")
        private val SECRET = Regex("[A-Z2-9]{$SECRET_LENGTH}")
        /** A tfLink code with the dashes taken out: T, the date, the file's id, then the secret. */
        private val TF_CODE = Regex("T(\\d{8})([0-9A-F]{32})([A-Z2-9]{$SECRET_LENGTH})")
        private val TF_LINK = Regex("https://d\\.tmpfile\\.link/public/(\\d{4}-\\d{2}-\\d{2})/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})/axon\\.bin")

        /**
         * Reads a code, like "B57Y2B-7K2PQ-9XMNR" or a longer one starting "T-" (any case; dashes, spaces or
         * none), into where the file is and the secret, or null when it isn't a code. Where the file is
         * is a Litterbox file name ("b57y2b") or "tf:" with the date and id of a tfLink file.
         */
        fun parse(code: String): Pair<String, String>? {
            val flat = code.filter { it.isLetterOrDigit() }.uppercase()
            TF_CODE.matchEntire(flat)?.let { m ->
                val d = m.groupValues[1]
                val u = m.groupValues[2].lowercase()
                val date = d.substring(0, 4) + "-" + d.substring(4, 6) + "-" + d.substring(6, 8)
                val uuid = u.substring(0, 8) + "-" + u.substring(8, 12) + "-" + u.substring(12, 16) + "-" + u.substring(16, 20) + "-" + u.substring(20)
                return "tf:$date:$uuid" to m.groupValues[3]
            }
            val parts = code.trim().split(Regex("[\\s\\-_.]+")).filter { it.isNotEmpty() }
            val (id, secret) = when {
                parts.size >= 2 -> parts[0] to parts.drop(1).joinToString("")
                parts.size == 1 && parts[0].length > SECRET_LENGTH -> parts[0].take(parts[0].length - SECRET_LENGTH) to parts[0].takeLast(SECRET_LENGTH)
                else -> return null
            }
            val i = id.lowercase()
            val s = secret.uppercase()
            return if (ID.matches(i) && SECRET.matches(s)) i to s else null
        }

        private fun newSecret(): String {
            val random = SecureRandom()
            return buildString { repeat(SECRET_LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
        }

        /** "answered 500: what it said", with the page's styling and tags stripped so only words are left. */
        private fun answered(code: Int, text: String): String {
            val said = text
                .replace(Regex("(?is)<(style|script)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("<[^>]*>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(80)
            return if (said.isEmpty()) "answered $code" else "answered $code: $said"
        }
    }

    /**
     * Makes a copy for someone else, uploads it and returns the code to give them. Tries Litterbox, then
     * tfLink. Blocking: call off the main thread.
     */
    fun make(): Made {
        val secret = newSecret()
        val bytes = Backup.seal(backup.snapshot(forSomeoneElse = true), secret)
        val tail = secret.chunked(5).joinToString("-")
        val problems = ArrayList<String>()
        try {
            val id = uploadLitterbox(bytes)
            return Made(id.uppercase() + "-" + tail, LITTER_HOURS)
        } catch (e: BackupException) {
            problems += "Litterbox " + e.message
        }
        try {
            val (date, uuid) = uploadTfLink(bytes)
            return Made("T-" + date.replace("-", "") + "-" + uuid.uppercase() + "-" + tail, TF_HOURS)
        } catch (e: BackupException) {
            problems += "tfLink " + e.message
        }
        throw BackupException("The copy couldn't be shared: " + problems.joinToString("; ") + ". You can save it as a file instead.")
    }

    /** Downloads and opens the copy a [code] points to: its contents and the secret to restore it with. Blocking. */
    fun fetch(code: String): Pair<JSONObject, String> {
        val (place, secret) = parse(code) ?: throw BackupException("That doesn't look like a code. It looks like B57Y2B-7K2PQ-9XMNR.")
        val json = try {
            Backup.open(download(place), secret)
        } catch (e: BackupException) {
            if ("passphrase" in e.message.orEmpty()) throw BackupException("That code doesn't match. Check it and try again.") else throw e
        }
        return json to secret
    }

    private fun uploadLitterbox(bytes: ByteArray): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("reqtype", "fileupload")
            .addFormDataPart("time", "${LITTER_HOURS}h")
            .addFormDataPart("fileToUpload", "axon$EXT", bytes.toRequestBody())
            .build()
        val request = Request.Builder().url(LITTER_UPLOAD).header("User-Agent", "Axon").post(body).build()
        return try {
            http.newCall(request).execute().use { r ->
                val text = r.body?.string().orEmpty().trim()
                val id = text.removePrefix(LITTER_BASE).removeSuffix(EXT)
                if (!r.isSuccessful) throw BackupException(answered(r.code, text))
                if (!text.startsWith(LITTER_BASE) || !text.endsWith(EXT) || !ID.matches(id)) throw BackupException("answered something unexpected")
                id
            }
        } catch (e: IOException) {
            throw BackupException("couldn't be reached")
        }
    }

    /** Uploads to tfLink; returns the date ("2026-12-13") and id of the file there. */
    private fun uploadTfLink(bytes: ByteArray): Pair<String, String> {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "axon$EXT", bytes.toRequestBody())
            .build()
        val request = Request.Builder().url(TF_UPLOAD).header("User-Agent", "Axon").header("Accept", "application/json").post(body).build()
        return try {
            http.newCall(request).execute().use { r ->
                val text = r.body?.string().orEmpty().trim()
                if (!r.isSuccessful) throw BackupException(answered(r.code, text))
                val link = runCatching { JSONObject(text).optString("downloadLink") }.getOrDefault("")
                val m = TF_LINK.matchEntire(link) ?: throw BackupException("answered something unexpected")
                m.groupValues[1] to m.groupValues[2]
            }
        } catch (e: IOException) {
            throw BackupException("couldn't be reached")
        }
    }

    private fun download(place: String): ByteArray {
        val url = if (place.startsWith("tf:")) {
            val (date, uuid) = place.removePrefix("tf:").split(":")
            "$TF_BASE$date/$uuid/axon$EXT"
        } else {
            LITTER_BASE + place + EXT
        }
        val request = Request.Builder().url(url).header("User-Agent", "Axon").build()
        return try {
            http.newCall(request).execute().use { r ->
                if (r.code == 404) throw BackupException("That code isn't found. Copies only last a few days, so it may have run out. Ask for a new one.")
                if (!r.isSuccessful) throw BackupException("The file host answered with an error (${r.code}). Try again in a moment.")
                val body = r.body ?: throw BackupException("The file host sent nothing. Try again in a moment.")
                if (body.contentLength() > MAX_BYTES) throw BackupException("That file is too big to be one of ours.")
                val bytes = body.bytes()
                if (bytes.size > MAX_BYTES) throw BackupException("That file is too big to be one of ours.")
                bytes
            }
        } catch (e: IOException) {
            throw BackupException("Couldn't reach the file host. Check this TV's internet and try again.")
        }
    }
}
