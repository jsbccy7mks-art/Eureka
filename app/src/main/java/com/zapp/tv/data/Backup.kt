package com.zapp.tv.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class BackupException(message: String) : Exception(message)

/**
 * A copy of everything you've set up on this TV, in one file locked with a passphrase you choose:
 * profiles (with their PINs), playlists, add-ons, settings, sign-ins and keys, Continue watching,
 * watched and library. Channel lists and guides aren't kept; they're downloaded again.
 *
 * Sign-ins are encrypted on this TV with a key that can't leave it, so the backup holds them as
 * plain values inside the passphrase-locked file, and a restore encrypts them again with the new
 * TV's own key. Nothing in a backup is ever logged.
 *
 * The file: "AXONBAK1", a 16-byte salt, a 12-byte nonce, then the gzipped JSON sealed with
 * AES-256-GCM under a key made from the passphrase with PBKDF2-HMAC-SHA256 (so a browser could
 * open it too, with WebCrypto).
 */
class Backup(private val context: Context, private val db: AppDatabase) {

    /** A backup you could restore: on this TV, in its Downloads folder, or a file you picked. */
    data class Entry(val name: String, val at: Long, val size: Long, val where: Where, val file: File? = null, val uri: Uri? = null)
    enum class Where { Tv, Downloads, Picked }

    /** Where a new backup went. */
    data class Saved(val name: String, val inDownloads: Boolean, val bytes: ByteArray)

    companion object {
        private val MAGIC = "AXONBAK1".toByteArray(Charsets.US_ASCII)
        private const val ITERATIONS = 120_000
        const val MIN_PASSPHRASE = 6
        private const val KEEP = 6
        const val EXTENSION = ".axonbackup"

        /** Preference files kept (the main settings, source stats, watching totals, Your year). */
        private val PREF_FILES = listOf("zapp", "zapp_sources", "watch_log", "wrapped", "aired_episodes")
        /** Belong to this TV, not to you. */
        private val THIS_TV_ONLY = setOf("installId", "lastUpdateCheck")
        /** Your own data in the database; channels, categories and guides come back from the provider. */
        private val TABLES = listOf("profiles", "playlists", "addons", "watch_progress", "library", "favorites", "live_prefs", "recent_channels")
        private val PLAYLIST_DATA = listOf("categories", "channels", "programmes", "programmes_staging")

        /** Set by a restore: playlists without channels are refreshed the next time Axon opens. */
        const val REFRESH_AFTER_RESTORE = "refreshAfterRestore"

        // ------------------------------------------------------------ the sealed file

        fun seal(json: JSONObject, passphrase: String): ByteArray {
            val packed = ByteArrayOutputStream().also { b -> GZIPOutputStream(b).use { it.write(json.toString().toByteArray(Charsets.UTF_8)) } }.toByteArray()
            val random = SecureRandom()
            val salt = ByteArray(16).also { random.nextBytes(it) }
            val nonce = ByteArray(12).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key(passphrase, salt), "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(MAGIC)
            return MAGIC + salt + nonce + cipher.doFinal(packed)
        }

        fun open(bytes: ByteArray, passphrase: String): JSONObject {
            val head = MAGIC.size
            if (bytes.size < head + 28 + 16 || !bytes.copyOfRange(0, head).contentEquals(MAGIC)) {
                throw BackupException("That isn't an Axon backup.")
            }
            val salt = bytes.copyOfRange(head, head + 16)
            val nonce = bytes.copyOfRange(head + 16, head + 28)
            val plain = try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key(passphrase, salt), "AES"), GCMParameterSpec(128, nonce))
                cipher.updateAAD(MAGIC)
                cipher.doFinal(bytes, head + 28, bytes.size - head - 28)
            } catch (e: AEADBadTagException) {
                throw BackupException("That passphrase doesn't open this backup (or the file is damaged).")
            }
            val text = GZIPInputStream(ByteArrayInputStream(plain)).use { it.readBytes() }.toString(Charsets.UTF_8)
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (json == null || json.optString("format") != "axon-backup") throw BackupException("That isn't an Axon backup.")
            if (json.optInt("version") > 1) throw BackupException("This backup is from a newer Axon. Update Axon first.")
            return json
        }

        /** PBKDF2-HMAC-SHA256 (written out, as older Android versions only offer the SHA-1 kind). */
        private fun key(passphrase: String, salt: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(passphrase.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            mac.update(salt)
            mac.update(byteArrayOf(0, 0, 0, 1))
            var u = mac.doFinal()
            val out = u.copyOf()
            repeat(ITERATIONS - 1) {
                u = mac.doFinal(u)
                for (i in out.indices) out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
            }
            return out
        }
    }

    private val backupDir get() = File(context.filesDir, "backups").apply { mkdirs() }

    // ---------------------------------------------------------------- making one

    /** Everything worth keeping, as JSON. Sign-ins come out as plain values (see the class note). */
    fun snapshot(): JSONObject {
        val root = JSONObject()
            .put("format", "axon-backup")
            .put("version", 1)
            .put("createdAt", System.currentTimeMillis())
            .put("app", com.zapp.tv.BuildConfig.VERSION_NAME)
        val prefs = JSONObject()
        for (file in PREF_FILES) {
            val o = JSONObject()
            for ((k, v) in context.getSharedPreferences(file, Context.MODE_PRIVATE).all) {
                if (file == "zapp" && k in THIS_TV_ONLY) continue
                val e = when (v) {
                    is Boolean -> JSONObject().put("t", "b").put("v", v)
                    is Int -> JSONObject().put("t", "i").put("v", v)
                    is Long -> JSONObject().put("t", "l").put("v", v)
                    is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                    is String ->
                        if (Secrets.isEncrypted(v)) JSONObject().put("t", "x").put("v", Secrets.decrypt(v).orEmpty())
                        else JSONObject().put("t", "s").put("v", v)
                    is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                    else -> null
                } ?: continue
                o.put(k, e)
            }
            prefs.put(file, o)
        }
        root.put("prefs", prefs)

        val sql = db.openHelper.readableDatabase
        val tables = JSONObject()
        for (t in TABLES) {
            val rows = JSONArray()
            sql.query("SELECT * FROM `$t`").use { c ->
                while (c.moveToNext()) {
                    val r = JSONObject()
                    for (i in 0 until c.columnCount) {
                        val name = c.getColumnName(i)
                        when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> r.put(name, JSONObject.NULL)
                            Cursor.FIELD_TYPE_INTEGER -> r.put(name, c.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i).takeIf { it.isFinite() }?.let { r.put(name, it) }
                            Cursor.FIELD_TYPE_STRING -> {
                                val s = c.getString(i)
                                if (Secrets.isEncrypted(s)) r.put(name, JSONObject().put("x", Secrets.decrypt(s).orEmpty())) else r.put(name, s)
                            }
                            else -> Unit
                        }
                    }
                    rows.put(r)
                }
            }
            tables.put(t, rows)
        }
        root.put("tables", tables)
        return root
    }

    private fun fileName(at: Long, tag: String = ""): String =
        "axon-backup-" + SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date(at)) + tag + EXTENSION

    /** Makes a backup and keeps it on this TV, and in Downloads/Axon where the TV allows. */
    fun create(passphrase: String, alsoToDownloads: Boolean = true): Saved {
        if (passphrase.length < MIN_PASSPHRASE) throw BackupException("Use a passphrase of at least $MIN_PASSPHRASE characters.")
        val bytes = seal(snapshot(), passphrase)
        val name = fileName(System.currentTimeMillis())
        keepOnTv(name, bytes)
        val downloads = alsoToDownloads && runCatching { toDownloads(name, bytes) }.getOrDefault(false)
        return Saved(name, downloads, bytes)
    }

    private fun keepOnTv(name: String, bytes: ByteArray) {
        val dir = backupDir
        File(dir, "$name.part").apply { writeBytes(bytes); renameTo(File(dir, name)) }
        dir.listFiles { f -> f.name.endsWith(EXTENSION) }?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
    }

    private fun toDownloads(name: String, bytes: ByteArray): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Axon")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IllegalStateException()
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    // ---------------------------------------------------------------- finding them

    /** Backups on this TV and in Downloads/Axon, newest first (one of each name). */
    fun list(): List<Entry> {
        val out = ArrayList<Entry>()
        backupDir.listFiles { f -> f.name.endsWith(EXTENSION) }?.forEach { f ->
            out += Entry(f.name, f.lastModified(), f.length(), Where.Tv, file = f)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching {
            val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED)
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                arrayOf("%$EXTENSION"),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (out.any { it.name == name }) continue
                    val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0))
                    out += Entry(name, c.getLong(3) * 1000, c.getLong(2), Where.Downloads, uri = uri)
                }
            }
        }
        return out.sortedByDescending { it.at }
    }

    fun read(entry: Entry): ByteArray =
        entry.file?.readBytes()
            ?: entry.uri?.let { u -> context.contentResolver.openInputStream(u)?.use { it.readBytes() } }
            ?: throw BackupException("That backup can't be read.")

    // ---------------------------------------------------------------- restoring

    /** What a backup holds, for the "are you sure" question. */
    data class Summary(val createdAt: Long, val profiles: Int, val playlists: Int, val addons: Int, val watched: Int)

    fun summary(json: JSONObject): Summary {
        val t = json.optJSONObject("tables") ?: JSONObject()
        return Summary(
            json.optLong("createdAt"),
            t.optJSONArray("profiles")?.length() ?: 0,
            t.optJSONArray("playlists")?.length() ?: 0,
            t.optJSONArray("addons")?.length() ?: 0,
            t.optJSONArray("watch_progress")?.length() ?: 0,
        )
    }

    /**
     * Replaces this TV's setup with [json] (from [open]). How things were just before is kept on this
     * TV first, locked with the same passphrase. Axon must restart afterwards ([restart]).
     */
    fun restore(json: JSONObject, passphrase: String) {
        runCatching { keepOnTv(fileName(System.currentTimeMillis(), "-before-restore"), seal(snapshot(), passphrase)) }
        val sql = db.openHelper.writableDatabase
        sql.beginTransaction()
        try {
            val tables = json.optJSONObject("tables") ?: JSONObject()
            for (t in TABLES) {
                val rows = tables.optJSONArray(t) ?: continue
                val cols = columns(sql, t)
                if (t == "playlists") {
                    // Kept playlists keep their id, so their channels, favourites and reminders still match.
                    val keep = ArrayList<Long>()
                    for (i in 0 until rows.length()) {
                        val row = rows.optJSONObject(i) ?: continue
                        val id = row.optLong("id", -1).takeIf { it > 0 } ?: continue
                        keep += id
                        val cv = values(row, cols)
                        if (sql.update(t, android.database.sqlite.SQLiteDatabase.CONFLICT_ABORT, cv, "id = ?", arrayOf(id)) == 0) {
                            sql.insert(t, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE, cv)
                        }
                    }
                    val ids = keep.joinToString(",").ifEmpty { "-1" }
                    for (d in PLAYLIST_DATA) sql.execSQL("DELETE FROM `$d` WHERE playlistId NOT IN ($ids)")
                    sql.execSQL("DELETE FROM `playlists` WHERE id NOT IN ($ids)")
                } else {
                    sql.delete(t, null, null)
                    for (i in 0 until rows.length()) {
                        val row = rows.optJSONObject(i) ?: continue
                        sql.insert(t, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE, values(row, cols))
                    }
                }
            }
            sql.setTransactionSuccessful()
        } finally {
            sql.endTransaction()
        }

        val prefs = json.optJSONObject("prefs") ?: JSONObject()
        for (file in PREF_FILES) {
            val o = prefs.optJSONObject(file) ?: continue
            val sp = context.getSharedPreferences(file, Context.MODE_PRIVATE)
            val kept = if (file == "zapp") THIS_TV_ONLY.associateWith { sp.all[it] } else emptyMap()
            val e = sp.edit().clear()
            for (k in o.keys()) {
                if (file == "zapp" && k in THIS_TV_ONLY) continue
                val v = o.optJSONObject(k) ?: continue
                when (v.optString("t")) {
                    "b" -> e.putBoolean(k, v.optBoolean("v"))
                    "i" -> e.putInt(k, v.optInt("v"))
                    "l" -> e.putLong(k, v.optLong("v"))
                    "f" -> e.putFloat(k, v.optDouble("v").toFloat())
                    "s" -> e.putString(k, v.optString("v"))
                    "x" -> e.putString(k, v.optString("v").let { if (it.isEmpty()) "" else Secrets.encrypt(it) ?: "" })
                    "ss" -> e.putStringSet(k, v.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet())
                }
            }
            kept.forEach { (k, v) ->
                when (v) {
                    is String -> e.putString(k, v)
                    is Long -> e.putLong(k, v)
                    is Int -> e.putInt(k, v)
                    is Boolean -> e.putBoolean(k, v)
                }
            }
            if (file == "zapp") e.putBoolean(REFRESH_AFTER_RESTORE, true)
            e.commit()
        }
    }

    private fun columns(sql: SupportSQLiteDatabase, table: String): Set<String> {
        val out = HashSet<String>()
        sql.query("PRAGMA table_info(`$table`)").use { c ->
            val n = c.getColumnIndex("name")
            while (c.moveToNext()) out += c.getString(n)
        }
        return out
    }

    private fun values(row: JSONObject, cols: Set<String>): ContentValues {
        val cv = ContentValues()
        for (k in row.keys()) {
            if (k !in cols) continue
            when (val v = row.get(k)) {
                JSONObject.NULL -> cv.putNull(k)
                is JSONObject -> v.optString("x").let { cv.put(k, if (it.isEmpty()) "" else Secrets.encrypt(it) ?: "") }
                is Boolean -> cv.put(k, if (v) 1L else 0L)
                is Double, is Float -> cv.put(k, (v as Number).toDouble())
                is Number -> cv.put(k, v.toLong())
                is String -> cv.put(k, v)
            }
        }
        return cv
    }

    /** Starts Axon again so everything is read fresh. */
    fun restart() {
        val launch = context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
            ?: context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (launch != null) {
            val again = Intent.makeRestartActivityTask(launch.component)
            context.startActivity(again)
        }
        Runtime.getRuntime().exit(0)
    }
}
