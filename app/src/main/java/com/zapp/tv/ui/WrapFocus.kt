package com.zapp.tv.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

private class WrapState {
    var inside = false
}

/**
 * Up at the top of a list goes round to the bottom, and Down at the bottom back to the top.
 * Only when there's nowhere else to go that way: if something sits above the list (tabs, a
 * header button), Up still reaches it. Holding the key doesn't go round, so a long press stops at
 * the end. Meant for lists of a few dozen items at most (Settings, menus, the sidebar).
 */
fun Modifier.wrapFocus(enabled: Boolean = true): Modifier = composed {
    val fm = LocalFocusManager.current
    val state = remember { WrapState() }
    this
        .onFocusChanged { state.inside = it.hasFocus }
        .onKeyEvent { e ->
            if (!enabled || e.type != KeyEventType.KeyDown || !state.inside) return@onKeyEvent false
            val dir = when (e.key) {
                Key.DirectionUp -> FocusDirection.Up
                Key.DirectionDown -> FocusDirection.Down
                else -> return@onKeyEvent false
            }
            if (fm.moveFocus(dir)) return@onKeyEvent true
            // Nothing that way. A held key stops here; a fresh press goes round to the other end.
            if (e.nativeKeyEvent.repeatCount > 0) return@onKeyEvent true
            val back = if (dir == FocusDirection.Up) FocusDirection.Down else FocusDirection.Up
            var n = 0
            while (n < 400 && fm.moveFocus(back)) {
                n++
                if (!state.inside) {
                    // Went past the list's end (onto something below or above it): step back in.
                    fm.moveFocus(dir)
                    break
                }
            }
            true
        }
}
