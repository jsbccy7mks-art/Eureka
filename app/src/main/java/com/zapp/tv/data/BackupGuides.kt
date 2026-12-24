package com.zapp.tv.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** A ready-made TV guide (an XMLTV file) that fills in the channels a playlist's own guide leaves empty. */
data class GuideSource(
    val key: String,
    val label: String,
    val url: String,
    /** Only for channels of this country ("UK"); null for a link of your own, which may be for anything. */
    val country: String?,
)

object BackupGuides {
    /** The playlist's own guide, where a chosen channel comes from there. */
    const val OWN = "own"

    private const val SHARE = "https://epgshare01.online/epgshare01/epg_ripper_"

    /** The countries there is a guide for (by [ChannelTags] code), and the file it's in. */
    private val files = linkedMapOf(
        "UK" to "UK1", "IE" to "IE1", "US" to "US2", "CA" to "CA2", "AU" to "AU1", "NZ" to "NZ1", "AR" to "AE1", "AL" to "AL1", "AT" to "AT1",
        "BE" to "BE2", "BR" to "BR1", "BG" to "BG1", "HR" to "HR1", "CZ" to "CZ1", "DK" to "DK1", "FI" to "FI1", "FR" to "FR1", "DE" to "DE1",
        "GR" to "GR1", "HU" to "HU1", "IN" to "IN1", "IL" to "IL1", "IT" to "IT1", "JP" to "JP1", "MX" to "MX1", "NL" to "NL1", "NO" to "NO1",
        "PH" to "PH2", "PL" to "PL1", "PT" to "PT1", "RO" to "RO1", "RS" to "RS1", "ZA" to "ZA1", "KR" to "KR1", "ES" to "ES1", "SE" to "SE1",
        "CH" to "CH1", "TR" to "TR3",
    )
    val countries: List<String> = files.keys.toList()

    /** Your own links first (you chose them for a reason), then each country's. */
    fun sources(countries: Set<String>, links: List<String>): List<GuideSource> =
        links.map { GuideSource("link" + Integer.toHexString(it.hashCode()), linkName(it), it, null) } +
            files.keys.filter { it in countries }.flatMap { c ->
                listOfNotNull(
                    GuideSource(c.lowercase(), "${ChannelTags.countryShort(c)} guide", SHARE + files[c] + ".xml.gz", c),
                    // The free-to-air channels again, from somewhere else.
                    if (c == "UK") GuideSource("ukfree", "Freeview guide", "https://raw.githubusercontent.com/dp247/Freeview-EPG/master/epg.xml", c) else null,
                )
            }

    /** A link in a few words: where it's from, never the whole of it (it can have a key in it). */
    fun linkName(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore(':').ifBlank { "Your link" }

    /** What a channel's programmes are stored under. The playlist's own, as they are, keep the provider's id. */
    fun storeKey(source: String, id: String, shift: Int): String = if (source == OWN && shift == 0) id else "g|$source|$id|$shift"

    fun unzipped(input: InputStream): InputStream {
        val raw = BufferedInputStream(input, 64 * 1024)
        raw.mark(4)
        val a = raw.read()
        val b = raw.read()
        raw.reset()
        return if (a == 0x1f && b == 0x8b) GZIPInputStream(raw, 64 * 1024) else raw
    }

    /** The guide's file, downloaded unless there is a copy younger than [maxAge]. */
    fun file(http: OkHttpClient, dir: File, source: GuideSource, maxAge: Long): File {
        dir.mkdirs()
        val f = File(dir, source.key + ".guide")
        if (f.length() > 0 && System.currentTimeMillis() - f.lastModified() in 0..maxAge) return f
        val part = File(dir, source.key + ".part")
        try {
            http.newCall(Request.Builder().url(source.url).header("User-Agent", USER_AGENT).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val body = r.body ?: throw IOException("empty answer")
                part.outputStream().use { out -> body.byteStream().copyTo(out, 64 * 1024) }
            }
            // A web page instead of a guide (a notice, a sign-in) mustn't replace one that works.
            val start = unzipped(part.inputStream()).use { s -> ByteArray(1024).let { b -> String(b, 0, s.read(b).coerceAtLeast(0), Charsets.UTF_8) } }
            if (!start.contains("<tv") && !start.contains("<!DOCTYPE tv") && !start.contains("<channel")) throw IOException("not a TV guide")
            f.delete()
            if (!part.renameTo(f)) throw IOException("couldn't be saved")
        } finally {
            part.delete()
        }
        return f
    }
}
