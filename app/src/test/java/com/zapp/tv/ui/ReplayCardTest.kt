package com.zapp.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.zapp.tv.data.PastShow
import com.zapp.tv.data.SportEvent
import com.zapp.tv.data.SportReplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The cards in the Highlights row: what they say, and that the score isn't on them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class ReplayCardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun saysWhatItIsAndNotTheScore() {
        val now = System.currentTimeMillis()
        val show = PastShow(1, 1, "e", "Premier League Highlights", null, now - 20 * 3_600_000L, now - 20 * 3_600_000L + 75 * 60_000L, null, 1, "BBC One", "UK", 0)
        val e = SportEvent("1", "Arsenal v Chelsea", "Soccer", "Premier League", "Arsenal", "Chelsea", null, null, now - 24 * 3_600_000L, "3", "2", "FINISHED", null)
        val fight = e.copy(id = "2", sport = "Fighting", league = "UFC", home = "Alex Pereira", away = "Magomed Ankalaev", title = "UFC 335", result = "Pereira won by knockout")
        var pressed = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Column {
                    ReplayCard(SportReplay("football", "Premier League", e.title, null, e, true, show), now, 224.dp) { pressed++ }
                    ReplayCard(SportReplay("football", "La Liga", "LaLiga Highlights — Matchday 17", "Celta Vigo v Atlético Madrid", null, true, show), now, 224.dp) {}
                    ReplayCard(SportReplay("ufc", "UFC", fight.title, null, fight, true, show), now, 224.dp) {}
                }
            }
        }
        rule.mainClock.advanceTimeBy(600)
        fun count(t: String) = rule.onAllNodes(hasText(t, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size
        for (t in listOf("PREMIER LEAGUE", "Arsenal", "Chelsea", "LA LIGA", "LaLiga Highlights — Matchday 17", "Celta Vigo v Atlético Madrid", "UFC")) assertTrue(t, count(t) >= 1)
        assertEquals(3, count("1 h 15 min"))
        assertEquals(3, count("BBC One  ·  "))
        for (t in listOf("3 – 2", "FT", "knockout", "won")) assertEquals(t, 0, count(t))
        rule.onAllNodes(hasText("won", substring = true)).assertCountEquals(0)
    }
}
