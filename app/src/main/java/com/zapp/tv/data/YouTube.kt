package com.zapp.tv.data

import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * A trailer (or theme tune) as plain streams Zapp's own player can play: the best video this TV
 * can decode, up to [maxHeight], and its audio separately; or one HLS link. Links expire, so they're
 * kept only until shortly before then.
 */
data class YtSource(val video: String?, val audio: String?, val hls: Boolean, val height: Int, val expires: Long, val via: String = "")

/**
 * TMDB's trailers for each title, best first: when YouTube won't give the first one's stream, the next
 * is tried before IMDb's trailer or the web player.
 */
object TrailerCandidates {
    /** How many other trailers are tried (each is a lookup of its own). */
    const val TRIES = 2
    private val lists = ConcurrentHashMap<String, List<String>>()

    fun register(keys: List<String>) {
        if (keys.size < 2) return
        if (lists.size > 800) lists.clear()
        keys.forEach { lists[it] = keys }
    }

    /** The [n]th other trailer of the title that [id] belongs to (0 = the next best), or null. */
    fun alternate(id: String, n: Int): String? = lists[id]?.filter { it != id }?.getOrNull(n)
}

/**
 * Finds the streams behind a YouTube video by asking YouTube's player service the way its own apps
 * do, so trailers play in Zapp's player (sharp, in sync, no YouTube buttons) instead of a web page.
 * YouTube changes this from time to time; when it stops working, the web player is used instead.
 */
class YouTube(private val http: OkHttpClient, private val context: android.content.Context) {
    private val client = http.newBuilder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()

    /** What happened last time (for Settings, Updates and about, Test trailers). */
    @Volatile var lastReport: String = "Nothing tried yet."
        private set

    /** The player couldn't play what was found (so the web player took over). */
    fun note(problem: String) {
        lastReport = "Found the streams, but they wouldn't play: $problem"
    }

    private val cache = ConcurrentHashMap<String, YtSource>()
    private val misses = ConcurrentHashMap<String, Long>()
    private val running = ConcurrentHashMap<String, CompletableDeferred<YtSource?>>()

    /** After YouTube says "too many requests", leave it alone for a while. */
    @Volatile private var quietUntil = 0L

    /** One way of asking: how a particular YouTube app introduces itself. */
    private class Caller(
        val name: String, val id: Int, val version: String, val userAgent: String, val extra: Map<String, Any>,
        /** Asking as an embedded player on this page (YouTube's embeds are checked less strictly). */
        val embedUrl: String? = null,
        /** Only the HLS stream is used from its answer (its separate files need a token). */
        val hlsOnly: Boolean = false,
        /** The name YouTube knows this app by, when it isn't [name]. */
        val clientName: String? = null,
    )

    private val callers = listOf(
        Caller(
            "ANDROID_VR", 28, "1.60.19",
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32, "osName" to "Android", "osVersion" to "12L"),
        ),
    )

    /**
     * Other ways of asking, tried only when the first is refused (YouTube sometimes asks it to "confirm
     * you're not a bot", for a network or for a while). They may be refused too; then the web player
     * or IMDb stands in as before.
     */
    private val backupCallers = listOf(
        Caller(
            "ANDROID_TESTSUITE", 30, "1.9",
            "com.google.android.youtube/1.9 (Linux; U; Android 11) gzip",
            mapOf("androidSdkVersion" to 30, "osName" to "Android", "osVersion" to "11"),
        ),
        Caller(
            "TV_EMBEDDED", 85, "2.0",
            "Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15",
            emptyMap(),
            embedUrl = "https://www.youtube.com/",
            clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
        ),
        // The two other ways NuvioTV asks (it doesn't use the Quest app at all): the Android phone app
        // and the Apple Vision Pro app. Asked with the rest, only after the first is refused. They sit
        // before the iPhone one, whose answer is only the stream, so their separate files win when they work.
        Caller(
            "ANDROID", 3, "20.10.35",
            "com.google.android.youtube/20.10.35 (Linux; U; Android 14; GB) gzip",
            mapOf("androidSdkVersion" to 34, "osName" to "Android", "osVersion" to "14"),
        ),
        Caller(
            "VISIONOS", 101, "1.02",
            "com.google.ios.youtube/1.02 (RealityDevice14,1; U; CPU OS 2_0 like Mac OS X)",
            mapOf("deviceMake" to "Apple", "deviceModel" to "RealityDevice14,1", "osName" to "visionOS", "osVersion" to "2.0"),
        ),
        Caller(
            "IOS", 5, "20.10.4",
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            mapOf("deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82"),
            hlsOnly = true,
        ),
    )

    /** YouTube is refusing Axon's stream requests just now (a "confirm you're not a bot" check, or too many requests). */
    val blocked: Boolean get() = System.currentTimeMillis() < quietUntil

    /** Set when a backup way of asking worked and the first didn't: that one is asked first for a while. */
    @Volatile private var backupFirstUntil = 0L

    fun cached(videoId: String, maxHeight: Int): YtSource? =
        cache["$videoId|$maxHeight|false"]?.takeIf { it.expires > System.currentTimeMillis() + 60_000 }

    fun cachedAudio(videoId: String): YtSource? =
        cache["$videoId|0|true"]?.takeIf { it.expires > System.currentTimeMillis() + 60_000 }

    /** Looks it up in the background so it's ready by the time it's wanted. */
    suspend fun prefetch(videoId: String, maxHeight: Int, audioOnly: Boolean = false) {
        runCatching { resolve(videoId, maxHeight, audioOnly) }
    }

    /** The streams for [videoId], or null if they can't be found (the web player is used then). */
    suspend fun resolve(videoId: String, maxHeight: Int, audioOnly: Boolean = false): YtSource? {
        val id = videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(11)
        if (id.length != 11) return null
        val key = "$id|$maxHeight|$audioOnly"
        cache[key]?.takeIf { it.expires > System.currentTimeMillis() + 60_000 }?.let { return it }
        misses[key]?.let {
            if (System.currentTimeMillis() - it < 30 * 60_000L) {
                lastReport = "Not asked again: it was refused a short while ago."
                return null
            }
        }
        if (System.currentTimeMillis() < quietUntil) {
            lastReport = "Not asked: YouTube refused a moment ago, so it is left alone for a few minutes."
            return null
        }
        // Asked for twice at once (Home, then the details page): share the one answer.
        val mine = CompletableDeferred<YtSource?>()
        val other = running.putIfAbsent(key, mine)
        if (other != null) return other.await()
        return try {
            val s = withContext(Dispatchers.IO) { find(id, maxHeight, audioOnly) }
            if (s != null) cache[key] = s else misses[key] = System.currentTimeMillis()
            mine.complete(s)
            s
        } catch (e: Exception) {
            mine.complete(null)
            null
        } finally {
            running.remove(key, mine)
        }
    }

    /** Asks each app of one round at once and takes the first good answer (in the round's order of preference). */
    private fun askRound(round: List<Caller>, id: String, maxHeight: Int, audioOnly: Boolean, notes: MutableList<String>, started: Long, refused: java.util.concurrent.atomic.AtomicInteger): YtSource? {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(round.size)
        try {
            val jobs = round.map { c ->
                pool.submit(java.util.concurrent.Callable<YtSource?> {
                    val o = ask(c, id)
                    if (o == null) { notes.add("${c.name}: no answer"); return@Callable null }
                    val st = o.optJSONObject("playabilityStatus")
                    if (st?.optString("status") == "LOGIN_REQUIRED") refused.incrementAndGet()
                    if (st?.optString("status") != "OK") {
                        notes.add("${c.name}: ${st?.optString("status")} ${st?.optString("reason").orEmpty()}".trim())
                        return@Callable null
                    }
                    val sd = o.optJSONObject("streamingData")
                    if (sd == null) { notes.add("${c.name}: no streams"); return@Callable null }
                    val expires = System.currentTimeMillis() + (sd.optString("expiresInSeconds").toLongOrNull() ?: 18_000L) * 1000L - 10 * 60_000L
                    // The iPhone answer's separate files need an extra token to download; its HLS stream doesn't.
                    pick(sd, maxHeight, audioOnly, expires, hlsOnly = c.hlsOnly, notes = notes, who = c.name).also { if (it == null) notes.add("${c.name}: nothing playable") }
                })
            }
            for ((i, j) in jobs.withIndex()) {
                val s = runCatching { j.get(9, TimeUnit.SECONDS) }.getOrNull() ?: continue
                val secs = "%.1f".format(java.util.Locale.UK, (System.currentTimeMillis() - started) / 1000.0)
                lastReport = "Axon's player: " + (if (s.hls) "HLS stream" else if (audioOnly) "audio" else "${s.height}p video and audio") + " from ${round[i].name} in $secs s." +
                    (if (notes.isNotEmpty()) " (" + notes.joinToString("; ") + ")" else "")
                return s
            }
            return null
        } finally {
            pool.shutdownNow()
        }
    }

    private fun find(id: String, maxHeight: Int, audioOnly: Boolean): YtSource? {
        val started = System.currentTimeMillis()
        val notes = java.util.Collections.synchronizedList(ArrayList<String>())
        val refused = java.util.concurrent.atomic.AtomicInteger()
        val backupFirst = System.currentTimeMillis() < backupFirstUntil
        val rounds = if (backupFirst) listOf(backupCallers, callers) else listOf(callers, backupCallers)
        for (round in rounds) {
            val s = askRound(round, id, maxHeight, audioOnly, notes, started, refused)
            if (s != null) {
                // A backup that works where the first is refused is asked first for the next half hour.
                if (round === backupCallers && !backupFirst) backupFirstUntil = System.currentTimeMillis() + 30 * 60_000L
                if (round === callers && backupFirst) backupFirstUntil = 0L
                return s
            }
        }
        // "Confirm you're not a bot", from every way of asking: leave YouTube alone for ten minutes
        // (IMDb stands in) rather than asking again and again.
        if (refused.get() > 0) quietUntil = System.currentTimeMillis() + 10 * 60_000L
        lastReport = "Couldn't get the streams (the web player is used instead). " + notes.joinToString("; ")
        return null
    }

    /** Looks [videoId] up afresh and says what happened and whether the files download (for Settings tests). */
    suspend fun explain(videoId: String, maxHeight: Int): String {
        misses.remove("$videoId|$maxHeight|false")
        cache.remove("$videoId|$maxHeight|false")
        quietUntil = 0
        val s = resolve(videoId, maxHeight)
        return lastReport + (s?.let { " " + reach(it) } ?: "")
    }

    /**
     * A quick check from Settings: a well-known video at 1080p, three 4K videos (two film trailers and
     * one demo), IMDb, then a theme tune. Each starts fresh, so one refusal doesn't make the next skip.
     */
    suspend fun test(): String {
        cache.clear()
        misses.clear()
        imdbCache.clear()
        quietUntil = 0
        suspend fun check(id: String, height: Int, audioOnly: Boolean = false): String {
            misses.clear()
            quietUntil = 0
            val s = resolve(id, height, audioOnly)
            val said = if (s == null) lastReport.replace("Couldn't get the streams (the web player is used instead). ", "Refused. ") else lastReport
            // Short: the reason word of each way of asking, without YouTube's sentence after it.
            val short = said.replace(Regex("(: [A-Z_]{4,}) [^;]*"), "$1")
            val r = short + (s?.let { " " + reach(it) } ?: "")
            kotlinx.coroutines.delay(1_200) // not all at once: that is what makes YouTube suspicious
            return r
        }
        val vr = check("dQw4w9WgXcQ", 1080)
        // Well-known 4K videos, asked for at 4K: which way answered, the biggest size offered, what
        // this box can play, and whether the download is allowed.
        val k1 = check("JfVOs4VSpmA", 2160)
        val k2 = check("n9xhJrPXop4", 2160)
        val k3 = check("LXb3EKWsInQ", 2160)
        val i = imdbTrailer("tt0816692")
        val ir = i?.let { "${if (it.hls) "HLS stream" else "${it.height}p video"} from IMDb. " + reach(it) } ?: "No answer from IMDb."
        val ar = check("yB-c85V8Zsg", 0, audioOnly = true)
        return "Trailer: $vr\n4K trailer 1 (Spider-Man): $k1\n4K trailer 2 (Dune): $k2\n4K demo (Costa Rica): $k3\nIMDb backup: $ir\nTheme tune: $ar"
    }

    private val imdbCache = ConcurrentHashMap<String, YtSource>()
    private val imdbMisses = ConcurrentHashMap<String, Long>()

    /**
     * The title's trailer from IMDb (the backup when YouTube won't play): the sharpest MP4 it has,
     * else its HLS stream. Played in Axon's own player, like YouTube's.
     */
    suspend fun imdbTrailer(imdbId: String): YtSource? {
        val id = imdbId.takeIf { Regex("tt\\d{5,10}").matches(it) } ?: return null
        imdbCache[id]?.takeIf { it.expires > System.currentTimeMillis() + 60_000 }?.let { return it }
        imdbMisses[id]?.let { if (System.currentTimeMillis() - it < 30 * 60_000L) return null }
        return withContext(Dispatchers.IO) {
            val query = "query T(\$id: ID!) { title(id: \$id) { primaryVideos(first: 1) { edges { node { id playbackURLs { url videoMimeType videoDefinition } } } } } }"
            val body = JSONObject().put("query", query).put("variables", JSONObject().put("id", id))
            val req = Request.Builder()
                .url("https://api.graphql.imdb.com/")
                .header("Content-Type", "application/json")
                .header("x-imdb-client-name", "imdb-web-next")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val found = runCatching {
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val urls = JSONObject(r.body?.string().orEmpty())
                        .optJSONObject("data")?.optJSONObject("title")?.optJSONObject("primaryVideos")
                        ?.optJSONArray("edges").objects().firstOrNull()
                        ?.optJSONObject("node")?.optJSONArray("playbackURLs").objects()
                        .filter { it.optString("url").startsWith("http") }
                    fun height(o: JSONObject) = Regex("(\\d{3,4})").find(o.optString("videoDefinition"))?.value?.toIntOrNull() ?: 0
                    val mp4 = urls.filter { !it.optString("videoMimeType").contains("M3U8", true) && !it.optString("url").contains(".m3u8") }
                        .maxByOrNull(::height)
                    val hls = urls.firstOrNull { it.optString("videoMimeType").contains("M3U8", true) || it.optString("url").contains(".m3u8") }
                    val expires = System.currentTimeMillis() + 20 * 60_000L
                    when {
                        mp4 != null && height(mp4) >= 720 -> YtSource(mp4.optString("url"), null, false, height(mp4), expires, "IMDb")
                        hls != null -> YtSource(hls.optString("url"), null, true, 1080, expires, "IMDb")
                        mp4 != null -> YtSource(mp4.optString("url"), null, false, height(mp4), expires, "IMDb")
                        else -> null
                    }
                }
            }.getOrNull()
            if (found != null) imdbCache[id] = found else imdbMisses[id] = System.currentTimeMillis()
            found
        }
    }

    /** Whether the first bytes of each file actually come down (the player's first step). */
    private suspend fun reach(s: YtSource): String = withContext(Dispatchers.IO) {
        fun probe(label: String, url: String?): String? {
            url ?: return null
            val u = if (url.contains("googlevideo.com") && !s.hls) "$url&range=0-1023" else url
            val code = runCatching {
                client.newCall(Request.Builder().url(u).header("User-Agent", callers[0].userAgent).build()).execute().use { it.code.toString() }
            }.getOrElse { "error (${it.javaClass.simpleName})" }
            return "$label $code"
        }
        "Download check: " + listOfNotNull(probe(if (s.hls) "stream" else "video", s.video), probe("audio", s.audio)).joinToString(", ") + "."
    }

    private fun ask(c: Caller, id: String): JSONObject? {
        val clientInfo = JSONObject().put("clientName", c.clientName ?: c.name).put("clientVersion", c.version).put("hl", "en").put("gl", "GB")
        c.extra.forEach { (k, v) -> clientInfo.put(k, v) }
        val ctx = JSONObject().put("client", clientInfo)
        c.embedUrl?.let { ctx.put("thirdParty", JSONObject().put("embedUrl", it)) }
        val body = JSONObject()
            .put("context", ctx)
            .put("videoId", id)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", c.userAgent)
            .header("X-YouTube-Client-Name", c.id.toString())
            .header("X-YouTube-Client-Version", c.version)
            .header("Origin", "https://www.youtube.com")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            client.newCall(req).execute().use { r ->
                if (r.code == 429) quietUntil = System.currentTimeMillis() + 5 * 60_000L
                if (!r.isSuccessful) null else JSONObject(r.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun pick(sd: JSONObject, maxHeight: Int, audioOnly: Boolean, expires: Long, hlsOnly: Boolean = false, notes: MutableList<String>? = null, who: String = ""): YtSource? {
        if (hlsOnly) {
            val h = sd.optString("hlsManifestUrl").takeIf { it.startsWith("http") } ?: return null
            return YtSource(h, null, true, if (audioOnly) 0 else maxHeight, expires, who)
        }
        val adaptive = sd.optJSONArray("adaptiveFormats").objects().filter { it.optString("url").startsWith("http") }
        val audio = adaptive
            .filter { it.optString("mimeType").startsWith("audio/") }
            // The original-language track where there are several; AAC before Opus; then the best.
            .sortedWith(
                compareByDescending<JSONObject> { it.optJSONObject("audioTrack")?.optBoolean("audioIsDefault") != false }
                    .thenByDescending { it.optString("mimeType").startsWith("audio/mp4") }
                    .thenByDescending { it.optInt("bitrate") },
            )
            .firstOrNull()?.optString("url")
        if (audioOnly) return audio?.let { YtSource(null, it, false, 0, expires, who) }

        val offered = adaptive.filter { it.optString("mimeType").startsWith("video/") && !isHdr(it) }.maxOfOrNull { it.optInt("height") } ?: 0

        val video = adaptive
            .filter { it.optString("mimeType").startsWith("video/") }
            // Within the 16:9 box of the cap (a 4:3 or 21:9 video is judged by its larger side too).
            .filter { it.optInt("height") in 1..maxHeight && it.optInt("width") <= maxHeight * 16 / 9 + 8 }
            // HDR can't be shown behind the page (and some boxes fail on it outright); YouTube always
            // has an ordinary version too.
            .filter { !isHdr(it) }
            .filter { decodes(it.optString("mimeType"), it.optInt("width"), it.optInt("height"), it.optInt("fps")) }
            .sortedWith(
                compareByDescending<JSONObject> { it.optInt("height") }
                    // At the same size, H.264 is the easiest on boxes, then VP9, then AV1 (fewer boxes
                    // decode it in hardware).
                    .thenByDescending {
                        val m = it.optString("mimeType")
                        when {
                            m.contains("avc1") -> 3
                            m.contains("vp9") || m.contains("vp09") -> 2
                            else -> 1
                        }
                    }
                    // Then the lower frame rate (a 30 fps copy before a 60 fps one of the same picture).
                    .thenBy { it.optInt("fps") }
                    .thenByDescending { it.optInt("bitrate") },
            )
            .firstOrNull()
        val hls = sd.optString("hlsManifestUrl").takeIf { it.startsWith("http") }
        if (offered > 0) notes?.add(
            "$who offered up to ${offered}p; asked for up to ${maxHeight}p; " +
                (video?.let { "chose ${it.optInt("height")}p ${codecName(it.optString("mimeType"))}" } ?: "this box can't play any of it in that size"),
        )
        if (video != null && audio != null) {
            // Checked before the player gets them: links YouTube won't let download are skipped at once,
            // instead of the player finding out (slowly) and the backup starting late.
            val v = fastest(video.optString("url"))
            val a = fastest(audio)
            if (v != null && a != null) return YtSource(v, a, false, video.optInt("height"), expires, who)
            notes?.add("$who: YouTube refused the download")
            return null
        }
        return when {
            hls != null -> YtSource(hls, null, true, maxHeight, expires, who)
            else -> sd.optJSONArray("formats").objects().filter { it.optString("url").startsWith("http") }
                .maxByOrNull { it.optInt("height") }
                ?.let { YtSource(it.optString("url"), null, false, it.optInt("height"), expires, who) }
        }
    }

    // ------------------------------------------------------------ what this TV can decode

    private val decoderCache = ConcurrentHashMap<String, Boolean>()

    private fun codecName(mime: String) = when {
        mime.contains("av01") -> "AV1"
        mime.contains("vp9") || mime.contains("vp09") -> "VP9"
        mime.contains("avc1") -> "H.264"
        else -> ""
    }

    private fun isHdr(f: JSONObject): Boolean {
        val transfer = f.optJSONObject("colorInfo")?.optString("transferCharacteristics").orEmpty()
        return transfer.contains("SMPTEST2084") || transfer.contains("ARIB_STD_B67") || f.optString("qualityLabel").contains("HDR", true)
    }

    /**
     * Whether this TV has a decoder for the stream exactly as it is (codec, profile and level, size
     * and frame rate), asked the way the player asks. Big videos need a hardware decoder.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun decodes(mime: String, width: Int, height: Int, fps: Int): Boolean {
        val codecs = Regex("codecs=\"([^\"]+)\"").find(mime)?.groupValues?.get(1)?.trim().orEmpty()
        val type = when {
            mime.contains("avc1") -> "video/avc"
            mime.contains("vp9") || mime.contains("vp09") -> "video/x-vnd.on2.vp9"
            mime.contains("av01") -> "video/av01"
            else -> return false
        }
        return decoderCache.getOrPut("$codecs|$type|$width|$height|$fps") {
            runCatching {
                val format = androidx.media3.common.Format.Builder()
                    .setSampleMimeType(type)
                    .setCodecs(codecs.ifBlank { null })
                    .apply {
                        if (width > 0 && height > 0) setWidth(width).setHeight(height)
                        if (fps > 0) setFrameRate(fps.toFloat())
                    }
                    .build()
                androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(type, false, false).any { info ->
                    // Software decoders can't keep up with big videos on a TV box.
                    if (height > 720 && !info.hardwareAccelerated) return@any false
                    info.isFormatSupported(context, format)
                }
            }.getOrDefault(type == "video/avc")
        }
    }

    /**
     * YouTube lists other servers holding the same file (the "mn" part of the link). Some are slow
     * or refuse; try them all at once for a moment and use the first that answers.
     */
    private fun fastest(url: String): String? {
        if (!url.contains("googlevideo.com")) return url
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return url
        val host = uri.host ?: return url
        val servers = Regex("[?&]mn=([^&]+)").find(url)?.groupValues?.get(1)
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
            ?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val candidates = LinkedHashSet<String>().apply { add(url) }
        servers.forEachIndexed { i, server ->
            val alt = host.replaceFirst(Regex("^rr\\d+---"), "rr${i + 1}---").replaceFirst(Regex("sn-[a-z0-9]+-[a-z0-9]+"), server)
            if (alt != host) candidates.add(url.replaceFirst(host, alt))
        }
        val probe = client.newBuilder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
        val found = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val done = java.util.concurrent.CountDownLatch(1)
        val refused = java.util.concurrent.atomic.AtomicInteger(0)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(candidates.size)
        try {
            candidates.forEach { c ->
                pool.submit {
                    // null: no answer in time (slow, not refused).
                    val code = runCatching {
                        probe.newCall(Request.Builder().url(c).header("User-Agent", callers[0].userAgent).header("Range", "bytes=0-0").build())
                            .execute().use { it.code }
                    }.getOrNull()
                    if (code != null && code in 200..299) {
                        if (found.compareAndSet(null, c)) done.countDown()
                    } else if (code != null && code in 400..499) {
                        // Every server saying no: YouTube won't let these links download.
                        if (refused.incrementAndGet() == candidates.size) done.countDown()
                    }
                }
            }
            done.await(2_500, TimeUnit.MILLISECONDS)
            found.get()?.let { return it }
            return if (refused.get() == candidates.size) null else url
        } finally {
            pool.shutdownNow()
        }
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
