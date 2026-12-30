package com.zapp.tv.data

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

/** A stretch of time. */
internal data class Span(val start: Long, val stop: Long)

/** Times, to the minute, in as little memory as they need (a guide has hundreds of thousands). */
internal class Minutes {
    private var all = IntArray(8)
    var size = 0
        private set

    fun add(at: Long) {
        if (size == all.size) all = all.copyOf(size * 2)
        all[size++] = (at / MINUTE).toInt()
    }

    fun inOrder(moved: Int = 0): IntArray = IntArray(size) { all[it] + moved }.also { it.sort() }
}

/** When one channel's guide says something, so that only the rest is filled from other guides. */
internal class Cover {
    /** Start, stop, start, stop… in order, never touching each other. */
    private var runs = LongArray(4)
    private var size = 0
    private val starts = Minutes()

    fun add(start: Long, stop: Long) {
        if (stop <= start) return
        starts.add(start)
        // Nearly always the next programme after the last one.
        if (size == 0 || start > runs[size - 1] + MINUTE) return put(start, stop)
        if (start >= runs[size - 2]) {
            if (stop > runs[size - 1]) runs[size - 1] = stop
            return
        }
        val all = (list() + Span(start, stop)).sortedBy { it.start }
        size = 0
        for (s in all) if (size > 0 && s.start <= runs[size - 1] + MINUTE) runs[size - 1] = maxOf(runs[size - 1], s.stop) else put(s.start, s.stop)
    }

    private fun put(start: Long, stop: Long) {
        if (size == runs.size) runs = runs.copyOf(size * 2)
        runs[size++] = start
        runs[size++] = stop
    }

    fun list(): List<Span> = (0 until size step 2).map { Span(runs[it], runs[it + 1]) }

    /** The stretches between [from] and [to] with nothing in them. Under a quarter of an hour is only the guide being untidy. */
    fun gaps(from: Long, to: Long): List<Span> {
        val out = ArrayList<Span>(2)
        var at = from
        for (s in list()) {
            if (minOf(s.start, to) - at >= 15 * MINUTE) out.add(Span(at, minOf(s.start, to)))
            at = maxOf(at, s.stop)
        }
        if (to - at >= 15 * MINUTE) out.add(Span(at, to))
        return out
    }

    /** The gaps worth filling now: the one you're in, and any that begins in the next day (the guide is read again well before the end of that). */
    fun holes(now: Long): List<Span> = gaps(now - 3 * HOUR, now + 48 * HOUR).filter { it.stop > now + 5 * MINUTE && it.start < now + 24 * HOUR }

    /** What's missing once this guide has run out, if that's soon. */
    fun tail(now: Long): List<Span> = holes(now).filter { it.stop == now + 48 * HOUR }

    /**
     * Whether a guide whose programmes begin at [theirs] (moved by [shift] minutes) could be for the same channel at the
     * same times: where both say something, half of one's beginnings are in the other. With too little to compare, yes.
     */
    fun agrees(theirs: Minutes, shift: Int): Boolean {
        val a = starts.inOrder()
        val b = theirs.inOrder(shift)
        if (a.isEmpty() || b.isEmpty()) return true
        val both = (maxOf(a.first(), b.first()) - 5)..(minOf(a.last(), b.last()) + 5)
        val mine = a.filter { it in both }
        val others = b.filter { it in both }
        if (mine.size < 3 || others.size < 3) return true
        fun shared(x: List<Int>, y: List<Int>): Boolean = x.count { t -> y.binarySearch(t).let { i -> i >= 0 || listOf(-i - 1, -i - 2).any { k -> k in y.indices && kotlin.math.abs(y[k] - t) <= 5 } } } * 2 >= x.size
        return shared(mine, others) || shared(others, mine)
    }

    companion object {
        /** The parts of a programme that fall in [gaps]. A last few minutes left over from cutting one are dropped. */
        fun pieces(gaps: List<Span>, start: Long, stop: Long): List<Span> = gaps.mapNotNull { g ->
            val a = maxOf(g.start, start)
            val b = minOf(g.stop, stop)
            Span(a, b).takeIf { b - a >= 5 * MINUTE || (b > a && b - a == stop - start) }
        }
    }
}
