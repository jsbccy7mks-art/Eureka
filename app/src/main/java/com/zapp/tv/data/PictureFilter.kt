package com.zapp.tv.data

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import com.zapp.tv.addons.StreamItem

/**
 * Settings, Playback, HDR: which sources to hide or put last, by their picture (SDR, HDR, Dolby
 * Vision), and in Auto by what this TV and box say they can show.
 */
object PictureFilter {
    /** HDR types the screen reports (Display.HdrCapabilities), read once. */
    @Volatile private var caps: IntArray? = null

    private fun supported(context: Context): IntArray = caps ?: runCatching {
        val dm = context.getSystemService(DisplayManager::class.java)
        @Suppress("DEPRECATION")
        dm.getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities?.supportedHdrTypes
    }.getOrNull().let { it ?: IntArray(0) }.also { caps = it }

    fun screenHasHdr(context: Context): Boolean = supported(context).any {
        it == Display.HdrCapabilities.HDR_TYPE_HDR10 || it == Display.HdrCapabilities.HDR_TYPE_HLG || it == Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS
    }

    fun screenHasDolbyVision(context: Context): Boolean = supported(context).any { it == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION }

    /** False when the setting hides this source. */
    fun keep(context: Context, mode: Int, s: StreamItem): Boolean {
        val k = s.pictureKind
        return when (mode) {
            2 -> k == 0
            3 -> k < 2
            // Auto: Dolby Vision with no HDR fallback plays with wrong colours without Dolby Vision.
            else -> !(k == 3 && !screenHasDolbyVision(context))
        }
    }

    /**
     * A sorting nudge: below zero puts a source after the others (the ready ones still lead).
     * Prefer Dolby Vision / Prefer HDR lift those versions above normal ones of the same quality
     * (more than a trusted release and a good record together, less than a step in quality).
     */
    fun bonus(context: Context, mode: Int, s: StreamItem): Int {
        val k = s.pictureKind
        if (k == 0) return 0
        return bonusFor(mode, k, screenHasDolbyVision(context), screenHasHdr(context))
    }

    /** [bonus] for a picture kind (0 SDR, 1 HDR, 2 Dolby Vision with HDR, 3 Dolby Vision only) and screen. */
    internal fun bonusFor(mode: Int, k: Int, screenDv: Boolean, screenHdr: Boolean): Int {
        if (k == 0) return 0
        val avoid = when (mode) {
            1 -> true
            0, 4, 5 -> if (k >= 2) !screenDv && !screenHdr else !screenHdr
            else -> false
        }
        if (avoid) return -5_000
        val dv = k >= 2
        return when (mode) {
            4 -> if (dv) FIRST else SECOND
            5 -> if (dv) SECOND else FIRST
            else -> 0
        }
    }

    // Both stay above the most that other nudges give a plain SDR source (a top release group 300 + a good record 180), so
    // within one resolution a preferred picture always leads; and the first stays under a step in quality (a 1080p never
    // jumps a 4K). The second is a little below the first, so Prefer HDR still puts HDR ahead of Dolby Vision and the reverse.
    const val FIRST = 590
    const val SECOND = 520

    /** Every choice, in the order the setting lists them (the number is what's saved). */
    val choices = listOf(0, 4, 5, 1, 2, 3)

    fun label(mode: Int): String = when (mode) {
        1 -> "Prefer SDR"
        2 -> "SDR only"
        3 -> "No Dolby Vision"
        4 -> "Prefer Dolby Vision"
        5 -> "Prefer HDR"
        else -> "Auto"
    }
}
