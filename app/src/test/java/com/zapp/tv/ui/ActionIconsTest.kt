package com.zapp.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionIconsTest {
    @Test
    fun typedSymbolsMapToDrawnIcons() {
        assertEquals(Act.Add, actFor("+"))
        assertEquals(Act.Check, actFor("✓"))
        assertEquals(Act.Restart, actFor("↺"))
        assertEquals(Act.More, actFor("⋯"))
        assertEquals(Act.Close, actFor("✕"))
        assertEquals(Act.ToBottom, actFor("⤓"))
        assertEquals(Act.Watched, actFor("◉"))
    }

    @Test
    fun wordsAndBlanksStayAsText() {
        assertNull(actFor(""))
        assertNull(actFor("Hide"))
        assertNull(actFor("✦"))
    }
}
