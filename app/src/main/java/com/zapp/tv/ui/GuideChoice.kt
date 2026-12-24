package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zapp.tv.data.BackupGuides
import com.zapp.tv.data.Channel
import com.zapp.tv.data.ChannelTags
import com.zapp.tv.data.GuideChannel
import com.zapp.tv.data.GuideMap
import com.zapp.tv.data.GuideMatch
import kotlinx.coroutines.delay

/** How far a channel's guide can be moved, in minutes. */
private val SHIFTS = (-12..12).map { it * 60 }.toMutableList().apply { addAll(listOf(-30, 30)) }.sorted()

internal fun shiftLabel(minutes: Int): String {
    if (minutes == 0) return "As the guide has them"
    val m = kotlin.math.abs(minutes)
    val much = if (m % 60 == 0) "${m / 60} hour${if (m == 60) "" else "s"}" else "$m minutes"
    return much + if (minutes > 0) " later" else " earlier"
}

/**
 * Guide for this channel: which guide channel it uses, a search to choose another, moving its times, and going back
 * to the one Axon finds by itself.
 */
@Composable
fun ChannelGuideDialog(vm: AppViewModel, channel: Channel, onClose: () -> Unit) {
    var words by remember { mutableStateOf(GuideMatch.plain(channel.name)) }
    var shifting by remember { mutableStateOf(false) }
    val now by produceState<Pair<GuideMap?, String>?>(null, channel.id) {
        val m = vm.guideOf(channel)
        value = m to (m?.let { vm.guideName(it) } ?: "")
    }
    val results by produceState<List<GuideChannel>?>(null, words) {
        delay(250)
        value = vm.findGuideChannels(channel.playlistId, words)
    }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        field.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus()
                .width(480.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.padding(horizontal = 10.dp)) {
                Text("Guide for ${channel.name}", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                val m = now?.first
                Text(
                    when {
                        now == null -> " "
                        m == null -> "No guide found for it yet. Search for it below."
                        else -> "Now: ${now?.second}, from ${vm.guideLabel(m.source).replaceFirstChar { if (m.source.startsWith(BackupGuides.OWN)) it.lowercase() else it.toString() }}" + if (m.byHand) " (chosen by you)" else ""
                    },
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                TvTextField("Channel name", words, { words = it }, last = true, focusRequester = field)
                Spacer(Modifier.height(6.dp))
            }
            val list = results
            if (list != null && list.isEmpty()) {
                Text(
                    "No guide has a channel by that name. Try fewer words, or add a guide in Playlists, Backup guides.",
                    color = ZappColors.Faint,
                    fontSize = TextSize.Small,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            LazyColumn(Modifier.heightIn(max = 210.dp)) {
                items(list.orEmpty(), key = { it.source + "|" + it.guideId }) { g ->
                    val m = now?.first
                    val on = m != null && m.guideId == g.guideId && m.source == g.source.substringBefore(':')
                    MenuItem(if (on) "✓" else "", g.name, null, trailing = vm.guideLabel(g.source)) {
                        vm.chooseGuide(channel, g.source, g.guideId, 0)
                        onClose()
                    }
                }
            }
            val m = now?.first
            if (m != null) {
                Box {
                    MenuItem("⏰", "Programme times", null, trailing = shiftLabel(m.shift)) { shifting = true }
                    if (shifting) {
                        ChoiceDropdown(
                            options = SHIFTS.map { shiftLabel(it) },
                            selected = SHIFTS.indexOf(m.shift).coerceAtLeast(0),
                            onSelect = { i ->
                                shifting = false
                                if (SHIFTS[i] != m.shift) vm.chooseGuide(channel, m.source, m.guideId, SHIFTS[i])
                                onClose()
                            },
                            onClose = { shifting = false },
                        )
                    }
                }
            }
            if (m?.byHand == true) {
                MenuItem("↺", "Let Axon choose", null) {
                    vm.automaticGuide(channel)
                    onClose()
                }
            }
        }
    }
}

/**
 * Backup guides: the ready-made guides that fill in channels your provider's guide leaves empty, by country, and
 * links of your own. Kept when it closes; the guide is then put together again if anything changed.
 */
@Composable
fun BackupGuidesDialog(vm: AppViewModel, onClose: () -> Unit) {
    var countries by remember { mutableStateOf(vm.settings.guideCountries) }
    var links by remember { mutableStateOf(vm.settings.guideLinks) }
    var link by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    // The ones that are on and the likeliest first, then by name. Fixed while it's open, so nothing jumps.
    val order = remember {
        val first = BackupGuides.countries.take(3)
        BackupGuides.countries.sortedWith(compareBy({ it !in countries }, { first.indexOf(it).let { i -> if (i < 0) 9 else i } }, { ChannelTags.countryName(it) }))
    }
    val top = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        top.tryRequest()
    }

    fun close() {
        vm.setBackupGuides(countries, links)
        onClose()
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = ::close) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus()
                .width(480.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.padding(horizontal = 10.dp)) {
                Text("Backup guides", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(
                    "Your provider's guide comes first. These free guides fill in the channels it leaves empty. Each one you turn on makes guide updates take longer.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                )
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(Modifier.heightIn(max = 210.dp)) {
                items(order, key = { it }) { c ->
                    val on = c in countries
                    MenuItem(if (on) "✓" else "", ChannelTags.countryName(c), if (c == order.first()) top else null, trailing = if (on) "On" else "Off") {
                        countries = if (on) countries - c else countries + c
                    }
                }
            }
            links.forEach { l ->
                MenuItem("✕", "Remove ${BackupGuides.linkName(l)}", null, trailing = "Your link") {
                    links = links - l
                    top.tryRequest()
                }
            }
            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                TvTextField(
                    "Add a guide link of your own",
                    link,
                    { link = it; wrong = false },
                    placeholder = "https://example.com/guide.xml.gz",
                    keyboardType = KeyboardType.Uri,
                    last = true,
                )
                if (wrong) Text("That needs to be a full link, starting with http:// or https://", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(top = 4.dp))
            }
            Row(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (link.isNotBlank()) {
                    ZButton("Add link", {
                        val l = link.trim()
                        if (Regex("^https?://[^\\s/]+\\S*$", RegexOption.IGNORE_CASE).matches(l)) {
                            if (l !in links) links = links + l
                            link = ""
                            top.tryRequest()
                        } else {
                            wrong = true
                        }
                    }, style = ButtonStyle.Primary)
                }
                ZButton("Done", ::close, style = if (link.isBlank()) ButtonStyle.Primary else ButtonStyle.Quiet)
            }
        }
    }
}
