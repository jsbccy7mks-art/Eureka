package com.zapp.tv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.zapp.tv.ZappApp
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Pictures of screens, for checking the look without a TV. Only runs when SCREENS=1 (a separate
 * CI step); the pictures are saved under app/build/screens.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Windows on screen, bottom first (the activity, then any dialogs). */
    private fun windows(): List<android.view.View> = runCatching {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        val f = wmg.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (f.get(global) as List<android.view.View>).filter { it.isShown && it.width > 0 }
    }.getOrDefault(emptyList())

    /** Keys go to the top window, as on a TV (an open menu gets them, not the page under it). */
    private fun send(e: android.view.KeyEvent) {
        val top = windows().lastOrNull()
        if (top == null || top === rule.activity.window.decorView) rule.activity.dispatchKeyEvent(e) else top.dispatchKeyEvent(e)
    }

    private fun key(code: Int) {
        rule.runOnUiThread {
            send(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            send(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        rule.mainClock.advanceTimeBy(300)
    }

    private fun save(name: String) {
        // Drawn straight from the window (waiting for the screen to be "idle" never ends: glows loop).
        var bmp: Bitmap? = null
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { b ->
                val canvas = android.graphics.Canvas(b)
                v.draw(canvas)
                // Dialogs (menus, pop-ups) are windows of their own: drawn on top, centred, over a dim.
                val extra = windows().filter { it !== v }
                extra.forEach { w ->
                    canvas.drawColor(0x99000000.toInt())
                    canvas.save()
                    canvas.translate(((v.width - w.width) / 2).toFloat(), ((v.height - w.height) / 2).toFloat())
                    w.draw(canvas)
                    canvas.restore()
                }
            }
        }
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun settings(section: String, downs: Int, ok: Boolean = false, name: String = "settings-$section") {
        assumeTrue(System.getenv("SCREENS") == "1")
        SettingsFolds.closeAll()
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val vm = AppViewModel(app)
        val mvm = MediaViewModel(app)
        val tick = androidx.compose.runtime.mutableIntStateOf(0)
        // Endless animations (glows) would never let the screen settle; time moves only when told.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                val scope = rememberCoroutineScope()
                val playback = remember { Playback(app, scope, vm.settings) { "" } }
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    AmbientBackground()
                    SettingsScreen(mvm, section, vm, playback, tick.intValue)
                }
            }
        }
        settle(1500)
        tick.intValue = 1
        settle(1200)
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(500)
        repeat(downs) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(800)
        if (ok) {
            key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            settle(800)
        }
        save(name)
    }

    @Test fun profiles() = settings("Profiles", 1)

    @Test fun backup() = settings("Backup", 0)

    @Test fun backupDialog() = settings("Backup", 0, ok = true, name = "settings-Backup-dialog")

    @Test fun picks() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val mvm = MediaViewModel(app)
        rule.mainClock.autoAdvance = false
        val names = listOf(
            "The Long Harbour" to "Because you love Denis Villeneuve's films", "Salt Line" to "From the director of Arrival",
            "Northern Lights" to "Because you loved Arrival", "Quiet Engines" to "With Emily Blunt, from Sicario",
            "Paper Moons" to "Like the sci-fi thrillers you enjoy", "Low Tide" to "Your kind of drama",
            "Glass City" to "Because you binged Severance", "The Orchard" to "More time travel stories, like Dark",
            "Signal Fires" to "Highly rated, and new to you", "Hollow Bay" to "Because you watched Dune",
            "Iron Coast" to "From the maker of Severance", "Cold Harbour" to "Your kind of sci-fi",
        )
        val sample = names.mapIndexed { i, (n, why) ->
            MediaViewModel.Pick(com.zapp.tv.addons.MetaPreview("tt$i", "movie", n, null, "poster", null, null, null, "2024", null, emptyList()), why, 10.0 - i)
        }
        val tick = androidx.compose.runtime.mutableIntStateOf(0)
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    AmbientBackground()
                    PicksScreen(mvm, tick.intValue, {}, {}, sample = sample, sampleSummary = "You love sci-fi and thrillers, especially Denis Villeneuve. You rarely stick with horror.") {}
                }
            }
        }
        settle(1500)
        tick.intValue = 1
        settle(1200)
        save("picks-1")
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        settle(1200)
        save("picks-2")
    }

    @Test fun top10Builder() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val mvm = MediaViewModel(app)
        mvm.addTop10(listOf(com.zapp.tv.data.Top10.Row("united-kingdom", "netflix", "movie"), com.zapp.tv.data.Top10.Row("united-kingdom", "netflix", "series")))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg).padding(40.dp)) { Top10Pane(mvm) {} }
            }
        }
        settle(1500)
        save("top10-1")
        repeat(4) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(800)
        save("top10-2")
        key(android.view.KeyEvent.KEYCODE_DPAD_UP)
        key(android.view.KeyEvent.KEYCODE_DPAD_UP)
        key(android.view.KeyEvent.KEYCODE_DPAD_UP)
        key(android.view.KeyEvent.KEYCODE_DPAD_UP)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(1200)
        save("top10-3-countries")
    }

    private fun fightEvent(id: String, title: String, league: String, start: Long, home: String?, away: String?, status: String? = null, result: String? = null) =
        com.zapp.tv.data.SportEvent(id, title, "Fighting", league, home, away, null, null, start, null, null, status, null, result)

    private fun fightHit(channel: String, start: Long) =
        com.zapp.tv.data.ProgrammeHit(1, "Live", start, start + 4 * 3_600_000L, null, 1, channel, null)

    /** Fight cards: one with a channel, one tomorrow not in the guide, one without fighters' names, and a result. */
    @Test fun fightCards() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val tf = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK)
        rule.setContent {
            ZappTheme {
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxSize().background(ZappColors.Bg).padding(40.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
                ) {
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                        HomeFightCard(fightEvent("fight:1", "UFC 335 Oliveira vs Lopes", "UFC", now + 2 * day, "Oliveira", "Lopes"), now, tf, 224.dp, hit = fightHit("TNT Sports 1", now + 2 * day)) {}
                        HomeFightCard(fightEvent("fight:2", "Dalton Smith vs Alberto Puello", "Boxing", now + day, "Dalton Smith", "Alberto Puello"), now, tf, 224.dp) {}
                    }
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                        HomeFightCard(fightEvent("fight:3", "UFC Fight Night 257", "UFC", now + 9 * day, null, null), now, tf, 224.dp) {}
                        HomeFightCard(
                            fightEvent(
                                "fight:4", "David Benavidez vs Michał Cieślak", "Boxing", now - 2 * day, "David Benavidez", "Michał Cieślak",
                                status = "FT", result = "Benavidez stopped Cieślak in the third round to unify the WBA, WBC and WBO cruiserweight titles.",
                            ),
                            now, tf, 224.dp,
                        ) {}
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1200)
        save("fight-cards")
    }

    /** The big panel for a fight night that's on, above a live fight card. */
    @Test fun fightHero() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        val now = System.currentTimeMillis()
        val tf = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK)
        val e = fightEvent("fight:5", "UFC 335 Oliveira vs Lopes", "UFC", now - 3_600_000L, "Charles Oliveira", "Diego Lopes")
        rule.setContent {
            ZappTheme {
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxSize().background(ZappColors.Bg).padding(40.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
                ) {
                    FightHero(e, now, tf, remember { androidx.compose.ui.focus.FocusRequester() }, fightHit("TNT Sports 1", now - 3_600_000L)) {}
                    HomeFightCard(e, now, tf, 224.dp, hit = fightHit("TNT Sports 1", now - 3_600_000L)) {}
                }
            }
        }
        rule.mainClock.advanceTimeBy(1200)
        save("fight-hero")
    }

    /** Home's sports cards at the three row sizes: matches (live, coming up) and fights (UFC, boxing). */
    @Test fun homeSportsCards() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        val now = System.currentTimeMillis()
        val tf = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK)
        fun match(id: String, home: String, away: String, start: Long, hs: String?, aws: String?, status: String?) =
            com.zapp.tv.data.SportEvent(id, "$home v $away", "Soccer", "Premier League", home, away, null, null, start, hs, aws, status, null)
        val live = match("m1", "Northgate", "Riverside", now - 3_600_000L, "2", "1", "IN_PLAY")
        val soon = match("m2", "Eastfield", "Harbour Town", now + 5 * 3_600_000L, null, null, null)
        val ufc = fightEvent("fight:6", "UFC 335 Oliveira vs Lopes", "UFC", now + 30 * 3_600_000L, "Oliveira", "Lopes")
        val boxing = fightEvent("fight:7", "Dalton Smith vs Alberto Puello", "Boxing", now - 1_800_000L, "Dalton Smith", "Alberto Puello")
        rule.setContent {
            ZappTheme {
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxSize().background(ZappColors.Bg).padding(32.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
                ) {
                    listOf(0, 1, 2).forEach { size ->
                        val w = cardWidth(size, true)
                        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                            HomeMatchCard(live, now, tf, w, live = true, hit = fightHit("Sports Channel 1", now - 3_600_000L)) {}
                            HomeMatchCard(soon, now, tf, w) {}
                            HomeFightCard(ufc, now, tf, w, hit = fightHit("TNT Sports 1", now + 30 * 3_600_000L)) {}
                            if (size < 2) HomeFightCard(boxing, now, tf, w) {}
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1200)
        save("home-sports-cards")
    }

    @Test fun topTenNumbers() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        val names = listOf("The Long Harbour", "Salt Line", "Northern Lights", "Quiet Engines", "Paper Moons", "Low Tide", "Glass City", "The Orchard", "Signal Fires", "Hollow Bay")
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    AmbientBackground()
                    androidx.compose.foundation.layout.Column(Modifier.padding(top = 60.dp)) {
                        listOf(0..4, 5..9).forEach { range ->
                            androidx.compose.foundation.layout.Row(Modifier.padding(start = 48.dp, bottom = 24.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                                range.forEach { i ->
                                    val w = cardWidth(0, false)
                                    PosterCard(com.zapp.tv.addons.MetaPreview("tt$i", "movie", names[i], null, "poster", null, null, null, null, null, emptyList()), onFocus = {}, onClick = {}, width = w, showTitle = false, rank = i + 1)
                                }
                            }
                        }
                        androidx.compose.foundation.layout.Row(Modifier.padding(start = 48.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                            (0..2).forEach { i ->
                                val w = cardWidth(0, true)
                                PosterCard(com.zapp.tv.addons.MetaPreview("tw$i", "movie", names[i], null, "poster", null, null, null, null, null, emptyList()), onFocus = {}, onClick = {}, width = w, landscape = true, showTitle = false, rank = i + 1)
                            }
                        }
                    }
                }
            }
        }
        settle(1200)
        save("top10-numbers")
    }

    @Test fun retrying() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        val req = PlayRequest(com.zapp.tv.addons.MetaPreview("tt1", "movie", "The Long Harbour", null, "poster", null, null, null, null, null, emptyList()), null, emptyList(), 0, true, attempt = 2)
        rule.setContent {
            ZappTheme {
                StartingScreen(null, req.meta.name, null, attemptNote(req))
            }
        }
        rule.mainClock.advanceTimeBy(1500)
        save("retrying")
    }

    @Test fun whatsNew() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    AmbientBackground()
                    WhatsNewScreen(Changelog.read(app).take(3)) {}
                }
            }
        }
        rule.mainClock.advanceTimeBy(2000)
        save("whats-new")
    }

    @Test fun nowPlaying() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val music = androidx.compose.runtime.remember { MusicPlayer(app, scope, app.music) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    fun t(n: Int, title: String) = com.zapp.tv.data.MusicTrack("t$n", title, "Night Harbour", "Lanterns", 214, null, null, null, "test")
                    music.play(listOf(t(1, "Slow Light Over the Water"), t(2, "Paper Moons"), t(3, "Northbound"), t(4, "Afterglow")), 0)
                }
                NowPlayingScreen(music) {}
            }
        }
        rule.mainClock.advanceTimeBy(2500)
        save("now-playing")
    }

    @Test fun nowPlayingLyrics() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val music = androidx.compose.runtime.remember { MusicPlayer(app, scope, app.music).also { it.showLyrics = true } }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    music.play(listOf(com.zapp.tv.data.MusicTrack("t1", "Slow Light Over the Water", "Night Harbour", "Lanterns", 214, null, null, null, "test")), 0)
                }
                val words = listOf("", "Out where the harbour lights go dim", "I hear the water call your name", "Slow light over the water", "Carry me home again", "Every lantern on the shore", "Burns a little less than before")
                NowPlayingScreen(music, lyricsOf = { _, _ -> com.zapp.tv.data.Lyrics(words.mapIndexed { i, w -> (i * 4000L) to w }, null) }) {}
            }
        }
        rule.mainClock.advanceTimeBy(2500)
        save("now-playing-lyrics")
    }

    @Test fun wrapped() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { WrappedScreen(WrappedPeriod(2026, 10)) {} } }
        rule.mainClock.advanceTimeBy(2500)
        save("wrapped-1")
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.mainClock.advanceTimeBy(2500)
        save("wrapped-2")
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.mainClock.advanceTimeBy(2500)
        save("wrapped-3")
    }

    @Test fun collectionCards() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        fun c(id: Long, name: String, kind: String, tint: Long = 0) = MediaViewModel.CollectionSummary(id, name, null, null, kind = kind, tint = tint)
        rule.setContent {
            ZappTheme {
                androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(ZappColors.Bg).padding(40.dp)) {
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                        CollectionCard(c(-301, "Christmas Classics", "seasonal"), 220.dp) {}
                        CollectionCard(c(-302, "Christmas Favourites", "seasonal"), 220.dp) {}
                        CollectionCard(c(-303, "Family Christmas", "seasonal"), 220.dp) {}
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.height(20.dp))
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                        CollectionCard(c(-304, "Christmas Comedies", "seasonal"), 220.dp) {}
                        CollectionCard(c(-200008, "Netflix", "network", 0xFFE50914), 220.dp) {}
                        CollectionCard(c(-200009, "Prime Video", "network", 0xFF00A8E1), 220.dp) {}
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1500)
        save("collection-cards")
    }

    @Test fun cardMarks() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        WatchedMarks.ids = setOf("w", "lw")
        LovedMarks.ids = setOf("lw", "lp", "ls")
        ProgressMarks.marks = mapOf("p" to ProgressMark(0.4f), "lp" to ProgressMark(0.7f), "s" to ProgressMark(0.35f, "S2 E5"), "ls" to ProgressMark(0.6f, "S1 E8"))
        val colours = listOf(0xFF1D3557, 0xFF9D3C5C, 0xFF2D6A4F, 0xFF6C4AB6, 0xFF3A3A48, 0xFFA0522D)
        rule.setContent {
            ZappTheme {
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxSize().background(ZappColors.Bg).padding(40.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                ) {
                    listOf("w", "lw", "p", "lp", "s", "ls").forEachIndexed { i, id ->
                        Box(
                            Modifier
                                .width(132.dp)
                                .height(198.dp)
                                .background(
                                    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(colours[i]), androidx.compose.ui.graphics.Color(0xFFE9C46A))),
                                    androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                                ),
                        ) { CardMarks(id) }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(800)
        save("card-marks")
    }

    /**
     * Music Home with made-up rows: Down through the page, along a row and back, writing where focus
     * and the page are after each press (and every 50 ms while it moves) to music-focus.txt.
     */
    @Test fun musicHomeFocus() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val vm = AppViewModel(app)
        fun al(r: Int, c: Int) = com.zapp.tv.data.MusicAlbum("a$r-$c", "Row $r · $c", "Artist $c", null, null, null, "test")
        fun pl(c: Int) = com.zapp.tv.data.MusicPlaylist("mix$c", "Mix $c", "Axon", null, null, "test")
        MusicTestHooks.rows = listOf(com.zapp.tv.data.MusicRow("mixes", "Made for you", playlists = (1..6).map(::pl))) +
            (1..6).map { r -> com.zapp.tv.data.MusicRow("r$r", "Row $r", albums = (1..14).map { c -> al(r, c) }) }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                val scope = rememberCoroutineScope()
                val music = remember { MusicPlayer(app, scope, app.music) }
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) { MusicScreen(vm, music, 0) }
            }
        }
        settle(2000)
        val log = StringBuilder()
        fun where(): String {
            var out = ""
            rule.runOnUiThread {
                val pg = MusicTestHooks.page
                val f = MusicTestHooks.focused?.takeIf { it.isAttached }
                val pos = f?.let { val p = it.localToRoot(androidx.compose.ui.geometry.Offset.Zero); "card x=${p.x.toInt()} y=${p.y.toInt()}" } ?: "card -"
                out = "page item=${pg?.firstVisibleItemIndex} off=${pg?.firstVisibleItemScrollOffset}  $pos"
            }
            return out
        }
        save("music-00-start")
        log.append("start  ").append(where()).append('\n')
        val D = android.view.KeyEvent.KEYCODE_DPAD_DOWN
        val U = android.view.KeyEvent.KEYCODE_DPAD_UP
        val R = android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        val steps = listOf(D, D, D, D, R, R, R, R, R, D, U, U, D, D, D, D, U, U, U, U, U, U, U, U)
        steps.forEachIndexed { i, k ->
            rule.runOnUiThread {
                send(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, k))
                send(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, k))
            }
            val name = when (k) { D -> "Down"; U -> "Up"; else -> "Right" }
            val frames = (1..10).map {
                rule.mainClock.advanceTimeBy(50)
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                where()
            }
            settle(300)
            log.append("%02d %-5s ".format(i + 1, name)).append(where()).append('\n')
            frames.forEachIndexed { n, w -> log.append("        +${(n + 1) * 50}ms ").append(w).append('\n') }
            save("music-%02d-%s".format(i + 1, name.lowercase()))
        }
        File(File("build/screens").apply { mkdirs() }, "music-focus.txt").writeText(log.toString())
        MusicTestHooks.rows = null
    }

    /** An artist page: down the songs into the albums and similar artists, open one, back up to the top. */
    @Test fun musicArtistPage() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val vm = AppViewModel(app)
        fun tr(n: Int) = com.zapp.tv.data.MusicTrack("s$n", "Song number $n", "Test Artist", "Album", 200, null, null, null, "test")
        fun al(c: Int) = com.zapp.tv.data.MusicAlbum("al$c", "Album $c", "Test Artist", null, "20$c", null, "test")
        val me = com.zapp.tv.data.MusicArtist("q:Test Artist", "Test Artist", null, emptyList(), "test")
        MusicTestHooks.rows = emptyList()
        MusicTestHooks.artist = com.zapp.tv.data.MusicArtistPage(me, "A made-up artist for the screen tests.", (1..10).map(::tr), (1..9).map(::al))
        MusicTestHooks.similar = (1..9).map { com.zapp.tv.data.MusicArtist("sim$it", "Similar Artist Number $it", null, emptyList(), "test") }
        rule.mainClock.autoAdvance = false
        lateinit var music: MusicPlayer
        rule.setContent {
            ZappTheme {
                val scope = rememberCoroutineScope()
                music = remember { MusicPlayer(app, scope, app.music) }
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) { MusicScreen(vm, music, 0) }
            }
        }
        settle(1200)
        rule.runOnUiThread { music.openArtist = "Test Artist" }
        settle(1500)
        save("artist-01-top")
        val alog = StringBuilder()
        fun at(tag: String) {
            rule.runOnUiThread {
                val l = MusicTestHooks.list
                val f = MusicTestHooks.focused?.takeIf { it.isAttached }?.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                alog.append("$tag  song=${MusicTestHooks.label} list=${l?.firstVisibleItemIndex}/${l?.firstVisibleItemScrollOffset} card=${f?.let { "${it.x.toInt()},${it.y.toInt()}" }}\n")
            }
        }
        at("open")
        repeat(12) { n ->
            key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            settle(300)
            at("down ${n + 1}")
        }
        File(File("build/screens").apply { mkdirs() }, "artist-focus.txt").writeText(alog.toString())
        settle(600)
        save("artist-03-similar")
        // Down at the very end stays where it is (it no longer jumps back to the top).
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        settle(800)
        save("artist-02-end-stays")
        repeat(12) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(600)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(1500)
        save("artist-04-opened-similar")
        repeat(4) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(400)
        repeat(6) { key(android.view.KeyEvent.KEYCODE_DPAD_UP) }
        settle(800)
        save("artist-05-back-to-top")
        MusicTestHooks.rows = null
        MusicTestHooks.artist = null
        MusicTestHooks.similar = null
    }

    /** An artist page with Latest releases beside Popular, then Albums, Singles and EPs, Features: across and back down. */
    @Test fun musicArtistPageLatest() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val vm = AppViewModel(app)
        fun tr(n: Int) = com.zapp.tv.data.MusicTrack("s$n", "Song number $n", "Test Artist", "Album", 200, null, null, null, "test")
        fun al(c: Int) = com.zapp.tv.data.MusicAlbum("al$c", "Album $c", "Test Artist", null, "20$c", null, "test")
        val me = com.zapp.tv.data.MusicArtist("q:Test Artist", "Test Artist", null, emptyList(), "test")
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        fun rel(n: Int) = com.zapp.tv.data.MusicRelease(
            com.zapp.tv.data.MusicAlbum("r$n", "Release number $n", "Test Artist", null, "2026", null, ""),
            if (n % 2 == 0) "Single" else "Album",
            day.format(java.util.Date(System.currentTimeMillis() - n * 20L * 86_400_000L)),
        )
        MusicTestHooks.rows = emptyList()
        MusicTestHooks.artist = com.zapp.tv.data.MusicArtistPage(me, "A made-up artist for the screen tests.", (1..10).map(::tr), (1..9).map(::al), singles = (1..6).map(::al))
        MusicTestHooks.latest = (1..6).map(::rel)
        MusicTestHooks.features = (11..16).map(::tr)
        MusicTestHooks.similar = (1..9).map { com.zapp.tv.data.MusicArtist("sim$it", "Similar Artist Number $it", null, emptyList(), "test") }
        rule.mainClock.autoAdvance = false
        lateinit var music: MusicPlayer
        rule.setContent {
            ZappTheme {
                val scope = rememberCoroutineScope()
                music = remember { MusicPlayer(app, scope, app.music) }
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) { MusicScreen(vm, music, 0) }
            }
        }
        settle(1200)
        rule.runOnUiThread { music.openArtist = "Test Artist" }
        settle(1500)
        save("artist-10-latest-top")
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        settle(300)
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(400)
        save("artist-11-latest-across")
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(300)
        repeat(14) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(600)
        save("artist-12-latest-lower")
        MusicTestHooks.rows = null
        MusicTestHooks.artist = null
        MusicTestHooks.similar = null
        MusicTestHooks.latest = null
        MusicTestHooks.features = null
    }

    /** Music search: our keyboard, with recent searches, then typing. */
    @Test fun musicSearch() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val vm = AppViewModel(app)
        listOf("Arctic Monkeys", "Taylor Swift", "Fred again..").forEach { vm.musicRecent(it) }
        MusicTestHooks.rows = emptyList()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                val scope = rememberCoroutineScope()
                val music = remember { MusicPlayer(app, scope, app.music) }
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) { MusicScreen(vm, music, 0) }
            }
        }
        settle(1500)
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(800)
        save("music-search-01")
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(800)
        save("music-search-02-typed")
        MusicTestHooks.rows = null
    }

    /**
     * Home's layout (header over rows) with made-up titles: move along a row and stop; the header must
     * follow to the title you stopped on, and the row must keep its place.
     */
    @Test fun homeHeaderFollows() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val mvm = MediaViewModel(app)
        fun m(r: Int, c: Int) = com.zapp.tv.addons.MetaPreview("tt$r$c", "movie", "Test Film $r-$c", null, "poster", null, null, "A made-up film for the screen tests.", "2026", "7.$c", listOf("Drama"))
        val focused = androidx.compose.runtime.mutableStateOf<HeroItem?>(null)
        val firstCard = androidx.compose.ui.focus.FocusRequester()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    ImmersiveLayout(mvm = mvm, focused = { focused.value }) {
                        (1..4).forEach { r ->
                            item(key = "r$r") {
                                androidx.compose.foundation.lazy.LazyRow(
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 40.dp),
                                ) {
                                    items(10) { c ->
                                        PosterCard(
                                            m(r, c),
                                            modifier = if (r == 1 && c == 0) Modifier.trackedFocusRequester(firstCard) else Modifier,
                                            onFocus = { focused.value = HeroItem(m(r, c), "Row $r") },
                                            onClick = {},
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        settle(1500)
        rule.runOnUiThread { firstCard.tryRequest() }
        settle(1200)
        save("home-header-1-first")
        repeat(3) { key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
        settle(1200)
        save("home-header-2-after-three-rights")
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        settle(1200)
        save("home-header-3-next-row")
    }

    @Test fun app() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val vm = AppViewModel(app)
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { ZappRoot(vm) } }
        rule.mainClock.advanceTimeBy(600)
        save("app-opening")
    }

    /** Lets the database (real threads) and the main looper catch up, moving the clock as it goes. */
    /** The film player's controls: title with badges, the centred row, the caption under the button you're on. */
    @Test fun playerControls() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val vm = AppViewModel(app)
        val info = MediaInfo("tt1", "tt1", "movie", "The Last Meridian", null, null, null, "", emptyMap())
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                val scope = rememberCoroutineScope()
                val playback = remember { Playback(app, scope, vm.settings) { "" } }
                Box(
                    Modifier.fillMaxSize().background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(androidx.compose.ui.graphics.Color(0xFF2C2A4A), androidx.compose.ui.graphics.Color(0xFF6B4F78), androidx.compose.ui.graphics.Color(0xFFB0707A), androidx.compose.ui.graphics.Color(0xFF1A1826)),
                        ),
                    ),
                ) {
                    // A long title, up top: its badges drop to a line of their own.
                    Box(Modifier.align(androidx.compose.ui.Alignment.TopStart).padding(start = 56.dp, top = 40.dp, end = 56.dp)) {
                        PlayerTitleRow("The Lord of the Rings: The Return of the King", listOf("1080p", "HDR10", "Dolby Digital+", "5.1"), "2003  ·  3h 21m  ·  Adventure")
                    }
                    Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
                        BottomScrim {
                            androidx.compose.foundation.layout.Column {
                                PlayerTitleRow("The Last Meridian", listOf("4K", "Dolby Vision", "Dolby Atmos", "5.1"), "2024  ·  2h 17m  ·  Sci-Fi")
                                androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
                                VodControls(playback, info, next = null, focusable = true, onAudio = {}, onSubtitles = {}, onDetails = {}, onSources = {}, onNext = {})
                            }
                        }
                    }
                }
            }
        }
        try {
            settle(2000)
            save("player-controls")
            // Right three times: forward 10, Audio, Subtitles.
            repeat(3) { key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
            settle(600)
            save("player-controls-subtitles")
            // Right to the end of the row: the caption stays on screen.
            repeat(6) { key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
            settle(600)
            save("player-controls-end")
            // Another palette: the rings and badge follow it.
            ZappColors.palette = Palettes.Ocean
            settle(600)
            save("player-controls-ocean")
        } finally {
            ZappColors.palette = Palettes.Aurora
        }
    }

    @Test fun playerPopups() {
        assumeTrue(System.getenv("SCREENS") == "1")
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(
                    Modifier.fillMaxSize().background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(androidx.compose.ui.graphics.Color(0xFF2C2A4A), androidx.compose.ui.graphics.Color(0xFF6B4F78), androidx.compose.ui.graphics.Color(0xFFB0707A), androidx.compose.ui.graphics.Color(0xFF1A1826)),
                        ),
                    ),
                ) {
                    val skip = remember { androidx.compose.ui.focus.FocusRequester() }
                    val play = remember { androidx.compose.ui.focus.FocusRequester() }
                    // Skip intro at rest (top) and Up next with Play now focused (bottom right).
                    Box(Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(end = 56.dp, top = 60.dp)) {
                        SkipPill("Skip intro", remaining = 0.6f, requester = skip) {}
                    }
                    UpNextCard(
                        thumbnail = null,
                        fallback = "S1 E2",
                        title = "S1 E2  ·  The Long Way Round",
                        countdown = 7,
                        ended = false,
                        playNow = play,
                        onPlay = {},
                        onKeep = {},
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(end = 56.dp, bottom = 40.dp),
                    )
                    androidx.compose.runtime.LaunchedEffect(Unit) { play.requestFocus() }
                }
            }
        }
        try {
            settle(1200)
            save("player-popups")
            // Up to Skip intro: it fills with the theme's colours; Play now goes back to an outline.
            key(android.view.KeyEvent.KEYCODE_DPAD_UP)
            settle(600)
            save("player-popups-skip")
            ZappColors.palette = Palettes.Ocean
            settle(600)
            save("player-popups-ocean")
        } finally {
            ZappColors.palette = Palettes.Aurora
        }
    }

    private fun focusLog(name: String, log: StringBuilder) {
        File(File("build/screens").apply { mkdirs() }, "$name.txt").writeText(log.toString())
    }

    private fun fakeCredits(): List<com.zapp.tv.data.TmdbCredit> = (1..24).map { i ->
        com.zapp.tv.data.TmdbCredit(
            item = com.zapp.tv.data.TmdbItem(i.toLong(), if (i % 4 == 0) "series" else "movie", "Title Number $i", null, null, "${1990 + i}", rating = 5.0 + (i % 5)),
            role = if (i % 5 == 0) "Director · Writer" else "as Character $i",
            date = "${1990 + i}-06-01",
            popularity = 100.0 - i,
            votes = 2000 - i * 10,
            fame = 1000.0 - i,
        )
    }

    /** Behind the camera (the network first) above the cast; back from someone's page lands on their photo. */
    @Test fun castAndCrew() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val mvm = MediaViewModel(app)
        fun person(id: Long, name: String, role: String) = com.zapp.tv.data.TmdbPerson(id, name, role, null)
        val tmdb = com.zapp.tv.data.TmdbDetails(
            tmdbId = 1, type = "tv", tagline = null, certification = "15", network = "BBC One", createdBy = listOf("Jane Maker"),
            writers = emptyList(), music = emptyList(),
            cast = (1..9).map { person(100L + it, "Actor Number $it", "Character $it") },
            reviews = emptyList(), recommendations = emptyList(),
            crew = listOf(person(1, "Jane Maker", "Creator"), person(2, "Sam Writer", "Writer"), person(3, "Alex Composer", "Composer")),
            company = com.zapp.tv.data.TmdbCompany(9, "BBC One", null, network = true),
        )
        val meta = com.zapp.tv.addons.MetaPreview("tt1", "series", "Test Series", null, "poster", null, null, "A made-up series.", "2024", "8.1", listOf("Drama"))
        val returnTo = androidx.compose.runtime.mutableStateOf<String?>("crew:2")
        val log = StringBuilder()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    CastSection(
                        meta = meta,
                        detail = null,
                        tmdb = tmdb,
                        mvm = mvm,
                        returnTo = returnTo.value,
                        onReturned = { returnTo.value = null; log.append("returned to Sam Writer\n") },
                        onCredits = { ref, from -> log.append("open ${ref.name} (${ref.personId ?: ref.company?.id}) from $from\n") },
                    )
                }
            }
        }
        settle(1500)
        save("cast-crew-back")
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        settle(600)
        save("cast-crew-cast")
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(300)
        key(android.view.KeyEvent.KEYCODE_DPAD_UP)
        settle(300)
        repeat(3) { key(android.view.KeyEvent.KEYCODE_DPAD_LEFT) }
        settle(600)
        save("cast-crew-network")
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(300)
        focusLog("cast-crew", log)
    }

    /** Someone's page: opens on the first poster; up to the tabs and sorting; Films; Newest. */
    @Test fun creditsPerson() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val mvm = MediaViewModel(app)
        CreditsTestHooks.person = com.zapp.tv.data.TmdbPersonPage(
            7, "Test Person", null, "Acting", "1970-07-30", null, "London, England, UK",
            "A made-up actor for the screen tests, with a biography long enough to need more than one line on the page so the header can be checked for how it wraps and where it stops.",
            fakeCredits(),
        )
        try {
            rule.mainClock.autoAdvance = false
            rule.setContent { ZappTheme { CreditsScreen(mvm, CreditsRef(personId = 7, name = "Test Person"), CreditsPlace(), 0, onOpen = {}, onClose = {}) } }
            settle(1800)
            save("credits-person")
            repeat(2) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
            settle(900)
            save("credits-person-down")
            repeat(3) { key(android.view.KeyEvent.KEYCODE_DPAD_UP) }
            settle(900)
            save("credits-person-chips")
            key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            settle(900)
            save("credits-person-films")
            repeat(3) { key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
            key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            settle(900)
            save("credits-person-newest")
        } finally {
            CreditsTestHooks.person = null
        }
    }

    /** Back to someone's page from a title: the poster you opened, further down, has focus again. */
    @Test fun creditsPersonBack() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val mvm = MediaViewModel(app)
        CreditsTestHooks.person = com.zapp.tv.data.TmdbPersonPage(7, "Test Person", null, "Directing", null, null, null, null, fakeCredits())
        try {
            rule.mainClock.autoAdvance = false
            rule.setContent { ZappTheme { CreditsScreen(mvm, CreditsRef(personId = 7, name = "Test Person"), CreditsPlace(key = "movie17", index = 9, offset = 0), 0, onOpen = {}, onClose = {}) } }
            settle(1800)
            save("credits-person-back")
        } finally {
            CreditsTestHooks.person = null
        }
    }

    /** A network's page: its logo (or name), Series only, sorting. */
    @Test fun creditsNetwork() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val mvm = MediaViewModel(app)
        CreditsTestHooks.company = com.zapp.tv.data.TmdbCompanyPage(fakeCredits().map { it.copy(role = null) }, 1, 1234)
        try {
            rule.mainClock.autoAdvance = false
            val bbc = com.zapp.tv.data.TmdbCompany(9, "BBC One", null, network = true)
            rule.setContent { ZappTheme { CreditsScreen(mvm, CreditsRef(company = bbc, name = bbc.name, series = true), CreditsPlace(), 0, onOpen = {}, onClose = {}) } }
            settle(1800)
            save("credits-network")
        } finally {
            CreditsTestHooks.company = null
        }
    }

    private fun settle(ms: Long) {
        var left = ms
        while (left > 0) {
            Thread.sleep(40)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeBy(100)
            left -= 100
        }
    }

    private fun longPress(code: Int) {
        rule.runOnUiThread {
            val t = android.os.SystemClock.uptimeMillis()
            send(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN, code, 0))
            send(android.view.KeyEvent(t, t + 500, android.view.KeyEvent.ACTION_DOWN, code, 1))
            send(android.view.KeyEvent(t, t + 600, android.view.KeyEvent.ACTION_UP, code, 0))
        }
        rule.mainClock.advanceTimeBy(300)
    }

    /** A made-up playlist with categories, channels and a guide, straight into the app's database. */
    private fun seedLive(app: ZappApp) = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val f = ZappApp::class.java.getDeclaredField("database\$delegate").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val db = (f.get(app) as Lazy<com.zapp.tv.data.AppDatabase>).value
        val now = System.currentTimeMillis()
        val pid = db.playlistDao().insert(com.zapp.tv.data.Playlist(name = "Home", type = com.zapp.tv.data.TYPE_M3U, url = "", lastUpdated = now, epgUpdated = now))
        val groups = listOf("Entertainment", "Sport", "News", "Kids", "Films", "Documentaries", "Music", "Adult", "Radio")
        val ids = db.categoryDao().insertAll(groups.mapIndexed { i, g -> com.zapp.tv.data.Category(playlistId = pid, remoteId = g, name = g, sortOrder = i) })
        val names = listOf(
            "One HD", "Two HD", "Three", "Four FHD", "Five", "Sport Live 1 UHD", "Sport Live 2 FHD", "Sport Extra", "News 24 HD",
            "World News", "Cartoon Time", "Tiny Tots", "Film Classics HD", "Action Films FHD", "Nature HD", "History", "Hits", "Chill",
        )
        val shows = listOf("The Morning Show", "Premier Football: Live", "Evening News", "Bake Off", "Nature's Edge", "Quiz Night", "Late Film: The Long Road", "Weather")
        val channels = names.mapIndexed { i, n ->
            com.zapp.tv.data.Channel(playlistId = pid, categoryId = ids[(i / 2).coerceAtMost(ids.size - 1)], number = i + 1, name = n, logo = null, streamUrl = "http://example.invalid/$i", epgId = "ch$i",
                // Some channels keep a week of catch-up (a flussonic-style archive).
                catchupDays = if (i % 3 == 0) 7 else 0, catchupSource = if (i % 3 == 0) "flussonic" else null)
        }
        db.channelDao().insertAll(channels)
        val slot = 30 * 60_000L
        val start = now - now % slot - slot
        val programmes = channels.flatMapIndexed { i, c ->
            (0 until 10).map { k ->
                val s = start + k * slot + (i % 3) * 10 * 60_000L - 20 * 60_000L
                com.zapp.tv.data.StagedProgramme(playlistId = pid, channelEpgId = c.epgId!!, start = s, stop = s + slot, title = shows[(i + k) % shows.size], description = "Something good to watch.", icon = null)
            }
        }
        db.programmeDao().insertStagingBlocking(programmes)
        db.programmeDao().promoteStaging(pid)
        pid
    }

    @Test fun liveTv() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        seedLive(app)
        val vm = AppViewModel(app)
        vm.settings.preview = false
        val tick = androidx.compose.runtime.mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                val scope = rememberCoroutineScope()
                val playback = remember { Playback(app, scope, vm.settings) { "" } }
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    AmbientBackground()
                    Box(Modifier.fillMaxSize().padding(top = 56.dp)) {
                        LiveScreen(vm, playback, tick.intValue) {}
                    }
                }
            }
        }
        settle(2500)
        tick.intValue = 1
        settle(2000)
        // Opening Live TV: focus is on the categories, on the one you were last in.
        save("live-opens")
        // Right goes into the channel list: the categories slide away, the list is wide.
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(1000)
        repeat(2) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(1200)
        save("live-wide")
        // Hold OK: the channel menu.
        longPress(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(800)
        save("live-channel-menu")
        key(android.view.KeyEvent.KEYCODE_BACK)
        settle(600)
        // Left: the categories come back.
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(1200)
        save("live-categories")
        repeat(2) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(600)
        longPress(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(800)
        save("live-category-menu")
        key(android.view.KeyEvent.KEYCODE_BACK)
        settle(600)
        // The Catch-up group (third, after Recently watched and Favourites): only channels with catch-up.
        repeat(10) { key(android.view.KeyEvent.KEYCODE_DPAD_UP) }
        repeat(2) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(1500)
        save("live-catchup-group")
        // Previews on: OK plays the channel in the preview; moving down the list keeps it playing there.
        vm.settings.preview = true
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(600)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(1500)
        save("live-preview-1-ok")
        repeat(2) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(1500)
        save("live-preview-2-kept")
    }

    /** Live TV's Movies page: opening, among the rows, a category's wall of posters, sorting, and Languages open. */
    @Test fun vod() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val dir = File("build/vodart").apply { mkdirs() }
        VodSamples.seed(app) { i, wide ->
            // Stand-ins for posters and artwork.
            val k = i % 24
            val file = File(dir, "${if (wide) "w" else "p"}$k.png")
            if (!file.exists()) {
                val (w, h) = if (wide) 780 to 439 else 342 to 513
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(b)
                val hue = k * 37f % 360f
                val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.75f)), android.graphics.Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.7f, 0.2f)), android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.color = 0x66FFFFFF
                c.drawCircle(w * 0.68f, h * 0.3f, h * 0.12f, p)
                file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            file.absolutePath
        }
        val vm = AppViewModel(app)
        vm.settings.preview = false
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { ZappRoot(vm) } }
        settle(9000)
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(500)
        repeat(4) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(400)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(3000)
        repeat(4) { key(android.view.KeyEvent.KEYCODE_DPAD_UP) }
        settle(400)
        save("vod-0-tabs")
        repeat(2) { key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
        settle(300)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(5000)
        save("vod-1-opens")
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(1500)
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(2500)
        save("vod-2-first-row")
        repeat(2) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN); settle(600) }
        settle(2000)
        save("vod-3-down-two-rows")
        key(android.view.KeyEvent.KEYCODE_BACK)
        settle(800)
        key(android.view.KeyEvent.KEYCODE_BACK)
        settle(800)
        repeat(4) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(2500)
        save("vod-4-category")
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(1500)
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        settle(2500)
        save("vod-5-wall")
        repeat(2) { key(android.view.KeyEvent.KEYCODE_DPAD_UP); settle(600) }
        save("vod-6-sort-chip")
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(1000)
        save("vod-7-sort-menu")
        key(android.view.KeyEvent.KEYCODE_BACK)
        settle(1500)
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(800)
        repeat(12) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN); settle(200) }
        settle(1500)
        save("vod-8-languages")
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(1500)
        save("vod-9-languages-open")
    }

    @Test fun tvGuide() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        seedLive(app)
        val vm = AppViewModel(app)
        vm.settings.preview = false
        val tick = androidx.compose.runtime.mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    AmbientBackground()
                    Box(Modifier.fillMaxSize().padding(top = 56.dp)) { GuideScreen(vm, tick.intValue) {} }
                }
            }
        }
        settle(2500)
        tick.intValue = 1
        settle(2500)
        // Only the look: focus inside the guide grid doesn't take in this test setup (it didn't before
        // 0.61.0 either), so moving around it isn't pictured.
        save("guide")
    }

    /** The whole app: Live TV, the categories, then the sidebar to Settings (OK, then Right). */
    @Test fun liveToSettings() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        seedLive(app)
        val vm = AppViewModel(app)
        vm.settings.preview = false
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { ZappRoot(vm) } }
        settle(9000)
        save("nav-0-start")
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(500)
        repeat(4) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(400)
        save("nav-1-sidebar-live")
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(3000)
        save("nav-2-live")
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(1200)
        save("nav-3-categories")
        // Right on a category opens it (OK does the same).
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        settle(200)
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(1500)
        save("nav-3a-right-opens")
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(1200)
        // The sidebar's Settings, from the categories.
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(600)
        key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        settle(600)
        save("nav-4-sidebar-settings")
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(2500)
        save("nav-5-after-ok")
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(1500)
        save("nav-6-after-right")
    }

    /** Live TV's header Settings button, with the categories showing. */
    @Test fun liveHeaderSettings() {
        assumeTrue(System.getenv("SCREENS") == "1")
        val app = RuntimeEnvironment.getApplication() as ZappApp
        seedLive(app)
        val vm = AppViewModel(app)
        vm.settings.preview = false
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { ZappRoot(vm) } }
        settle(9000)
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(500)
        repeat(4) { key(android.view.KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(400)
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(3000)
        key(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        settle(1200)
        // From All channels: Up past Favourites and Recently watched to the header, then right to the end.
        repeat(3) { key(android.view.KeyEvent.KEYCODE_DPAD_UP) }
        settle(400)
        save("hdr-0-up")
        repeat(6) { key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
        settle(600)
        save("hdr-1-settings-button")
        key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        settle(2500)
        save("hdr-2-after-ok")
        key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(1500)
        save("hdr-3-after-right")
    }

    @Test fun playback() = settings("Playback", 0)
    @Test fun formatCheck1() { com.zapp.tv.data.FormatCheck.last.value = com.zapp.tv.data.FormatCheck.sample(); settings("Playback", 4, ok = true, name = "format-check-1") }
    @Test fun formatCheck2() { com.zapp.tv.data.FormatCheck.last.value = com.zapp.tv.data.FormatCheck.sample(); settings("Playback", 0, ok = true, name = "settings-Playback-starting") }
    @Test fun formatCheck3() { com.zapp.tv.data.FormatCheck.last.value = com.zapp.tv.data.FormatCheck.sample(); settings("Playback", 1, ok = true, name = "settings-Playback-sources") }
    @Test fun appearance() = settings("Appearance", 2)
    @Test fun accounts() = settings("Accounts", 1)
    @Test fun system() = settings("About", 1)
    @Test fun home() = settings("HomeLayout", 1)
    @Test fun live() = settings("Live", 0)
    @Test fun liveOpen() = settings("Live", 0, ok = true, name = "settings-Live-open")
    @Test fun appearanceOpen() = settings("Appearance", 0, ok = true, name = "settings-Appearance-open")
    @Test fun playlists() = settings("Sources", 0)
}
