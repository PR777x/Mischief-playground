package com.mischief.launcher.ui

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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.launcherApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

const val MIN_WIDGET_HEIGHT = 64f
const val MAX_WIDGET_HEIGHT = 400f

/** The height the widget gets: the user's choice, or what the widget asks for. */
fun widgetHeightDp(settings: LauncherSettings, info: AppWidgetProviderInfo, density: Float): Float =
    if (settings.widgetHeight > 0f) settings.widgetHeight
    else (info.minHeight / density).coerceIn(MIN_WIDGET_HEIGHT, 260f).coerceAtLeast(96f)

/** The widget on the home screen, if there is one. Long-press it for its menu. */
@Composable
fun HomeWidget(settings: LauncherSettings, onLongPress: () -> Unit, modifier: Modifier = Modifier, preview: Boolean = false) {
    val context = LocalContext.current
    val slot = context.launcherApp.widgets
    val id by slot.widgetId.collectAsState()
    val info = remember(id) { slot.info(id) } ?: return
    val density = LocalDensity.current.density
    val currentLongPress by rememberUpdatedState(onLongPress)
    val heightDp = widgetHeightDp(settings, info, density)
    if (preview) {
        // A stand-in the same size: a second live copy of the widget would fight the real one.
        Box(modifier.fillMaxWidth().height(heightDp.dp).background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp)))
        return
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widthDp = maxWidth.value
        key(id) {
            AndroidView(
                factory = { ctx ->
                    LongPressFrame(ctx).apply {
                        this.onLongPress = { currentLongPress() }
                        addView(slot.host.createView(ctx, id, info))
                    }
                },
                update = { frame -> (frame.getChildAt(0) as? AppWidgetHostView)?.setSize(widthDp, heightDp) },
                modifier = Modifier.fillMaxWidth().height(heightDp.dp),
            )
        }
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

/** Long-press menu for the home-screen widget. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetMenuSheet(
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onHeight: (Float) -> Unit,
    onChange: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val info = remember { context.launcherApp.widgets.info() }
    val density = LocalDensity.current.density
    var height by remember {
        mutableFloatStateOf(info?.let { widgetHeightDp(settings, it, density) } ?: settings.widgetHeight.coerceAtLeast(120f))
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text(
                info?.loadLabel(context.packageManager) ?: "Widget",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Height", color = Color.White, fontSize = 16.sp)
                Text("${height.roundToInt()} dp", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
            }
            Slider(
                value = height,
                onValueChange = { height = it },
                onValueChangeFinished = { onHeight(height) },
                valueRange = MIN_WIDGET_HEIGHT..MAX_WIDGET_HEIGHT,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            if (settings.widgetHeight > 0f) {
                SheetRow("Use the widget's own height", Icons.Default.Refresh) { onHeight(0f) }
            }
            SheetRow("Change widget", Icons.Default.Star, onChange)
            SheetRow("Remove widget", Icons.Default.Delete, onRemove)
        }
    }
}

/** What long-pressing an empty part of the home screen offers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeMenuSheet(
    hasWidget: Boolean,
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
            SheetRow(if (hasWidget) "Change widget" else "Add a widget", Icons.Default.Add, onAddWidget)
            SheetRow("Arrange home", Icons.Default.Menu, onArrange)
            SheetRow(if (focusActive) "Focus mode: on" else "Focus mode", Icons.Default.Lock, onFocus)
            SheetRow("Wallpaper", Icons.Default.Star, onWallpaper)
            SheetRow("Launcher settings", Icons.Default.Settings, onSettings)
        }
    }
}
