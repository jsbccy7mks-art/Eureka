package com.zapp.tv.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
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

/** A copy shared with a code goes up locked and comes back only with the right code (the file hosts are faked). */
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
    fun parsesLongCodes() {
        val expected = "tf:2026-12-13:a1b2c3d4-e5f6-7890-abcd-ef1234567890" to "7K2PQ9XMNR"
        assertEquals(expected, ShareCode.parse("T-20261213-A1B2C3D4-E5F6-7890-ABCD-EF1234567890-7K2PQ-9XMNR"))
        assertEquals(expected, ShareCode.parse("t20261213a1b2c3d4e5f67890abcdef12345678907k2pq9xmnr"))
        assertNull(ShareCode.parse("T-20261213-A1B2C3D4-7K2PQ-9XMNR"))
    }

    /** A fake web: Litterbox answers [litterbox] (null = takes the file), tfLink takes the file; both hand it back. */
    private fun fakeHosts(litterboxDown: Boolean): OkHttpClient {
        var stored = ByteArray(0)
        return OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body: okhttp3.ResponseBody
            var code = 200
            if (request.method == "POST") {
                if (request.url.host == "litterbox.catbox.moe" && litterboxDown) {
                    code = 500
                    body = "<html><style>:root{--c:#07354a}</style><h1>500 | Internal Server Error</h1></html>".toResponseBody("text/html".toMediaType())
                } else {
                    stored = keptFile(request)
                    body = if (request.url.host == "litterbox.catbox.moe") {
                        "https://litter.catbox.moe/abc123.bin".toResponseBody("text/plain".toMediaType())
                    } else {
                        "{\"fileName\":\"axon.bin\",\"downloadLink\":\"https://d.tmpfile.link/public/2026-12-13/a1b2c3d4-e5f6-7890-abcd-ef1234567890/axon.bin\"}"
                            .toResponseBody("application/json".toMediaType())
                    }
                }
            } else {
                body = stored.toResponseBody("application/octet-stream".toMediaType())
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body).build()
        }.build()
    }

    /** The file inside an upload's multipart body. */
    private fun keptFile(request: Request): ByteArray {
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        val all = buffer.readByteArray()
        val magic = "AXONBAK1".toByteArray(Charsets.US_ASCII)
        var start = 0
        while (start + magic.size <= all.size && !all.copyOfRange(start, start + magic.size).contentEquals(magic)) start++
        val tail = "\r\n--" + (request.body as MultipartBody).boundary + "--\r\n"
        return all.copyOfRange(start, all.size - tail.length)
    }

    private fun roundTrip(litterboxDown: Boolean, expectCode: Regex, expectHours: Int) = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val backup = Backup(app, db)
        app.getSharedPreferences("zapp", Context.MODE_PRIVATE).edit().putInt("catchupLate", 9).putString("simklUser", "me").commit()

        val share = ShareCode(backup, fakeHosts(litterboxDown))
        val made = share.make()
        assertTrue(made.code, expectCode.matches(made.code))
        assertEquals(expectHours, made.hours)

        val (json, _) = share.fetch(made.code.lowercase())
        assertTrue(json.optBoolean("shared"))
        val zapp = json.getJSONObject("prefs").getJSONObject("zapp")
        assertEquals(9, zapp.getJSONObject("catchupLate").getInt("v"))
        assertFalse(zapp.has("simklUser"))

        val wrong = made.code.dropLast(5) + "AAAAA"
        try {
            share.fetch(wrong)
            fail("A wrong code must not open the copy")
        } catch (e: BackupException) {
            assertTrue(e.message!!.contains("doesn't match"))
        }
        db.close()
    }

    @Test
    fun roundTripThroughLitterbox() = roundTrip(false, Regex("ABC123-[A-Z2-9]{5}-[A-Z2-9]{5}"), 72)

    @Test
    fun fallsBackToTfLinkWhenLitterboxIsDown() =
        roundTrip(true, Regex("T-20261213-A1B2C3D4-E5F6-7890-ABCD-EF1234567890-[A-Z2-9]{5}-[A-Z2-9]{5}"), 168)
}
