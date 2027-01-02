package com.zapp.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The same thing twice in a list (someone playing two parts in a film, say) mustn't bring the app down. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class SameTwiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun rowsAndColumnsShowBoth() {
        var list by mutableStateOf(listOf("Ada", "Ben"))
        rule.setContent {
            ZappTheme {
                Column(Modifier.fillMaxSize()) {
                    TvRow(Modifier.height(60.dp)) {
                        item(key = "Ada") { Text("first") }
                        items(list, key = { it }) { Text("row $it", Modifier.width(60.dp)) }
                        itemsIndexed(list, key = { _, x -> x }) { i, x -> Text("more $i $x", Modifier.width(60.dp)) }
                    }
                    TvColumn(Modifier.height(300.dp)) { items(list, key = { it }) { Text("line $it", Modifier.height(20.dp)) } }
                }
            }
        }
        rule.onAllNodesWithText("row Ada").assertCountEquals(1)
        rule.onAllNodesWithText("more 1 Ben").assertCountEquals(1)
        // And when it happens to a list that's already showing.
        rule.runOnUiThread { list = listOf("Ada", "Ben", "Ada", "Ada") }
        rule.waitForIdle()
        rule.onAllNodesWithText("row Ada").assertCountEquals(3)
        rule.onAllNodesWithText("line Ada").assertCountEquals(3)
        assertTrue(rule.onAllNodes(hasText("more", substring = true)).fetchSemanticsNodes().size == 4)
    }

    /** The page that crashed: a cast with one person in it twice. */
    @Test
    fun aCastWithSomeoneInItTwice() {
        val people = listOf(
            CastEntry("p:1", "Ada", "The Queen", null, 1), CastEntry("p:65771", "Ben", "The Twin", null, 65771),
            CastEntry("p:65771", "Ben", "The Other Twin", null, 65771),
        )
        rule.setContent { ZappTheme { PeopleRow(people, returnTo = null, onReturned = {}, onOpen = {}) } }
        rule.onAllNodesWithText("Ben").assertCountEquals(2)
    }

    @Test
    fun theCastNamesEachPersonOnceWithBothParts() {
        fun part(id: Long, name: String, role: String) = org.json.JSONObject().put("id", id).put("name", name).put("character", role)
        val app = org.robolectric.RuntimeEnvironment.getApplication() as com.zapp.tv.ZappApp
        val cast = app.tmdb.castOf(listOf(part(1, "Ada", "The Queen"), part(65771, "Ben", "The Twin"), part(2, "Cy", ""), part(65771, "Ben", "The Other Twin"), part(0, "Dee", "A"), part(0, "Eve", "B")))
        assertEquals(listOf("Ada", "Ben", "Cy", "Dee", "Eve"), cast.map { it.name })
        assertEquals("The Twin · The Other Twin", cast[1].role)
        assertEquals(null, cast[2].role)
    }
}
