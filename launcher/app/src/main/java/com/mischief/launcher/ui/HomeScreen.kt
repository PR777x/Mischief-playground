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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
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
import com.mischief.launcher.notifications.NowPlaying
import com.mischief.launcher.data.ClockAlign
import com.mischief.launcher.data.ClockFormat
import com.mischief.launcher.data.ClockPlacement
import com.mischief.launcher.data.HAnchor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import com.mischief.launcher.data.HomeLayout
import com.mischief.launcher.data.IconFit
import com.mischief.launcher.data.RowPlan
import com.mischief.launcher.data.RowPlanner
import com.mischief.launcher.data.placeLines
import com.mischief.launcher.data.rowCells
import com.mischief.launcher.data.rowSections
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.WidgetFrame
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
    onWidgetLongPress: (Int) -> Unit = {},
    /** "Move & resize" is on: the widget can be dragged and sized. */
    widgetEditing: Int = android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID,
    /** A move or resize finished: the new frame and the full width it was measured against. */
    onWidgetEdited: (Int, WidgetFrame, Float) -> Unit = { _, _, _ -> },
    onWidgetEditDone: () -> Unit = {},
    /** "Focus on · until 17:00" while focus mode is on, else null. */
    focusStatus: String? = null,
    onFocusClick: () -> Unit = {},
    /** A settings preview: no live widget, nothing to tap. */
    preview: Boolean = false,
) {
    val density = LocalDensity.current
    val nowPlaying by NowPlaying.track.collectAsState()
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
            Column(Modifier.fillMaxWidth().height(pageHeight).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
                // Apps along the top push the clock down to the bottom, out of their way.
                val appsOnTop = settings.appsV == VAnchor.TOP
                val placement = effectivePlacement(settings)
                val inArc = placement == ClockPlacement.IN_ARC
                // The clock with peek and focus under it; the widget and the empty hint follow.
                val clockBlock: @Composable (align: ClockAlign, fill: Boolean) -> Unit = { align, fill ->
                    val horizontal = align.horizontal
                    Column(if (fill) Modifier.fillMaxWidth() else Modifier, horizontalAlignment = horizontal) {
                        ClockHeader(
                            if (align == settings.clockAlign) settings else settings.copy(clockAlign = align),
                            if (fill) Modifier.fillMaxWidth().padding(horizontal = 28.dp) else Modifier,
                            fillWidth = fill,
                        )
                        if (peek != null && settings.showNotificationPeek) {
                            PeekPill(
                                peek = peek,
                                settings = settings,
                                onClick = { onPeekClick(peek) },
                                modifier = Modifier.padding(horizontal = if (fill) 24.dp else 0.dp, vertical = 10.dp),
                            )
                        }
                        val playing = nowPlaying
                        if (playing != null && settings.showNowPlaying && !preview) {
                            NowPlayingCard(
                                playing,
                                MaterialTheme.colorScheme.primary,
                                Modifier.padding(horizontal = if (fill) 24.dp else 0.dp, vertical = 8.dp),
                            )
                        }
                        if (focusStatus != null) {
                            FocusPill(
                                text = focusStatus,
                                onClick = onFocusClick,
                                modifier = Modifier.padding(horizontal = if (fill) 24.dp else 0.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                val extras: @Composable () -> Unit = {
                    HomeWidgets(
                        onLongPress = onWidgetLongPress,
                        modifier = Modifier.padding(vertical = 4.dp),
                        preview = preview,
                        editingId = widgetEditing,
                        onEdited = onWidgetEdited,
                        onEditDone = onWidgetEditDone,
                    )
                    if (entries.isEmpty()) {
                        Text(
                            "Swipe up for all apps. Long-press one and pick \u201cAdd to home\u201d.",
                            style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, shadow = TextShadow),
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
                        )
                    }
                }
                val clock: @Composable () -> Unit = {
                    if (!inArc) clockBlock(settings.clockAlign, true)
                    extras()
                }
                val search: (@Composable () -> Unit)? =
                    if (settings.showSearchButton) ({ SearchButton(settings.homeSearchAlpha, onSearchClick) }) else null
                // One line of the row, edge to edge: every section on [line], each in its own stretch.
                val rowLine: @Composable (RowPlan, VAnchor) -> Unit = { plan, line ->
                    val here = plan.sections.filter { it.section.v == line }
                    // Left and right mean the sides of the screen, whichever way the language reads.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(Modifier.fillMaxWidth().padding(vertical = (6f + 2 * IconFit.HALO * plan.icon).dp)) {
                            here.forEach { p ->
                                key(p.section) {
                                    IconRow(
                                        entries = entries.subList(p.start.coerceAtMost(entries.size), (p.start + p.count).coerceAtMost(entries.size)),
                                        plan = p,
                                        settings = settings,
                                        notifications = notifications,
                                        onAppClick = onAppClick,
                                        onAppLongClick = onAppLongClick,
                                        onFolderClick = onFolderClick,
                                        onFolderLongClick = onFolderLongClick,
                                        iconSize = plan.icon.dp,
                                        modifier = Modifier.offset(x = p.x.dp),
                                        search = search.takeIf { p.hasSearch },
                                    )
                                }
                            }
                        }
                    }
                }
                val planFor: @Composable (Float) -> RowPlan = { width ->
                    val plan = remember(settings, entries.size, width) { RowPlanner.plan(settings, entries.size, width) }
                    SideEffect {
                        HomeArea.rowLength = width - RowPlanner.EDGES
                        HomeArea.iconSize = plan.icon
                    }
                    plan
                }
                val strip: @Composable (Modifier) -> Unit = { mod ->
                    if (settings.homeLayout == HomeLayout.ROW) {
                        BoxWithConstraints(mod) {
                            val plan = planFor(maxWidth.value)
                            Box(Modifier.align(settings.appsAlignment)) { rowLine(plan, plan.sections.first().section.v) }
                        }
                    } else {
                        BoxWithConstraints(mod.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            val available = maxHeight.value
                            // Your size stays and extra icons scroll, unless you asked for shrink-to-fit.
                            val icon = IconFit.drawSize(entries.size, search != null, available, settings.iconSize, settings.shrinkToFit)
                            SideEffect {
                                HomeArea.columnLength = available
                                HomeArea.iconSize = icon
                            }
                            IconColumn(
                                entries = entries,
                                settings = settings,
                                notifications = notifications,
                                onAppClick = onAppClick,
                                onAppLongClick = onAppLongClick,
                                onFolderClick = onFolderClick,
                                onFolderLongClick = onFolderLongClick,
                                iconSize = icon.dp,
                                // Too many to fit: scroll, showing whole icons in an odd number of slots
                                // (search counts as one) so one icon sits in the middle.
                                maxVisible = IconFit.visibleApps(entries.size, search != null, available, icon),
                                modifier = Modifier.align(settings.appsAlignment),
                                search = search,
                            )
                        }
                    }
                }

                val rowLines = if (settings.homeLayout == HomeLayout.ROW) rowSections(settings.rowCells).map { it.v }.distinct() else emptyList()
                if (rowLines.size > 1) {
                    // Apps on more than one line: the clock and widgets go in the clear space between.
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                        val plan = planFor(maxWidth.value)
                        LinedHome(
                            lines = rowLines,
                            placement = placement,
                            clock = { Column { clock() } },
                            line = { rowLine(plan, it) },
                        )
                    }
                    return@Column
                }

                if (settings.homeLayout != HomeLayout.ARC && placement != ClockPlacement.AUTO) {
                    // Clock pinned top / middle / bottom; it steps around the apps if they'd meet.
                    Column(Modifier.fillMaxWidth().weight(1f)) {
                        PlacedHome(
                            settings = settings,
                            placement = placement,
                            clock = { clockBlock(settings.clockAlign, true) },
                            strip = { strip(Modifier) },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                        extras()
                    }
                    return@Column
                }

                if (!appsOnTop) {
                    Spacer(Modifier.height(pageHeight * 0.07f))
                    clock()
                }
                val appsArea = Modifier.weight(1f).fillMaxWidth()
                when (settings.homeLayout) {
                    HomeLayout.ARC -> {
                        SideEffect { HomeArea.iconSize = settings.iconSize }
                        ThumbArc(
                            entries = entries,
                            settings = settings,
                            notifications = notifications,
                            onAppClick = onAppClick,
                            onAppLongClick = onAppLongClick,
                            onFolderClick = onFolderClick,
                            onFolderLongClick = onFolderLongClick,
                            modifier = appsArea,
                            pivotContent = { search?.invoke() },
                            hasPivot = search != null,
                            innerContent = if (inArc) ({
                                // Hugs the corner: text lines up on the side the arc curls around.
                                clockBlock(if (settings.appsH == HAnchor.LEFT) ClockAlign.START else ClockAlign.END, false)
                            }) else null,
                        )
                    }
                    HomeLayout.COLUMN, HomeLayout.ROW -> strip(appsArea)
                }
                if (appsOnTop) {
                    clock()
                    Spacer(Modifier.height(pageHeight * 0.06f))
                }
            }
        }
    }
}

/** The placement that applies to this layout: arc-only and row/column-only choices fall back to AUTO. */
fun effectivePlacement(settings: LauncherSettings): ClockPlacement = when (settings.clockPlacement) {
    ClockPlacement.IN_ARC -> if (settings.homeLayout == HomeLayout.ARC) ClockPlacement.IN_ARC else ClockPlacement.AUTO
    ClockPlacement.TOP, ClockPlacement.MIDDLE, ClockPlacement.BOTTOM ->
        if (settings.homeLayout == HomeLayout.ARC) ClockPlacement.AUTO else settings.clockPlacement
    ClockPlacement.AUTO -> ClockPlacement.AUTO
}

/** Several lines of apps at the top, middle or bottom, with the clock block in a clear spot. */
@Composable
private fun LinedHome(
    lines: List<VAnchor>,
    placement: ClockPlacement,
    clock: @Composable () -> Unit,
    line: @Composable (VAnchor) -> Unit,
) {
    val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
    Layout(contents = listOf(clock) + lines.map { v -> @Composable { line(v) } }, modifier = Modifier.fillMaxSize()) { measurables, cs ->
        val w = cs.maxWidth
        val h = cs.maxHeight
        val placed = lines.mapIndexed { i, v -> v to measurables[i + 1].first().measure(Constraints(maxWidth = w, maxHeight = h)) }
        val clockP = measurables[0].first().measure(Constraints(maxWidth = w, maxHeight = h))
        val top = (h * 0.07f).toInt()
        val bottom = h - clockP.height - (h * 0.06f).toInt()
        val wanted = when (placement) {
            ClockPlacement.TOP -> top
            ClockPlacement.MIDDLE -> (h - clockP.height) / 2
            ClockPlacement.BOTTOM -> bottom
            // On its own it stays clear of the apps: the bottom when only that is free.
            else -> if (VAnchor.TOP in lines && VAnchor.BOTTOM !in lines) bottom else top
        }.coerceIn(0, (h - clockP.height).coerceAtLeast(0))
        val spots = placeLines(h, clockP.height, wanted, placed.associate { (v, p) -> v to p.height }, gap)
        layout(w, h) {
            placed.forEach { (v, p) -> p.place(0, spots.lines.getValue(v)) }
            clockP.place(0, spots.clock)
        }
    }
}

/**
 * The apps strip placed by its anchor and the clock at [placement]. A column at the side
 * leaves the clock the rest of the width; otherwise the clock moves just above or below
 * the apps when the chosen spot would land on them.
 */
@Composable
private fun PlacedHome(
    settings: LauncherSettings,
    placement: ClockPlacement,
    clock: @Composable () -> Unit,
    strip: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    Layout(
        contents = listOf(clock, strip),
        modifier = modifier,
    ) { (clockM, stripM), cs ->
        val w = cs.maxWidth
        val h = cs.maxHeight
        val gap = with(density) { 12.dp.roundToPx() }
        val sideColumn = settings.homeLayout == HomeLayout.COLUMN && settings.appsH != HAnchor.CENTER
        val clockP: Placeable
        val stripP: Placeable
        if (sideColumn) {
            stripP = stripM.first().measure(Constraints(maxWidth = w, maxHeight = h))
            clockP = clockM.first().measure(Constraints(maxWidth = (w - stripP.width).coerceAtLeast(0), maxHeight = h))
        } else {
            clockP = clockM.first().measure(Constraints(maxWidth = w, maxHeight = h))
            val room = if (settings.homeLayout == HomeLayout.COLUMN) (h - clockP.height - gap).coerceAtLeast(0) else h
            stripP = stripM.first().measure(Constraints(maxWidth = w, maxHeight = room))
        }
        val sx = when (settings.appsH) {
            HAnchor.LEFT -> 0
            HAnchor.CENTER -> (w - stripP.width) / 2
            HAnchor.RIGHT -> w - stripP.width
        }
        val sy = when (settings.appsV) {
            VAnchor.TOP -> 0
            VAnchor.CENTER -> (h - stripP.height) / 2
            VAnchor.BOTTOM -> h - stripP.height
        }
        val maxY = (h - clockP.height).coerceAtLeast(0)
        val wanted = when (placement) {
            ClockPlacement.TOP -> (h * 0.07f).toInt()
            ClockPlacement.BOTTOM -> h - clockP.height - (h * 0.06f).toInt()
            else -> (h - clockP.height) / 2
        }.coerceIn(0, maxY)
        val cy = if (sideColumn) wanted else clockSpot(wanted, clockP.height, sy, stripP.height, gap, h)
        val cx = if (sideColumn && settings.appsH == HAnchor.LEFT) stripP.width else 0
        layout(w, h) {
            stripP.place(sx, sy)
            clockP.place(cx, cy)
        }
    }
}

/**
 * Where a block of [height] goes when it wants to start at [wanted] but must not overlap the
 * band [bandTop]..[bandTop]+[bandHeight]: there if it's clear, else the nearest spot just above
 * or below the band that's on screen, else whichever side has more room.
 */
internal fun clockSpot(wanted: Int, height: Int, bandTop: Int, bandHeight: Int, gap: Int, total: Int): Int {
    val bandBottom = bandTop + bandHeight
    val maxY = (total - height).coerceAtLeast(0)
    if (wanted + height <= bandTop - gap || wanted >= bandBottom + gap) return wanted
    val above = bandTop - gap - height
    val below = bandBottom + gap
    val options = listOfNotNull(above.takeIf { it >= 0 }, below.takeIf { it <= maxY })
    if (options.isNotEmpty()) return options.minBy { kotlin.math.abs(it - wanted) }
    return if (bandTop >= total - bandBottom) 0 else maxY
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
fun ClockHeader(
    settings: LauncherSettings,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    /** Fill the width (text aligned inside it) or hug the text, for fitting into a tight spot. */
    fillWidth: Boolean = true,
) {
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
    val info = remember(now, is24h, settings.showDate, settings.showBattery, settings.showAlarm, settings.showWeather, weather, settings.alarmShowSource, settings.alarmWithinHours, settings.alarmMutedApps) {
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
                LauncherActions.nextAlarmWithinADay(context, settings.alarmWithinHours, settings.alarmMutedApps)?.let {
                    add(alarmLabel(it.time, now, is24h, it.setBy.takeIf { settings.alarmShowSource }, locale))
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
        Column(if (fillWidth) Modifier.fillMaxWidth() else Modifier, horizontalAlignment = settings.clockAlign.horizontal) {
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

/**
 * "⏰ 6:30 AM", with the weekday when it isn't today ("⏰ Fri 6:30 AM") and the app that set
 * it when that isn't the clock ("⏰ 11:50 AM · Reminder"), so it's never a mystery time.
 */
internal fun alarmLabel(time: Long, now: Long, is24h: Boolean, setBy: String?, locale: Locale): String {
    val day = java.util.Calendar.getInstance()
    day.timeInMillis = now
    val today = day.get(java.util.Calendar.DAY_OF_YEAR) to day.get(java.util.Calendar.YEAR)
    day.timeInMillis = time
    val sameDay = (day.get(java.util.Calendar.DAY_OF_YEAR) to day.get(java.util.Calendar.YEAR)) == today
    val pattern = (if (sameDay) "" else "EEE ") + if (is24h) "HH:mm" else "h:mm a"
    val clock = SimpleDateFormat(pattern, locale).format(Date(time))
    return "\u23F0 " + clock + (setBy?.let { " \u00b7 $it" } ?: "")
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
    /** The icon size home actually uses after fitting (dp), so settings can show it. */
    var iconSize by mutableFloatStateOf(0f)
}

/** A flick up opens the drawer if it travels at least this far... */
private val FLICK_MIN_DISTANCE = 28.dp
/** ...at least this fast. Slow or tiny drags don't count, so it won't open by accident. */
private val FLICK_MIN_VELOCITY = 650.dp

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
