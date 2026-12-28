package com.zapp.tv.data

import android.content.Context
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import androidx.compose.runtime.mutableStateOf
import com.zapp.tv.addons.StreamItem
import org.json.JSONObject

/**
 * Format check: which picture and sound formats this box and TV really handle. Every video format is
 * looked up in the box's own decoder list and, in a full check, the decoder is actually opened with
 * that format, which catches boxes that list a format they then refuse. The result is kept, shown in
 * Settings, Playback, turned into suggested settings, and used to put sources this box can't play
 * at the bottom of the list (so auto-play and retries never start with them).
 */
object FormatCheck {
    /** How well a format plays here. */
    enum class Level(val label: String) {
        /** A hardware decoder took it. */
        Yes("Plays"),
        /** Only a software decoder: fine for small files, may stutter at 4K. */
        Software("Software only"),
        /** A decoder lists it, but wouldn't open just now. */
        Listed("Listed, didn't open"),
        No("Can't play"),
    }

    /** One video format to test. */
    data class Probe(val id: String, val label: String, val mime: String, val w: Int, val h: Int, val fps: Int, val profile: Int? = null)

    val probes = listOf(
        Probe("avc_1080", "H.264 1080p", MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080, 30),
        Probe("avc_4k", "H.264 4K", MediaFormat.MIMETYPE_VIDEO_AVC, 3840, 2160, 30),
        Probe("hevc_1080", "HEVC 1080p", MediaFormat.MIMETYPE_VIDEO_HEVC, 1920, 1080, 30, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain),
        Probe("hevc_4k_10", "HEVC 4K 10-bit (HDR)", MediaFormat.MIMETYPE_VIDEO_HEVC, 3840, 2160, 24, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10),
        Probe("hevc_4k60", "HEVC 4K 60 fps", MediaFormat.MIMETYPE_VIDEO_HEVC, 3840, 2160, 60, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10),
        Probe("hdr10plus", "HDR10+", MediaFormat.MIMETYPE_VIDEO_HEVC, 3840, 2160, 24, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus),
        Probe("dv_p5", "Dolby Vision (streaming, profile 5)", MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION, 3840, 2160, 24, MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheStn),
        Probe("dv_p8", "Dolby Vision (profile 8)", MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION, 3840, 2160, 24, MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt),
        Probe("dv_p7", "Dolby Vision (Blu-ray, profile 7)", MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION, 3840, 2160, 24, MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtb),
        Probe("av1_1080", "AV1 1080p", MediaFormat.MIMETYPE_VIDEO_AV1, 1920, 1080, 30),
        Probe("av1_4k_10", "AV1 4K 10-bit", MediaFormat.MIMETYPE_VIDEO_AV1, 3840, 2160, 24, MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10),
        Probe("vp9_4k", "VP9 4K", MediaFormat.MIMETYPE_VIDEO_VP9, 3840, 2160, 30),
        Probe("vc1", "VC-1 (older Blu-rays)", "video/wvc1", 1920, 1080, 24),
        Probe("mpeg4", "XviD / DivX", MediaFormat.MIMETYPE_VIDEO_MPEG4, 1280, 720, 25),
    )

    /** Surround formats: [encoding] is Android's AudioFormat encoding. */
    data class Sound(val id: String, val label: String, val encoding: Int, val minSdk: Int)

    val sounds = listOf(
        Sound("ac3", "Dolby Digital", AudioFormat.ENCODING_AC3, 24),
        Sound("eac3", "Dolby Digital Plus", AudioFormat.ENCODING_E_AC3, 24),
        Sound("atmos", "Dolby Atmos (in Digital Plus)", 18 /* ENCODING_E_AC3_JOC */, 28),
        Sound("truehd", "Dolby TrueHD", 14 /* ENCODING_DOLBY_TRUEHD */, 28),
        Sound("dts", "DTS", AudioFormat.ENCODING_DTS, 24),
        Sound("dtshd", "DTS-HD Master Audio", AudioFormat.ENCODING_DTS_HD, 24),
    )

    /** The last check: video level by probe id, sound passthrough by id, and the screen. */
    data class Result(
        val at: Long,
        val full: Boolean,
        val video: Map<String, Level>,
        val hardware: Map<String, String>,
        val passthrough: Map<String, Boolean>,
        val screenWidth: Int,
        val screenHeight: Int,
        val refreshRates: List<Float>,
        val hdr: List<String>,
    ) {
        val screen4k get() = screenHeight >= 2160 || screenWidth >= 3840
        fun level(id: String) = video[id] ?: Level.No
        fun plays(id: String) = level(id) == Level.Yes || level(id) == Level.Software || level(id) == Level.Listed
    }

    /** The last result, for the Settings screen to follow. */
    val last = mutableStateOf<Result?>(null)

    private fun prefs(context: Context) = context.getSharedPreferences("format_check", Context.MODE_PRIVATE)

    /** Loads the saved result (cheap); call once at start. */
    fun load(context: Context) {
        if (last.value != null) return
        val json = prefs(context).getString("result", null) ?: return
        last.value = runCatching { decode(JSONObject(json)) }.getOrNull()
    }

    /**
     * Runs the check (a second or two; call off the main thread). [full] also opens each decoder,
     * which is only done from Settings, never while something is playing.
     */
    fun run(context: Context, full: Boolean): Result {
        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList() }.getOrDefault(emptyList())
        val video = LinkedHashMap<String, Level>()
        val hw = LinkedHashMap<String, String>()
        for (p in probes) {
            val (level, name) = runCatching { probe(list, p, full) }.getOrDefault(Level.No to null)
            video[p.id] = level
            name?.let { hw[p.id] = it }
        }
        val passthrough = sounds.associate { it.id to runCatching { canPassThrough(context, it) }.getOrDefault(false) }
        val dm = context.getSystemService(DisplayManager::class.java)
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val modes = display?.supportedModes.orEmpty()
        val maxW = modes.maxOfOrNull { it.physicalWidth } ?: 0
        val maxH = modes.maxOfOrNull { it.physicalHeight } ?: 0
        val rates = modes.map { (it.refreshRate * 1000).toInt() / 1000f }.distinct().sorted()
        @Suppress("DEPRECATION")
        val hdr = display?.hdrCapabilities?.supportedHdrTypes?.toList()?.mapNotNull {
            when (it) {
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                else -> null
            }
        }.orEmpty()
        val r = Result(System.currentTimeMillis(), full, video, hw, passthrough, maxW, maxH, rates, hdr)
        prefs(context).edit().putString("result", encode(r).toString()).apply()
        last.value = r
        return r
    }

    private fun isHardware(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated && !info.isSoftwareOnly
        else !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android.") && !info.name.contains("ffmpeg", true)

    private fun probe(list: List<MediaCodecInfo>, p: Probe, open: Boolean): Pair<Level, String?> {
        val format = MediaFormat.createVideoFormat(p.mime, p.w, p.h)
        p.profile?.let { format.setInteger(MediaFormat.KEY_PROFILE, it) }
        // Decoders that say they take this exact format (size, frame rate and profile); the
        // ones for protected video only are left out, as they can't be opened without DRM.
        val candidates = list.filter { info ->
            !info.isEncoder && !info.name.endsWith(".secure") && info.supportedTypes.any { it.equals(p.mime, true) } &&
                runCatching {
                    val caps = info.getCapabilitiesForType(p.mime)
                    val vc = caps.videoCapabilities
                    val sizeOk = vc?.areSizeAndRateSupported(p.w, p.h, p.fps.toDouble()) ?: false
                    val profileOk = p.profile == null || caps.profileLevels.any { it.profile == p.profile }
                    sizeOk && profileOk
                }.getOrDefault(false)
        }.sortedByDescending { isHardware(it) }
        if (candidates.isEmpty()) return Level.No to null
        val best = candidates.first()
        val soft = !isHardware(best)
        if (!open) return (if (soft) Level.Software else Level.Yes) to best.name
        // Really open the decoder with this format: a box that lists a format but refuses it shows here.
        for (info in candidates) {
            val ok = runCatching {
                val codec = MediaCodec.createByCodecName(info.name)
                try {
                    codec.configure(MediaFormat.createVideoFormat(p.mime, p.w, p.h).also { f -> p.profile?.let { f.setInteger(MediaFormat.KEY_PROFILE, it) } }, null, null, 0)
                    true
                } finally {
                    codec.release()
                }
            }.getOrDefault(false)
            if (ok) return (if (isHardware(info)) Level.Yes else Level.Software) to info.name
        }
        return Level.Listed to best.name
    }

    /** Whether the TV or receiver takes this sound as it is (passthrough over HDMI). */
    private fun canPassThrough(context: Context, s: Sound): Boolean {
        if (Build.VERSION.SDK_INT < s.minSdk) return false
        if (Build.VERSION.SDK_INT >= 29) {
            val format = AudioFormat.Builder()
                .setEncoding(s.encoding)
                .setSampleRate(48_000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1)
                .build()
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
            if (AudioTrack.isDirectPlaybackSupported(format, attrs)) return true
        }
        // Older boxes: what the HDMI connection last reported.
        val plug = context.registerReceiver(null, IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG))
        val encodings = plug?.getIntArrayExtra(AudioManager.EXTRA_ENCODINGS) ?: return false
        return s.encoding in encodings && plug.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 0) == 1
    }

    // ---- using the result for sources

    /** The video format a source needs, from its release name, or null when it can't be told. */
    fun needs(s: StreamItem): String? {
        val t = "${s.name}\n${s.description}\n${s.filename.orEmpty()}".lowercase()
        val uhd = s.qualityRank >= 2160
        return when {
            s.pictureKind == 3 -> "dv_p5"
            Regex("\\bav1\\b").containsMatchIn(t) -> if (uhd) "av1_4k_10" else "av1_1080"
            "hevc" in t || "x265" in t || "h265" in t || "h.265" in t -> if (uhd) "hevc_4k_10" else "hevc_1080"
            Regex("\\bvp9\\b").containsMatchIn(t) -> if (uhd) "vp9_4k" else null
            Regex("\\bvc-?1\\b").containsMatchIn(t) -> "vc1"
            "xvid" in t || "divx" in t -> "mpeg4"
            // 4K with no codec named is almost always HEVC.
            uhd -> "hevc_4k_10"
            "x264" in t || "h264" in t || "h.264" in t || Regex("\\bavc\\b").containsMatchIn(t) -> "avc_1080"
            else -> null
        }
    }

    /**
     * A sorting nudge: a source this box can't decode goes below every one it can (but a ready one
     * still above sources that need downloading first); software-only 4K drops below hardware 1080p.
     */
    fun bonus(s: StreamItem): Int {
        val r = last.value ?: return 0
        val id = needs(s) ?: return 0
        return when (r.level(id)) {
            Level.No -> -6_000
            Level.Software -> if (s.qualityRank >= 2160) -1_500 else -300
            else -> 0
        }
    }

    /** "This box can't play AV1" and the like, for the sources list. */
    fun note(s: StreamItem): String? {
        val r = last.value ?: return null
        val id = needs(s) ?: return null
        val p = probes.firstOrNull { it.id == id } ?: return null
        return when (r.level(id)) {
            Level.No -> "Box can't play ${shortName(p)}"
            Level.Software -> if (s.qualityRank >= 2160) "${shortName(p)} may stutter here" else null
            else -> null
        }
    }

    private fun shortName(p: Probe) = when {
        p.id.startsWith("dv") -> "this Dolby Vision"
        p.id.startsWith("av1") -> "AV1"
        p.id.startsWith("hevc") -> "this HEVC"
        p.id.startsWith("vp9") -> "VP9 4K"
        p.id == "vc1" -> "VC-1"
        p.id == "mpeg4" -> "XviD"
        else -> p.label
    }

    // ---- suggestions

    /** A setting the check suggests: what it is now, what it should be, and why. */
    data class Suggestion(val title: String, val now: String, val to: String, val why: String, val apply: (Settings) -> Unit)

    fun suggestions(r: Result, s: Settings): List<Suggestion> = buildList {
        // Quality limit
        val can4k = r.plays("hevc_4k_10") || r.plays("av1_4k_10")
        val limit = if (!can4k || (r.screenHeight in 1..1439 && r.screenWidth in 1..2559)) 1 else 0
        val limits = listOf("None", "1080p", "720p")
        if (s.maxQuality != limit && !(limit == 0 && s.maxQuality == 2)) {
            add(
                Suggestion(
                    "Quality limit", limits[s.maxQuality.coerceIn(0, 2)], limits[limit],
                    when {
                        limit == 0 -> "This box plays 4K and your screen shows it."
                        !can4k -> "This box has no decoder for 4K HEVC or AV1, so 4K sources would fail."
                        else -> "Your screen shows up to ${r.screenHeight}p, so 4K only uses more data."
                    },
                ) { it.maxQuality = limit },
            )
        }
        // HDR
        val screenHdr = r.hdr.any { it != "Dolby Vision" }
        val screenDv = "Dolby Vision" in r.hdr
        val dvDecoder = r.plays("dv_p5") || r.plays("dv_p8")
        val hdr = when {
            r.hdr.isEmpty() -> 1
            screenDv && !dvDecoder -> 3
            else -> 0
        }
        // Prefer Dolby Vision and Prefer HDR are Auto with a preference, so they suit wherever Auto does; No Dolby Vision
        // is a choice of its own, not a mistake to put right.
        if (s.hdrMode != hdr && !(hdr == 1 && s.hdrMode == 2) && !(hdr == 0 && s.hdrMode >= 3)) {
            add(
                Suggestion(
                    "HDR", PictureFilter.label(s.hdrMode), PictureFilter.label(hdr),
                    when (hdr) {
                        1 -> "Your screen doesn't report HDR, so HDR sources would look washed out."
                        3 -> "Your TV does Dolby Vision but this box can't decode it, so Dolby Vision sources would show odd colours."
                        else -> if (screenHdr) "Your screen shows ${r.hdr.joinToString()}; Auto picks what suits it." else "Auto picks what suits your screen."
                    },
                ) { it.hdrMode = hdr },
            )
        }
        // Frame rate
        val film = r.refreshRates.any { it in 23.5f..24.5f }
        val several = r.refreshRates.map { it.toInt() }.distinct().size > 1
        val fr = if (several) 2 else 0
        val frLabels = listOf("Off", "On", "On, switch back after")
        if ((fr == 0 && s.frameRateMode != 0) || (fr == 2 && s.frameRateMode == 0)) {
            add(
                Suggestion(
                    "Match frame rate", frLabels[s.frameRateMode.coerceIn(0, 2)], frLabels[fr],
                    if (several) "Your screen can switch between ${r.refreshRates.joinToString(", ") { formatRate(it) }} Hz" + (if (film) ", including 24 for films, so films play without judder." else ".")
                    else "Your screen only offers one refresh rate, so switching does nothing but cause a black flash.",
                ) { it.frameRateMode = fr },
            )
        }
    }

    fun formatRate(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else "%.2f".format(f).trimEnd('0').trimEnd('.')

    // ---- saving

    private fun encode(r: Result): JSONObject = JSONObject()
        .put("at", r.at)
        .put("full", r.full)
        .put("video", JSONObject().also { o -> r.video.forEach { (k, v) -> o.put(k, v.name) } })
        .put("hw", JSONObject().also { o -> r.hardware.forEach { (k, v) -> o.put(k, v) } })
        .put("pass", JSONObject().also { o -> r.passthrough.forEach { (k, v) -> o.put(k, v) } })
        .put("w", r.screenWidth)
        .put("h", r.screenHeight)
        .put("rates", org.json.JSONArray(r.refreshRates.map { it.toDouble() }))
        .put("hdr", org.json.JSONArray(r.hdr))

    private fun decode(o: JSONObject): Result {
        val v = o.optJSONObject("video") ?: JSONObject()
        val hw = o.optJSONObject("hw") ?: JSONObject()
        val pass = o.optJSONObject("pass") ?: JSONObject()
        val rates = o.optJSONArray("rates")
        val hdr = o.optJSONArray("hdr")
        return Result(
            at = o.optLong("at"),
            full = o.optBoolean("full"),
            video = v.keys().asSequence().associateWith { k -> runCatching { Level.valueOf(v.getString(k)) }.getOrDefault(Level.No) },
            hardware = hw.keys().asSequence().associateWith { hw.getString(it) },
            passthrough = pass.keys().asSequence().associateWith { pass.getBoolean(it) },
            screenWidth = o.optInt("w"),
            screenHeight = o.optInt("h"),
            refreshRates = (0 until (rates?.length() ?: 0)).map { rates!!.getDouble(it).toFloat() },
            hdr = (0 until (hdr?.length() ?: 0)).map { hdr!!.getString(it) },
        )
    }

    /** For screen tests: a made-up result. */
    fun sample(): Result = Result(
        at = 1_765_000_000_000, full = true,
        video = mapOf(
            "avc_1080" to Level.Yes, "avc_4k" to Level.Yes, "hevc_1080" to Level.Yes, "hevc_4k_10" to Level.Yes, "hevc_4k60" to Level.Yes,
            "hdr10plus" to Level.Yes, "dv_p5" to Level.Yes, "dv_p8" to Level.Yes, "dv_p7" to Level.No,
            "av1_1080" to Level.Yes, "av1_4k_10" to Level.Software, "vp9_4k" to Level.Yes, "vc1" to Level.No, "mpeg4" to Level.Software,
        ),
        hardware = emptyMap(),
        passthrough = mapOf("ac3" to true, "eac3" to true, "atmos" to true, "truehd" to false, "dts" to false, "dtshd" to false),
        screenWidth = 3840, screenHeight = 2160, refreshRates = listOf(23.976f, 24f, 25f, 50f, 59.94f, 60f), hdr = listOf("HDR10", "HLG", "Dolby Vision"),
    )
}
