package com.zapp.tv.data

import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Something a profile did with a title, as a taste signal: up for liked, down for not. */
data class TasteSignal(val id: String, val type: String, val name: String, val weight: Double, val kind: String, val at: Long)

/** What a title is made of, for taste: genres, people, keywords, era, language. */
data class TitleFeatures(
    val id: String,
    val type: String,
    val name: String,
    val genres: List<Int>,
    val cast: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val creators: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val year: Int = 0,
    val language: String? = null,
    val runtime: Int = 0,
    val vote: Double = 0.0,
    val votes: Int = 0,
    val certification: String? = null,
)

/**
 * Picks' taste model, worked out on the box from what each profile really does: what they finish,
 * binge, stop early and rate. No account, no outside service; TMDB only supplies what titles are
 * made of. Everything here is plain arithmetic, so it's quick and testable.
 */
object Taste {
    // ---- signals

    /** Signals from ratings (they win) and watching, newer counting more. */
    fun signals(ratings: List<RatedTitle>, progress: List<WatchProgress>, now: Long = System.currentTimeMillis()): List<TasteSignal> {
        val out = LinkedHashMap<String, TasteSignal>()
        val day = 86_400_000.0
        fun recency(at: Long) = max(0.4, 0.5.pow(((now - at).coerceAtLeast(0) / day) / 240.0))
        progress.groupBy { it.metaId }.forEach { (id, rows) ->
            val first = rows.first()
            val last = rows.maxOf { it.updatedAt }
            val age = (now - last) / day
            val name = first.name
            val sig: Pair<Double, String>? = if (first.type == "movie") {
                val p = rows.maxByOrNull { it.updatedAt }!!
                val f = if (p.duration > 0) p.position.toDouble() / p.duration else 0.0
                when {
                    p.watched || f >= 0.9 -> 1.2 to "finished"
                    age < 2 -> null
                    f < 0.3 && p.position > 10 * 60_000 -> -1.0 to "stopped"
                    f < 0.3 && p.position > 60_000 -> -0.3 to "stopped"
                    p.hidden && f < 0.5 -> -0.5 to "stopped"
                    else -> null
                }
            } else {
                val eps = rows.count { it.videoId != it.metaId && it.watched }
                when {
                    eps >= 5 -> 2.0 to "binged"
                    eps >= 2 -> 1.0 to "finished"
                    eps <= 1 && age > 14 -> -0.5 to "stopped"
                    else -> null
                }
            }
            sig?.let { (w, kind) -> out[id] = TasteSignal(id, first.type, name, w * recency(last), kind, last) }
        }
        ratings.forEach { r ->
            val w = when (r.rating) {
                Rating.Love -> 3.0
                Rating.Like -> 1.5
                Rating.Dislike -> -2.5
            }
            out[r.metaId] = TasteSignal(r.metaId, r.type, r.name, w * recency(r.at), r.rating.name.lowercase(), r.at)
        }
        return out.values.sortedByDescending { it.at }
    }

    // ---- features

    /** Series genres folded into film ones, so a taste for sci-fi films carries to sci-fi series. */
    fun foldGenre(g: Int): List<Int> = when (g) {
        10765 -> listOf(878, 14)
        10759 -> listOf(28, 12)
        10768 -> listOf(10752)
        10762 -> listOf(10751)
        else -> listOf(g)
    }

    /** Words TMDB uses as keywords that say nothing about taste. */
    private val dullKeywords = setOf(
        "based on novel or book", "duringcreditsstinger", "aftercreditsstinger", "woman director", "sequel", "remake",
        "based on comic", "based on true story", "biography", "3d", "imax", "anime", "live action remake", "duringcreditsstingers",
    )

    /** A title's features and how much each one counts. */
    fun featuresOf(f: TitleFeatures): List<Pair<String, Double>> = buildList {
        f.genres.flatMap { foldGenre(it) }.distinct().forEach { add("g:$it" to 0.7) }
        f.cast.take(4).forEach { add("p:$it" to 0.8) }
        f.directors.take(2).forEach { add("d:$it" to 1.3) }
        f.creators.take(2).forEach { add("c:$it" to 1.0) }
        f.keywords.map { it.lowercase() }.filter { it !in dullKeywords }.take(8).forEach { add("k:$it" to 0.5) }
        if (f.year > 1900) add("y:${f.year / 10 * 10}" to 0.3)
        f.language?.let { add("l:$it" to if (it == "en") 0.15 else 0.4) }
    }

    /** What a profile likes: a weight per feature, and which titles each one came from. */
    class Model(val weights: Map<String, Double>, val from: Map<String, List<String>>, val signals: List<TasteSignal>) {
        val empty get() = signals.none { it.weight > 0 }
        fun weight(f: String) = weights[f] ?: 0.0
    }

    fun build(signals: List<TasteSignal>, features: Map<String, TitleFeatures>): Model {
        val w = HashMap<String, Double>()
        val from = HashMap<String, MutableList<String>>()
        for (s in signals) {
            val f = features[s.id] ?: continue
            for ((key, fw) in featuresOf(f)) {
                w[key] = (w[key] ?: 0.0) + s.weight * fw
                if (s.weight > 0) from.getOrPut(key) { mutableListOf() }.let { if (s.name !in it) it.add(s.name) }
            }
        }
        return Model(w, from, signals)
    }

    /** How well a title fits: about -3 to +3, with a little for being well thought of. */
    fun score(m: Model, f: TitleFeatures): Double {
        val feats = featuresOf(f)
        if (feats.isEmpty()) return 0.0
        val s = feats.sumOf { (k, fw) -> m.weight(k) * fw } / sqrt(feats.size.toDouble())
        val prior = if (f.votes >= 200) (f.vote - 6.6) * 0.35 else -0.2
        return s + prior
    }

    /** The same, as the "% match" on details pages. */
    fun percent(m: Model, f: TitleFeatures): Int = (50 + 49 * kotlin.math.tanh(score(m, f) / 3.0)).toInt().coerceIn(1, 99)

    // ---- reasons

    /**
     * Why a title is suggested, in a plain sentence: its strongest link to what you like. [seed] is
     * the title it was found through ("People who loved Arrival also watched this"), if any.
     */
    fun reason(m: Model, f: TitleFeatures, seed: TasteSignal? = null): String {
        val parts = featuresOf(f).map { (k, fw) -> k to m.weight(k) * fw }.filter { it.second > 0.4 }.sortedByDescending { it.second }
        fun fromOf(k: String) = m.from[k].orEmpty().filter { it != f.name }
        for ((k, _) in parts.take(4)) {
            val src = fromOf(k)
            when {
                k.startsWith("d:") && src.size >= 2 -> return "Because you love ${k.drop(2)}'s films"
                k.startsWith("d:") && src.size == 1 -> return "From the director of ${src[0]}"
                k.startsWith("c:") && src.isNotEmpty() -> return "From the maker of ${src[0]}"
            }
        }
        if (seed != null && seed.weight >= 2.5) return "Because you loved ${seed.name}"
        for ((k, _) in parts.take(4)) {
            val src = fromOf(k)
            when {
                k.startsWith("p:") && src.size >= 2 -> return "Because you like ${k.drop(2)}"
                k.startsWith("p:") && src.size == 1 -> return "With ${k.drop(2)}, from ${src[0]}"
            }
        }
        if (seed != null && seed.weight > 0) return if (seed.kind == "binged") "Because you binged ${seed.name}" else "Because you watched ${seed.name}"
        parts.firstOrNull { it.first.startsWith("k:") && fromOf(it.first).size >= 2 }?.let { return "More ${it.first.drop(2)} stories, like ${fromOf(it.first)[0]}" }
        val genres = f.genres.flatMap { foldGenre(it) }.distinct().filter { m.weight("g:$it") > 0 }.sortedByDescending { m.weight("g:$it") }
        if (genres.size >= 2) comboName(genres[0], genres[1])?.let { return "Like the $it you enjoy" }
        genres.firstOrNull()?.let { g -> return "Your kind of ${genreWord(g)}" }
        return if (f.vote >= 7.5) "Highly rated, and new to you" else "Something different"
    }

    // ---- your taste, in words

    fun summary(m: Model): String? {
        if (m.empty) return null
        val genres = m.weights.filter { it.key.startsWith("g:") && it.value > 0.8 }.entries.sortedByDescending { it.value }.take(2)
            .mapNotNull { it.key.drop(2).toIntOrNull()?.let(::genreWord) }
        val people = m.weights.filter { (it.key.startsWith("d:") || it.key.startsWith("c:")) && it.value > 1.5 }.entries.sortedByDescending { it.value }
            .take(2).map { it.key.drop(2) }
        val avoid = m.weights.filter { it.key.startsWith("g:") && it.value < -1.0 }.entries.minByOrNull { it.value }?.key?.drop(2)?.toIntOrNull()?.let(::genreWord)
        if (genres.isEmpty() && people.isEmpty()) return null
        val sb = StringBuilder("You love ")
        sb.append(if (genres.isEmpty()) "a bit of everything" else genres.joinToString(" and "))
        if (people.isNotEmpty()) sb.append(", especially ").append(people.joinToString(" and "))
        sb.append('.')
        avoid?.let { sb.append(" You rarely stick with $it.") }
        return sb.toString()
    }

    // ---- taste clusters: your separate tastes, each its own row

    data class Cluster(val genres: List<Int>, val name: String, val titles: List<String>, val strength: Double)

    /** Up to [max] separate tastes (sci-fi thrillers and comfort comedies, not one blend of both). */
    fun clusters(m: Model, features: Map<String, TitleFeatures>, max: Int = 3): List<Cluster> {
        val groups = HashMap<List<Int>, MutableList<TasteSignal>>()
        for (s in m.signals.filter { it.weight > 0 }) {
            val f = features[s.id] ?: continue
            val g = f.genres.flatMap { foldGenre(it) }.distinct().sortedByDescending { m.weight("g:$it") }.take(2)
            if (g.size < 2) continue
            groups.getOrPut(g.sorted()) { mutableListOf() }.add(s)
        }
        return groups.entries
            .map { (g, list) -> Cluster(g, comboName(g[0], g[1]) ?: "${genreWord(g[0])} and ${genreWord(g[1])}", list.map { it.name }, list.sumOf { it.weight }) }
            .filter { it.titles.size >= 2 && it.strength >= 2.0 }
            .sortedByDescending { it.strength }
            .distinctBy { it.name }
            .take(max)
    }

    private val combos = mapOf(
        setOf(878, 53) to "sci-fi thrillers", setOf(878, 28) to "sci-fi action", setOf(878, 18) to "thoughtful sci-fi",
        setOf(878, 12) to "sci-fi adventures", setOf(878, 9648) to "sci-fi mysteries", setOf(878, 27) to "sci-fi horror",
        setOf(35, 10749) to "romcoms", setOf(35, 18) to "comedy dramas", setOf(35, 80) to "crime comedies",
        setOf(35, 28) to "action comedies", setOf(35, 10751) to "family comedies", setOf(35, 16) to "animated comedies",
        setOf(80, 18) to "crime dramas", setOf(80, 53) to "crime thrillers", setOf(80, 28) to "crime action",
        setOf(80, 9648) to "whodunnits", setOf(27, 53) to "horror thrillers", setOf(27, 9648) to "mystery horror",
        setOf(16, 10751) to "family animation", setOf(16, 12) to "animated adventures", setOf(28, 12) to "action adventures",
        setOf(28, 53) to "action thrillers", setOf(18, 36) to "period dramas", setOf(18, 10749) to "love stories",
        setOf(18, 10752) to "war dramas", setOf(14, 12) to "fantasy adventures", setOf(14, 18) to "fantasy dramas",
        setOf(9648, 53) to "mystery thrillers", setOf(18, 9648) to "mystery dramas", setOf(18, 53) to "tense dramas",
        setOf(12, 10751) to "family adventures", setOf(99, 36) to "history documentaries", setOf(10402, 18) to "music dramas",
        setOf(36, 10752) to "war history", setOf(37, 28) to "westerns", setOf(37, 18) to "westerns",
    )

    fun comboName(a: Int, b: Int): String? = combos[setOf(a, b)]

    fun genreWord(g: Int): String = when (g) {
        28 -> "action"; 12 -> "adventure"; 16 -> "animation"; 35 -> "comedy"; 80 -> "crime"; 99 -> "documentaries"
        18 -> "drama"; 10751 -> "family films"; 14 -> "fantasy"; 36 -> "history"; 27 -> "horror"; 10402 -> "music"
        9648 -> "mystery"; 10749 -> "romance"; 878 -> "sci-fi"; 53 -> "thrillers"; 10752 -> "war films"; 37 -> "westerns"
        10764 -> "reality TV"; 10767 -> "talk shows"; 10763 -> "news"; 10766 -> "soaps"; 10770 -> "TV films"
        else -> TMDB_GENRES[g]?.lowercase() ?: "films"
    }

    // ---- moods, length and era, for the Picks page

    data class Mood(val id: String, val label: String, val anyOf: Set<Int>, val noneOf: Set<Int> = emptySet())

    val moods = listOf(
        Mood("any", "Anything", emptySet()),
        Mood("feelgood", "Feel-good", setOf(35, 10751, 10402, 16, 10749), setOf(27, 53, 80, 10752)),
        Mood("thrilling", "Edge of your seat", setOf(53, 28, 80)),
        Mood("mind", "Mind-bending", setOf(878, 9648)),
        Mood("funny", "Funny", setOf(35), setOf(27)),
        Mood("romantic", "Romantic", setOf(10749)),
        Mood("dark", "Dark", setOf(80, 27), setOf(35, 10751, 16)),
        Mood("epic", "Epic", setOf(12, 14, 36, 10752)),
        Mood("scary", "Scary", setOf(27)),
        Mood("true", "True stories", setOf(99, 36)),
        Mood("family", "Family night", setOf(10751, 16), setOf(27, 53, 80)),
    )

    fun fitsMood(mood: Mood, genres: List<Int>): Boolean {
        val g = genres.flatMap { foldGenre(it) }
        return (mood.anyOf.isEmpty() || g.any { it in mood.anyOf }) && g.none { it in mood.noneOf }
    }
}
