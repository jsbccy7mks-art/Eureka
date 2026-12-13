package com.zapp.tv.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A backup can be passed on as a link to a file; share links become direct downloads (the web is faked). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupLinkTest {
    private val id = "1AbCdEfGhIjKlMnOpQrStUvWxYz"

    @Test
    fun turnsShareLinksIntoDownloads() {
        val drive = BackupLink.candidates("https://drive.google.com/file/d/$id/view?usp=sharing")!!
        assertEquals("https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t", drive.first())
        assertEquals(drive, BackupLink.candidates("drive.google.com/open?id=$id"))

        val dropbox = BackupLink.candidates("https://www.dropbox.com/scl/fi/abc/axon.axonbackup?rlkey=xyz&dl=0")!!.single()
        assertTrue(dropbox, "dl=1" in dropbox && "rlkey=xyz" in dropbox && "dl=0" !in dropbox)

        assertEquals(listOf("https://example.com/a.axonbackup"), BackupLink.candidates("https://example.com/a.axonbackup"))
        assertNull(BackupLink.candidates("not a link"))
        assertNull(BackupLink.candidates(""))
        assertNull(BackupLink.candidates("https://drive.google.com/drive/folders/$id"))
    }

    @Test
    fun fetchesTheFileAndSaysWhenItGetsAWebPage() {
        val sealed = Backup.seal(JSONObject().put("format", "axon-backup").put("version", 1), "correct horse")
        // The first Drive address answers with a web page, the second with the file.
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when {
                request.url.host == "drive.usercontent.google.com" -> "<html><body>Sign in</body></html>".toResponseBody("text/html".toMediaType())
                request.url.host == "drive.google.com" -> sealed.toResponseBody("application/octet-stream".toMediaType())
                else -> "<!doctype html><p>nope</p>".toResponseBody("text/html".toMediaType())
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build()
        }.build()
        val link = BackupLink(client)

        val got = link.download("https://drive.google.com/file/d/$id/view")
        assertEquals("axon-backup", Backup.open(got, "correct horse").getString("format"))

        try {
            link.download("https://example.com/page")
            fail("A web page isn't a backup")
        } catch (e: BackupException) {
            assertTrue(e.message!!, e.message!!.contains("web page"))
        }
    }
}
