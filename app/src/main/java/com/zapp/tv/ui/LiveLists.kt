package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.paging.compose.LazyPagingItems
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapp.tv.data.ALL_PLAYLISTS
import com.zapp.tv.data.ChannelRow
import com.zapp.tv.data.FAVORITES
import com.zapp.tv.data.RECENT
import com.zapp.tv.data.Scope
import com.zapp.tv.data.Tidy
import kotlinx.coroutines.delay

private val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/** A list line's key: categories by id, with All channels (no id) as -1. */
private fun CategoryItem.key(): Long = id ?: -1L

/**
 * The row at [index], or null when there is none (yet). The list can reload and be empty between asking
 * how many rows there are and looking one up, and a plain peek then throws.
 */
internal fun <T : Any> LazyPagingItems<T>.peekOrNull(index: Int): T? =
    if (index < 0) null else try { peek(index) } catch (e: IndexOutOfBoundsException) { null }

/**
 * The category list: Live TV's left column, and the guide's category panel. Recently watched,
 * Favourites, All channels, your categories in your order, then Hidden categories (OK opens them).
 * Hold OK on a category to hide it or move it (Up and Down move it, OK puts it down).
 */
@Composable
fun CategoryList(
    vm: AppViewModel,
    categories: List<CategoryItem>,
    selectedId: Long?,
    playlistId: Long,
    state: LazyListState,
    selectedRequester: FocusRequester,
    modifier: Modifier = Modifier,
    onFocus: (CategoryItem) -> Unit = {},
    onMoving: (Boolean) -> Unit = {},
    onPick: (CategoryItem) -> Unit,
) {
    val memory = rememberFocusMemory()
    // Hidden categories stay folded away unless you open them (or you're in one).
    var showHidden by remember { mutableStateOf(categories.any { it.hidden && it.id == selectedId }) }
    var menuFor by remember { mutableStateOf<CategoryItem?>(null) }
    var moving by remember { mutableStateOf<Long?>(null) }
    var refocus by remember { mutableStateOf<Long?>(null) }
    // The line the remote is on (not state: nothing is drawn from it).
    val on = remember { arrayOfNulls<CategoryItem>(1) }
    val shown = categories.filter { !it.hidden || showHidden }
    LaunchedEffect(moving) { onMoving(moving != null) }

    // Opening a country closes the one before it, and the lines above it going can take the one you're on out of
    // view: it's brought back near the top, with its subjects showing under it.
    val openCountry = categories.firstOrNull { it.open == true }?.id
    val openBefore = remember { arrayOf(openCountry) }
    LaunchedEffect(openCountry) {
        if (openBefore[0] == openCountry) return@LaunchedEffect
        openBefore[0] = openCountry
        val i = shown.indexOfFirst { it.key() == on[0]?.key() && it.open != null }
        if (i < 0) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        val view = state.layoutInfo
        val line = view.visibleItemsInfo.firstOrNull { it.index == i }
        if (line == null || line.offset < 0 || (openCountry != null && line.offset > view.viewportEndOffset / 2)) state.scrollToItem((i - 1).coerceAtLeast(0))
    }

    // While a category is being moved, the list keeps it in view.
    LaunchedEffect(shown, moving) {
        val m = moving ?: return@LaunchedEffect
        val i = shown.indexOfFirst { it.key() == m }
        val visible = state.layoutInfo.visibleItemsInfo
        if (i < 0 || visible.isEmpty()) return@LaunchedEffect
        val first = visible.first().index
        val last = visible.last().index
        if (i <= first) state.scrollToItem((i - 1).coerceAtLeast(0))
        else if (i >= last) state.scrollToItem((i - (last - first) + 2).coerceAtLeast(0))
    }

    LazyColumn(
        state = state,
        modifier = modifier
            .restoreFocus(memory)
            .onPreviewKeyEvent { e ->
                // Back inside a country (Tidy) closes it, on the country; Back again goes on as usual.
                val inside = on[0]?.takeIf { it.inside }
                if (moving == null && e.key == Key.Back && inside != null) {
                    if (e.type == KeyEventType.KeyUp) {
                        val code = Tidy.countryOf(inside.id!!)
                        refocus = Tidy.headingId(code)
                        vm.toggleCountry(code)
                    }
                    return@onPreviewKeyEvent true
                }
                val m = moving ?: return@onPreviewKeyEvent false
                val item = categories.firstOrNull { it.key() == m }
                val ref = item?.ref
                if (ref == null) {
                    moving = null
                    return@onPreviewKeyEvent false
                }
                when (e.key) {
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (e.type == KeyEventType.KeyDown) vm.moveCategory(playlistId, ref, if (e.key == Key.DirectionUp) -1 else 1)
                        true
                    }
                    in OkKeys, Key.Back, Key.DirectionLeft, Key.DirectionRight -> {
                        if (e.type == KeyEventType.KeyUp) moving = null
                        true
                    }
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        items(shown, key = { it.key() }) { item ->
            val requester = remember { FocusRequester() }
            if (refocus == item.key()) {
                LaunchedEffect(Unit) {
                    // After the menu closes and the hidden category has left the list.
                    delay(if (item.open != null) 40 else 220)
                    requester.tryRequest()
                    refocus = null
                }
            }
            CategoryItemRow(
                modifier = Modifier
                    .rememberFocus(memory, item.key())
                    .trackedFocusRequester(requester),
                item = item,
                selected = item.id == selectedId,
                moving = moving == item.key(),
                open = showHidden,
                // A closed country stands in for the subject of it you're in.
                focusRequester = if (item.id == selectedId || (item.open == false && Tidy.isId(selectedId) && Tidy.countryOf(selectedId!!) == Tidy.countryOf(item.id!!))) selectedRequester else null,
                onFocus = {
                    on[0] = item
                    onFocus(item)
                },
                onClick = {
                    when {
                        moving == item.key() -> moving = null
                        item.id == HIDDEN_CATEGORIES -> showHidden = !showHidden
                        item.open != null -> vm.toggleCountry(Tidy.countryOf(item.id!!))
                        else -> onPick(item)
                    }
                },
                onLongClick = if (item.ref != null) ({ menuFor = item }) else null,
            )
        }
    }

    menuFor?.let { item ->
        CategoryMenu(
            item = item,
            onHide = {
                val hide = !item.hidden
                if (hide) {
                    // Focus goes to the next category as this one leaves the list.
                    val i = shown.indexOfFirst { it.key() == item.key() }
                    refocus = (shown.getOrNull(i + 1) ?: shown.getOrNull(i - 1))?.key()
                }
                item.ref?.let { vm.setCategoryHidden(playlistId, it, item.name, hide) }
                menuFor = null
            },
            onMove = if (!item.hidden) ({
                moving = item.key()
                menuFor = null
            }) else null,
            onClose = { menuFor = null },
            onMoveEnd = if (!item.hidden && item.ref != null) ({ top -> vm.moveCategoryToEnd(playlistId, item.ref, top) }) else null,
        )
    }
}

@Composable
internal fun CategoryItemRow(
    modifier: Modifier,
    item: CategoryItem,
    selected: Boolean,
    moving: Boolean,
    open: Boolean,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val header = item.id == HIDDEN_CATEGORIES
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (header) 10.dp else 0.dp, start = if (item.inside) 14.dp else 0.dp),
        selected = false,
        focusRequester = focusRequester,
        onFocusChange = { if (it) onFocus() },
        shape = RoundedCornerShape(9.dp),
        focusScale = 1.03f,
        restColor = if (moving) ZappColors.GlassHigh else androidx.compose.ui.graphics.Color.Transparent,
    ) { focused ->
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The open category: a short bar in the theme's colours, like the sidebar.
            if (selected && !focused && !moving) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(14.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Brush.verticalGradient(listOf(ZappColors.Brand1, ZappColors.Brand2))),
                )
                Spacer(Modifier.width(9.dp))
            }
            if (moving) {
                ActIcon(Act.UpDown, if (focused) ZappColors.OnFocus else ZappColors.Brand2, 18.dp)
                Spacer(Modifier.width(8.dp))
            }
            if (item.id == FAVORITES) {
                StarGlyph(if (focused) ZappColors.OnFocus else ZappColors.Star, 11.dp)
                Spacer(Modifier.width(8.dp))
            }
            if (item.id == RECENT) {
                ClockGlyph(if (focused) ZappColors.OnFocus else ZappColors.Dim, 11.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = item.name,
                color = when {
                    focused -> ZappColors.OnFocus
                    selected || item.open != null -> ZappColors.Text
                    item.hidden || header -> ZappColors.Faint
                    else -> ZappColors.Dim
                },
                fontSize = if (header) TextSize.Small else TextSize.Body,
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (moving) {
                Text("Up/Down, OK", color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Label)
            } else if (header) {
                Text(
                    formatCount(item.count) + if (open) "  ▴" else "  ▾",
                    color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint,
                    fontSize = TextSize.Small,
                )
            } else if (item.open != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    formatCount(item.count) + if (item.open) "  ▴" else "  ▾",
                    color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint,
                    fontSize = TextSize.Small,
                )
            } else if (item.count >= 0) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatCount(item.count),
                    color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint,
                    fontSize = TextSize.Small,
                )
            }
        }
    }
}

/** Hold OK on a category: hide it (or show it again), or move it. */
@Composable
private fun CategoryMenu(item: CategoryItem, onHide: () -> Unit, onMove: (() -> Unit)?, onClose: () -> Unit, onMoveEnd: ((Boolean) -> Unit)? = null) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus()
                .width(420.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 14.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.padding(horizontal = 10.dp)) {
                Text(item.name, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text("${formatCount(item.count)} channels" + if (item.hidden) "  ·  Hidden" else "", color = ZappColors.Faint, fontSize = TextSize.Small)
            }
            Spacer(Modifier.height(8.dp))
            MenuItem(if (item.hidden) "+" else "✕", if (item.hidden) "Show category" else "Hide category", first, onClick = onHide)
            onMove?.let { MenuItem("↕", "Move up or down", null, onClick = it) }
            onMoveEnd?.let { end ->
                MenuItem("⤒", "Move to top", null) { end(true); onClose() }
                MenuItem("⤓", "Move to bottom", null) { end(false); onClose() }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (item.hidden) "Showing it puts it back in the list, All channels, the guide, search and zapping."
                else "A hidden category is left out of All channels, the guide, search and zapping. Open it again from Hidden categories at the bottom of the list, or Settings, Live TV.",
                color = ZappColors.Faint,
                fontSize = TextSize.Small,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
        }
    }
}

/**
 * Hold OK on a channel: favourite, hide, or move it in your own order. [onMove] null: moving
 * isn't possible here; [moveHint] says why when it's worth saying.
 */
@Composable
fun ChannelMenu(vm: AppViewModel, row: ChannelRow, onMove: (() -> Unit)?, moveHint: String?, onHidden: () -> Unit = {}, onMoveEnd: ((Boolean) -> Unit)? = null, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    var guide by remember { mutableStateOf(false) }
    if (guide) {
        ChannelGuideDialog(vm, row.channel, onClose)
        return
    }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus()
                .width(420.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 14.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                LogoTile(url = row.channel.logo, fallback = row.channel.name, size = 34.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.channel.name, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    row.nowTitle?.let {
                        Spacer(Modifier.height(2.dp))
                        Text(it, color = ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            MenuItem("★", if (row.isFavorite) "Remove from favourites" else "Add to favourites", first) {
                vm.toggleFavorite(row.channel)
                onClose()
            }
            MenuItem("☰", "Guide for this channel", null) { guide = true }
            MenuItem("✕", "Hide channel", null) {
                vm.setChannelHidden(row.channel, true)
                onHidden()
                onClose()
            }
            onMove?.let {
                MenuItem("↕", "Move up or down", null) {
                    it()
                    onClose()
                }
            }
            onMoveEnd?.let { end ->
                MenuItem("⤒", "Move to top", null) { end(true); onClose() }
                MenuItem("⤓", "Move to bottom", null) { end(false); onClose() }
            }
            moveHint?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(horizontal = 10.dp))
            }
        }
    }
}

/**
 * A reminder's programme is starting: what it is and where, with Watch now and Not now. It goes
 * away by itself after a minute.
 */
@Composable
fun ReminderPopup(reminder: Reminder, onWatch: () -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    val timeFormat = rememberTimeFormat()
    LaunchedEffect(reminder) {
        delay(80)
        first.tryRequest()
        delay(60_000)
        onDismiss()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.wrapFocus()
                .width(440.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BellGlyph(ZappColors.Brand2, 14.dp)
                Spacer(Modifier.width(8.dp))
                Text("STARTING NOW", color = ZappColors.Faint, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)
            }
            Spacer(Modifier.height(10.dp))
            Text(reminder.title, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(
                "${reminder.channelName}  ·  ${timeFormat.format(reminder.start)} – ${timeFormat.format(reminder.stop)}",
                color = ZappColors.Dim,
                fontSize = TextSize.Body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton("Watch now", onWatch, style = ButtonStyle.Primary, focusRequester = first)
                ZButton("Not now", onDismiss, style = ButtonStyle.Quiet)
            }
        }
    }
}


/**
 * The two lists above the categories: which playlist (one of them, or all together) and which country
 * (all, or only one: "UK only"). Each opens a list under it. The country one is there once Axon has
 * found out where channels are from, from their names.
 */
@Composable
internal fun LiveSelectors(vm: AppViewModel, scope: Scope, playlists: List<PlaylistItem>, onFocused: () -> Unit) {
    val countries by vm.countryOptions.collectAsState()
    // 0 nothing open, 1 the playlists, 2 the countries, 3 which kind of list.
    var open by remember { mutableIntStateOf(0) }

    Box {
        SelectorButton("Channel list", if (scope.tidy) "Tidy" else "Provider's list", onFocused) { open = 3 }
        if (open == 3) {
            ChoiceDropdown(
                options = listOf("Tidy  ·  each channel once", "Provider's list"),
                selected = if (scope.tidy) 0 else 1,
                onSelect = { i ->
                    open = 0
                    vm.setTidy(i == 0)
                },
                onClose = { open = 0 },
            )
        }
    }
    Spacer(Modifier.height(6.dp))

    if (playlists.size > 1) {
        val names = listOf("All playlists  ·  ${formatCount(playlists.sumOf { it.channelCount })}") +
            playlists.map { "${it.playlist.name}  ·  ${formatCount(it.channelCount)}" }
        val at = if (scope.all) 0 else playlists.indexOfFirst { it.playlist.id == scope.playlistId } + 1
        val value = if (scope.all) "All playlists" else playlists.firstOrNull { it.playlist.id == scope.playlistId }?.playlist?.name.orEmpty()
        Box {
            SelectorButton("Playlist", value, onFocused) { open = 1 }
            if (open == 1) {
                ChoiceDropdown(
                    options = names,
                    selected = at,
                    onSelect = { i ->
                        open = 0
                        vm.selectPlaylist(if (i == 0) ALL_PLAYLISTS else playlists[i - 1].playlist.id)
                    },
                    onClose = { open = 0 },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }

    if (countries.isNotEmpty() && !scope.tidy) {
        val names = countries.map { if (it.code == null) it.label else "${it.label} only  ·  ${formatCount(it.count)}" }
        val at = countries.indexOfFirst { it.code == scope.country }.coerceAtLeast(0)
        val value = countries.getOrNull(at)?.let { if (it.code == null) "All countries" else "${it.label} only" } ?: "All countries"
        Box {
            SelectorButton("Country", value, onFocused) { open = 2 }
            if (open == 2) {
                ChoiceDropdown(
                    options = names,
                    selected = at,
                    onSelect = { i ->
                        open = 0
                        vm.setCountry(countries[i].code)
                    },
                    onClose = { open = 0 },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun SelectorButton(label: String, value: String, onFocused: () -> Unit, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        onFocusChange = { if (it) onFocused() },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        restColor = ZappColors.Glass,
    ) { focused ->
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = TextSize.Label, color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint)
                Text(
                    value,
                    fontSize = TextSize.Body,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ChevronGlyph(if (focused) ZappColors.OnFocus else ZappColors.Dim, 12.dp, down = true)
        }
    }
}
