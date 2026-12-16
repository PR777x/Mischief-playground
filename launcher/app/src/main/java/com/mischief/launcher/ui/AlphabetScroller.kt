package com.mischief.launcher.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The letter strip on the right edge of the drawer. Touch or slide along it to jump;
 * [onActiveLetterChange] gets each new letter, then null when the finger lifts.
 */
@Composable
fun AlphabetScroller(
    letters: List<String>,
    activeLetter: String?,
    onActiveLetterChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val onChange by rememberUpdatedState(onActiveLetterChange)
    val currentLetters by rememberUpdatedState(letters)
    var heightPx by remember { mutableIntStateOf(1) }

    Column(
        modifier
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    var last: String? = null
                    fun pick(y: Float) {
                        val ls = currentLetters
                        if (ls.isEmpty()) return
                        val index = ((y / heightPx) * ls.size).toInt().coerceIn(0, ls.lastIndex)
                        val letter = ls[index]
                        if (letter != last) {
                            last = letter
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onChange(letter)
                        }
                    }

                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pick(down.position.y)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        pick(change.position.y)
                    }
                    onChange(null)
                }
            },
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        letters.forEach { letter ->
            val active = letter == activeLetter
            Text(
                letter,
                color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}
