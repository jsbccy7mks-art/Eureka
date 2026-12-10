package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapp.tv.addons.MetaPreview
import kotlinx.coroutines.delay

/**
 * "How was it?" at the end of a film or a season, asked once each:
 * - a film: on the "what to watch next" screen (the remote starts on it), or, if that screen didn't
 *   come up, as a small question over the details page once the player closes ([pending]);
 * - a series: a small card over the credits of a season's last episode, above Up next.
 */
object RatePrompt {
    /** A film that was finished without being asked; asked over the details page when the player has closed. */
    var pending by mutableStateOf<MetaPreview?>(null)

    /** The key a film or a season is asked under: the film's id, or the series' id and season. */
    fun key(meta: MetaPreview, season: Int?): String = if (season == null) meta.id else "${meta.id}:s$season"

    fun asked(mvm: MediaViewModel, key: String): Boolean = key in mvm.settings.rateAskedKeys

    fun markAsked(mvm: MediaViewModel, key: String) {
        val s = mvm.settings.rateAskedKeys
        if (key !in s) mvm.settings.rateAskedKeys = s + key
    }
}

/**
 * The season card: "How's <series> so far?" with thumbs down, thumbs up and the heart (your rating
 * so far lit). The remote starts on thumbs up. Picking one lights it and the card goes a moment
 * later, [onDone] handing the remote on. (Back, handled by the player, closes it as it was.)
 */
@Composable
fun SeasonRateCard(
    title: String,
    season: Int,
    current: com.zapp.tv.data.Rating?,
    onRate: (com.zapp.tv.data.Rating?) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = remember { FocusRequester() }
    var picked by remember { mutableStateOf(current) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // After Up next has taken the remote (it appears at the same moment), so this one wins.
        delay(150)
        first.tryRequest()
    }
    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        delay(700)
        onDone()
    }
    val cardShape = remember(LookState.look) { lookShape(RoundedCornerShape(14.dp)) }
    Column(
        modifier
            .clip(cardShape)
            .background(Color.Black.copy(alpha = 0.68f))
            .border(1.dp, Brush.horizontalGradient(barColors().map { it.copy(alpha = it.alpha * 0.8f) }), cardShape)
            // (Back is the player's: it closes just this card.)
            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)
            .widthIn(max = 432.dp),
    ) {
        Text("END OF SEASON $season", color = ZappColors.Faint, fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (closing) "Thanks" else "How's $title so far?",
                color = Color.White,
                fontSize = TextSize.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(12.dp))
            RatingButtons(picked, size = 36.dp, first = first, firstIndex = 1) { r ->
                if (closing) return@RatingButtons
                picked = r
                onRate(r)
                closing = true
            }
        }
    }
}

/** Over the details page, once the player has closed: how was the film you just finished? */
@Composable
fun RateAskDialog(mvm: MediaViewModel, meta: MetaPreview, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    var picked by remember { mutableStateOf(mvm.ratingOf(meta.id)) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(80)
        first.tryRequest()
    }
    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        delay(600)
        onClose()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier
                .wrapFocus()
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 28.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("You've finished", color = ZappColors.Faint, fontSize = TextSize.Small, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(
                if (closing) "Thanks" else "How was ${meta.name}?",
                fontSize = TextSize.Title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.widthIn(max = 380.dp),
            )
            Spacer(Modifier.height(14.dp))
            RatingButtons(picked, size = 46.dp, first = first, firstIndex = 1) { r ->
                if (closing) return@RatingButtons
                picked = r
                mvm.rate(meta, r)
                closing = true
            }
            Spacer(Modifier.height(10.dp))
            ZButton("Not now", onClose, style = ButtonStyle.Quiet)
        }
    }
}
