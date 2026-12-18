package com.mischief.launcher.ui

import android.appwidget.AppWidgetManager
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import android.app.Activity
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.mischief.launcher.data.ClockAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.MAX_WIDGET_HEIGHT
import com.mischief.launcher.data.MIN_WIDGET_HEIGHT
import com.mischief.launcher.data.MIN_WIDGET_WIDTH
import com.mischief.launcher.data.WidgetFrame
import com.mischief.launcher.data.clampWidgetFrame
import com.mischief.launcher.data.WidgetPlacement
import com.mischief.launcher.data.widgetBaseLeft
import com.mischief.launcher.launcherApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** The height the widget gets: the user's choice, or what the widget asks for. */
fun widgetHeightDp(placement: WidgetPlacement, info: AppWidgetProviderInfo, density: Float): Float =
    if (placement.height > 0f) placement.height
    else (info.minHeight / density).coerceIn(MIN_WIDGET_HEIGHT, 260f).coerceAtLeast(96f)

/**
 * The home screen's widgets, top to bottom. [editingId] is the one being moved or resized.
 */
@Composable
fun HomeWidgets(
    onLongPress: (Int) -> Unit,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    editingId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
    onEdited: (Int, WidgetFrame, Float) -> Unit = { _, _, _ -> },
    onEditDone: () -> Unit = {},
) {
    val slot = LocalContext.current.launcherApp.widgets
    val ids by slot.ids.collectAsState()
    val placements by slot.placements.collectAsState()
    if (ids.isEmpty()) return
    Column(modifier) {
        ids.forEach { id ->
            key(id) {
                HomeWidget(
                    id = id,
                    placement = placements[id] ?: WidgetPlacement(),
                    onLongPress = { onLongPress(id) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    preview = preview,
                    editing = editingId == id,
                    onEdited = { f, full -> onEdited(id, f, full) },
                    onEditDone = onEditDone,
                )
            }
        }
    }
}

/**
 * One widget on the home screen. Long-press it for its menu. With [editing]
 * on, it can be dragged to move and resized from its corner; [onEdited] gets the new frame
 * and the full width it was measured against when a drag ends and [onEditDone] when "Done" is tapped.
 */
@Composable
fun HomeWidget(
    id: Int,
    placement: WidgetPlacement,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    editing: Boolean = false,
    onEdited: (WidgetFrame, Float) -> Unit = { _, _ -> },
    onEditDone: () -> Unit = {},
) {
    val context = LocalContext.current
    val slot = context.launcherApp.widgets
    val info = remember(id) { slot.info(id) } ?: return
    val density = LocalDensity.current.density
    val currentLongPress by rememberUpdatedState(onLongPress)
    val heightDp = widgetHeightDp(placement, info, density)

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val full = maxWidth.value
        val saved = WidgetFrame(
            width = if (placement.width > 0f) placement.width else full,
            height = heightDp,
            x = placement.x,
            y = placement.y,
        )
        // While a finger is on it, the frame lives here; it's saved when the drag ends.
        var live by remember { mutableStateOf<WidgetFrame?>(null) }
        val frame = clampWidgetFrame(live ?: saved, placement.align, full)
        val left = widgetBaseLeft(placement.align, full, frame.width) + frame.x
        Box(
            Modifier
                .offset { IntOffset((left * density).roundToInt(), (frame.y * density).roundToInt()) }
                .size(frame.width.dp, frame.height.dp),
        ) {
            if (preview) {
                // A stand-in the same size: a second live copy of the widget would fight the real one.
                Box(Modifier.matchParentSize().background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp)))
            } else {
                val widthDp = frame.width
                val h = frame.height
                key(id) {
                    AndroidView(
                        factory = { ctx ->
                            LongPressFrame(ctx).apply {
                                this.onLongPress = { currentLongPress() }
                                addView(slot.host.createView(ctx, id, info))
                            }
                        },
                        update = { f -> (f.getChildAt(0) as? AppWidgetHostView)?.setSize(widthDp, h) },
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            if (editing && !preview) {
                val frameNow by rememberUpdatedState(frame)
                val align by rememberUpdatedState(placement.align)
                val commit by rememberUpdatedState(onEdited)
                WidgetEditOverlay(
                    frame = frame,
                    onMove = { dx, dy ->
                        val f = live ?: frameNow
                        live = clampWidgetFrame(f.copy(x = f.x + dx, y = f.y + dy), align, full)
                    },
                    onResize = { dw, dh ->
                        val f = live ?: frameNow
                        val grown = clampWidgetFrame(f.copy(width = f.width + dw, height = f.height + dh), align, full)
                        // Keep the left edge still, so the corner follows the finger.
                        val shift = widgetBaseLeft(align, full, f.width) - widgetBaseLeft(align, full, grown.width)
                        live = clampWidgetFrame(grown.copy(x = f.x + shift), align, full)
                    },
                    onRelease = {
                        live?.let { commit(it, full) }
                        live = null
                    },
                    onDone = onEditDone,
                )
            }
        }
    }
}

/**
 * Reports every pixel a finger moves, in px, once it has moved far enough to be a drag. Unlike
 * detectDragGestures it doesn't drop the first few pixels (the touch slop), so the widget stays
 * under the finger instead of trailing it.
 */
private suspend fun PointerInputScope.followFinger(onEnd: () -> Unit, onDrag: (Float, Float) -> Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var total = Offset.Zero
        var dragging = false
        try {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull() ?: break
                if (!change.pressed) break
                val delta = change.positionChange()
                if (dragging) {
                    onDrag(delta.x, delta.y)
                    change.consume()
                } else {
                    total += delta
                    if (total.getDistance() > viewConfiguration.touchSlop) {
                        dragging = true
                        onDrag(total.x, total.y)
                        change.consume()
                    }
                }
            }
        } finally {
            if (dragging) onEnd()
        }
    }
}

/**
 * What shows while moving or resizing the widget. The widget itself stays fully visible: only
 * an outline and small corner dots sit on it, and the size readout and Done float in a bar
 * just outside it (above, or below when it's near the top of the screen).
 */
@Composable
private fun BoxScope.WidgetEditOverlay(
    frame: WidgetFrame,
    onMove: (Float, Float) -> Unit,
    onResize: (Float, Float) -> Unit,
    onRelease: () -> Unit,
    onDone: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current.density
    val shape = RoundedCornerShape(16.dp)
    // Near the top of the screen there's no room above the widget for the bar.
    var barBelow by remember { mutableStateOf(false) }
    Box(
        Modifier
            .matchParentSize()
            .onGloballyPositioned { barBelow = it.positionInRoot().y < 120f * density }
            .border(2.dp, accent, shape)
            .pointerInput(Unit) { followFinger(onRelease) { dx, dy -> onMove(dx / density, dy / density) } },
    )
    // Small dots on the corners show where the edges are; only the bottom-right one resizes.
    val dot = Modifier.size(10.dp).background(accent, CircleShape).border(1.5.dp, Color.White, CircleShape)
    Box(dot.align(Alignment.TopStart).offset((-4).dp, (-4).dp))
    Box(dot.align(Alignment.TopEnd).offset(4.dp, (-4).dp))
    Box(dot.align(Alignment.BottomStart).offset((-4).dp, 4.dp))
    // The grip: a bigger touch area than it looks, half outside the widget so it hides little.
    Box(
        Modifier
            .align(Alignment.BottomEnd)
            .offset(14.dp, 14.dp)
            .size(44.dp)
            .pointerInput(Unit) { followFinger(onRelease) { dx, dy -> onResize(dx / density, dy / density) } },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(20.dp).background(accent, CircleShape).border(2.dp, Color.White, CircleShape))
    }
    Row(
        Modifier
            .align(if (barBelow) Alignment.BottomCenter else Alignment.TopCenter)
            .offset { IntOffset(0, ((if (barBelow) 52 else -52) * density).roundToInt()) }
            .background(Color(0xE6121212), RoundedCornerShape(50))
            .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(50))
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${frame.width.roundToInt()} \u00d7 ${frame.height.roundToInt()}",
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 1,
        )
        Text(
            "Done",
            color = Color.Black,
            fontSize = 14.sp,
            maxLines = 1,
            modifier = Modifier
                .padding(start = 10.dp)
                .clip(RoundedCornerShape(50))
                .background(accent)
                .clickable(onClick = onDone)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

private fun AppWidgetHostView.setSize(widthDp: Float, heightDp: Float) {
    if (tag == widthDp to heightDp) return
    tag = widthDp to heightDp
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp)))
        } else {
            @Suppress("DEPRECATION")
            updateAppWidgetSize(null, widthDp.toInt(), heightDp.toInt(), widthDp.toInt(), heightDp.toInt())
        }
    }
}

/**
 * Holds a widget and spots a long press on it, which widgets otherwise keep to themselves.
 * Taps and scrolls still go to the widget.
 */
private class LongPressFrame(context: Context) : FrameLayout(context) {
    var onLongPress: () -> Unit = {}
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val trigger = Runnable {
        fired = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // Tell the widget its touch is over, so it doesn't also count a tap.
        val now = android.os.SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        for (i in 0 until childCount) getChildAt(i).dispatchTouchEvent(cancel)
        cancel.recycle()
        onLongPress()
    }

    private fun track(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fired = false
                downX = ev.x
                downY = ev.y
                postDelayed(trigger, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(trigger)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(trigger)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        return fired
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP && !fired) performClick()
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        // The widget is scrolling: that's not a long press.
        if (disallowIntercept) removeCallbacks(trigger)
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }
}

/**
 * Returns a function that puts a widget on the home screen: it asks Android for permission
 * the first time, then opens the widget's own setup screen if it has one.
 */
@Composable
fun rememberWidgetAdder(): (AppWidgetProviderInfo) -> Unit {
    val context = LocalContext.current
    val slot = context.launcherApp.widgets
    var pending by remember { mutableStateOf<Pair<Int, AppWidgetProviderInfo>?>(null) }

    fun finish(id: Int, provider: AppWidgetProviderInfo) {
        val activity = context as? Activity
        if (activity != null && slot.needsConfigure(provider)) slot.startConfigure(activity, id)
        else slot.commit(id)
    }

    val bind = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val (id, provider) = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (result.resultCode == Activity.RESULT_OK) finish(id, provider)
        else {
            slot.discard(id)
            Toast.makeText(context, "The widget wasn't added", Toast.LENGTH_SHORT).show()
        }
    }

    return remember(slot) {
        { provider ->
            val id = slot.allocate()
            if (slot.bindIfAllowed(id, provider)) {
                finish(id, provider)
            } else {
                pending = id to provider
                runCatching { bind.launch(slot.bindIntent(id, provider)) }.onFailure {
                    pending = null
                    slot.discard(id)
                    Toast.makeText(context, "Android wouldn't let the launcher add widgets", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

/** One app's widgets, for the picker. [key] is the package name: two apps can share a label. */
private class WidgetGroup(val key: String, val appLabel: String, val widgets: List<WidgetChoice>)

/** [key] is unique across the whole picker: the provider plus the profile it belongs to. */
private class WidgetChoice(val info: AppWidgetProviderInfo, val label: String, val size: String, val key: String)

/** Previews already drawn, so scrolling back up doesn't decode them again. */
private val previewCache = object : android.util.LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** At most two previews decode at once, however fast the list is flung. */
private val previewGate = kotlinx.coroutines.sync.Semaphore(2)

/** Every widget the installed apps offer, grouped by app and searchable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetPickerSheet(onDismiss: () -> Unit, onPick: (AppWidgetProviderInfo) -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val groups by produceState<List<WidgetGroup>?>(null) {
        value = withContext(Dispatchers.IO) { loadWidgetGroups(context, density) }
    }
    var query by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Text(
            "Add a widget",
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search widgets") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        )
        val shown = groups?.let { all ->
            val q = query.trim()
            if (q.isEmpty()) all
            else all.mapNotNull { g ->
                if (g.appLabel.contains(q, ignoreCase = true)) g
                else g.widgets.filter { it.label.contains(q, ignoreCase = true) }
                    .takeIf { it.isNotEmpty() }?.let { WidgetGroup(g.key, g.appLabel, it) }
            }
        }
        when {
            shown == null -> Text("Loading\u2026", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(24.dp))
            shown.isEmpty() -> Text("No widgets found", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(24.dp))
            else -> LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 620.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                shown.forEach { group ->
                    item(key = "app:" + group.key) {
                        Text(
                            group.appLabel,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 4.dp),
                        )
                    }
                    items(group.widgets, key = { "w:" + it.key }) { choice ->
                        WidgetChoiceRow(choice, onClick = { onPick(choice.info) })
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetChoiceRow(choice: WidgetChoice, onClick: () -> Unit) {
    val context = LocalContext.current
    var preview by remember(choice.key) { mutableStateOf(previewCache.get(choice.key)) }
    LaunchedEffect(choice.key) {
        if (preview != null) return@LaunchedEffect
        preview = previewGate.withPermit {
            withContext(Dispatchers.IO) { loadPreview(context, choice) }
        }?.also { previewCache.put(choice.key, it) }
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 120.dp, height = 80.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            preview?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.padding(6.dp)) }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(choice.label, color = Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(choice.size, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
        }
    }
}

/**
 * A widget's picture for the picker, small. Previews are loaded at no more than xhdpi: some
 * apps ship full-screen previews at xxxhdpi, and decoding dozens of those while the list
 * scrolls ran the launcher out of memory. Anything that still fails just shows no picture.
 */
private fun loadPreview(context: Context, choice: WidgetChoice): ImageBitmap? = try {
    val density = minOf(context.resources.displayMetrics.densityDpi, android.util.DisplayMetrics.DENSITY_XHIGH)
    val drawable = choice.info.loadPreviewImage(context, density) ?: choice.info.loadIcon(context, density)
    if (drawable == null) null else {
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 96
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 96
        val scale = minOf(1f, 360f / maxOf(w, h))
        drawable.toBitmap((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1)).asImageBitmap()
    }
} catch (e: Throwable) {
    // OutOfMemoryError included: one bad preview mustn't take the launcher down.
    android.util.Log.w("WidgetPicker", "No preview for ${choice.key}", e)
    null
}

private fun loadWidgetGroups(context: Context, density: Float): List<WidgetGroup> {
    val pm = context.packageManager
    return context.launcherApp.widgets.providers()
        .groupBy { it.provider.packageName }
        .map { (pkg, infos) ->
            val appLabel = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            WidgetGroup(
                pkg,
                appLabel,
                infos.map { info ->
                    val label = runCatching { info.loadLabel(pm) }.getOrNull().orEmpty().ifBlank { appLabel }
                    WidgetChoice(info, label, widgetCells(info, density), widgetKey(info))
                }
                    // Android can list the same widget twice (dual apps, secure folder): show it once.
                    .distinctBy { it.key }
                    .sortedBy { it.label.lowercase() },
            )
        }
        .sortedBy { it.appLabel.lowercase() }
}

/** The provider and its profile: unique for each widget the picker lists. */
internal fun widgetKey(info: AppWidgetProviderInfo): String =
    info.provider.flattenToString() + "@" + (info.profile?.hashCode() ?: 0)

/** "4 × 2": the widget's size in home-screen cells. */
private fun widgetCells(info: AppWidgetProviderInfo, density: Float): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
        return "${info.targetCellWidth} \u00d7 ${info.targetCellHeight}"
    }
    fun cells(px: Int) = (((px / density) + 30f) / 70f).toInt().coerceAtLeast(1)
    return "${cells(info.minWidth)} \u00d7 ${cells(info.minHeight)}"
}

/** Long-press menu for one home-screen widget. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetMenuSheet(
    id: Int,
    onDismiss: () -> Unit,
    onMoveResize: () -> Unit,
    onChange: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val slot = context.launcherApp.widgets
    val info = remember(id) { slot.info(id) }
    val ids by slot.ids.collectAsState()
    val placements by slot.placements.collectAsState()
    val placement = placements[id] ?: WidgetPlacement()
    val index = ids.indexOf(id)
    val density = LocalDensity.current.density
    val screenWidth = LocalConfiguration.current.screenWidthDp.toFloat() - 32f
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Column(Modifier.padding(bottom = 16.dp).verticalScroll(rememberScrollState())) {
            Text(
                info?.loadLabel(context.packageManager) ?: "Widget",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            SheetRow("Move & resize on the home screen", Icons.Default.Edit, onMoveResize)
            WidgetSizeControls(placement, info, density, screenWidth) { change -> slot.place(id, change) }
            if (!placement.isDefault) {
                SheetRow("Reset size & position", Icons.Default.Refresh) { slot.place(id) { WidgetPlacement() } }
            }
            if (ids.size > 1) {
                if (index > 0) SheetRow("Move above the widget before it", Icons.Default.KeyboardArrowUp) { slot.move(id, -1) }
                if (index in 0 until ids.lastIndex) SheetRow("Move below the widget after it", Icons.Default.KeyboardArrowDown) { slot.move(id, 1) }
            }
            SheetRow("Change widget", Icons.Default.Star, onChange)
            SheetRow("Remove widget", Icons.Default.Delete, onRemove)
        }
    }
}

/** Width, height and side sliders for one widget. */
@Composable
fun WidgetSizeControls(
    placement: WidgetPlacement,
    info: AppWidgetProviderInfo?,
    density: Float,
    fullWidth: Float,
    onPlace: ((WidgetPlacement) -> WidgetPlacement) -> Unit,
) {
    var width by remember(placement.width, fullWidth) {
        mutableFloatStateOf(if (placement.width > 0f) placement.width.coerceAtMost(fullWidth) else fullWidth)
    }
    var height by remember(placement.height) {
        mutableFloatStateOf(info?.let { widgetHeightDp(placement, it, density) } ?: placement.height.coerceAtLeast(120f))
    }
    var shift by remember(placement.y) { mutableFloatStateOf(placement.y) }
    val subtle = Color.White.copy(alpha = 0.6f)
    @Composable
    fun Header(title: String, value: String) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = Color.White, fontSize = 16.sp)
            Text(value, color = subtle, fontSize = 14.sp)
        }
    }
    Header("Width", if (width >= fullWidth - 0.5f) "Full" else "${width.roundToInt()} dp")
    Slider(
        value = width,
        onValueChange = { width = it },
        onValueChangeFinished = { val w = width; onPlace { it.copy(width = if (w >= fullWidth - 0.5f) 0f else w) } },
        valueRange = minOf(MIN_WIDGET_WIDTH, fullWidth)..fullWidth,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
    Header("Height", "${height.roundToInt()} dp")
    Slider(
        value = height,
        onValueChange = { height = it },
        onValueChangeFinished = { val h = height; onPlace { it.copy(height = h) } },
        valueRange = MIN_WIDGET_HEIGHT..MAX_WIDGET_HEIGHT,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
    Header("Up / down", when {
        shift.roundToInt() == 0 -> "In its place"
        shift < 0 -> "${(-shift).roundToInt()} dp up"
        else -> "${shift.roundToInt()} dp down"
    })
    Slider(
        value = shift,
        onValueChange = { shift = it },
        onValueChangeFinished = { val y = shift; onPlace { it.copy(y = y) } },
        valueRange = -400f..400f,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ClockAlign.entries.forEach { a ->
            FilterChip(
                selected = placement.align == a,
                // Picking a side starts it flush there: an old left/right nudge would fight it.
                onClick = { onPlace { it.copy(align = a, x = 0f) } },
                label = { Text(when (a) { ClockAlign.START -> "Left"; ClockAlign.CENTER -> "Center"; ClockAlign.END -> "Right" }) },
                colors = FilterChipDefaults.filterChipColors(labelColor = Color.White.copy(alpha = 0.85f)),
            )
        }
    }
}

/** What long-pressing an empty part of the home screen offers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeMenuSheet(
    canAddWidget: Boolean,
    focusActive: Boolean,
    onFocus: () -> Unit,
    onArrange: () -> Unit,
    onDismiss: () -> Unit,
    onAddWidget: () -> Unit,
    onSettings: () -> Unit,
    onWallpaper: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Column(Modifier.padding(bottom = 16.dp)) {
            if (canAddWidget) SheetRow("Add a widget", Icons.Default.Add, onAddWidget)
            SheetRow("Arrange home", Icons.Default.Menu, onArrange)
            SheetRow(if (focusActive) "Focus mode: on" else "Focus mode", Icons.Default.Lock, onFocus)
            SheetRow("Wallpaper", Icons.Default.Star, onWallpaper)
            SheetRow("Launcher settings", Icons.Default.Settings, onSettings)
        }
    }
}
