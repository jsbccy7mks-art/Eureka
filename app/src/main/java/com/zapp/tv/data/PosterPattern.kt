package com.zapp.tv.data

/**
 * A poster link with the title's IMDb number left as a blank, like
 * `https://btttr.cc/poster-n/imdb/poster-default/{imdb_id}.jpg?tag=none` (Better Posters).
 * Axon fills the blank in for every film and series that has an IMDb number.
 */
object PosterPattern {
    /** Better Posters (btttr.cc), plain posters with no tags. */
    const val DEFAULT = "https://btttr.cc/poster-n/imdb/poster-default/{imdb_id}.jpg?tag=none"

    /** Where the IMDb number goes ({imdb_id} is the usual one; {id} works too). */
    private val blanks = listOf("{imdb_id}", "{id}")
    private val imdbId = Regex("^tt\\d{5,12}$")

    /** True for a web link with a blank in it and no spaces. */
    fun valid(pattern: String): Boolean {
        val p = pattern.trim()
        return (p.startsWith("https://") || p.startsWith("http://")) &&
            p.none { it.isWhitespace() } &&
            blanks.any { it in p }
    }

    /** What's saved, or the default if it's empty or not a usable link. */
    fun orDefault(saved: String?): String = saved?.trim()?.takeIf { valid(it) } ?: DEFAULT

    /**
     * The poster link for [id] (an IMDb id, or an episode id that starts with one), or null when the
     * pattern is empty or the title has no IMDb number (the normal poster is used then).
     */
    fun expand(pattern: String, id: String): String? {
        val p = pattern.trim()
        if (p.isEmpty()) return null
        val imdb = id.substringBefore(':')
        if (!imdbId.matches(imdb)) return null
        return blanks.fold(p) { acc, blank -> acc.replace(blank, imdb) }
    }

    /** The site the link goes to, for showing in Settings. */
    fun site(pattern: String): String =
        pattern.trim().substringAfter("://").substringBefore('/').substringBefore('?').ifBlank { "your link" }
}
