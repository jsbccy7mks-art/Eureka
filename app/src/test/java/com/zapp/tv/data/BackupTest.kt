package com.zapp.tv.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A backup opens only with its passphrase, and restoring it puts things back as they were. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    @Test
    fun roundTrip() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val backup = Backup(app, db)
        val prefs = app.getSharedPreferences("zapp", Context.MODE_PRIVATE)
        prefs.edit().putString("installId", "this-tv").putInt("catchupLate", 9).putStringSet("tags", setOf("a", "b")).commit()

        val p1 = db.playlistDao().insert(Playlist(name = "One", type = "m3u", url = "http://one"))
        val p2 = db.playlistDao().insert(Playlist(name = "Two", type = "m3u", url = "http://two"))
        db.channelDao().insertAll(listOf(Channel(playlistId = p1, categoryId = null, number = 1, name = "BBC One", logo = null, streamUrl = "http://one/1", epgId = null)))

        val sealed = Backup.seal(backup.snapshot(), "correct horse")
        try {
            Backup.open(sealed, "wrong horse")
            fail("A wrong passphrase must not open a backup")
        } catch (e: BackupException) {
            assertTrue(e.message!!.contains("passphrase"))
        }
        try {
            Backup.open("not a backup at all, just some text".toByteArray(), "correct horse")
            fail("Random files aren't backups")
        } catch (e: BackupException) { }

        // Things change after the backup...
        db.playlistDao().delete(p2)
        val p3 = db.playlistDao().insert(Playlist(name = "Three", type = "m3u", url = "http://three"))
        db.channelDao().insertAll(listOf(Channel(playlistId = p3, categoryId = null, number = 1, name = "Other", logo = null, streamUrl = "http://three/1", epgId = null)))
        prefs.edit().putInt("catchupLate", 1).putString("installId", "still-this-tv").commit()

        // ...and the restore puts them back.
        val json = Backup.open(sealed, "correct horse")
        assertEquals(2, backup.summary(json).playlists)
        backup.restore(json, "correct horse")

        val lists = db.playlistDao().getAll().sortedBy { it.id }
        assertEquals(listOf(p1 to "One", p2 to "Two"), lists.map { it.id to it.name })
        assertEquals(1, db.channelDao().count(p1))
        assertEquals(0, db.channelDao().count(p3))
        assertEquals(9, prefs.getInt("catchupLate", 0))
        assertEquals(setOf("a", "b"), prefs.getStringSet("tags", null))
        assertEquals("still-this-tv", prefs.getString("installId", null))
        assertTrue(prefs.getBoolean(Backup.REFRESH_AFTER_RESTORE, false))
        // A copy of how things were just before the restore is kept.
        assertTrue(backup.list().any { "before-restore" in it.name })
        db.close()
    }

    @Test
    fun copyForSomeoneElseLeavesOutYou() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val backup = Backup(app, db)
        app.getSharedPreferences("zapp", Context.MODE_PRIVATE).edit()
            .putString("simklUser", "me").putString("nuvioRefresh", "x").putString("ratings", "{}")
            .putString("homeRows_2", "kid").putString("tmdbKey", "keep-me").putInt("catchupLate", 9)
            .putLong("profileId", 2L).commit()
        app.getSharedPreferences("watch_log", Context.MODE_PRIVATE).edit().putString("total", "1").commit()
        db.profileDao().insert(Profile(id = 1, name = "Dad", color = 3, kids = false, pin = null, sortOrder = 1, createdAt = 0, avatar = 5))
        db.profileDao().insert(Profile(id = 2, name = "Kid", color = 1, kids = true, pin = null, sortOrder = 2, createdAt = 0, avatar = 9))
        db.playlistDao().insert(Playlist(name = "One", type = "m3u", url = "http://one"))

        val json = backup.snapshot(forSomeoneElse = true)
        val zapp = json.getJSONObject("prefs").getJSONObject("zapp")
        assertTrue(json.optBoolean("shared"))
        assertTrue(zapp.has("tmdbKey") && zapp.has("catchupLate"))
        for (k in listOf("simklUser", "nuvioRefresh", "ratings", "homeRows_2", "profileId")) assertFalse(k, zapp.has(k))
        assertEquals(0, json.getJSONObject("prefs").getJSONObject("watch_log").length())
        val profiles = json.getJSONObject("tables").getJSONArray("profiles")
        assertEquals(1, profiles.length())
        assertEquals("Profile", profiles.getJSONObject(0).getString("name"))
        assertEquals(0, profiles.getJSONObject(0).getInt("avatar"))
        assertTrue(profiles.getJSONObject(0).isNull("pin"))
        // IPTV playlists stay with you.
        assertEquals(0, backup.summary(json).playlists)
        assertEquals(0, json.getJSONObject("tables").getJSONArray("live_prefs").length())
        assertTrue(backup.summary(json).shared)
        db.close()
    }
}
