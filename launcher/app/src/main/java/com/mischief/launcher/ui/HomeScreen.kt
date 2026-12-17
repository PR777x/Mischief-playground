package com.mischief.launcher.ui

import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mischief.launcher.data.ClockAlign
import com.mischief.launcher.data.ClockFormat
import com.mischief.launcher.data.HomeLayout
import com.mischief.launcher.data.IconFit
import androidx.compose.ui.platform.LocalConfiguration
import kotlin.math.min
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.VAnchor
import com.mischief.launcher.data.Agenda
import com.mischief.launcher.data.durationLabel
import com.mischief.launcher.data.eventLabel
import com.mischief.launcher.data.pickNextEvent
import com.mischief.launcher.launcherApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.mischief.launcher.notifications.AppNotification
import com.mischief.launcher.util.LauncherActions
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The newest notification on the phone and the app it came from. */
data class NotificationPeek(val app: AppEntry, val notification: AppNotification)

@Composable
fun HomeScreen(
    entries: List<HomeEntry>,
    notifications: Map<String, List<AppNotification>>,
    peek: NotificationPeek?,
    settings: LauncherSettings,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onFolderClick: (HomeEntry.FolderEntry) -> Unit,
    onFolderLongClick: (HomeEntry.FolderEntry) -> Unit,
    onPeekClick: (NotificationPeek) -> Unit,
    onSearchClick: () -> Unit,
    onSwipeDown: () -> Unit,
    onLongPressEmpty: () -> Unit,
    /** A short, quick flick up: opens the drawer without a long pull. */
    onSwipeUp: () -> Unit = {},
    /** Double-tap on empty space, or null to leave double-taps alone (single taps stay instant). */
    onDoubleTapEmpty: (() -> Unit)? = null,
    onWidgetLongPress: () -> Unit = {},
    /** "Focus on · until 17:00" while focus mode is on, else null. */
    focusStatus: String? = null,
    onFocusClick: () -> Unit = {},
) {
    val density = LocalDensity.current
    val currentSwipeDown by rememberUpdatedState(onSwipeDown)
    val currentSwipeUp by rememberUpdatedState(onSwipeUp)
    val currentLongPress by rememberUpdatedState(onLongPressEmpty)
    val currentDoubleTap by rememberUpdatedState(onDoubleTapEmpty)
    val doubleTapOn = onDoubleTapEmpty != null
    val swipeDown = remember(density) {
        SwipeDownConnection(
            thresholdPx = with(density) { 56.dp.toPx() },
            flickDistancePx = with(density) { FLICK_MIN_DISTANCE.toPx() },
            flickVelocityPx = with(density) { FLICK_MIN_VELOCITY.toPx() },
            onTrigger = { currentSwipeDown() },
            onFlickUp = { currentSwipeUp() },
        )
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(doubleTapOn) {
            detectTapGestures(
                onLongPress = { currentLongPress() },
                onDoubleTap = if (doubleTapOn) ({ currentDoubleTap?.invoke() }) else null,
            )
        },
    ) {
        val pageHeight = maxHeight
        // A scroll container that never actually scrolls: it reports pull-downs to [swipeDown]
        // and passes pull-ups on to the pager, which opens the drawer.
        Box(Modifier.fillMaxSize().nestedScroll(swipeDown).verticalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxWidth().height(pageHeight).systemBarsPadding()) {
                // Apps along the top push the clock down to the bottom, out of their way.
                val appsOnTop = settings.appsV == VAnchor.TOP
                val clock: @Composable () -> Unit = {
                    ClockHeader(settings, Modifier.fillMaxWidth().padding(horizontal = 28.dp))
                    if (peek != null && settings.showNotificationPeek) {
                        PeekPill(
                            peek = peek,
                            settings = settings,
                            onClick = { onPeekClick(peek) },
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp).align(settings.clockAlign.horizontal),
                        )
                    }
                    if (focusStatus != null) {
                        FocusPill(
                            text = focusStatus,
                            onClick = onFocusClick,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp).align(settings.clockAlign.horizontal),
                        )
                    }
                    HomeWidget(
                        settings = settings,
                        onLongPress = onWidgetLongPress,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    if (entries.isEmpty()) {
                        Text(
                            "Swipe up for all apps. Long-press one and pick \u201cAdd to home\u201d.",
                            style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, shadow = TextShadow),
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
                        )
                    }
                }
                if (!appsOnTop) {
                    Spacer(Modifier.height(pageHeight * 0.07f))
                    clock()
                }
                val search: (@Composable () -> Unit)? =
                    if (settings.showSearchButton) ({ SearchButton(settings.homeSearchAlpha, onSearchClick) }) else null
                val appsArea = Modifier.weight(1f).fillMaxWidth()
                when (settings.homeLayout) {
                    HomeLayout.ARC -> ThumbArc(
                        entries = entries,
                        settings = settings,
                        notifications = notifications,
                        onAppClick = onAppClick,
                        onAppLongClick = onAppLongClick,
                        onFolderClick = onFolderClick,
                        onFolderLongClick = onFolderLongClick,
                        modifier = appsArea,
                        pivotContent = { search?.invoke() },
                    )
                    HomeLayout.COLUMN, HomeLayout.ROW -> BoxWithConstraints(appsArea.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        val vertical = settings.homeLayout == HomeLayout.COLUMN
                        // The space the strip measured, never more than the screen itself allows.
                        val screen = LocalConfiguration.current
                        val available = if (vertical) maxHeight.value
                        else min(maxWidth.value, screen.screenWidthDp - 20f)
                        SideEffect { if (vertical) HomeArea.columnLength = available else HomeArea.rowLength = available }
                        val requested = settings.iconSize
                        // Always fit: the chosen size is the largest icons get, never wider than the screen.
                        val icon = IconFit.fitSize(entries.size, search != null, available, requested)
                        // Still too many at the smallest size: scroll, but show only whole icons.
                        val visible = IconFit.wholeIcons(search != null, available, icon)
                        IconStrip(
                            iconSize = icon.dp,
                            maxVisible = visible,
                            entries = entries,
                            settings = settings,
                            notifications = notifications,
                            vertical = vertical,
                            onAppClick = onAppClick,
                            onAppLongClick = onAppLongClick,
                            onFolderClick = onFolderClick,
                            onFolderLongClick = onFolderLongClick,
                            modifier = Modifier.align(settings.appsAlignment),
                            search = search,
                        )
                    }
                }
                if (appsOnTop) {
                    clock()
                    Spacer(Modifier.height(pageHeight * 0.06f))
                }
            }
        }
    }
}

private val ClockAlign.horizontal: Alignment.Horizontal
    get() = when (this) {
        ClockAlign.START -> Alignment.Start
        ClockAlign.CENTER -> Alignment.CenterHorizontally
        ClockAlign.END -> Alignment.End
    }

private val ClockAlign.text: TextAlign
    get() = when (this) {
        ClockAlign.START -> TextAlign.Start
        ClockAlign.CENTER -> TextAlign.Center
        ClockAlign.END -> TextAlign.End
    }

/** The clock in the chosen font, size and position, with the info line under it. */
@Composable
fun ClockHeader(settings: LauncherSettings, modifier: Modifier = Modifier, interactive: Boolean = true) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { now = System.currentTimeMillis() }

    val is24h = when (settings.clockFormat) {
        ClockFormat.SYSTEM -> DateFormat.is24HourFormat(context)
        ClockFormat.H12 -> false
        ClockFormat.H24 -> true
    }
    val locale = Locale.getDefault()
    val hours = remember(now, is24h) { SimpleDateFormat(if (is24h) "HH" else "h", locale).format(Date(now)) }
    val minutes = remember(now) { SimpleDateFormat("mm", locale).format(Date(now)) }
    val weather by context.launcherApp.weather.weather.collectAsState()
    val info = remember(now, is24h, settings.showDate, settings.showBattery, settings.showAlarm, settings.showWeather, weather) {
        buildList {
            if (settings.showDate) {
                add(SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale).format(Date(now)))
            }
            if (settings.showWeather) weather?.let { add(it.short) }
            if (settings.showBattery) {
                val battery = context.getSystemService(BatteryManager::class.java)
                val level = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                if (level in 0..100) add((if (battery?.isCharging == true) "\u26A1" else "") + "$level%")
            }
            if (settings.showAlarm) {
                LauncherActions.nextAlarmWithinADay(context)?.let {
                    add("\u23F0 " + SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", locale).format(Date(it)))
                }
            }
        }.joinToString("  \u00b7  ")
    }

    // The daily summary: what's next on the calendar, and screen time so far today.
    val summary by produceState("", now, is24h, settings.showNextEvent, settings.showScreenTime) {
        value = withContext(Dispatchers.IO) {
            buildList {
                if (settings.showNextEvent) {
                    val timeFormat = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", locale)
                    pickNextEvent(Agenda.upcoming(context, now), now)?.let { event ->
                        add(eventLabel(event, now, { timeFormat.format(Date(it)) }))
                    }
                }
                if (settings.showScreenTime) {
                    context.launcherApp.usage.screenTimeToday(now)?.let { add(durationLabel(it) + " screen time") }
                }
            }.joinToString("  \u00b7  ")
        }
    }

    val clockStyle = TextStyle(
        color = Color.White,
        fontFamily = settings.clockFont.family,
        fontWeight = settings.clockFont.weight,
        shadow = TextShadow,
        textAlign = settings.clockAlign.text,
    )
    val alarms = if (interactive) Modifier.clickable { LauncherActions.openAlarms(context) } else Modifier
    val calendar = if (interactive) Modifier.clickable { LauncherActions.openCalendar(context) } else Modifier

    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val maxWidthPx = constraints.maxWidth
        val lines = if (settings.clockStacked) listOf(hours.padStart(2, '0'), minutes) else listOf("$hours:$minutes")
        // Shrink the clock if the chosen font and size would not fit the width.
        val fontSize = remember(lines, settings.clockFont, settings.clockSize, maxWidthPx) {
            var size = settings.clockSize
            while (size > 24f) {
                val widest = lines.maxOf { measurer.measure(it, clockStyle.copy(fontSize = size.sp)).size.width }
                if (widest <= maxWidthPx) break
                size -= 4f
            }
            size
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = settings.clockAlign.horizontal) {
            Column(alarms, horizontalAlignment = settings.clockAlign.horizontal) {
                lines.forEach { line ->
                    Text(line, style = clockStyle.copy(
                            fontSize = fontSize.sp,
                            lineHeight = (fontSize * if (settings.clockStacked) 0.84f else 0.98f).sp,
                            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                        ), maxLines = 1)
                }
            }
            if (info.isNotEmpty()) {
                Text(
                    info,
                    style = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, shadow = TextShadow),
                    modifier = calendar.padding(vertical = 4.dp),
                )
            }
            if (summary.isNotEmpty()) {
                Text(
                    summary,
                    style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp, shadow = TextShadow),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = calendar,
                )
            }
        }
    }
}

@Composable
private fun PeekPill(peek: NotificationPeek, settings: LauncherSettings, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val n = peek.notification
    val text = listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(": ").ifBlank { "New notification" }
    Row(
        modifier
            .widthIn(max = 360.dp)
            .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        AppIcon(peek.app.app, settings, 24.dp, showDot = false)
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = TextStyle(color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchButton(alpha: Float, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.White.copy(alpha = alpha.coerceIn(0f, 1f)),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Search, contentDescription = "Search apps", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The length the home row or column last had to fit in (dp), so settings can suggest sizes that fit. */
object HomeArea {
    var rowLength by mutableFloatStateOf(0f)
    var columnLength by mutableFloatStateOf(0f)
}

/** A flick up opens the drawer if it travels at least this far... */
private val FLICK_MIN_DISTANCE = 40.dp
/** ...at least this fast. Slow or tiny drags don't count, so it won't open by accident. */
private val FLICK_MIN_VELOCITY = 900.dp

/**
 * Watches drags on the home screen that nothing else used. A long enough pull down
 * calls [onTrigger] once per gesture (to open the notification shade); a quick flick up
 * calls [onFlickUp]. It consumes nothing, so the pager still follows the finger, and a
 * slow pull up opens the drawer once it passes the pager's threshold.
 */
private class SwipeDownConnection(
    private val thresholdPx: Float,
    private val flickDistancePx: Float,
    private val flickVelocityPx: Float,
    private val onTrigger: () -> Unit,
    private val onFlickUp: () -> Unit,
) : NestedScrollConnection {
    private var pulled = 0f
    private var pushedUp = 0f
    private var fired = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (available.y > 0f) {
            pulled += available.y
            pushedUp = 0f
            if (!fired && pulled > thresholdPx) {
                fired = true
                onTrigger()
            }
        } else if (available.y < 0f) {
            pulled = 0f
            pushedUp -= available.y
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (isDrawerFlick(pushedUp, -available.y, flickDistancePx, flickVelocityPx)) onFlickUp()
        pulled = 0f
        pushedUp = 0f
        fired = false
        return Velocity.Zero
    }
}

/** Whether an upward drag of [distancePx] ending at [velocityPx] (up is positive) should open the drawer. */
fun isDrawerFlick(distancePx: Float, velocityPx: Float, minDistancePx: Float, minVelocityPx: Float): Boolean =
    distancePx >= minDistancePx && velocityPx >= minVelocityPx
