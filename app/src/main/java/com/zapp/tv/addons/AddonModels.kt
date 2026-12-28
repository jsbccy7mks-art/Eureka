package com.zapp.tv.addons

/** One extra parameter a catalogue accepts, e.g. "search", "genre" or "skip". */
data class ExtraDef(val name: String, val isRequired: Boolean, val options: List<String>)

data class CatalogDef(val type: String, val id: String, val name: String, val extras: List<ExtraDef>) {
    val searchable: Boolean get() = extras.any { it.name == "search" }

    /** Catalogues that can be shown as a plain row (no required filter or search term). */
    val browsable: Boolean get() = extras.none { it.isRequired }

    val pageable: Boolean get() = extras.any { it.name == "skip" }
}

data class ResourceDef(val name: String, val types: List<String>?, val idPrefixes: List<String>?)

data class Manifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val logo: String?,
    val types: List<String>,
    val idPrefixes: List<String>?,
    val resources: List<ResourceDef>,
    val catalogs: List<CatalogDef>,
    val configurationRequired: Boolean,
) {
    /** Whether this add-on answers [resource] requests for this type and id. */
    fun supports(resource: String, type: String, id: String): Boolean {
        val r = resources.firstOrNull { it.name == resource } ?: return false
        val types = r.types ?: this.types
        if (types.isNotEmpty() && type !in types) return false
        val prefixes = r.idPrefixes ?: idPrefixes
        if (prefixes.isNullOrEmpty()) return true
        return prefixes.any { id.startsWith(it) }
    }
}

/** A title in a catalogue row. */
data class MetaPreview(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    val posterShape: String,
    val background: String?,
    val logo: String?,
    val description: String?,
    val releaseInfo: String?,
    val imdbRating: String?,
    val genres: List<String>,
)

/** An episode (or for some add-ons a part of a film). */
data class Video(
    val id: String,
    val title: String,
    val season: Int?,
    val episode: Int?,
    val released: String?,
    val thumbnail: String?,
    val overview: String?,
)

data class MetaDetail(
    val preview: MetaPreview,
    val runtime: String?,
    val cast: List<String>,
    val directors: List<String>,
    val videos: List<Video>,
    val trailerYoutube: String?,
    /** Cast with roles and photos, when the add-on provides them (Cinemeta does). */
    val people: List<Person> = emptyList(),
    val writers: List<String> = emptyList(),
    val country: String? = null,
    val awards: String? = null,
    val released: String? = null,
)

data class Person(val name: String, val role: String?, val photo: String?)

/** One playable (or not directly playable) source from an add-on. */
data class StreamItem(
    val addonName: String,
    val url: String?,
    val infoHash: String?,
    val fileIdx: Int?,
    val externalUrl: String?,
    val ytId: String?,
    val name: String,
    val description: String,
    val headers: Map<String, String>,
    val filename: String?,
    val bingeGroup: String?,
    /** Trackers for a torrent source. */
    val trackers: List<String> = emptyList(),
    /** For sources an add-on leaves to the app to resolve: the debrid service it suggests. */
    val resolveService: String? = null,
    /** The add-on says the service already has it (client-resolve sources). */
    val cachedHint: Boolean? = null,
    /** Moves it up or down the order: a version in another language than yours comes after every one in yours. */
    val nudge: Int = 0,
) {
    val playable: Boolean get() = !url.isNullOrBlank()

    // Worked out once per source (they were re-read with regular expressions on every redraw of the list).
    private val text: String by lazy { plainLetters("$name\n$description\n${filename.orEmpty()}") }

    val quality: String? by lazy { run {
            val t = text.lowercase()
            return@lazy when {
                "2160" in t || Regex("\\b4k\\b").containsMatchIn(t) || "uhd" in t -> "4K"
                "1080" in t -> "1080p"
                "720" in t -> "720p"
                "480" in t -> "480p"
                else -> null
            }
        } }

    val size: String? by lazy { Regex("(\\d+(?:[.,]\\d+)?)\\s?(GB|MB|GiB|MiB)", RegexOption.IGNORE_CASE).find(text)?.value }

    val sizeBytes: Long by lazy { run {
            val m = Regex("(\\d+(?:[.,]\\d+)?)\\s?(GB|MB|GiB|MiB)", RegexOption.IGNORE_CASE).find(text) ?: return@lazy 0
            val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@lazy 0
            val unit = m.groupValues[2].lowercase()
            return@lazy (n * if (unit.startsWith("g")) 1_073_741_824.0 else 1_048_576.0).toLong()
        } }

    /** Quality as a number for sorting and limits: 2160, 1080, 720, 480 or 0 when unknown. */
    val qualityRank: Int by lazy { when (quality) {
            "4K" -> 2160
            "1080p" -> 1080
            "720p" -> 720
            "480p" -> 480
            else -> 0
        } }

    /**
     * Whether an add-on says this link is ready (already on the debrid service). Add-ons mark this in the
     * name: "[RD+]" or a lightning bolt for ready, "download" or an hourglass for not yet.
     */
    val markedReady: Boolean? by lazy { run {
            cachedHint?.let { return@lazy it }
            val t = "$name $description"
            val lower = t.lowercase()
            return@lazy when {
                "download]" in lower || "\u23F3" in t || "uncached" in lower || "not cached" in lower -> false
                "+]" in t || "\u26A1" in t || "instant" in lower || "cached" in lower -> true
                else -> null
            }
        } }

    /**
     * The picture, from the release name: 0 normal (SDR), 1 HDR (HDR10, HDR10+, HLG), 2 Dolby Vision
     * with an HDR fallback (DV HDR10), 3 Dolby Vision only (often no fallback: odd colours without DV).
     */
    val pictureKind: Int by lazy { run {
            val t = text.lowercase() + "\n" + bingeGroup.orEmpty().lowercase()
            val dv = DOLBY_VISION.containsMatchIn(t)
            val hdr = "hdr" in t || "hlg" in t
            return@lazy when {
                dv && hdr -> 2
                dv -> 3
                hdr -> 1
                else -> 0
            }
        } }

    /** Tags such as HDR, Dolby Vision, HEVC or Atmos found in the description. */
    val tags: List<String> by lazy { run {
            val t = text.lowercase()
            return@lazy buildList {
                if (DOLBY_VISION.containsMatchIn(t)) add("Dolby Vision")
                if ("hdr" in t) add("HDR")
                if ("hevc" in t || "x265" in t || "h265" in t || "h.265" in t) add("HEVC")
                if ("atmos" in t) add("Atmos")
                if ("remux" in t) add("Remux")
            }
        } }
}

/**
 * Dolby Vision in a release's name, however it's written: "Dolby.Vision", "DoVi", "DV", "DV.HDR10", "DVHDR", "DV P8", "dvhe".
 * (Not inside another word: DVDRip, Ludovico.)
 */
private val DOLBY_VISION = Regex(
    "dolby[\\s._-]*vision|(?<![a-z])dovi(?![a-z])|(?<![a-z0-9])dv(?:[\\s._-]?p?\\d{1,2})?(?![a-z0-9])|" +
        "(?<![a-z0-9])dv[\\s._+&|/-]*hdr|hdr(?:10)?\\+?[\\s._+&|/-]*dv(?![a-z0-9])|(?<![a-z0-9])dvh[e1](?![a-z0-9])",
)

private const val SMALL_CAPITALS = "\u1D00\u0299\u1D04\u1D05\u1D07\uA730\u0262\u029C\u026A\u1D0A\u1D0B\u029F\u1D0D\u0274\u1D0F\u1D18\u01EB\u0280\uA731\u1D1B\u1D1C\u1D20\u1D21\u028F\u1D22"
private const val THEIR_LETTERS = "abcdefghijklmnopqrstuvwyz"

/** Some add-ons dress their text up in small capitals or bold symbols: the same in ordinary letters, so it can be read. */
internal fun plainLetters(s: String): String {
    if (s.none { it > '\u2000' || it in SMALL_CAPITALS }) return s
    return buildString {
        for (c in java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC)) {
            val i = SMALL_CAPITALS.indexOf(c)
            append(if (i >= 0) THEIR_LETTERS[i] else c)
        }
    }
}

/** A subtitle file offered by a subtitles add-on (OpenSubtitles and similar). */
data class ExternalSubtitle(val url: String, val lang: String, val addonName: String)
