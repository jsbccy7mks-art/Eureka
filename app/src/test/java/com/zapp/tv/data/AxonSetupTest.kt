package com.zapp.tv.data

import androidx.room.Room
import com.zapp.tv.addons.MediaRepository
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.security.MessageDigest

/**
 * "One sign-in": the key vault matches the website's, and add-ons, keys and profiles come and go both ways
 * (the account's table and the add-ons' manifests are faked).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AxonSetupTest {

    private val password = "correct horse battery"
    private val salt = ByteArray(16) { it.toByte() }

    /** Answers add-on manifest requests; everything else goes on to the account's fake server. */
    private class Manifests : Interceptor {
        val byUrl = HashMap<String, JSONObject>()
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val m = byUrl[req.url.toString()] ?: return chain.proceed(req)
            return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("ok")
                .body(m.toString().toResponseBody("application/json".toMediaType())).build()
        }

        fun add(base: String, id: String, name: String) {
            byUrl["$base/manifest.json"] = JSONObject().put("id", id).put("name", name).put("version", "1.0.0")
                .put("resources", JSONArray().put("stream")).put("types", JSONArray().put("movie")).put("catalogs", JSONArray())
        }
    }

    private inner class Env {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val settings = Settings(app)
        val server = AxonAccountTest.FakeAccount()
        val manifests = Manifests()
        val http = OkHttpClient.Builder().addInterceptor(manifests).addInterceptor(server).build()
        val axon = AxonAccount(db, http, settings, "https://fake.invalid")
        val repo = MediaRepository(db, http, settings, app.cacheDir)
        val store = ProfileStore(db.profileDao(), settings)
        val setup = AxonSetup(axon, repo, store, settings)
        var pid = 0L
        val key: ByteArray by lazy { AxonVault.deriveKey(password, salt) }

        init {
            runBlocking { pid = db.profileDao().insert(Profile(name = "Sam", color = 0, kids = false, pin = null, sortOrder = 0, createdAt = 1)) }
        }

        /** What the website writes when you save a key or your add-ons. */
        fun web(name: String, value: String) {
            val (iv, ct) = AxonVault.seal(key, value)
            server.put("secret", name, JSONObject().put("v", 1).put("salt", AxonVault.b64(salt)).put("iv", iv).put("ct", ct))
        }

        private val keys = HashMap<String, ByteArray>()

        /** What the website would read from the row: it makes the key from the password and the salt the row carries. */
        fun webValue(name: String): String? {
            val d = server.row("secret", name)?.takeIf { !it.getBoolean("deleted") }?.getJSONObject("data") ?: return null
            val k = keys.getOrPut(d.getString("salt")) { AxonVault.deriveKey(password, AxonVault.unb64(d.getString("salt"))) }
            return AxonVault.open(k, d.getString("iv"), d.getString("ct"))
        }

        fun webAddons(): List<JSONObject> {
            val a = JSONArray(webValue("addons") ?: "[]")
            return (0 until a.length()).map { a.getJSONObject(it) }
        }

        fun signIn() = runBlocking { axon.signIn(pid, "sam@example.com", password) }

        fun sync() = runBlocking { setup.sync() }

        fun installed() = runBlocking { repo.installedAddons() }

        fun bases() = installed().map { it.base }.sorted()
    }

    @Test
    fun theKeyIsMadeTheWayTheWebsiteMakesIt() {
        // Expected values from Python's hashlib.pbkdf2_hmac and Node's crypto (the same maths as the browser's).
        val key = AxonVault.deriveKey(password, salt)
        assertEquals("55MlNbnzprxCq9RLS2zUgpt0TrxBIFl4cBxMrnJUUkk=", AxonVault.b64(key))
        assertEquals("tb-key-1234567890", AxonVault.open(key, "AQIDBAUGBwgJCgsM", "dn/DxN/WZmBMFS/SWZ2oF/pqJzhOVHeTalFLdZ0ZrVan"))
        assertEquals("AAECAwQFBgcICQoLDA0ODw==", AxonVault.b64(salt))
        assertArrayEquals(salt, AxonVault.unb64("AAECAwQFBgcICQoLDA0ODw=="))
    }

    @Test
    fun theAddonsListFromTheWebsiteOpens() {
        val key = AxonVault.deriveKey(password, salt)
        val text = AxonVault.open(
            key,
            "DAsKCQgHBgUEAwIB",
            "YeGUueePM18P6hwZTXh+AMkCivOr+zcsVpkg/JdqigpOt3cxoQApxEX0Ul1ET3i4A8ofr1JArBUhgldjrDEj2bqTtNo2XBTX+UJCW8CdFckwDqBGXyai+Qm7c5redAwEDh6SfmDk0zf0/NWD0Ux5ZetW1RI4QjlzWDs/EXT0YXCcmsc1RdzNkogr0OJkxDcxEai3CjIfMlWDhjDtOMZAA3GKaqcGniUS2ggK91bterbIiqbYl1eQi4c4NVVwNAo=",
        )
        assertNotNull(text)
        assertEquals("https://torrentio.strem.fun/realdebrid=abc", JSONArray(text).getJSONObject(0).getString("base"))
    }

    @Test
    fun sealedTextOpensOnlyWithTheRightKey() {
        val key = AxonVault.deriveKey(password, salt, 1000)
        val other = AxonVault.deriveKey("another password", salt, 1000)
        val (iv, ct) = AxonVault.seal(key, "héllo ✓")
        assertEquals("héllo ✓", AxonVault.open(key, iv, ct))
        assertNull(AxonVault.open(other, iv, ct))
        val (iv2, _) = AxonVault.seal(key, "héllo ✓")
        assertTrue("every seal uses a new iv", iv != iv2)
    }

    @Test
    fun signingInOpensTheVaultWithThePassword() = runBlocking {
        val t = Env()
        t.web("torbox", "tb-key-1234567890")
        t.signIn()
        assertTrue(t.axon.vaultOpen())
        assertEquals("tb-key-1234567890", t.axon.secrets()["torbox"])
    }

    @Test
    fun aPasswordThatDoesNotOpenTheSavedKeysLeavesTheVaultShut() = runBlocking {
        val t = Env()
        t.web("torbox", "tb-key-1234567890")
        t.axon.signIn(t.pid, "sam@example.com", "a different password")
        assertTrue(t.axon.signedIn())
        assertFalse(t.axon.vaultOpen())
        // Add-ons and keys are left alone, and nothing is written over the saved ones.
        t.settings.setSecret("tbKey", "mine-0123456789")
        val s = t.setup.sync()
        assertNotNull(s.note)
        // The account's saved row is untouched.
        assertEquals("tb-key-1234567890", t.webValue("torbox"))
    }

    @Test
    fun anAccountWithNothingSavedGetsAVaultOfItsOwn() = runBlocking {
        val t = Env()
        t.signIn()
        assertTrue(t.axon.vaultOpen())
        t.settings.setSecret("tbKey", "mine-0123456789")
        val s = t.setup.sync()
        assertEquals(1, s.keysOut)
        // The website can open it with the same password (the salt is the one the TV made).
        val d = t.server.row("secret", "torbox")!!.getJSONObject("data")
        val webKey = AxonVault.deriveKey(password, AxonVault.unb64(d.getString("salt")))
        assertEquals("mine-0123456789", AxonVault.open(webKey, d.getString("iv"), d.getString("ct")))
        assertEquals(1, d.getInt("v"))
    }

    @Test
    fun keysMoveBothWaysAndTheNewerSideWins() = runBlocking {
        val t = Env()
        t.web("torbox", "tb-from-web-000")
        t.web("tmdb", "tmdb-from-web-0000000")
        t.signIn()
        t.settings.setSecret("mdblistKey", "mdb-from-tv-000")
        var s = t.sync()
        assertEquals(2, s.keysIn)
        assertEquals(1, s.keysOut)
        assertEquals("tb-from-web-000", t.settings.secret("tbKey"))
        assertEquals("tmdb-from-web-0000000", t.settings.secret("tmdbKey"))
        assertEquals("mdb-from-tv-000", t.webValue("mdblist"))

        // Changed on the website only: comes here.
        t.web("torbox", "tb-new-on-web-1")
        s = t.sync()
        assertEquals(1, s.keysIn)
        assertEquals("tb-new-on-web-1", t.settings.secret("tbKey"))

        // Changed on the TV only: goes there.
        t.settings.setSecret("tmdbKey", "tmdb-new-on-tv-000000")
        s = t.sync()
        assertEquals(1, s.keysOut)
        assertEquals("tmdb-new-on-tv-000000", t.webValue("tmdb"))

        // Changed on both: the TV's wins.
        t.web("mdblist", "mdb-web-changed-1")
        t.settings.setSecret("mdblistKey", "mdb-tv-changed-1")
        t.sync()
        assertEquals("mdb-tv-changed-1", t.webValue("mdblist"))
        assertEquals("mdb-tv-changed-1", t.settings.secret("mdblistKey"))

        // A key taken off this TV doesn't wipe the account's, and doesn't come back by itself.
        t.settings.setSecret("tbKey", "")
        s = t.sync()
        assertEquals(0, s.keysIn)
        assertEquals(0, s.keysOut)
        assertEquals("", t.settings.secret("tbKey"))
        assertEquals("tb-new-on-web-1", t.webValue("torbox"))

        // Nothing changed: nothing happens.
        assertEquals(0, t.sync().changes)
    }

    @Test
    fun addonsComeAcrossAndGoBothWays() = runBlocking {
        val t = Env()
        t.manifests.add("https://addon.example/a", "org.a", "Alpha")
        t.manifests.add("https://addon.example/b", "org.b", "Beta")
        t.web("addons", JSONArray().put(JSONObject().put("name", "Alpha").put("base", "https://addon.example/a").put("host", "addon.example")
            .put("hasStreams", true).put("hasCatalogs", false).put("adult", false).put("catalogsFor", "all")).toString())
        t.signIn()
        t.repo.addAddon("https://addon.example/b/manifest.json")

        // First time: each side gets the other's.
        var s = t.sync()
        assertEquals(1, s.addonsIn)
        assertEquals(1, s.addonsOut)
        assertEquals(listOf("https://addon.example/a", "https://addon.example/b"), t.bases())
        val onWeb = t.webAddons()
        assertEquals(listOf("https://addon.example/a", "https://addon.example/b"), onWeb.map { it.getString("base") })
        val beta = onWeb[1]
        assertEquals("Beta", beta.getString("name"))
        assertEquals("addon.example", beta.getString("host"))
        assertTrue(beta.getBoolean("hasStreams"))
        assertFalse(beta.getBoolean("hasCatalogs"))
        assertFalse(beta.getBoolean("adult"))
        assertEquals("all", beta.getString("catalogsFor"))

        // Nothing changed: nothing happens.
        assertEquals(0, t.sync().changes)

        // Removed on the website: goes from the TV.
        t.web("addons", JSONArray().put(onWeb[1]).toString())
        s = t.sync()
        assertEquals(1, s.addonsGone)
        assertEquals(listOf("https://addon.example/b"), t.bases())

        // Removed on the TV: goes from the account.
        t.repo.removeAddon(t.installed().single().addon.id)
        s = t.sync()
        assertEquals(1, s.addonsGone)
        assertEquals(emptyList<String>(), t.bases())
        assertEquals(0, t.webAddons().size)
    }

    @Test
    fun anAddonThatCantBeInstalledIsTriedAgainNotForgotten() = runBlocking {
        val t = Env()
        t.web("addons", JSONArray().put(JSONObject().put("name", "Later").put("base", "https://addon.example/later")).toString())
        t.signIn()
        var s = t.sync()
        assertEquals(0, s.addonsIn)
        assertEquals(emptyList<String>(), t.bases())
        // It can be reached now.
        t.manifests.add("https://addon.example/later", "org.later", "Later")
        s = t.sync()
        assertEquals(1, s.addonsIn)
        assertEquals(listOf("https://addon.example/later"), t.bases())
    }

    @Test
    fun aMissingListNeverRemovesAddonsFromTheTv() = runBlocking {
        val t = Env()
        t.manifests.add("https://addon.example/a", "org.a", "Alpha")
        t.repo.addAddon("https://addon.example/a/manifest.json")
        t.signIn()
        t.sync()
        assertNotNull(t.webValue("addons"))
        // The list goes missing from the account (never seen as "removed").
        t.server.rows.removeAll { it.getString("kind") == "secret" && it.getString("key") == "addons" }
        t.sync()
        assertEquals(listOf("https://addon.example/a"), t.bases())
    }

    @Test
    fun cinemetaAndDisabledAddonsStayHome() = runBlocking {
        val t = Env()
        t.manifests.add("https://addon.example/a", "org.a", "Alpha")
        t.manifests.add("https://v3-cinemeta.strem.io", "com.linvo.cinemeta", "Cinemeta")
        t.manifests.add("https://addon.example/off", "org.off", "Off")
        t.repo.addAddon("https://addon.example/a/manifest.json")
        t.repo.addAddon("https://v3-cinemeta.strem.io/manifest.json")
        val off = t.repo.addAddon("https://addon.example/off/manifest.json")
        t.repo.setEnabled(off.addon.id, false)
        t.signIn()
        t.sync()
        assertEquals(listOf("https://addon.example/a"), t.webAddons().map { it.getString("base") })
    }

    @Test
    fun addonLinksAreReducedToTheirBaseLikeTheWebsiteDoes() {
        val t = Env()
        assertEquals("https://x.example/abc", t.setup.baseOf("stremio://x.example/abc/manifest.json"))
        assertEquals("https://x.example/abc", t.setup.baseOf("https://x.example/abc/manifest.json?token=1#top"))
        assertEquals("https://x.example/abc", t.setup.baseOf("https://x.example/abc/"))
        assertEquals("https://x.example", t.setup.baseOf(" https://x.example/MANIFEST.JSON "))
    }

    @Test
    fun profilesAreMatchedByNameAndCarriedBothWays() = runBlocking {
        val t = Env()
        // The website has Ana as well as the first profile; the TV has Sam (first) and a kids profile with a PIN.
        t.server.put("profile", "rana", JSONObject().put("name", "Ana").put("color", 3).put("kids", false).put("pin", JSONObject.NULL).put("order", 1))
        val kid = t.store.add("Kid", 2, true)
        t.store.setPin(t.store.list().first { it.id == kid }, "1234")
        t.signIn()

        val s = t.sync()
        assertEquals(1, s.profilesIn)
        assertEquals(1, s.profilesOut)

        val names = t.store.list().map { it.name }
        assertEquals(listOf("Sam", "Kid", "Ana"), names)
        // The first profile is linked to the website's first profile; Ana, once made here, is linked to hers.
        assertEquals("main", t.axon.linkedProfile(t.pid))
        val ana = t.store.list().first { it.name == "Ana" }
        assertEquals("rana", t.axon.linkedProfile(ana.id))
        assertEquals(3, ana.color)
        assertNull("a PIN from the website can't be read back, so none is made", ana.pin)

        // Kid was carried up, with its PIN saved the way the website saves one.
        val link = t.axon.linkedProfile(kid)
        assertTrue(link.startsWith("r"))
        val up = t.server.row("profile", link)!!.getJSONObject("data")
        assertEquals("Kid", up.getString("name"))
        assertTrue(up.getBoolean("kids"))
        val pin = up.getJSONObject("pin")
        assertEquals(4, pin.getInt("len"))
        val expected = MessageDigest.getInstance("SHA-256").digest("${pin.getString("salt")}:1234".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, pin.getString("hash"))
        assertEquals(8, AxonVault.unb64(pin.getString("salt")).size)

        // Again: nothing more happens, and a profile deleted here isn't made again.
        assertEquals(0, t.sync().changes)
        t.store.delete(ana.id)
        assertEquals(0, t.sync().changes)
        assertEquals(listOf("Sam", "Kid"), t.store.list().map { it.name })
    }

    @Test
    fun aProfileWithTheSameNameIsLinkedNotCopied() = runBlocking {
        val t = Env()
        t.server.put("profile", "rkid", JSONObject().put("name", "kid").put("color", 1).put("kids", true).put("pin", JSONObject.NULL).put("order", 1))
        val kid = t.store.add("Kid", 2, true)
        t.signIn()
        val s = t.sync()
        assertEquals(0, s.profilesIn)
        assertEquals(0, s.profilesOut)
        assertEquals("rkid", t.axon.linkedProfile(kid))
        assertEquals(2, t.store.list().size)
    }

    @Test
    fun signingOutForgetsTheVaultAndWhatWasAgreed() = runBlocking {
        val t = Env()
        t.web("torbox", "tb-from-web-000")
        t.signIn()
        t.sync()
        assertTrue(t.axon.vaultOpen())
        t.axon.signOut()
        assertFalse(t.axon.vaultOpen())
        assertEquals("", t.settings.acctStrFor(1L, "axonKeysSeen"))
        assertEquals(0, t.setup.sync().changes)
    }

    @Test
    fun theSummaryIsSaidInWords() {
        val s = AxonSetup.Summary(addonsIn = 2, keysOut = 1, profilesIn = 1)
        assertEquals(listOf("2 add-ons added here", "1 key sent to your account", "1 profile added here"), s.words())
        assertEquals(4, s.changes)
    }
}
