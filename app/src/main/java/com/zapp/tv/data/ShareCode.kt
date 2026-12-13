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
 * short code instead of a file.
 *
 * The copy is sealed on this TV with a random secret, uploaded to Litterbox (a free temporary file
 * host that keeps it for 72 hours), and the code is the file's name there plus that secret. The host
 * only ever holds the locked file; whoever has the code can open it, so share the code only with the
 * person it's for. The other TV downloads the file, opens it with the secret from the code, and
 * restores it the normal way.
 */
class ShareCode(private val backup: Backup, private val http: OkHttpClient) {

    companion object {
        /** How long the host keeps a copy. */
        const val HOURS = 72
        private const val UPLOAD = "https://litterbox.catbox.moe/resources/internals/api.php"
        private const val BASE = "https://litter.catbox.moe/"
        private const val EXT = ".bin"
        /** No 0/O/1/I/L, so the secret is easy to read out and type. */
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private const val SECRET_LENGTH = 10
        private const val MAX_BYTES = 20L * 1024 * 1024
        private val ID = Regex("[a-z0-9]{4,16}")
        private val SECRET = Regex("[A-Z2-9]{$SECRET_LENGTH}")

        /**
         * Splits a code like "B57Y2B-7K2PQ-9XMNR" (any case; dashes, spaces or none) into the file name
         * on the host and the secret, or null when it isn't a code.
         */
        fun parse(code: String): Pair<String, String>? {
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
    }

    /** Makes a copy for someone else, uploads it and returns the code to give them. Blocking: call off the main thread. */
    fun make(): String {
        val secret = newSecret()
        val bytes = Backup.seal(backup.snapshot(forSomeoneElse = true), secret)
        val id = upload(bytes)
        return id.uppercase() + "-" + secret.chunked(5).joinToString("-")
    }

    /** Downloads and opens the copy a [code] points to: its contents and the secret to restore it with. Blocking. */
    fun fetch(code: String): Pair<JSONObject, String> {
        val (id, secret) = parse(code) ?: throw BackupException("That doesn't look like a code. It looks like B57Y2B-7K2PQ-9XMNR.")
        val json = try {
            Backup.open(download(id), secret)
        } catch (e: BackupException) {
            if ("passphrase" in e.message.orEmpty()) throw BackupException("That code doesn't match. Check it and try again.") else throw e
        }
        return json to secret
    }

    private fun upload(bytes: ByteArray): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("reqtype", "fileupload")
            .addFormDataPart("time", "${HOURS}h")
            .addFormDataPart("fileToUpload", "axon$EXT", bytes.toRequestBody())
            .build()
        val request = Request.Builder().url(UPLOAD).header("User-Agent", "Axon").post(body).build()
        return try {
            http.newCall(request).execute().use { r ->
                val text = r.body?.string().orEmpty().trim()
                val id = text.removePrefix(BASE).removeSuffix(EXT)
                if (!r.isSuccessful || !text.startsWith(BASE) || !text.endsWith(EXT) || !ID.matches(id)) {
                    // What the host said, plainly, so a failure says why.
                    val said = text.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(120)
                    val why = if (said.isEmpty()) "${r.code}" else "${r.code}: $said"
                    throw BackupException("The file host didn't take the copy (it answered $why). Try again later, or save it as a file instead.")
                }
                id
            }
        } catch (e: IOException) {
            throw BackupException("Couldn't reach the file host. Check this TV's internet and try again, or save it as a file instead.")
        }
    }

    private fun download(id: String): ByteArray {
        val request = Request.Builder().url(BASE + id + EXT).header("User-Agent", "Axon").build()
        return try {
            http.newCall(request).execute().use { r ->
                if (r.code == 404) throw BackupException("That code isn't found. Copies are kept for $HOURS hours, so it may have run out. Ask for a new one.")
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
