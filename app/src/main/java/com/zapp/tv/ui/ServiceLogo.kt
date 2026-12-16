package com.zapp.tv.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow
import kotlin.math.roundToInt

/** A streaming service's logo, cropped to its visible part and sized for a row title; [dark] when it would be lost on the page. */
private class ServiceLogoArt(val image: ImageBitmap, val dark: Boolean)

private val serviceLogoArt = ConcurrentHashMap<String, ServiceLogoArt>()

/** Services whose logo comes with the app (res/drawable-nodpi) instead of from TMDB, because TMDB's is mostly black. */
private val bundledLogos = mapOf("hbo-max" to com.zapp.tv.R.drawable.logo_hbo_max)

private fun linear(v: Int): Double {
    val c = v / 255.0
    return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

/** Crops the empty border, judges the logo's brightness (too dark to read on the dark page), and scales it to [heightPx] tall. */
private fun prepareLogo(src: Bitmap, heightPx: Int): ServiceLogoArt? {
    val w = src.width
    val h = src.height
    if (w < 2 || h < 2) return null
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    var minX = w
    var minY = h
    var maxX = -1
    var maxY = -1
    var lum = 0.0
    var weight = 0.0
    for (y in 0 until h) {
        for (x in 0 until w) {
            val c = px[y * w + x]
            val a = c ushr 24
            if (a < 24) continue
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            // Every other pixel is plenty for the brightness.
            if ((x + y) % 2 == 0) {
                val l = 0.2126 * linear((c shr 16) and 255) + 0.7152 * linear((c shr 8) and 255) + 0.0722 * linear(c and 255)
                lum += l * a
                weight += a
            }
        }
    }
    if (maxX < minX || maxY < minY || weight <= 0.0) return null
    val cw = maxX - minX + 1
    val ch = maxY - minY + 1
    val crop = Bitmap.createBitmap(src, minX, minY, cw, ch)
    val targetW = (cw.toFloat() / ch * heightPx).roundToInt().coerceIn(1, heightPx * 8)
    val scaled = Bitmap.createScaledBitmap(crop, targetW, heightPx, true)
    // About the brightness of a mid grey or less (red and blue brands are above it): white instead, so it can be seen.
    return ServiceLogoArt(scaled.asImageBitmap(), dark = lum / weight < 0.06)
}

/** Faint black copies stepping down and out from the logo: (across, down, strength). */
private val logoShadow = listOf(
    Triple(0f, 1f, 0.20f),
    Triple(0f, 2f, 0.18f),
    Triple(-1f, 2f, 0.12f),
    Triple(1f, 2f, 0.12f),
    Triple(0f, 3.5f, 0.12f),
    Triple(0f, 5f, 0.08f),
)

/**
 * A Top 10 service's wide logo (TMDB's network logo) in its brand colours with a soft drop shadow, drawn
 * white when it's too dark to see on the page. Shows nothing for a service without one, or without a
 * TMDB key, so the row keeps just its title.
 */
@Composable
internal fun ServiceLogoMark(mvm: MediaViewModel, serviceId: String) {
    val net = com.zapp.tv.data.Top10.NETWORKS[serviceId] ?: return
    val context = LocalContext.current
    val dens = LocalDensity.current
    val height = if (LookState.look == Look.Bold) 24.dp else 20.dp
    val heightPx = with(dens) { height.roundToPx() }
    val logo by produceState<ServiceLogoArt?>(null, serviceId, heightPx) {
        val bundled = bundledLogos[serviceId]
        val url = if (bundled == null) (mvm.tmdb.networkLogo(net.first, net.second) ?: return@produceState) else null
        val key = "${bundled ?: url}|$heightPx"
        serviceLogoArt[key]?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            try {
                val bitmap: Bitmap? = if (bundled != null) {
                    BitmapFactory.decodeResource(context.resources, bundled)
                } else {
                    val req = ImageRequest.Builder(context).data(url).size(600).allowHardware(false).build()
                    (SingletonImageLoader.get(context).execute(req) as? SuccessResult)?.image?.toBitmap()
                }
                if (bitmap == null) null else prepareLogo(bitmap, heightPx)
            } catch (e: Exception) {
                null
            }
        }?.also { serviceLogoArt[key] = it }
    }
    val art = logo ?: return
    val img = art.image
    Canvas(Modifier.size(with(dens) { img.width.toDp() }, with(dens) { img.height.toDp() })) {
        val dst = IntSize(img.width, img.height)
        val shade = ColorFilter.tint(Color.Black)
        val px1 = this.density
        for ((dx, dy, a) in logoShadow) {
            drawImage(img, dstOffset = IntOffset((dx * px1).roundToInt(), (dy * px1).roundToInt()), dstSize = dst, alpha = a, colorFilter = shade)
        }
        drawImage(img, dstSize = dst, colorFilter = if (art.dark) ColorFilter.tint(Color.White) else null)
    }
}
