@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zapp.tv.data.Profile
import kotlinx.coroutines.delay

/** How much room the top bar takes (the Showcase look); the pages sit below it. */
internal val TopBarHeight = 60.dp

/**
 * The Showcase look's navigation: a bar across the top instead of the sidebar. Who's watching and
 * Search on the left, Home, Live TV, Music and More (a drop-down: Discover, Picks, Library,
 * Collections, Settings) in the middle, the Axon logo on the right. Plain black, fading out beneath.
 * Up from the top of a page reaches it; Down goes back to the page.
 */
@Composable
internal fun TopNav(
    locked: Boolean,
    dests: List<Dest>,
    profile: Profile?,
    onProfiles: () -> Unit,
    current: Dest,
    updateReady: Boolean,
    railFocus: FocusRequester,
    onOpenChange: (Boolean) -> Unit,
    intended: () -> Boolean,
    onStray: () -> Unit,
    onDown: () -> Unit,
    onSelect: (Dest) -> Unit,
    modifier: Modifier = Modifier,
) {
    var hasFocus by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    // The drop-down is its own window: while it's up (and just after), focus coming back to the bar is wanted.
    val moreClosedAt = remember { LongArray(1) }
    val wanted = { intended() || moreOpen || System.currentTimeMillis() - moreClosedAt[0] < 900 }
    val tabs = listOf(Dest.Home, Dest.Live, Dest.Music).filter { it in dests }
    val more = listOf(Dest.Discover, Dest.Picks, Dest.Library, Dest.Collections, Dest.Settings).filter { it in dests }
    val onMore = current in more
    val bg = ZappColors.Bg
    Box(
        modifier
            .fillMaxWidth()
            .height(TopBarHeight)
            .drawBehind {
                drawRect(Brush.verticalGradient(0f to bg.copy(alpha = 0.97f), 0.72f to bg.copy(alpha = 0.7f), 1f to Color.Transparent))
            }
            .onFocusChanged {
                if (it.hasFocus == hasFocus) return@onFocusChanged
                hasFocus = it.hasFocus
                when {
                    !it.hasFocus -> onOpenChange(false)
                    wanted() -> onOpenChange(true)
                    else -> onStray() // landed here by accident: back to the page
                }
            }
            // Coming up from a page lands on the tab you're on (More, if you're in one of its pages).
            .focusProperties { enter = { if (current in tabs || onMore || current == Dest.Search) railFocus else FocusRequester.Default } }
            .onPreviewKeyEvent { e ->
                if (e.key == Key.DirectionDown) {
                    if (e.type == KeyEventType.KeyDown) onDown()
                    true
                } else {
                    false
                }
            }
            .focusGroup()
            .padding(start = 44.dp, end = 52.dp, top = 10.dp, bottom = 8.dp),
    ) {
        // Left: who's watching and Search.
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            if (profile != null) {
                FocusSurface(
                    onClick = onProfiles,
                    modifier = Modifier.focusProperties { canFocus = !locked },
                    shape = RoundedCornerShape(50),
                    focusScale = 1f,
                ) { focused ->
                    Row(Modifier.height(38.dp).padding(start = 6.dp, end = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(profile, 26.dp)
                        Spacer(Modifier.width(6.dp))
                        ActIcon(Act.ChevronDown, if (focused) ZappColors.OnFocus else ZappColors.Dim, 14.dp)
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
            FocusSurface(
                onClick = { onSelect(Dest.Search) },
                modifier = Modifier.focusProperties { canFocus = !locked },
                focusRequester = if (current == Dest.Search) railFocus else null,
                selected = current == Dest.Search,
                selectedColor = Color(0x2EFFFFFF),
                shape = CircleShape,
                focusScale = 1f,
            ) { focused ->
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyph.Search, if (focused) ZappColors.OnFocus else ZappColors.Text, 19.dp)
                }
            }
        }
        // Middle: the tabs, centred on the screen.
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { d ->
                NavPill(
                    label = d.label,
                    selected = d == current,
                    locked = locked,
                    requester = if (d == current) railFocus else null,
                    onClick = { onSelect(d) },
                )
            }
            if (more.isNotEmpty()) {
                Box {
                    NavPill(
                        label = "More",
                        selected = onMore,
                        locked = locked,
                        requester = if (onMore) railFocus else null,
                        onClick = { moreOpen = true },
                        chevron = true,
                        dot = updateReady && Dest.Settings in more,
                    )
                    if (moreOpen) {
                        MoreMenu(
                            options = more.map { it.label },
                            selected = more.indexOf(current),
                            onSelect = { i ->
                                moreClosedAt[0] = System.currentTimeMillis()
                                moreOpen = false
                                onSelect(more[i])
                            },
                            onClose = {
                                moreClosedAt[0] = System.currentTimeMillis()
                                moreOpen = false
                            },
                        )
                    }
                }
            }
        }
        // Right: the logo.
        ZappLogo(22.dp, Modifier.align(Alignment.CenterEnd))
    }
}

/** One tab of the top bar: filled while it's the page you're on, solid while the remote is on it. */
@Composable
private fun NavPill(
    label: String,
    selected: Boolean,
    locked: Boolean,
    requester: FocusRequester?,
    onClick: () -> Unit,
    chevron: Boolean = false,
    dot: Boolean = false,
) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.focusProperties { canFocus = !locked },
        focusRequester = requester,
        selected = selected,
        selectedColor = Color(0x2EFFFFFF),
        shape = RoundedCornerShape(50),
        focusScale = 1f,
    ) { focused ->
        Row(Modifier.height(38.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val ink = if (focused) ZappColors.OnFocus else if (selected) ZappColors.Text else ZappColors.Dim
            Text(
                label,
                fontSize = TextSize.Heading,
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                color = ink,
                maxLines = 1,
            )
            if (chevron) {
                Spacer(Modifier.width(6.dp))
                ActIcon(Act.ChevronDown, ink, 14.dp)
            }
            if (dot) {
                Box(Modifier.padding(start = 6.dp).size(6.dp).background(ZappColors.Brand2, RoundedCornerShape(50)))
            }
        }
    }
}

/**
 * More's list: a small dark panel hanging under its tab. The one you're on is ticked and has the
 * remote; OK picks, Back closes.
 */
@Composable
private fun MoreMenu(options: List<String>, selected: Int, onSelect: (Int) -> Unit, onClose: () -> Unit) {
    val requesters = remember(options) { options.map { FocusRequester() } }
    LaunchedEffect(Unit) {
        delay(60)
        requesters.getOrNull(selected.coerceAtLeast(0))?.tryRequest()
    }
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(gap) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
                return androidx.compose.ui.unit.IntOffset(x, anchorBounds.bottom + gap)
            }
        }
    }
    androidx.compose.ui.window.Popup(
        popupPositionProvider = position,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .wrapFocus()
                .width(200.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xF0121214))
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEachIndexed { i, label ->
                FocusSurface(
                    onClick = { onSelect(i) },
                    modifier = Modifier.fillMaxWidth(),
                    focusRequester = requesters[i],
                    shape = RoundedCornerShape(10.dp),
                    focusScale = 1f,
                ) { focused ->
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            label,
                            fontSize = TextSize.Heading,
                            fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (focused) ZappColors.OnFocus else if (i == selected) ZappColors.Text else ZappColors.Dim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
