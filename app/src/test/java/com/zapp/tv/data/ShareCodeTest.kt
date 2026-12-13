package com.zapp.tv.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A copy shared with a code goes up locked and comes back only with the right code (the file host is faked). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareCodeTest {
    @Test
    fun parsesCodes() {
        val expected = "b57y2b" to "7K2PQ9XMNR"
        assertEquals(expected, ShareCode.parse("B57Y2B-7K2PQ-9XMNR"))
        assertEquals(expected, ShareCode.parse("  b57y2b 7k2pq 9xmnr "))
        assertEquals(expected, ShareCode.parse("b57y2b7k2pq9xmnr"))
        assertNull(ShareCode.parse("nonsense"))
        assertNull(ShareCode.parse(""))
    }

    @Test
    fun roundTripThroughAFakeHost() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val backup = Backup(app, db)
        app.getSharedPreferences("zapp", Context.MODE_PRIVATE).edit().putInt("catchupLate", 9).putString("simklUser", "me").commit()

        // A host that keeps whatever file is uploaded and hands it back.
        var stored = ByteArray(0)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = if (request.method == "POST") {
                val buffer = Buffer()
                request.body!!.writeTo(buffer)
                val all = buffer.readByteArray()
                val magic = "AXONBAK1".toByteArray(Charsets.US_ASCII)
                var start = 0
                while (start + magic.size <= all.size && !all.copyOfRange(start, start + magic.size).contentEquals(magic)) start++
                val tail = "\r\n--" + (request.body as MultipartBody).boundary + "--\r\n"
                stored = all.copyOfRange(start, all.size - tail.length)
                "https://litter.catbox.moe/abc123.bin".toResponseBody("text/plain".toMediaType())
            } else {
                stored.toResponseBody("application/octet-stream".toMediaType())
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build()
        }.build()

        val share = ShareCode(backup, client)
        val code = share.make()
        assertTrue(code, Regex("ABC123-[A-Z2-9]{5}-[A-Z2-9]{5}").matches(code))

        val (json, _) = share.fetch(code.lowercase())
        assertTrue(json.optBoolean("shared"))
        val zapp = json.getJSONObject("prefs").getJSONObject("zapp")
        assertEquals(9, zapp.getJSONObject("catchupLate").getInt("v"))
        assertFalse(zapp.has("simklUser"))

        try {
            share.fetch("ABC123-AAAAA-AAAAA")
            fail("A wrong code must not open the copy")
        } catch (e: BackupException) {
            assertTrue(e.message!!.contains("doesn't match"))
        }
        db.close()
    }
}
