package com.zapp.tv.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Pause and rewind live TV (up to [KEEP_MS], five minutes).
 *
 * Axon opens the channel once, as usual, and the player watches it through Axon itself (a small server on
 * this TV only). Two ways of running, switched without the picture noticing:
 *  - passing through ([light]), for the small preview: only the last moments are held, in memory;
 *  - keeping ([keep]), for full screen: a rolling copy on the box, to pause and go back in.
 *
 * Plain streams (MPEG-TS) are cut into short pieces, read in order. HLS channels keep their own pieces: the
 * player gets the channel's playlist with the older pieces left in, and moves about in it by itself.
 *
 * Everything is deleted when you change channel or leave the player. Only one channel is kept at a time.
 */
class Timeshift(private val http: OkHttpClient, private val cacheRoot: File) {
    companion object {
        const val KEEP_MS = 5 * 60_000L
        private const val PIECE_MS = 2_000L
        private const val PACKET = 188
        /** Passing through: this much is held, and up to the second figure while the player catches up. */
        private const val LIGHT_BYTES = 12L * 1024 * 1024
        private const val LIGHT_MAX = 32L * 1024 * 1024
        private const val LIGHT_PIECE = 2 * 1024 * 1024
        /** The copy gets shorter rather than leave the box with less room than this. */
        private const val ROOM = 500L * 1024 * 1024
        private val URI_ATTR = Regex("URI=\"([^\"]*)\"")
    }

    private val dir = File(cacheRoot, "timeshift").apply {
        deleteRecursively() // leftovers from an unexpected exit
        mkdirs()
    }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null

    /** Changes each time a channel starts, so old readers stop. */
    @Volatile private var session = 0
    @Volatile private var headers: Map<String, String> = emptyMap()
    @Volatile private var keeping = false

    @Volatile var failed = false
        private set
    /** The address gave an HLS playlist rather than a plain stream: it has to be started as one. */
    @Volatile var isPlaylist = false
        private set
    /** Something from the channel has arrived. */
    @Volatile var hasData = false
        private set
    /** The box can't write as fast as the channel comes, or has no room: it is only passed through from here. */
    @Volatile var onTooSlow: (() -> Unit)? = null

    private var server: ServerSocket? = null
    private val port: Int get() = server?.localPort ?: 0

    /** Whether this stream can be kept (not DASH). */
    fun suits(url: String): Boolean = !url.substringBefore('?').lowercase().endsWith(".mpd")

    /** Whether the address is an HLS playlist, going by its name. */
    fun looksHls(url: String): Boolean = url.substringBefore('?').lowercase().let { it.endsWith(".m3u8") || it.endsWith(".m3u") }

    /** Starts [url], keeping it or only passing it through; returns the local address to play. */
    fun start(url: String, headers: Map<String, String>, hls: Boolean, keep: Boolean): String {
        stop()
        ensureServer()
        this.headers = headers
        val s = ++session
        keeping = keep
        if (hls) {
            tracks.add(Track(0, url))
            return "http://127.0.0.1:$port/list.m3u8?s=$s&t=0"
        }
        job = scope.launch { record(s, url) }
        return liveUrl(0)
    }

    /** Writing to the box failed: this channel stays in memory. */
    @Volatile private var noRoom = false

    fun keep() {
        if (!noRoom) keeping = true
    }

    fun light() {
        keeping = false
    }

    fun stop() {
        session++
        job?.cancel()
        job = null
        keeping = false
        noRoom = false
        failed = false
        isPlaylist = false
        hasData = false
        pieces.clear()
        starts.clear()
        firstPiece = 0
        lastPiece = -1
        readerAt = 0
        tracks.forEach { it.queue.shutdownNow() }
        tracks.clear()
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun tooSlow(full: Boolean = false) {
        if (full) noRoom = true
        if (!keeping) return
        keeping = false
        onTooSlow?.invoke()
    }

    private fun request(url: String) = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()

    // ------------------------------------------------------------------ plain streams: the pieces

    /** A couple of seconds of the channel, on the box (keeping) or in memory (passing through). */
    private class Piece(val file: File?) {
        private var out: OutputStream? = file?.outputStream()
        @Volatile var mem: ByteArray? = if (file == null) ByteArray(256 * 1024) else null
            private set
        @Volatile var length = 0
            private set
        @Volatile var done = false
            private set

        fun add(data: ByteArray, n: Int) {
            val o = out
            if (o != null) {
                o.write(data, 0, n)
            } else {
                var m = mem!!
                if (m.size < length + n) m = m.copyOf(maxOf(m.size * 2, length + n)).also { mem = it }
                System.arraycopy(data, 0, m, length, n)
            }
            length += n
        }

        fun close() {
            runCatching { out?.close() }
            out = null
            done = true
        }
    }

    private val pieces = ConcurrentHashMap<Int, Piece>()
    /** When each piece began (wall-clock ms), kept after the piece itself has gone. */
    private val starts = ConcurrentHashMap<Int, Long>()
    @Volatile private var firstPiece = 0
    @Volatile private var lastPiece = -1
    /** The piece the player is reading. */
    @Volatile private var readerAt = 0

    /** Local address that reads from piece [from] onwards. */
    fun liveUrl(from: Int): String = "http://127.0.0.1:$port/live.ts?s=$session&from=$from"

    /** When piece [i] began (wall-clock ms; 0 if it hasn't). */
    fun pieceStart(i: Int): Long = starts[i] ?: 0L

    /** The oldest moment kept (wall-clock ms). */
    val oldest: Long get() = starts[firstPiece] ?: System.currentTimeMillis()

    /** The piece that contains wall-clock moment [t]. */
    fun pieceAt(t: Long): Int {
        var best = firstPiece
        for (i in firstPiece..lastPiece) {
            val st = starts[i] ?: continue
            if (st <= t) best = i else break
        }
        return best
    }

    private fun newPiece(i: Int, s: Int): Piece {
        val now = System.currentTimeMillis()
        val p = if (keeping) {
            try {
                Piece(File(dir, "p$s-$i.ts"))
            } catch (e: IOException) {
                tooSlow(full = true)
                Piece(null)
            }
        } else {
            Piece(null)
        }
        starts[i] = now
        pieces[i] = p
        lastPiece = i
        return p
    }

    private suspend fun record(s: Int, url: String) {
        var next = 0
        var attempts = 0
        val client = http.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()
        while (session == s && scope.isActive) {
            var piece: Piece? = null
            try {
                client.newCall(request(url)).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val input = r.body?.byteStream() ?: throw IOException("No data")
                    val buf = ByteArray(64 * 1024)
                    var held = 0
                    // The first packets say whether this is a plain stream at all.
                    while (held < PACKET * 4) {
                        val n = input.read(buf, held, buf.size - held)
                        if (n < 0) break
                        held += n
                        if (held >= 7 && String(buf, 0, 7, Charsets.ISO_8859_1) == "#EXTM3U") {
                            if (session == s) {
                                isPlaylist = true
                                failed = true
                            }
                            return
                        }
                    }
                    if (held < PACKET * 4) throw IOException("No data")
                    if ((0 until PACKET).none { k -> (0..2).all { buf[k + it * PACKET] == 0x47.toByte() } }) {
                        if (session == s) failed = true
                        return
                    }
                    attempts = 0
                    if (session != s) return
                    piece = newPiece(next, s)
                    hasData = true
                    var began = System.currentTimeMillis()
                    var wroteNs = 0L
                    var since = System.nanoTime()
                    while (session == s) {
                        // Pieces are cut on whole packets.
                        val whole = held - held % PACKET
                        val kept = piece!!.file != null
                        val t0 = System.nanoTime()
                        try {
                            piece!!.add(buf, whole)
                        } catch (e: IOException) {
                            // No room on the box: carry on from memory.
                            tooSlow(full = true)
                            piece!!.close()
                            piece = newPiece(++next, s)
                            piece!!.add(buf, whole)
                        }
                        if (kept) wroteNs += System.nanoTime() - t0
                        if (whole < held) System.arraycopy(buf, whole, buf, 0, held - whole)
                        held -= whole
                        // Most of the last ten seconds went on writing: the box can't keep this one.
                        val run = System.nanoTime() - since
                        if (run > 10_000_000_000L) {
                            if (wroteNs > run / 2) tooSlow()
                            wroteNs = 0
                            since = System.nanoTime()
                        }
                        val now = System.currentTimeMillis()
                        if (now - began >= PIECE_MS || (piece!!.file == null && piece!!.length >= LIGHT_PIECE) || keeping != (piece!!.file != null)) {
                            piece!!.close()
                            piece = newPiece(++next, s)
                            began = now
                            trim(now)
                        }
                        val n = input.read(buf, held, buf.size - held)
                        if (n < 0) break
                        held += n
                    }
                }
            } catch (e: Exception) {
                if (session != s) return
                attempts++
                if (attempts > 5) {
                    failed = true
                    return
                }
                delay(1_000L * attempts)
            } finally {
                piece?.let {
                    it.close()
                    next++
                }
            }
        }
    }

    private fun drop() {
        pieces.remove(firstPiece)?.file?.delete()
        firstPiece++
    }

    private fun trim(now: Long) {
        if (keeping) {
            while (firstPiece < lastPiece) {
                val st = starts[firstPiece + 1] ?: break
                if (now - st <= KEEP_MS) break
                drop()
            }
            while (lastPiece - firstPiece > 5 && cacheRoot.usableSpace.let { it in 1 until ROOM }) drop()
        } else {
            var held = pieces.values.sumOf { it.length.toLong() }
            while (lastPiece - firstPiece > 1 && held > LIGHT_BYTES && (firstPiece < readerAt || held > LIGHT_MAX)) {
                held -= pieces[firstPiece]?.length ?: 0
                drop()
            }
        }
    }

    private fun serveStream(s: Int, from: Int, out: OutputStream) {
        out.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nConnection: close\r\n\r\n".toByteArray())
        var i = from
        readerAt = i
        while (s == session && !failed) {
            if (i < firstPiece) i = firstPiece
            readerAt = i
            val p = pieces[i]
            if (p == null) {
                Thread.sleep(30)
                continue
            }
            try {
                copy(p.file, { p.mem }, { p.length.toLong() }, { p.done }, { s == session && !failed && (p.file == null || i >= firstPiece) }, out)
            } catch (e: java.io.FileNotFoundException) {
                // Paused for so long that it has just gone: on to the oldest there is.
                if (i >= firstPiece) throw e
            }
            if (s != session) return
            i++
        }
    }

    /** Sends a piece that may still be arriving, until it's complete or [go] says to stop. */
    private fun copy(file: File?, mem: () -> ByteArray?, length: () -> Long, done: () -> Boolean, go: () -> Boolean, out: OutputStream) {
        var at = 0L
        val raf = file?.let { RandomAccessFile(it, "r") }
        try {
            val buf = if (raf != null) ByteArray(64 * 1024) else null
            while (go()) {
                val finished = done() // asked first, so nothing added in between is missed
                val n = (length() - at).coerceAtMost(64 * 1024).toInt()
                if (n > 0) {
                    if (raf != null) {
                        raf.readFully(buf!!, 0, n)
                        out.write(buf, 0, n)
                    } else {
                        out.write(mem()!!, at.toInt(), n)
                    }
                    at += n
                } else if (finished) {
                    return
                } else {
                    Thread.sleep(25)
                }
            }
        } finally {
            raf?.close()
        }
    }

    // ------------------------------------------------------------------ HLS channels: the playlists

    /** One piece of an HLS channel, with the lines that describe it. */
    private class Seg(val n: Long, val url: String, val seconds: Double, val lines: List<String>, val cut: Boolean, val key: String?, val map: String?, val file: File) {
        val started = AtomicBoolean(false)
        @Volatile var length = 0L
        @Volatile var type = "application/octet-stream"
        @Volatile var ready = false
        @Volatile var done = false
        @Volatile var failed = false
    }

    /** One playlist of the channel (a picture size, or a sound track with its own). */
    private class Track(val id: Int, val url: String) {
        val segs = ArrayList<Seg>()
        /** Just gone from the playlist: still there for a player that's about to ask for them. */
        val leaving = ArrayDeque<Seg>()
        var cuts = 0L
        val queue = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "axon-hls").apply { isDaemon = true } }
    }

    private val tracks = java.util.concurrent.CopyOnWriteArrayList<Track>()

    private class Unsupported : Exception()

    private fun absolute(base: okhttp3.HttpUrl, link: String): String = base.resolve(link)?.toString() ?: throw Unsupported()

    /** [line] with the address in it made whole. */
    private fun wholeUri(base: okhttp3.HttpUrl, line: String): String = URI_ATTR.replace(line) { m ->
        val u = m.groupValues[1]
        "URI=\"" + (if (u.startsWith("data:") || u.startsWith("skd:")) u else absolute(base, u)) + "\""
    }

    private fun trackLink(s: Int, url: String): String {
        val t = synchronized(tracks) { tracks.firstOrNull { it.url == url } ?: Track(tracks.size, url).also { tracks.add(it) } }
        return "http://127.0.0.1:$port/list.m3u8?s=$s&t=${t.id}"
    }

    /** The channel's playlist as the player should see it. */
    private fun playlist(s: Int, t: Track): String {
        val (text, base) = http.newCall(request(t.url)).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            (r.body?.string() ?: "") to r.request.url
        }
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull()?.removePrefix("\uFEFF")?.startsWith("#EXTM3U") != true) throw Unsupported()
        if (lines.any { it.startsWith("#EXT-X-DEFINE") || it.startsWith("#EXT-X-BYTERANGE") || (it.startsWith("#EXT-X-MAP") && it.contains("BYTERANGE")) }) throw Unsupported()
        // The list of picture sizes: each one's own playlist comes through here too.
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            return lines.filter { !it.startsWith("#EXT-X-I-FRAME-STREAM-INF") }.joinToString("\n", postfix = "\n") { l ->
                when {
                    l.startsWith("#EXT-X-MEDIA:") -> URI_ATTR.replace(l) { m -> "URI=\"" + trackLink(s, absolute(base, m.groupValues[1])) + "\"" }
                    l.startsWith("#") -> wholeUri(base, l)
                    else -> trackLink(s, absolute(base, l))
                }
            }
        }
        return synchronized(t) { merge(s, t, lines, base) }
    }

    private fun merge(s: Int, t: Track, lines: List<String>, base: okhttp3.HttpUrl): String {
        fun value(tag: String) = lines.firstOrNull { it.startsWith("$tag:") }?.substringAfter(':')?.trim()
        val ended = lines.any { it.startsWith("#EXT-X-ENDLIST") }
        // A finished recording rather than a channel: the player handles those on its own.
        if (ended && t.segs.isEmpty()) throw Unsupported()
        var n = value("#EXT-X-MEDIA-SEQUENCE")?.toLongOrNull() ?: 0L
        val first = n
        val held = t.segs.lastOrNull()?.n
        val fresh = ArrayList<Seg>()
        var key: String? = null
        var keyOpen = false
        var map: String? = null
        var cut = false
        var seconds = 0.0
        var own = ArrayList<String>()
        for (l in lines) {
            when {
                l.startsWith("#EXT-X-KEY:") -> {
                    val k = wholeUri(base, l)
                    key = if (keyOpen) "$key\n$k" else k
                    keyOpen = true
                }
                l.startsWith("#EXT-X-MAP:") -> map = wholeUri(base, l)
                l.startsWith("#EXT-X-DISCONTINUITY") && !l.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") -> cut = true
                l.startsWith("#EXTINF:") -> {
                    seconds = l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    own.add(l)
                }
                l.startsWith("#EXT-X-PROGRAM-DATE-TIME") || l.startsWith("#EXT-X-GAP") -> own.add(l)
                !l.startsWith("#") -> {
                    if (held == null || n > held) {
                        fresh.add(Seg(n, absolute(base, l), seconds, own, cut, key.takeIf { k -> k != null && !k.contains("METHOD=NONE") }, map, File(dir, "h$s-${t.id}-$n.seg")))
                    }
                    n++
                    keyOpen = false
                    cut = false
                    own = ArrayList()
                }
            }
        }
        val last = n - 1
        if (last < first) throw IOException("Empty playlist")
        // The channel started counting again, or pieces were missed in between: what's held no longer joins up.
        if (held != null && (last < held - 10 || first > held + 1)) {
            while (t.segs.isNotEmpty()) dropSeg(t)
            if (last < held) return merge(s, t, lines, base)
        }
        t.segs.addAll(fresh)
        // Only the newest are fetched ahead; the player asks for the others itself if it wants them.
        if (keeping) fresh.takeLast(3).forEach { seg -> if (seg.lines.none { it.startsWith("#EXT-X-GAP") }) t.queue.execute { if (s == session && keeping) fetch(s, seg) } }
        while (t.segs.size > 1 && t.segs[0].n < first && (!keeping || !t.segs[0].started.get())) dropSeg(t)
        var total = t.segs.sumOf { it.seconds }
        while (t.segs[0].n < first && (total - t.segs[0].seconds) * 1000 > KEEP_MS) total -= dropSeg(t).seconds
        while (t.segs[0].n < first && cacheRoot.usableSpace.let { it in 1 until ROOM }) dropSeg(t)
        hasData = true

        return buildString {
            append("#EXTM3U\n#EXT-X-VERSION:").append(maxOf(8, value("#EXT-X-VERSION")?.toIntOrNull() ?: 3)).append('\n')
            append("#EXT-X-TARGETDURATION:").append(value("#EXT-X-TARGETDURATION") ?: "10").append('\n')
            append("#EXT-X-MEDIA-SEQUENCE:").append(t.segs[0].n).append('\n')
            append("#EXT-X-DISCONTINUITY-SEQUENCE:").append(t.cuts).append('\n')
            if (lines.any { it.startsWith("#EXT-X-INDEPENDENT-SEGMENTS") }) append("#EXT-X-INDEPENDENT-SEGMENTS\n")
            var k: String? = null
            var m: String? = null
            for (seg in t.segs) {
                if (seg.cut) append("#EXT-X-DISCONTINUITY\n")
                if (seg.key != k) append(seg.key ?: "#EXT-X-KEY:METHOD=NONE").append('\n')
                k = seg.key
                if (seg.map != m && seg.map != null) append(seg.map).append('\n')
                m = seg.map
                // Lost, and too old to ask for again: the player steps over it.
                if (seg.failed && seg.n < first) append("#EXT-X-GAP\n")
                seg.lines.forEach { append(it).append('\n') }
                val ext = seg.url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) } ?: "ts"
                append("http://127.0.0.1:").append(port).append("/seg.").append(ext).append("?s=").append(s).append("&t=").append(t.id).append("&n=").append(seg.n).append('\n')
            }
            if (ended) append("#EXT-X-ENDLIST\n")
        }
    }

    private fun dropSeg(t: Track): Seg {
        val g = t.segs.removeAt(0)
        if (g.cut) t.cuts++
        t.leaving.addLast(g)
        while (t.leaving.size > 3) t.leaving.removeFirst().file.delete()
        return g
    }

    /** Fetches a piece onto the box, once. */
    private fun fetch(s: Int, seg: Seg) {
        if (!seg.started.compareAndSet(false, true)) return
        try {
            http.newCall(request(seg.url)).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.header("Content-Type")?.let { seg.type = it }
                val input = r.body?.byteStream() ?: throw IOException("No data")
                val buf = ByteArray(64 * 1024)
                val began = System.nanoTime()
                var wroteNs = 0L
                val out = try {
                    seg.file.outputStream()
                } catch (e: IOException) {
                    tooSlow(full = true)
                    throw e
                }
                out.use { o ->
                    seg.ready = true
                    while (s == session) {
                        val n = input.read(buf)
                        if (n < 0) break
                        val t0 = System.nanoTime()
                        try {
                            o.write(buf, 0, n)
                        } catch (e: IOException) {
                            tooSlow(full = true)
                            throw e
                        }
                        wroteNs += System.nanoTime() - t0
                        seg.length += n
                    }
                }
                if (wroteNs > 3_000_000_000L && wroteNs > (System.nanoTime() - began) / 2) tooSlow()
            }
            seg.done = true
        } catch (e: Exception) {
            seg.failed = true
        }
    }

    private fun serveSegment(s: Int, t: Track, n: Long, out: OutputStream) {
        val seg = synchronized(t) { t.segs.firstOrNull { it.n == n } ?: t.leaving.firstOrNull { it.n == n } }
        if (seg == null) {
            refuse(out, 404)
            return
        }
        if (keeping && !seg.started.get()) thread(isDaemon = true) { fetch(s, seg) }.also { while (!seg.started.get()) Thread.sleep(2) }
        if (seg.started.get()) {
            while (s == session && !seg.ready && !seg.failed) Thread.sleep(10)
            if (seg.ready && !seg.failed && s == session) {
                out.write("HTTP/1.1 200 OK\r\nContent-Type: ${seg.type}\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n".toByteArray())
                val body = Chunked(out)
                copy(seg.file, { null }, { seg.length }, { seg.done }, { s == session && !seg.failed }, body)
                // Cut short: closed without its ending, so the player knows and asks again.
                if (seg.done) body.end()
                return
            }
        }
        // Passing through (or keeping it didn't work): straight from the provider.
        http.newCall(request(seg.url)).execute().use { r ->
            if (!r.isSuccessful) {
                refuse(out, r.code)
                return
            }
            out.write("HTTP/1.1 200 OK\r\nContent-Type: ${r.header("Content-Type") ?: "application/octet-stream"}\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n".toByteArray())
            val body = Chunked(out)
            val input = r.body?.byteStream() ?: return
            val buf = ByteArray(64 * 1024)
            while (s == session) {
                val k = input.read(buf)
                if (k < 0) {
                    body.end()
                    return
                }
                body.write(buf, 0, k)
            }
        }
    }

    /** Sent in parts, as the full length isn't known while a piece is still arriving. */
    private class Chunked(private val to: OutputStream) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len == 0) return
            to.write((Integer.toHexString(len) + "\r\n").toByteArray())
            to.write(b, off, len)
            to.write("\r\n".toByteArray())
        }

        fun end() = to.write("0\r\n\r\n".toByteArray())
    }

    // ------------------------------------------------------------------ the local server

    private fun refuse(out: OutputStream, code: Int) = out.write("HTTP/1.1 $code Not available\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())

    private fun ensureServer() {
        if (server != null) return
        val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        server = ss
        thread(name = "axon-timeshift", isDaemon = true) {
            while (!ss.isClosed) {
                val c = try {
                    ss.accept()
                } catch (e: Exception) {
                    break
                }
                thread(isDaemon = true) { serve(c) }
            }
        }
    }

    private fun serve(c: Socket) {
        c.use { sock ->
            try {
                val reader = sock.getInputStream().bufferedReader()
                val line = reader.readLine() ?: return
                // Read and ignore the rest of the request headers.
                while (true) {
                    val h = reader.readLine() ?: break
                    if (h.isEmpty()) break
                }
                val path = line.split(' ').getOrNull(1) ?: return
                val q = path.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
                val s = q["s"]?.toIntOrNull() ?: return
                val out = sock.getOutputStream()
                val track = q["t"]?.toIntOrNull()?.let { id -> tracks.firstOrNull { it.id == id } }
                when {
                    s != session -> refuse(out, 404)
                    path.startsWith("/live.ts") -> serveStream(s, q["from"]?.toIntOrNull() ?: 0, out)
                    track == null -> refuse(out, 404)
                    path.startsWith("/seg.") -> serveSegment(s, track, q["n"]?.toLongOrNull() ?: -1, out)
                    else -> {
                        val text = try {
                            playlist(s, track)
                        } catch (e: Unsupported) {
                            if (s == session) failed = true
                            null
                        } catch (e: IOException) {
                            null
                        }
                        if (text == null) {
                            refuse(out, 503)
                        } else {
                            val body = text.toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                    }
                }
            } catch (e: Exception) {
                // The player closed the connection (new position, channel change): nothing to do.
            }
        }
    }
}
