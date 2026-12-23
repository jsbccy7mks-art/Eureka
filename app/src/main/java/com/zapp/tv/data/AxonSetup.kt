package com.zapp.tv.data

import com.zapp.tv.addons.InstalledAddon
import com.zapp.tv.addons.MediaRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * "One sign-in": with the Axon account signed in, what you've set up on the TV (add-ons, your TorBox, TMDB and
 * MDBList keys, profiles) is the same as on the website and the Mac app, and the other way round.
 *
 * - Add-ons and keys live in the account's key vault (see [AxonVault]), scrambled under the account password, which is
 *   why signing in needs the password once. Add-ons are merged by their address with what both sides saw last time, so
 *   one removed on a screen goes from the others too, and one added anywhere turns up everywhere.
 * - A key that differs on the two sides: whichever changed since they last agreed wins; if both did, this TV's does.
 * - Profiles match by name. A TV profile the account doesn't have is added to the account (with its PIN), and a profile only
 *   the account has is added to the TV (without a PIN: the account only keeps a scrambled copy of it). Deleting a
 *   profile isn't carried across, and nothing else about a profile (its colour, its rows) is kept in step afterwards.
 */
class AxonSetup(
    private val account: AxonAccount,
    private val repo: MediaRepository,
    private val profiles: ProfileStore,
    private val settings: Settings,
) {
    data class Summary(
        val addonsIn: Int = 0,
        val addonsOut: Int = 0,
        val addonsGone: Int = 0,
        val keysIn: Int = 0,
        val keysOut: Int = 0,
        val profilesIn: Int = 0,
        val profilesOut: Int = 0,
        /** Why add-ons and keys weren't looked at (they need the account password once). */
        val note: String? = null,
    ) {
        val changes: Int get() = addonsIn + addonsOut + addonsGone + keysIn + keysOut + profilesIn + profilesOut

        /** "2 add-ons here, 1 key sent": a few words for the sync status. */
        fun words(): List<String> = buildList {
            if (addonsIn > 0) add("$addonsIn ${if (addonsIn == 1) "add-on" else "add-ons"} added here")
            if (addonsOut > 0) add("$addonsOut ${if (addonsOut == 1) "add-on" else "add-ons"} sent to your account")
            if (addonsGone > 0) add("$addonsGone ${if (addonsGone == 1) "add-on" else "add-ons"} removed")
            if (keysIn > 0) add("$keysIn ${if (keysIn == 1) "key" else "keys"} brought here")
            if (keysOut > 0) add("$keysOut ${if (keysOut == 1) "key" else "keys"} sent to your account")
            if (profilesIn > 0) add("$profilesIn ${if (profilesIn == 1) "profile" else "profiles"} added here")
            if (profilesOut > 0) add("$profilesOut ${if (profilesOut == 1) "profile" else "profiles"} sent to your account")
        }
    }

    private val lock = Mutex()

    suspend fun sync(): Summary = lock.withLock {
        if (!account.signedIn()) return@withLock Summary()
        var s = Summary()
        // Profiles don't need the vault.
        s = syncProfiles(s)
        if (!account.vaultOpen()) {
            return@withLock s.copy(note = "To bring add-ons and keys across, sign out of your Axon account and sign in again here.")
        }
        val secrets = account.secrets()
        s = syncKeys(secrets, s)
        s = syncAddons(secrets["addons"], s)
        sendPosters(secrets["posters"])
        s
    }

    // ------------------------------------------------------------------ keys

    private fun sha(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun readObject(key: String): JSONObject = runCatching { JSONObject(settings.acctStrFor(1L, key).ifBlank { "{}" }) }.getOrDefault(JSONObject())

    private fun readSet(key: String): Set<String> = runCatching {
        val a = JSONArray(settings.acctStrFor(1L, key).ifBlank { "[]" })
        (0 until a.length()).map { a.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    private fun writeSet(key: String, set: Collection<String>) = settings.setAcctStrFor(1L, key, JSONArray(set.toList()).toString())

    private suspend fun syncKeys(secrets: Map<String, String>, from: Summary): Summary {
        var keysIn = from.keysIn
        var keysOut = from.keysOut
        val seen = readObject("axonKeysSeen")
        // (this TV's name for the key, the account's name for it)
        for ((tv, web) in listOf("tbKey" to "torbox", "tmdbKey" to "tmdb", "mdblistKey" to "mdblist")) {
            val local = settings.secret(tv).trim()
            val remote = secrets[web].orEmpty().trim()
            val last = seen.optString(web)
            val agreed = when {
                local == remote -> local
                // Taken off this TV after the two agreed: leave the account's alone (and don't bring it back).
                local.isBlank() && last.isNotBlank() && last == sha(remote) -> remote
                local.isBlank() -> {
                    settings.setSecret(tv, remote)
                    keysIn++
                    remote
                }
                remote.isBlank() -> {
                    account.saveSecret(web, local)
                    keysOut++
                    local
                }
                // Changed in the account since they agreed.
                last.isNotBlank() && last == sha(local) -> {
                    settings.setSecret(tv, remote)
                    keysIn++
                    remote
                }
                // Changed on this TV, or both changed (this TV's wins).
                else -> {
                    account.saveSecret(web, local)
                    keysOut++
                    local
                }
            }
            seen.put(web, if (agreed.isBlank()) "" else sha(agreed))
        }
        settings.setAcctStrFor(1L, "axonKeysSeen", seen.toString())
        return from.copy(keysIn = keysIn, keysOut = keysOut)
    }

    // ------------------------------------------------------------------ posters

    /**
     * Where this TV's posters come from, for the Mac app and the website to use the same. One way (they never change the
     * TV's), and in the vault, as some poster links have a key in them. Sent when it's changed on this TV, so two TVs with
     * different posters don't keep replacing each other's.
     */
    private suspend fun sendPosters(remote: String?) {
        val now = JSONObject().put("link", settings.posterPattern).put("on", settings.posterPatternOn).put("clean", settings.cleanPosters).toString()
        val stamp = sha(now)
        if (remote != null && settings.acctStrFor(1L, "axonPostersSent") == stamp) return
        if (now != remote) account.saveSecret("posters", now)
        settings.setAcctStrFor(1L, "axonPostersSent", stamp)
    }

    /** The posters were just changed on this TV: sent now rather than with the next sync. */
    suspend fun postersChanged() = lock.withLock {
        if (account.signedIn() && account.vaultOpen()) sendPosters(account.secrets()["posters"])
    }

    // ------------------------------------------------------------------ add-ons

    /** An add-on's address without its manifest.json and anything after it: how the account tells add-ons apart. */
    fun baseOf(url: String): String {
        var s = url.trim()
        if (s.startsWith("stremio://", ignoreCase = true)) s = "https://" + s.substring("stremio://".length)
        s = s.substringBefore('#')
        s = s.replace(Regex("/manifest\\.json.*$", RegexOption.IGNORE_CASE), "")
        return s.trimEnd('/')
    }

    private class Local(val id: Long, val base: String, val enabled: Boolean, val installed: InstalledAddon)

    private fun looksAdult(a: InstalledAddon): Boolean = isAdultAddon(a)

    /** An add-on as the account keeps it. */
    private fun entryFor(l: Local): JSONObject {
        val m = l.installed.manifest
        val adult = looksAdult(l.installed)
        return JSONObject()
            .put("name", m.name.ifBlank { "Add-on" })
            .put("base", l.base)
            .put("host", runCatching { java.net.URI(l.base).host }.getOrNull().orEmpty())
            .put("hasStreams", m.resources.any { it.name == "stream" })
            .put("hasCatalogs", m.resources.any { it.name == "catalog" } && m.catalogs.isNotEmpty())
            .put("adult", adult)
            // Adult catalogues start hidden for every profile until switched on in the account's settings.
            .put("catalogsFor", if (adult) JSONArray() else "all")
    }

    private suspend fun syncAddons(saved: String?, from: Summary): Summary {
        val locals = repo.installedAddons().mapNotNull { a ->
            val base = baseOf(Secrets.decrypt(a.addon.manifestUrl).orEmpty())
            if (base.isBlank() || base.contains("cinemeta.strem.io")) null else Local(a.addon.id, base, a.addon.enabled, a)
        }
        val remote = ArrayList<JSONObject>()
        runCatching {
            val a = JSONArray(saved?.ifBlank { "[]" } ?: "[]")
            for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { it.optString("base").isNotBlank() }?.let { remote.add(it) }
        }
        val present = locals.map { it.base }.toSet()
        val remoteBases = remote.map { it.getString("base") }
        val remoteSet = remoteBases.toSet()
        val seen = readSet("axonAddonsSeen")

        val toInstall = remoteBases.filter { it !in present && it !in seen }
        // Only when the account's list could be read: a list that can't be opened must not look like "everything was removed".
        val toRemoveHere = if (saved == null) emptyList() else locals.filter { it.base in seen && it.base !in remoteSet }
        val toPush = locals.filter { it.enabled && it.base !in remoteSet && it.base !in seen }
        val removedHere = seen.filter { it in remoteSet && it !in present }.toSet()

        // The account's list: without what was taken off this TV, with what is new here.
        val nextRemote = remote.filter { it.getString("base") !in removedHere } + toPush.map { entryFor(it) }
        val remoteChanged = removedHere.isNotEmpty() || toPush.isNotEmpty()
        if (remoteChanged) account.saveSecret("addons", JSONArray(nextRemote).toString())

        var added = 0
        for (base in toInstall) {
            try {
                repo.addAddon("$base/manifest.json")
                added++
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Needs setting up first, or can't be reached just now: tried again next time.
            }
        }
        var gone = 0
        for (l in toRemoveHere) {
            repo.removeAddon(l.id)
            gone++
        }

        // What both sides now have is what they agree on.
        val nowHere = repo.installedAddons().map { baseOf(Secrets.decrypt(it.addon.manifestUrl).orEmpty()) }.toSet()
        val agreed = nextRemote.map { it.getString("base") }.filter { it in nowHere }
        writeSet("axonAddonsSeen", agreed)
        return from.copy(addonsIn = from.addonsIn + added, addonsOut = from.addonsOut + toPush.size, addonsGone = from.addonsGone + gone + removedHere.size)
    }

    // ------------------------------------------------------------------ profiles

    private suspend fun syncProfiles(from: Summary): Summary {
        val web = account.accountProfiles()
        val tv = profiles.list()
        val seen = readSet("axonProfilesSeen").toMutableSet()
        val linked = tv.map { account.linkedProfile(it.id) }.filter { it.isNotBlank() }.toMutableSet()
        var inCount = from.profilesIn
        var outCount = from.profilesOut

        for ((index, p) in tv.withIndex()) {
            if (account.linkedProfile(p.id).isNotBlank()) continue
            val sameName = web.firstOrNull { it.id !in linked && it.name.trim().equals(p.name.trim(), ignoreCase = true) }
            // The account's first profile, while it's still the one made from the email address, is the first profile here.
            val firstMain = if (index == 0) web.firstOrNull { it.implicit && it.id !in linked } else null
            val match = sameName ?: firstMain
            if (match != null) {
                account.linkProfile(p.id, AxonAccount.WebProfile(match.id, match.name))
                linked += match.id
                seen += match.id
                continue
            }
            val id = "r" + System.currentTimeMillis().toString(36) + p.id
            val pin = p.pin?.let { Secrets.decrypt(it) }?.takeIf { it.length in 4..6 }
            account.saveProfile(id, p.name, p.color, p.kids, order = web.size + outCount, pin = pin)
            account.linkProfile(p.id, AxonAccount.WebProfile(id, p.name))
            linked += id
            seen += id
            outCount++
        }

        for (w in web) {
            if (w.implicit || w.id in linked || w.id in seen) continue
            val id = profiles.add(w.name.take(18), w.color, w.kids, 0)
            if (w.kids) settings.setKidsLimit(id, 1)
            account.linkProfile(id, AxonAccount.WebProfile(w.id, w.name))
            linked += w.id
            seen += w.id
            inCount++
        }
        writeSet("axonProfilesSeen", seen)
        return from.copy(profilesIn = inCount, profilesOut = outCount)
    }
}

private val adultWords = Regex("\\b(porn\\w*|adult|nsfw|xxx|18\\+)", RegexOption.IGNORE_CASE)

/** An add-on whose titles are kept private on the website and the Mac app. */
internal fun isAdultAddon(a: InstalledAddon): Boolean {
    val raw = runCatching { JSONObject(a.addon.manifestJson) }.getOrNull()
    if (raw?.optJSONObject("behaviorHints")?.optBoolean("adult") == true) return true
    return adultWords.containsMatchIn("${a.manifest.name} ${a.manifest.description.orEmpty()} ${a.manifest.id}")
}
