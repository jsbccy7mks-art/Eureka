package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class AxonAccountException(message: String) : Exception(message)

/**
 * Optional sign-in to your Axon account (the one the Axon web version and the Mac app use), so Continue
 * watching, watched episodes and your Watchlist are the same on every screen. Axon works fully without it.
 *
 * - The account lives in Axon's own Supabase project. Sign-in is the account's email and password, typed on
 *   the phone page (so nothing is typed with the remote) and used once; only the session is kept, encrypted.
 *   The session belongs to the TV as a whole; each Axon profile on the TV links to one profile of the account.
 * - Everything the account syncs is one row in `sync_items` (kind, key, data), and the server stamps every change
 *   with a number that only goes up (`rev`). A profile other than the account's first keeps its rows under
 *   `<profile id>|<key>`.
 * - First sign-in for a profile: the account's progress and library are merged in (newest wins, nothing
 *   removed), then what only this TV has goes up. After that only changes move: the account's changes since
 *   the last number come down (removals too), and this TV's go up through a queue that survives being offline.
 * - Only films and episodes with IMDb ids are synced. Live channels and TV replays never are.
 */
class AxonAccount(db: AppDatabase, private val http: OkHttpClient, private val settings: Settings, private val baseUrl: String = SUPABASE_URL) {
    companion object {
        const val SUPABASE_URL = "https://zgjunbsqwiuxtwqxsuns.supabase.co"
        /** The project's publishable key. It's meant to be public (the web version ships it too); each account's rows are guarded by row level security. */
        const val SUPABASE_KEY = "sb_publishable_1Bm5koJzPN5QtKRipoDMyA_fC5JjhvX"
        private const val PAGE = 1000
        private const val PUSH_CHUNK = 100
        /** The sign-in belongs to the TV, not to one profile; it's kept under the first profile's settings. */
        private const val ACCOUNT = 1L
        /** Past this far through, an episode or film counts as watched (what the web version uses too). */
        private const val WATCHED_AT = 0.92

        /** A time from the server ("2026-12-18T01:23:37.123456+00:00", or with a Z) in milliseconds; 0 when it can't be read. */
        fun parseIso(s: String): Long {
            if (s.length < 19) return 0
            return try {
                val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                var ms = fmt.parse(s.substring(0, 19))?.time ?: return 0
                var i = 19
                if (i < s.length && s[i] == '.') {
                    var j = i + 1
                    while (j < s.length && s[j].isDigit()) j++
                    ms += s.substring(i + 1, j).padEnd(3, '0').take(3).toLong()
                    i = j
                }
                if (i < s.length && (s[i] == '+' || s[i] == '-')) {
                    val sign = if (s[i] == '-') -1 else 1
                    val digits = s.substring(i + 1).filter { it.isDigit() }
                    val hh = digits.take(2).toIntOrNull() ?: 0
                    val mm = digits.drop(2).take(2).toIntOrNull() ?: 0
                    ms -= sign * (hh * 60L + mm) * 60_000L
                }
                ms
            } catch (e: Exception) {
                0
            }
        }
    }

    private val dao = db.mediaDao()
    private val profileDao = db.profileDao()
    private val json = "application/json; charset=utf-8".toMediaType()
    private val lock = Mutex()
    private val queueLock = Any()
    private val authLock = Any()

    /** One profile of the account (the first is always "main"). */
    data class WebProfile(val id: String, val name: String)
    data class Summary(val progress: Int, val watched: Int, val library: Int, val removed: Int, val sent: Int)

    // ------------------------------------------------------------------ stored state

    fun signedIn() = settings.acctSecretFor(ACCOUNT, "axonRefresh").isNotBlank()
    fun user() = settings.acctStrFor(ACCOUNT, "axonUser")
    private fun userId() = settings.acctStrFor(ACCOUNT, "axonUserId")
    private fun device() = "tv-" + settings.installId

    /** The account profile this TV profile syncs with ("" until chosen). */
    fun linkedProfile(pid: Long): String = settings.acctStrFor(pid, "axonLink")
    fun linkedProfileName(pid: Long) = settings.acctStrFor(pid, "axonLinkName")
    fun lastSync(pid: Long) = settings.acctLongFor(pid, "axonLastSync")
    fun ready(pid: Long) = signedIn() && linkedProfile(pid).isNotBlank()
    fun pending(pid: Long): Int = synchronized(queueLock) { readQueue(pid).length() }

    private fun resetSyncState(pid: Long) {
        listOf("axonRev", "axonSeeded", "axonLastSync").forEach { settings.setAcctLongFor(pid, it, 0) }
        synchronized(queueLock) { settings.setAcctStrFor(pid, "axonQueue", "") }
    }

    private suspend fun forgetAllLinks() {
        profileDao.all().forEach { p ->
            settings.setAcctStrFor(p.id, "axonLink", "")
            settings.setAcctStrFor(p.id, "axonLinkName", "")
            resetSyncState(p.id)
        }
    }

    // ------------------------------------------------------------------ sign-in and session

    /** Forgets the sign-in. [why] (when Axon, not you, ended it) is kept so Settings can say so. */
    private fun clearSession(why: String = "") {
        settings.setAcctSecretFor(ACCOUNT, "axonAccess", "")
        settings.setAcctSecretFor(ACCOUNT, "axonRefresh", "")
        settings.setAcctLongFor(ACCOUNT, "axonExpires", 0)
        settings.setAcctStrFor(ACCOUNT, "axonWhy", if (why.isBlank()) "" else why + " (" + SimpleDateFormat("d MMM HH:mm", Locale.UK).format(Date()) + ")")
    }

    /** Why this TV isn't signed in, when it was Axon or a storage problem rather than you ("" otherwise). */
    fun whySignedOut(): String {
        if (signedIn()) return ""
        val why = settings.acctStrFor(ACCOUNT, "axonWhy")
        if (why.isNotBlank()) return why
        return if (settings.acctStoredFor(ACCOUNT, "axonRefresh")) "This TV couldn't read the saved sign-in from its secure storage." else ""
    }

    /** Only a plain "that sign-in is finished" from Axon ends the session; busy, offline and odd replies leave it alone to retry. */
    private fun refreshIsDead(code: Int, errCode: String, msg: String): Boolean {
        if (code !in 400..403) return false
        val e = errCode.lowercase()
        val m = msg.lowercase()
        return e in setOf("refresh_token_not_found", "refresh_token_already_used", "session_not_found", "session_expired", "invalid_grant", "user_not_found", "user_banned") ||
            m.contains("refresh token") || m.contains("session")
    }

    private fun deadWhy(code: Int, errCode: String, msg: String): String {
        val e = errCode.lowercase()
        val m = msg.lowercase()
        return when {
            e == "refresh_token_already_used" || m.contains("already used") ->
                "Axon said this sign-in's key had already been used (usually the app was closed while it was renewing, or another copy renewed it)"
            e == "refresh_token_not_found" || m.contains("not found") -> "Axon didn't recognise the saved sign-in (it was signed out from the account, or it ran out)"
            e.startsWith("session") || m.contains("session") -> "Axon said the sign-in session had ended"
            else -> "Axon refused to renew the sign-in ($code ${errCode.ifBlank { msg.take(60) }})"
        }
    }

    private fun authCall(grant: String, body: JSONObject): JSONObject {
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=$grant")
            .header("apikey", SUPABASE_KEY)
            .post(body.toString().toRequestBody(json))
            .build()
        val (code, text) = try {
            http.newCall(req).execute().use { r -> r.code to r.body?.string().orEmpty() }
        } catch (e: Exception) {
            throw AxonAccountException("Couldn't reach your Axon account. Check your connection.")
        }
        val o = runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
        if (code !in 200..299) {
            if (grant == "refresh_token") {
                val errCode = o.optString("error_code").ifBlank { o.optString("error") }
                val msg = o.optString("msg").ifBlank { o.optString("error_description") }.ifBlank { o.optString("message") }
                if (refreshIsDead(code, errCode, msg)) {
                    clearSession(deadWhy(code, errCode, msg))
                    throw AxonAccountException("Your Axon account signed this TV out. Sign in again.")
                }
                // Busy, or something odd: keep the sign-in and try again later.
                throw AxonAccountException(if (code == 429) "Axon is busy. Axon will try again shortly." else "Axon couldn't renew the sign-in ($code). Axon will try again.")
            }
            throw AxonAccountException(
                when {
                    code == 400 || code == 401 -> "Axon didn't accept that email and password."
                    code == 429 -> "Axon is busy. Try again in a minute."
                    else -> "Axon couldn't sign in ($code)."
                },
            )
        }
        val access = o.optString("access_token")
        val refresh = o.optString("refresh_token")
        if (access.isBlank() || refresh.isBlank()) throw AxonAccountException("Axon didn't sign in.")
        settings.saveAxonSession(ACCOUNT, access, refresh, System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000)
        settings.setAcctStrFor(ACCOUNT, "axonWhy", "")
        return o
    }

    private fun accessToken(forceRefresh: Boolean = false): String = synchronized(authLock) {
        val access = settings.acctSecretFor(ACCOUNT, "axonAccess")
        if (!forceRefresh && access.isNotBlank() && System.currentTimeMillis() < settings.acctLongFor(ACCOUNT, "axonExpires") - 60_000) {
            access
        } else {
            val refresh = settings.acctSecretFor(ACCOUNT, "axonRefresh")
            if (refresh.isBlank()) throw AxonAccountException("Sign in to your Axon account first.")
            authCall("refresh_token", JSONObject().put("refresh_token", refresh))
            settings.acctSecretFor(ACCOUNT, "axonAccess")
        }
    }

    /** Signs in with email and password (used once, never stored) and links this profile if it's clear which one. */
    suspend fun signIn(pid: Long, email: String, password: String) {
        withContext(Dispatchers.IO) {
            lock.withLock {
                val o = authCall("password", JSONObject().put("email", email.trim()).put("password", password))
                val id = o.optJSONObject("user")?.optString("id").orEmpty()
                val changed = id.isNotBlank() && id != userId()
                settings.setAcctStrFor(ACCOUNT, "axonUser", email.trim())
                settings.setAcctStrFor(ACCOUNT, "axonUserId", id)
                if (changed) {
                    forgetAllLinks()
                    forgetSetup()
                }
                unlockVault(password)
            }
        }
        autoLink(pid)
    }

    /** Links this profile to the account profile with the same name, or to the only one there is. */
    suspend fun autoLink(pid: Long) {
        val list = profiles()
        val mine = profileDao.all().firstOrNull { it.id == pid }?.name.orEmpty()
        val match = list.firstOrNull { it.name.equals(mine, ignoreCase = true) } ?: list.singleOrNull()
        if (match != null) linkProfile(pid, match)
    }

    /** One profile of the account as the website keeps it. [implicit]: the first profile before it has a row of its own. */
    data class AccountProfile(val id: String, val name: String, val color: Int, val kids: Boolean, val order: Int, val implicit: Boolean)

    /** The account's profiles, in their order. */
    suspend fun accountProfiles(): List<AccountProfile> = withContext(Dispatchers.IO) {
        val text = rest("GET", listOf("kind" to "eq.profile", "deleted" to "eq.false", "select" to "key,data"))
        val a = runCatching { JSONArray(text) }.getOrDefault(JSONArray())
        val out = ArrayList<AccountProfile>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val d = o.optJSONObject("data") ?: continue
            val name = d.str("name")
            if (name.isBlank()) continue
            out.add(AccountProfile(o.optString("key"), name, d.optInt("color"), d.optBoolean("kids"), d.optInt("order"), false))
        }
        if (out.none { it.id == "main" }) {
            // The first profile may have no row of its own yet; the web version names it from the email.
            val fromEmail = user().substringBefore('@').replace(Regex("[._-]+"), " ").split(' ')
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }.take(18).ifBlank { "Me" }
            out.add(AccountProfile("main", fromEmail, 0, false, -1, true))
        }
        out.sortedWith(compareBy({ it.order }, { it.name }))
    }

    /** The account's profiles, to choose from. */
    suspend fun profiles(): List<WebProfile> = accountProfiles().map { WebProfile(it.id, it.name) }

    /** Links this TV profile to an account profile; the next sync merges the two. */
    suspend fun linkProfile(pid: Long, p: WebProfile) = lock.withLock {
        if (linkedProfile(pid) == p.id) return@withLock
        settings.setAcctStrFor(pid, "axonLink", p.id)
        settings.setAcctStrFor(pid, "axonLinkName", p.name)
        resetSyncState(pid)
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        lock.withLock {
            val token = settings.acctSecretFor(ACCOUNT, "axonAccess")
            if (token.isNotBlank()) {
                runCatching {
                    val req = Request.Builder()
                        .url("$baseUrl/auth/v1/logout?scope=local")
                        .header("apikey", SUPABASE_KEY)
                        .header("Authorization", "Bearer $token")
                        .post(ByteArray(0).toRequestBody(null))
                        .build()
                    http.newCall(req).execute().close()
                }
            }
            clearSession()
            settings.setAcctStrFor(ACCOUNT, "axonUser", "")
            settings.setAcctStrFor(ACCOUNT, "axonUserId", "")
            settings.setAcctSecretFor(ACCOUNT, "axonVaultKey", "")
            settings.setAcctStrFor(ACCOUNT, "axonVaultSalt", "")
            forgetAllLinks()
            forgetSetup()
        }
    }

    // ------------------------------------------------------------------ the key vault (add-ons and keys, scrambled with the account password)

    private class SecretRow(val name: String, val salt: String, val iv: String, val ct: String)

    private fun vaultKey(): ByteArray? = settings.acctSecretFor(ACCOUNT, "axonVaultKey").takeIf { it.isNotBlank() }?.let { AxonVault.unb64(it) }

    /** Whether this TV can read and write the account's saved add-ons and keys (it can once signed in with the password). */
    fun vaultOpen(): Boolean = signedIn() && vaultKey() != null

    private fun secretRows(): List<SecretRow> {
        val t = rest("GET", listOf("kind" to "eq.secret", "deleted" to "eq.false", "select" to "key,data")).trim()
        val a = if (t.startsWith("[")) JSONArray(t) else JSONArray()
        val out = ArrayList<SecretRow>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val d = o.optJSONObject("data") ?: continue
            if (d.str("ct").isBlank() || d.str("iv").isBlank()) continue
            out.add(SecretRow(o.optString("key"), d.str("salt"), d.str("iv"), d.str("ct")))
        }
        return out
    }

    /**
     * Makes the vault key from the account password (used here and never kept; only the key made from it is, encrypted).
     * False when the account has saved keys that this password doesn't open (say the password was changed since).
     */
    private fun unlockVault(password: String): Boolean {
        settings.setAcctSecretFor(ACCOUNT, "axonVaultKey", "")
        return try {
            val rows = secretRows()
            val base = rows.firstOrNull { it.name == "torbox" && it.salt.isNotBlank() } ?: rows.firstOrNull { it.salt.isNotBlank() }
            val salt = base?.let { AxonVault.unb64(it.salt) } ?: AxonVault.newSalt()
            val key = AxonVault.deriveKey(password, salt)
            val opens = base == null || rows.any { AxonVault.open(key, it.iv, it.ct) != null }
            if (opens) {
                settings.setAcctSecretFor(ACCOUNT, "axonVaultKey", AxonVault.b64(key))
                settings.setAcctStrFor(ACCOUNT, "axonVaultSalt", AxonVault.b64(salt))
            }
            opens
        } catch (e: Exception) {
            false
        }
    }

    /** Everything in the vault that this TV can open, by name ("torbox", "addons", "tmdb", "mdblist", …). */
    suspend fun secrets(): Map<String, String> = withContext(Dispatchers.IO) {
        val key = vaultKey() ?: return@withContext emptyMap()
        secretRows().mapNotNull { r -> AxonVault.open(key, r.iv, r.ct)?.let { r.name to it } }.toMap()
    }

    /** Saves [value] under [name] in the vault (scrambled first). */
    suspend fun saveSecret(name: String, value: String) = withContext(Dispatchers.IO) {
        val key = vaultKey() ?: throw AxonAccountException("Sign in to your Axon account again to save keys to it.")
        val (iv, ct) = AxonVault.seal(key, value)
        val id = userId()
        send(
            listOf(
                JSONObject().apply {
                    if (id.isNotBlank()) put("user_id", id)
                    put("kind", "secret"); put("key", name); put("device", device()); put("deleted", false)
                    put("data", JSONObject().put("v", 1).put("salt", settings.acctStrFor(ACCOUNT, "axonVaultSalt")).put("iv", iv).put("ct", ct))
                },
            ),
        )
    }

    /** Adds or changes a profile of the account. [pin]: the PIN's digits, saved the way the website saves them (a salted hash). */
    suspend fun saveProfile(id: String, name: String, color: Int, kids: Boolean, order: Int, pin: String?) = withContext(Dispatchers.IO) {
        val data = JSONObject().put("name", name.take(18)).put("color", color).put("kids", kids).put("order", order)
        if (pin != null && pin.isNotBlank()) {
            val salt = AxonVault.b64(ByteArray(8).also { java.security.SecureRandom().nextBytes(it) })
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            data.put("pin", JSONObject().put("salt", salt).put("hash", hash).put("len", pin.length))
        } else {
            data.put("pin", JSONObject.NULL)
        }
        val uid = userId()
        send(
            listOf(
                JSONObject().apply {
                    if (uid.isNotBlank()) put("user_id", uid)
                    put("kind", "profile"); put("key", id); put("device", device()); put("deleted", false); put("data", data)
                },
            ),
        )
    }

    /** What the add-ons, keys and profiles merge remembers about the account it last agreed with. */
    private fun forgetSetup() {
        listOf("axonAddonsSeen", "axonKeysSeen", "axonProfilesSeen").forEach { settings.setAcctStrFor(ACCOUNT, it, "") }
    }

    // ------------------------------------------------------------------ talking to the table

    /** One request to the account's `sync_items` table; [params] are the query (filters, order, select). Returns the reply text. */
    private fun rest(method: String, params: List<Pair<String, String>>, body: String? = null, prefer: String? = null, retried: Boolean = false): String {
        val token = accessToken(forceRefresh = retried)
        val url = "$baseUrl/rest/v1/sync_items".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val rb = when {
            body != null -> body.toRequestBody(json)
            method == "GET" -> null
            else -> ByteArray(0).toRequestBody(null)
        }
        val req = Request.Builder()
            .url(url)
            .header("apikey", SUPABASE_KEY)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .apply { if (prefer != null) header("Prefer", prefer) }
            .method(method, rb)
            .build()
        val (code, text) = try {
            http.newCall(req).execute().use { r -> r.code to r.body?.string().orEmpty() }
        } catch (e: Exception) {
            throw AxonAccountException("Couldn't reach your Axon account. Changes will be sent when it's back.")
        }
        if (code == 401 && !retried) return rest(method, params, body, prefer, retried = true)
        if (code !in 200..299) {
            throw AxonAccountException(
                when {
                    // (The sign-in was just renewed for this retry, so it isn't ended by one refused request.)
                    code == 401 -> "Your Axon account refused a request (401). Axon will try again."
                    code == 429 -> "Your Axon account is busy. Axon will try again shortly."
                    code >= 500 -> "Your Axon account's server had a problem ($code). Axon will try again."
                    else -> "Your Axon account refused a sync request ($code)."
                },
            )
        }
        return text
    }

    private fun rowKey(web: String, key: String) = if (web == "main") key else "$web|$key"
    private fun plainKey(key: String) = if (key.contains('|')) key.substringAfter('|') else key
    private fun profileFilter(web: String): Pair<String, String> =
        if (web == "main") "key" to "not.like.*|*" else "key" to "like.$web|*"

    /** Rows of progress and library for [web] (a page of them): everything newer than [since], or the current ones when [since] is null. */
    private fun rows(web: String, since: Long?, offset: Int): JSONArray {
        val params = ArrayList<Pair<String, String>>()
        params.add("kind" to "in.(progress,library)")
        params.add(profileFilter(web))
        if (since != null) params.add("rev" to "gt.$since") else params.add("deleted" to "eq.false")
        params.add("select" to "kind,key,data,deleted,device,rev,updated_at")
        params.add("order" to "rev.asc")
        params.add("limit" to "$PAGE")
        if (offset > 0) params.add("offset" to "$offset")
        val t = rest("GET", params).trim()
        return if (t.startsWith("[")) JSONArray(t) else JSONArray()
    }

    /** The newest change number the account has given out. */
    private fun maxRev(): Long {
        val t = rest("GET", listOf("select" to "rev", "order" to "rev.desc", "limit" to "1")).trim()
        val a = if (t.startsWith("[")) JSONArray(t) else JSONArray()
        return a.optJSONObject(0)?.optLong("rev") ?: 0
    }

    private fun send(rows: List<JSONObject>) {
        rows.chunked(PUSH_CHUNK).forEach {
            rest("POST", listOf("on_conflict" to "user_id,kind,key"), JSONArray(it).toString(), "resolution=merge-duplicates,return=minimal")
        }
    }

    /**
     * Saves this profile's Home layout (its rows in order, which are switched on, and its Top 10 charts) to the account,
     * so the website and the Mac app show the same Home. Only sent when it differs from what was sent last time.
     */
    suspend fun pushLayout(pid: Long, layoutJson: String) = withContext(Dispatchers.IO) {
        if (!signedIn()) return@withContext
        val web = linkedProfile(pid)
        if (web.isBlank()) return@withContext
        val stamp = layoutJson.length.toString() + ":" + layoutJson.hashCode()
        if (settings.acctStrFor(pid, "axonLayoutSent") == stamp) return@withContext
        val row = JSONObject().apply {
            val id = userId()
            if (id.isNotBlank()) put("user_id", id)
            put("kind", "setting"); put("key", rowKey(web, "homeLayout")); put("device", device()); put("deleted", false)
            put("data", JSONObject().put("value", JSONObject(layoutJson)))
        }
        send(listOf(row))
        settings.setAcctStrFor(pid, "axonLayoutSent", stamp)
    }

    private fun markDeleted(kind: String, web: String, keys: List<String>) {
        keys.chunked(40).forEach { chunk ->
            val list = chunk.joinToString(",") { "\"" + rowKey(web, it).replace("\"", "") + "\"" }
            rest(
                "PATCH",
                listOf("kind" to "eq.$kind", "key" to "in.($list)"),
                JSONObject().put("deleted", true).put("device", device()).toString(),
                "return=minimal",
            )
        }
    }

    // ------------------------------------------------------------------ ids

    private data class Ids(val metaId: String, val type: String, val videoId: String, val season: Int?, val episode: Int?)

    /** This TV's ids to the account's; null for anything that isn't an IMDb film or episode. */
    private fun idsOf(metaId: String, type: String, videoId: String): Ids? {
        if (!metaId.startsWith("tt") || videoId.startsWith("catchup:")) return null
        if (type == "movie") return Ids(metaId, "movie", metaId, null, null)
        if (type != "series") return null
        val parts = videoId.split(':')
        if (parts.size < 3 || parts[0] != metaId) return null
        val s = parts[parts.size - 2].toIntOrNull() ?: return null
        val e = parts.last().toIntOrNull() ?: return null
        return Ids(metaId, "series", "$metaId:$s:$e", s, e)
    }

    /** Text of a field; "" when it's missing or null (Android's optString gives "null" for a JSON null). */
    private fun JSONObject.str(name: String): String = if (isNull(name)) "" else optString(name)

    private fun episodeLabel(ids: Ids) = if (ids.season != null && ids.episode != null) "S${ids.season} E${ids.episode}" else null

    // ------------------------------------------------------------------ outgoing queue

    private fun readQueue(pid: Long): JSONObject =
        runCatching { JSONObject(settings.acctStrFor(pid, "axonQueue").ifBlank { "{}" }) }.getOrDefault(JSONObject())

    private fun enqueue(pid: Long, id: String, op: JSONObject) {
        if (!ready(pid)) return
        synchronized(queueLock) {
            val q = readQueue(pid)
            q.put(id, op.put("t", System.nanoTime()))
            settings.setAcctStrFor(pid, "axonQueue", q.toString())
        }
    }

    /** Where you got to in a film or episode. */
    fun queueProgress(pid: Long, metaId: String, type: String, videoId: String, position: Long, duration: Long, at: Long) {
        val ids = idsOf(metaId, type, videoId) ?: return
        if (duration <= 0) return
        enqueue(pid, "p:${ids.videoId}", JSONObject().put("op", "progress").put("metaId", ids.metaId).put("type", ids.type).put("videoId", ids.videoId).put("pos", position).put("dur", duration).put("at", at))
    }

    /** Removed from Continue watching: the title's unfinished progress goes from the account too. */
    suspend fun queueContinueRemoval(pid: Long, metaId: String) {
        dao.progressOfMeta(pid, metaId).filter { !it.watched && it.percent?.let { p -> p >= 0 } != false }.forEach { w ->
            val ids = idsOf(w.metaId, w.type, w.videoId) ?: return@forEach
            enqueue(pid, "p:${ids.videoId}", JSONObject().put("op", "progressDelete").put("videoId", ids.videoId))
        }
    }

    /** Marked (or unmarked) as watched by hand. [videoId] is the film id or "show:season:episode". */
    fun queueWatched(pid: Long, metaId: String, type: String, videoId: String, title: String, watched: Boolean) {
        val ids = idsOf(metaId, type, videoId) ?: return
        val op = if (watched) {
            JSONObject().put("op", "watched").put("metaId", ids.metaId).put("type", ids.type).put("videoId", ids.videoId).put("title", title).put("at", System.currentTimeMillis())
        } else {
            JSONObject().put("op", "progressDelete").put("videoId", ids.videoId)
        }
        enqueue(pid, "p:${ids.videoId}", op)
    }

    fun queueLibrary(pid: Long, metaId: String, type: String, name: String, poster: String?, inLibrary: Boolean) {
        if (!metaId.startsWith("tt") || (type != "movie" && type != "series")) return
        val op = if (inLibrary) {
            JSONObject().put("op", "libraryAdd").put("metaId", metaId).put("type", type).put("name", name).put("poster", poster ?: "").put("at", System.currentTimeMillis())
        } else {
            JSONObject().put("op", "libraryDelete").put("metaId", metaId)
        }
        enqueue(pid, "l:$metaId", op)
    }

    /** The account's row for a film or episode this TV has. [local] supplies the title and pictures. */
    private fun progressRow(web: String, ids: Ids, local: WatchProgress?, title: String, pos: Long, dur: Long, watched: Boolean, at: Long): JSONObject {
        val data = JSONObject()
            .put("type", ids.type).put("metaId", ids.metaId).put("aid", JSONObject.NULL)
            .put("name", local?.name?.takeIf { it.isNotBlank() } ?: title.ifBlank { ids.metaId })
            .put("poster", local?.poster ?: "").put("background", local?.background ?: "")
            .put("season", ids.season ?: JSONObject.NULL).put("episode", ids.episode ?: JSONObject.NULL)
            .put("videoId", JSONObject.NULL).put("epName", "")
            .put("pos", pos / 1000).put("dur", dur / 1000).put("release", "").put("watched", watched).put("lw", at)
        return JSONObject().apply {
            val id = userId()
            if (id.isNotBlank()) put("user_id", id)
            put("kind", "progress"); put("key", rowKey(web, ids.videoId)); put("device", device()); put("deleted", false); put("data", data)
        }
    }

    private fun libraryRow(web: String, metaId: String, type: String, name: String, poster: String?, at: Long): JSONObject {
        val data = JSONObject().put("type", type).put("name", name).put("poster", poster ?: "").put("background", "").put("aid", JSONObject.NULL).put("lw", at)
        return JSONObject().apply {
            val id = userId()
            if (id.isNotBlank()) put("user_id", id)
            put("kind", "library"); put("key", rowKey(web, metaId)); put("device", device()); put("deleted", false); put("data", data)
        }
    }

    /** Sends queued changes. Anything that fails stays queued for next time. Returns how many went. */
    suspend fun flush(pid: Long): Int = withContext(Dispatchers.IO) { lock.withLock { flushLocked(pid) } }

    private suspend fun flushLocked(pid: Long): Int {
        val web = linkedProfile(pid)
        if (!signedIn() || web.isBlank()) return 0
        val snapshot = synchronized(queueLock) { readQueue(pid) }
        if (snapshot.length() == 0) return 0
        val out = ArrayList<JSONObject>()
        val progressDeletes = ArrayList<String>()
        val libraryDeletes = ArrayList<String>()
        for (k in snapshot.keys().asSequence().toList()) {
            val o = snapshot.optJSONObject(k) ?: continue
            when (o.optString("op")) {
                "progress" -> {
                    val ids = idsOf(o.optString("metaId"), o.optString("type"), o.optString("videoId")) ?: continue
                    val local = dao.progress(pid, ids.videoId) ?: continue // no row to take the title from: nothing worth sending
                    val pos = o.optLong("pos")
                    val dur = o.optLong("dur")
                    out.add(progressRow(web, ids, local, local.name, pos, dur, local.watched || (dur > 0 && pos >= dur * WATCHED_AT), o.optLong("at")))
                }
                "watched" -> {
                    val ids = idsOf(o.optString("metaId"), o.optString("type"), o.optString("videoId")) ?: continue
                    val local = dao.progress(pid, ids.videoId)
                    val dur = local?.duration?.takeIf { it > 0 } ?: if (ids.type == "series") 2_700_000L else 5_400_000L
                    out.add(progressRow(web, ids, local, o.optString("title"), dur, dur, true, o.optLong("at")))
                }
                "progressDelete" -> progressDeletes.add(o.optString("videoId"))
                "libraryAdd" -> out.add(libraryRow(web, o.optString("metaId"), o.optString("type"), o.optString("name").ifBlank { o.optString("metaId") }, o.optString("poster").takeIf { it.startsWith("http") }, o.optLong("at")))
                "libraryDelete" -> libraryDeletes.add(o.optString("metaId"))
            }
        }
        if (out.isNotEmpty()) send(out)
        if (progressDeletes.isNotEmpty()) markDeleted("progress", web, progressDeletes)
        if (libraryDeletes.isNotEmpty()) markDeleted("library", web, libraryDeletes)
        // Drop only what was sent and hasn't changed since.
        synchronized(queueLock) {
            val q = readQueue(pid)
            snapshot.keys().asSequence().toList().forEach { k ->
                val sent = snapshot.optJSONObject(k)?.optLong("t")
                if (q.optJSONObject(k)?.optLong("t") == sent) q.remove(k)
            }
            settings.setAcctStrFor(pid, "axonQueue", q.toString())
        }
        return snapshot.length()
    }

    // ------------------------------------------------------------------ sync

    private class Counter {
        var progress = 0
        var watched = 0
        var library = 0
        var removed = 0
    }

    /** Starts over: everything comes down from the account again (and what this TV has goes up, newest wins). */
    suspend fun pullAgain(pid: Long): Summary {
        // Only the "where we got to" markers; changes still waiting to go up are kept.
        lock.withLock { listOf("axonRev", "axonSeeded").forEach { settings.setAcctLongFor(pid, it, 0) } }
        return sync(pid)
    }

    /** Sends queued changes, then brings the account's in (a full merge the first time). */
    suspend fun sync(pid: Long): Summary = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!signedIn()) throw AxonAccountException("Sign in to your Axon account first.")
            val web = linkedProfile(pid)
            if (web.isBlank()) throw AxonAccountException("Choose which Axon account profile to sync with.")
            val counter = Counter()
            val sent = if (settings.acctLongFor(pid, "axonSeeded") == 0L) {
                firstMerge(pid, web, counter)
            } else {
                val s = flushLocked(pid)
                pullDeltas(pid, web, counter)
                s
            }
            settings.setAcctLongFor(pid, "axonLastSync", System.currentTimeMillis())
            Summary(counter.progress, counter.watched, counter.library, counter.removed, sent)
        }
    }

    private suspend fun firstMerge(pid: Long, web: String, c: Counter): Int {
        // The change number first, so nothing that changes during the snapshot is missed.
        val cursor = maxRev()
        val remoteAt = HashMap<String, Long>() // "kind:key" -> when, for what the account already has
        var offset = 0
        while (true) {
            val a = rows(web, null, offset)
            for (i in 0 until a.length()) {
                val row = a.optJSONObject(i) ?: continue
                val at = rowTime(row)
                remoteAt[row.optString("kind") + ":" + plainKey(row.optString("key"))] = at
                applyRow(pid, row, c)
            }
            if (a.length() < PAGE) break
            offset += PAGE
        }

        // Then what only this TV has, or has newer.
        val out = ArrayList<JSONObject>()
        for (w in dao.allProgress(pid)) {
            val ids = idsOf(w.metaId, w.type, w.videoId) ?: continue
            if (w.percent?.let { it < 0 } == true) continue // an "up next" placeholder, not something watched
            val inProgress = !w.watched && w.duration > 0 && w.position > 30_000 && !w.hidden
            if (!w.watched && !inProgress) continue
            val had = remoteAt["progress:${ids.videoId}"]
            if (had != null && had >= w.updatedAt) continue
            val dur = w.duration.takeIf { it > 0 } ?: if (ids.type == "series") 2_700_000L else 5_400_000L
            out.add(progressRow(web, ids, w, w.name, if (w.watched) dur else w.position, dur, w.watched, w.updatedAt))
        }
        for (l in dao.allLibrary(pid)) {
            if (!l.metaId.startsWith("tt") || (l.type != "movie" && l.type != "series")) continue
            if (remoteAt.containsKey("library:${l.metaId}")) continue
            out.add(libraryRow(web, l.metaId, l.type, l.name, l.poster?.takeIf { it.startsWith("http") }, l.addedAt))
        }
        if (out.isNotEmpty()) send(out)
        // Anything queued before the merge is covered by it.
        synchronized(queueLock) { settings.setAcctStrFor(pid, "axonQueue", "") }
        settings.setAcctLongFor(pid, "axonRev", cursor)
        settings.setAcctLongFor(pid, "axonSeeded", 1)
        return out.size
    }

    private suspend fun pullDeltas(pid: Long, web: String, c: Counter) {
        var cursor = settings.acctLongFor(pid, "axonRev")
        while (true) {
            val a = rows(web, cursor, 0)
            for (i in 0 until a.length()) {
                val row = a.optJSONObject(i) ?: continue
                if (row.optString("device") != device()) applyRow(pid, row, c) // what this TV sent itself needs nothing done
                cursor = maxOf(cursor, row.optLong("rev"))
            }
            settings.setAcctLongFor(pid, "axonRev", cursor)
            if (a.length() < PAGE) break
        }
    }

    // ------------------------------------------------------------------ applying the account's rows to this TV

    /** When a row was last changed: the time the account stamped it, or the watching time it carries. */
    private fun rowTime(row: JSONObject): Long {
        val stamped = parseIso(row.optString("updated_at"))
        if (row.optBoolean("deleted")) return stamped
        return row.optJSONObject("data")?.optLong("lw")?.takeIf { it > 0 } ?: stamped
    }

    private suspend fun applyRow(pid: Long, row: JSONObject, c: Counter) {
        val key = plainKey(row.optString("key"))
        val deleted = row.optBoolean("deleted")
        val data = row.optJSONObject("data")
        val at = rowTime(row)
        when (row.optString("kind")) {
            "progress" -> if (deleted || data == null) removeProgress(pid, key, at, c) else applyProgress(pid, key, data, at, c)
            "library" -> if (deleted || data == null) removeLibrary(pid, key, at, c) else applyLibrary(pid, key, data, at, c)
        }
    }

    /** Newest wins: the account's progress replaces this TV's only if it's more recent. */
    private suspend fun applyProgress(pid: Long, key: String, d: JSONObject, at: Long, c: Counter) {
        if (d.str("aid").isNotBlank()) return // an add-on's own id, not an IMDb title
        val ids = idsOf(d.str("metaId"), d.str("type"), key) ?: return
        val dur = d.optLong("dur") * 1000
        val watched = d.optBoolean("watched")
        val pos = if (watched && dur > 0) dur else d.optLong("pos") * 1000
        val local = dao.progress(pid, ids.videoId)
        if (local != null && local.updatedAt >= at) return
        val sibling = local ?: dao.progressOfMeta(pid, ids.metaId).maxByOrNull { it.updatedAt }
        dao.saveProgress(
            WatchProgress(
                id = local?.id ?: 0,
                profileId = pid,
                videoId = ids.videoId,
                metaId = ids.metaId,
                type = ids.type,
                name = d.str("name").ifBlank { sibling?.name ?: ids.metaId },
                episodeLabel = episodeLabel(ids),
                poster = d.str("poster").takeIf { it.startsWith("http") } ?: sibling?.poster,
                background = d.str("background").takeIf { it.startsWith("http") } ?: local?.background ?: sibling?.background,
                position = pos,
                duration = dur,
                watched = watched,
                hidden = false,
                updatedAt = at,
                percent = if (watched) 100.0 else if (dur > 0) pos * 100.0 / dur else null,
            ),
        )
        if (watched) c.watched++ else c.progress++
    }

    /** Removed from the account (unmarked, or taken out of Continue watching there): removed here too, unless this TV has newer progress. */
    private suspend fun removeProgress(pid: Long, key: String, at: Long, c: Counter) {
        val local = dao.progress(pid, key) ?: return
        if (local.updatedAt > at + 1_000) return
        dao.deleteProgressRow(local.id)
        c.removed++
    }

    private suspend fun applyLibrary(pid: Long, key: String, d: JSONObject, at: Long, c: Counter) {
        val type = d.str("type")
        if (!key.startsWith("tt") || (type != "movie" && type != "series")) return
        if (d.str("aid").isNotBlank()) return
        if (dao.libraryIds(pid).contains(key)) return
        dao.addToLibraryList(
            listOf(
                LibraryItem(
                    profileId = pid,
                    metaId = key,
                    type = type,
                    name = d.str("name").ifBlank { key },
                    poster = d.str("poster").takeIf { it.startsWith("http") },
                    addedAt = at.takeIf { it > 0 } ?: System.currentTimeMillis(),
                ),
            ),
        )
        c.library++
    }

    private suspend fun removeLibrary(pid: Long, key: String, at: Long, c: Counter) {
        val local = dao.allLibrary(pid).firstOrNull { it.metaId == key } ?: return
        if (local.addedAt > at + 1_000) return // added here after it was removed there
        dao.removeFromLibrary(pid, key)
        c.removed++
    }
}
