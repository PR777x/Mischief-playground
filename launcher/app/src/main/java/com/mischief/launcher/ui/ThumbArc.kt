package com.mischief.launcher.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.mischief.launcher.data.HAnchor
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.VAnchor
import com.mischief.launcher.notifications.AppNotification
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// Angles are in radians, counterclockwise with y pointing up: PI/2 is straight up from
// the pivot, PI is straight left. The arc is laid out around the bottom-right corner
// ("canonical" coordinates) and mirrored for the other corners.
private const val DEG = (PI / 180).toFloat()
private const val ARC_START = 93f * DEG
private const val ARC_END = 177f * DEG

/**
 * Home-screen favorites on a quarter circle around a corner of the screen (bottom right by
 * default, under the right thumb).
 * With more icons than fit, drag along the arc to spin it; it flings and settles on a slot.
 * [pivotContent] is drawn at the arc's center (the search button).
 */
@Composable
fun ThumbArc(
    entries: List<HomeEntry>,
    settings: LauncherSettings,
    notifications: Map<String, List<AppNotification>>,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onFolderClick: (HomeEntry.FolderEntry) -> Unit,
    onFolderLongClick: (HomeEntry.FolderEntry) -> Unit,
    modifier: Modifier = Modifier,
    pivotContent: @Composable () -> Unit = {},
    /** Whether [pivotContent] shows anything (the inner content keeps clear of it). */
    hasPivot: Boolean = true,
    /** Drawn inside the curve (the clock), shrunk just enough to stay clear of the icons. */
    innerContent: (@Composable () -> Unit)? = null,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.primary
    val second = secondColor(settings, accent)
    val iconSize = settings.iconSize.dp
    val iconPx = with(density) { iconSize.toPx() }
    val inset = iconPx / 2 + with(density) { 18.dp.toPx() }

    var scroll by remember { mutableFloatStateOf(0f) }
    val flingJob = remember { arrayOfNulls<Job>(1) }

    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // A center anchor has no corner: the arc falls back to the right / bottom.
        val mirrorX = settings.appsH == HAnchor.LEFT
        val mirrorY = settings.appsV == VAnchor.TOP
        // Pivot and radius in canonical coordinates; mirrored at draw time.
        val pivot = Offset(w - inset, h - inset)
        val radius = min(w * settings.arcSize, h - inset - iconPx * 0.6f).coerceAtLeast(iconPx * 2.5f)
        val step = (iconPx * 1.55f) / radius
        val range = ARC_END - ARC_START
        val n = entries.size
        val span = (n - 1).coerceAtLeast(0) * step
        val maxScroll = max(0f, span - range)
        val pad = max(0f, (range - span) / 2)
        val fade = step * 0.7f
        LaunchedEffect(maxScroll) { if (scroll > maxScroll) scroll = maxScroll }

        val geometry = rememberUpdatedState(ArcGeometry(pivot, radius, step, maxScroll, mirrorX, mirrorY, w, h, iconPx * 1.1f))

        fun angleAt(i: Int) = ARC_START + pad + i * step - scroll

        fun alphaFor(angle: Float): Float {
            // Fully visible anywhere on the arc; fades only once it slides past an end.
            val d = min(angle - ARC_START, ARC_END - angle)
            return ((d + fade) / fade).coerceIn(0f, 1f)
        }

        fun positionFor(angle: Float): Offset {
            val x = pivot.x + radius * cos(angle)
            val y = pivot.y - radius * sin(angle)
            return Offset(if (mirrorX) w - x else x, if (mirrorY) h - y else y)
        }

        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    if (!settings.arcTrack) return@drawBehind
                    val topLeft = Offset(pivot.x - radius, pivot.y - radius)
                    val arcSize = Size(radius * 2, radius * 2)
                    val stroke = 1.5.dp.toPx()
                    // drawArc measures degrees clockwise from 3 o'clock with y down.
                    fun composeStart(from: Float, to: Float): Float = -to / DEG
                    // Draw in canonical coordinates, mirrored like the icons.
                    scale(if (mirrorX) -1f else 1f, if (mirrorY) -1f else 1f, pivot = Offset(w / 2, h / 2)) {
                    drawArc(
                        color = Color.White.copy(alpha = 0.14f),
                        startAngle = composeStart(ARC_START, ARC_END),
                        sweepAngle = range / DEG,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(stroke),
                    )
                    if (maxScroll > 0f) {
                        // A short accent segment shows where in the list you are.
                        val thumb = range * range / (range + maxScroll)
                        val from = ARC_START + (range - thumb) * (scroll / maxScroll)
                        drawArc(
                            color = second.copy(alpha = 0.85f),
                            startAngle = composeStart(from, from + thumb),
                            sweepAngle = thumb / DEG,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(stroke * 2, cap = StrokeCap.Round),
                        )
                    }
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val g = geometry.value
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (g.maxScroll <= 0f) return@awaitEachGesture
                        val start = g.toCanonical(down.position)
                        val distance = hypot(start.x - g.pivot.x, start.y - g.pivot.y)
                        // Only touches on the ring spin it; elsewhere the pager gets the swipe.
                        if (abs(distance - g.radius) > g.band) return@awaitEachGesture
                        flingJob[0]?.cancel()

                        val tracker = VelocityTracker1D(isDataDifferential = false)
                        var dragging = false
                        var moved = 0f
                        var previous = g.angleOf(start)
                        var lastSlot = (scroll / g.step).roundToInt()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val angle = g.angleOf(g.toCanonical(change.position))
                            if (!dragging) {
                                moved += (change.position - change.previousPosition).getDistance()
                                if (moved < viewConfiguration.touchSlop) continue
                                dragging = true
                                previous = angle
                            }
                            change.consume()
                            var delta = angle - previous
                            if (delta > PI) delta -= (2 * PI).toFloat()
                            if (delta < -PI) delta += (2 * PI).toFloat()
                            previous = angle
                            // Finger moving down the arc carries the icons with it.
                            scroll = (scroll - delta).coerceIn(0f, g.maxScroll)
                            tracker.addDataPoint(change.uptimeMillis, scroll)
                            val slot = (scroll / g.step).roundToInt()
                            if (slot != lastSlot) {
                                lastSlot = slot
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        if (dragging) {
                            val velocity = tracker.calculateVelocity()
                            flingJob[0] = scope.launch {
                                AnimationState(initialValue = scroll, initialVelocity = velocity)
                                    .animateDecay(exponentialDecay(frictionMultiplier = 2.5f)) {
                                        val clamped = value.coerceIn(0f, g.maxScroll)
                                        scroll = clamped
                                        if (clamped != value) cancelAnimation()
                                    }
                                val target = ((scroll / g.step).roundToInt() * g.step).coerceIn(0f, g.maxScroll)
                                animate(scroll, target, animationSpec = spring(stiffness = 400f)) { v, _ -> scroll = v }
                            }
                        }
                    }
                },
        )

        entries.forEachIndexed { index, entry ->
            key(entry.key) {
                HomeEntryButton(
                    entry = entry,
                    settings = settings,
                    notifications = notifications,
                    iconSize = iconSize,
                    onAppClick = onAppClick,
                    onAppLongClick = onAppLongClick,
                    onFolderClick = onFolderClick,
                    onFolderLongClick = onFolderLongClick,
                    modifier = Modifier
                        .offset {
                            val angle = angleAt(index)
                            if (alphaFor(angle) <= 0f) {
                                IntOffset(-100_000, -100_000)
                            } else {
                                val p = positionFor(angle)
                                IntOffset((p.x - iconPx / 2).roundToInt(), (p.y - iconPx / 2).roundToInt())
                            }
                        }
                        .graphicsLayer {
                            val a = alphaFor(angleAt(index))
                            alpha = a
                            scaleX = 0.6f + 0.4f * a
                            scaleY = 0.6f + 0.4f * a
                        },
                )
            }
        }

        if (innerContent != null) {
            val margin = with(density) { 16.dp.toPx() }
            val pivotGap = with(density) { (if (hasPivot) 29.dp + 14.dp else 10.dp).toPx() }
            val inner = (radius - iconPx * 0.8f).coerceAtLeast(iconPx)
            Layout(content = innerContent, modifier = Modifier.matchParentSize()) { measurables, cs ->
                // Canonical: the text's bottom-right corner sits by the pivot, above the search button.
                val right = w - margin
                val bottom = pivot.y - pivotGap
                val maxW = (right - (pivot.x - inner)).coerceAtLeast(1f).roundToInt()
                val placeables = measurables.map { it.measure(Constraints(maxWidth = maxW)) }
                val cw = placeables.maxOfOrNull { it.width } ?: 0
                val ch = placeables.sumOf { it.height }
                val s = innerScale(cw.toFloat(), ch.toFloat(), right, bottom, pivot, inner)
                layout(cs.maxWidth, cs.maxHeight) {
                    val left = right - cw * s
                    val top = bottom - ch * s
                    val x0 = if (mirrorX) w - right else left
                    val y0 = if (mirrorY) h - bottom else top
                    var y = 0f
                    placeables.forEach { p ->
                        val dx = if (mirrorX) 0 else cw - p.width
                        p.placeWithLayer((x0 + dx * s).roundToInt(), (y0 + y * s).roundToInt()) {
                            scaleX = s
                            scaleY = s
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                        y += p.height
                    }
                }
            }
        }

        // The pivot: the arc wraps around whatever goes here.
        Box(
            Modifier.offset {
                val c = Offset(if (mirrorX) w - pivot.x else pivot.x, if (mirrorY) h - pivot.y else pivot.y)
                IntOffset(c.x.roundToInt(), c.y.roundToInt())
            },
        ) {
            Box(Modifier.offset(x = (-29).dp, y = (-29).dp).size(58.dp)) { pivotContent() }
        }
    }
}

/**
 * The largest scale (up to 1) at which a [width] x [height] block whose bottom-right corner is
 * at ([right], [bottom]) keeps every corner within [inner] of the [pivot]: inside the arc.
 */
internal fun innerScale(width: Float, height: Float, right: Float, bottom: Float, pivot: Offset, inner: Float): Float {
    fun inside(x: Float, y: Float) = hypot(x - pivot.x, y - pivot.y) <= inner
    fun fits(s: Float): Boolean {
        val left = right - width * s
        val top = bottom - height * s
        return inside(left, top) && inside(left, bottom) && inside(right, top) && inside(right, bottom)
    }
    if (width <= 0f || height <= 0f || fits(1f)) return 1f
    var lo = 0.2f
    var hi = 1f
    repeat(18) {
        val mid = (lo + hi) / 2
        if (fits(mid)) lo = mid else hi = mid
    }
    return lo
}

private class ArcGeometry(
    val pivot: Offset,
    val radius: Float,
    val step: Float,
    val maxScroll: Float,
    val mirrorX: Boolean,
    val mirrorY: Boolean,
    val width: Float,
    val height: Float,
    /** How far from the ring a touch may land and still spin it. */
    val band: Float,
) {
    fun toCanonical(p: Offset) = Offset(if (mirrorX) width - p.x else p.x, if (mirrorY) height - p.y else p.y)
    fun angleOf(p: Offset) = atan2(pivot.y - p.y, p.x - pivot.x)
}
