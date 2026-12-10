package com.zapp.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/** One picture in the screensaver: a title's wide artwork and its logo. */
data class SaverSlide(val id: String, val name: String, val backdrop: String)

/**
 * The titles to show: what you're watching, then your library (each with wide artwork), shuffled.
 * Library entries keep no wide artwork of their own, so IMDb titles use Cinemeta's.
 */
fun saverSlides(progress: List<com.zapp.tv.data.WatchProgress>, library: List<com.zapp.tv.data.LibraryItem>): List<SaverSlide> {
    fun cinemeta(id: String) = id.substringBefore(':').takeIf { it.startsWith("tt") }?.let { "https://images.metahub.space/background/large/$it/img" }
    val out = LinkedHashMap<String, SaverSlide>()
    progress.filter { !it.hidden }.forEach { p ->
        val art = p.background ?: cinemeta(p.metaId) ?: return@forEach
        out.getOrPut(p.metaId) { SaverSlide(p.metaId, p.name, art) }
    }
    library.forEach { l ->
        val art = cinemeta(l.metaId) ?: return@forEach
        out.getOrPut(l.metaId) { SaverSlide(l.metaId, l.name, art) }
    }
    return out.values.shuffled()
}

/**
 * After a while with nothing pressed: your titles' artwork, one after another with a slow
 * crossfade (no zooming), the title's logo bottom left and the time top right. The logo and clock
 * move a little with each picture, so nothing sits in one place on the screen for long.
 * Any button closes it (the page underneath doesn't act on that press).
 */
@Composable
fun Screensaver(slides: List<SaverSlide>) {
    var at by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    fun request(url: String) = coil3.request.ImageRequest.Builder(ctx).data(url).size(1920, 1080).build()
    LaunchedEffect(slides) {
        if (slides.size < 2) return@LaunchedEffect
        while (true) {
            // Have the next picture ready before it's due.
            coil3.SingletonImageLoader.get(ctx).enqueue(request(slides[(at + 1) % slides.size].backdrop))
            delay(12_000)
            at = (at + 1) % slides.size
        }
    }
    val now = rememberNow(10_000)
    val timeFormat = rememberTimeFormat()
    val dateFormat = remember { java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.UK) }
    // Three resting places for the logo and clock, in turn.
    val nudge = listOf(0, 18, -14)[at % 3].dp

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val slide = slides.getOrNull(at)
        Crossfade(targetState = slide, animationSpec = tween(1_600), label = "saver") { s ->
            Box(Modifier.fillMaxSize()) {
                if (s != null) {
                    AsyncImage(
                        model = remember(s.backdrop) { request(s.backdrop) },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Darker towards the bottom left (for the logo) and a touch at the top right (the clock).
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xB3000000))))
                    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0x66000000), Color.Transparent), center = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY, 0f), radius = 900f)))
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 64.dp, bottom = 56.dp)
                            .offset(x = nudge, y = -nudge / 2),
                    ) {
                        TitleLogo(s.id, null, s.name, Modifier.height(86.dp).widthIn(max = 340.dp), alignment = Alignment.BottomStart) {
                            MovieTitle(s.name, 30.sp, maxLines = 2, modifier = Modifier.widthIn(max = 420.dp))
                        }
                    }
                } else {
                    // Nothing in your library yet: the logo, quietly, with the time.
                    ZappLogo(30.dp, Modifier.align(Alignment.BottomStart).padding(start = 64.dp, bottom = 56.dp).offset(x = nudge))
                }
            }
        }
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 44.dp, end = 60.dp)
                .offset(x = -nudge, y = nudge / 2),
            horizontalAlignment = Alignment.End,
        ) {
            Text(timeFormat.format(java.util.Date(now)), color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Light, letterSpacing = (-0.5).sp)
            Spacer(Modifier.height(2.dp))
            Text(dateFormat.format(java.util.Date(now)), color = Color.White.copy(alpha = 0.7f), fontSize = TextSize.Body, fontWeight = FontWeight.Medium)
        }
    }
}
