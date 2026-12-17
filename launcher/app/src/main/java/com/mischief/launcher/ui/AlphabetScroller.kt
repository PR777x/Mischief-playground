package com.mischief.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.offset
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The letter strip on the right edge of the drawer. Touch or slide along it to jump;
 * [onActiveLetterChange] gets each new letter, then null when the finger lifts.
 *
 * While you slide, letters near your finger swell and lean out toward it, a light track
 * shows under the strip, and a bubble with the letter rides alongside your finger.
 * [size] scales the letters (1 = normal); [second] is the bubble's second color.
 */
@Composable
fun AlphabetScroller(
    letters: List<String>,
    activeLetter: String?,
    onActiveLetterChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    size: Float = 1f,
    second: Color = MaterialTheme.colorScheme.primary,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val accent = MaterialTheme.colorScheme.primary
    val onChange by rememberUpdatedState(onActiveLetterChange)
    val currentLetters by rememberUpdatedState(letters)
    var heightPx by remember { mutableIntStateOf(1) }
    var fingerY by remember { mutableFloatStateOf(-1f) }
    val touching = fingerY >= 0f
    val track by animateFloatAsState(if (touching) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "track")

    Box(modifier) {
        // A soft track under the letters while you hold the strip.
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .graphicsLayer { alpha = track }
                .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(50)),
        )
        Column(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        var last: String? = null
                        fun pick(y: Float) {
                            fingerY = y.coerceIn(0f, heightPx.toFloat())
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
                        fingerY = -1f
                        onChange(null)
                    }
                },
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val slot = heightPx.toFloat() / letters.size.coerceAtLeast(1)
            letters.forEachIndexed { i, letter ->
                val active = letter == activeLetter
                // How close this letter is to the finger, 1 = right under it.
                val near = if (touching) (1f - abs((i + 0.5f) * slot - fingerY) / (slot * 3.5f)).coerceIn(0f, 1f) else 0f
                val grow by animateFloatAsState(1f + 0.9f * near * near, spring(stiffness = Spring.StiffnessMedium), label = "grow")
                val lean by animateFloatAsState(near * near, spring(stiffness = Spring.StiffnessMedium), label = "lean")
                Text(
                    letter,
                    color = if (active) accent else Color.White.copy(alpha = 0.85f),
                    fontSize = (12f * size).sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.graphicsLayer {
                        scaleX = grow
                        scaleY = grow
                        translationX = -with(density) { 22.dp.toPx() } * lean
                    },
                )
            }
        }
        // The bubble follows your finger, just left of the strip.
        if (touching && activeLetter != null) {
            val bubble = 76.dp
            val pop = remember { Animatable(1f) }
            // A little bounce each time the letter changes.
            LaunchedEffect(activeLetter) {
                pop.snapTo(0.8f)
                pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
            }
            Box(
                Modifier
                    .offset {
                        val half = with(density) { (bubble / 2).toPx() }
                        IntOffset(
                            with(density) { (-bubble - 40.dp).roundToPx() },
                            (fingerY - half).coerceIn(-half, heightPx - half).roundToInt(),
                        )
                    }
                    .size(bubble)
                    .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    .background(Brush.linearGradient(listOf(accent, second)), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(activeLetter, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
