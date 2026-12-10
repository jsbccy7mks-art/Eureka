package com.zapp.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

/**
 * The card you've just pressed, so the title's details page can grow out of it: where it was on
 * screen and the pictures on it.
 */
object CardLaunch {
    class Shot(
        /** The title it opens (null: whatever opens next, for cards whose id is worked out after the press). */
        val id: String?,
        /** Where the card's picture was, in the window's pixels. */
        val bounds: Rect,
        /** The picture the card showed. */
        val image: String?,
        /** The wide artwork the details page shows. */
        val backdrop: String?,
        val at: Long,
    )

    private var last: Shot? = null

    fun record(id: String?, place: CardPlace, image: String?, backdrop: String?) {
        val c = place.coords?.takeIf { it.isAttached } ?: return
        val p = c.positionInRoot()
        last = Shot(id, Rect(p.x, p.y, p.x + c.size.width, p.y + c.size.height), image, backdrop ?: fallbackBackdrop(id), android.os.SystemClock.uptimeMillis())
    }

    /** The card that opened [id], if it was pressed a moment ago (each press is used once). */
    fun take(id: String): Shot? {
        val s = last ?: return null
        val age = android.os.SystemClock.uptimeMillis() - s.at
        return if ((s.id == id && age < 1_500) || (s.id == null && age < 2_500)) {
            last = null
            s
        } else {
            if (age > 3_000) last = null
            null
        }
    }

    /** Cinemeta's wide artwork for an IMDb title (most have one). */
    private fun fallbackBackdrop(id: String?): String? =
        id?.substringBefore(':')?.takeIf { it.startsWith("tt") }?.let { "https://images.metahub.space/background/medium/$it/img" }
}

/** Where a card is on screen, kept as it moves (read only when it's pressed). */
class CardPlace {
    var coords: LayoutCoordinates? = null
}

fun Modifier.cardPlace(place: CardPlace): Modifier = this.onPlaced { place.coords = it }

/**
 * The pressed card's picture growing to fill the screen, its corners straightening and the wide
 * artwork fading in as it goes, while the page behind darkens; then it fades away to show the
 * details page that opened underneath. Only the picture's size and position change each frame.
 */
@Composable
fun CardGrow(shot: CardLaunch.Shot, onDone: () -> Unit) {
    val grow = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    val origin = remember { floatArrayOf(0f, 0f) }
    LaunchedEffect(shot) {
        grow.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        fade.animateTo(0f, tween(240))
        onDone()
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPlaced { val p = it.positionInRoot(); origin[0] = p.x; origin[1] = p.y }
            .graphicsLayer { alpha = fade.value },
    ) {
        // The page behind goes dark quickly, so the details appearing underneath aren't seen yet.
        Box(Modifier.fillMaxSize().drawBehind { drawRect(ZappColors.Bg.copy(alpha = (grow.value * 1.8f).coerceAtMost(1f))) })
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val p = grow.value
                    val fullW = constraints.maxWidth.toFloat()
                    val fullH = constraints.maxHeight.toFloat()
                    val from = shot.bounds.translate(Offset(-origin[0], -origin[1]))
                    fun mix(a: Float, b: Float) = a + (b - a) * p
                    val w = mix(from.width, fullW).roundToInt().coerceAtLeast(1)
                    val h = mix(from.height, fullH).roundToInt().coerceAtLeast(1)
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(mix(from.left, 0f).roundToInt(), mix(from.top, 0f).roundToInt())
                    }
                }
                .graphicsLayer {
                    clip = true
                    shape = RoundedCornerShape(10.dp.toPx() * (1f - grow.value))
                },
        ) {
            AsyncImage(model = shot.image ?: shot.backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (shot.backdrop != null && shot.backdrop != shot.image) {
                // Asked for at screen size (a picture is sized by the space it first has, here a card's).
                val ctx = androidx.compose.ui.platform.LocalContext.current
                AsyncImage(
                    model = remember(shot.backdrop) { coil3.request.ImageRequest.Builder(ctx).data(shot.backdrop).size(1280, 720).build() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = ((grow.value - 0.2f) / 0.55f).coerceIn(0f, 1f) },
                )
            }
        }
    }
}
