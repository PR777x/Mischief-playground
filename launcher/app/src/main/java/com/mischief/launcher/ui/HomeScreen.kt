package com.mischief.launcher.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mischief.launcher.data.ClockFormat
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.notifications.AppNotification
import com.mischief.launcher.util.LauncherActions
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    entries: List<HomeEntry>,
    extraApps: List<AppEntry>,
    notifications: Map<String, List<AppNotification>>,
    settings: LauncherSettings,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onFolderClick: (HomeEntry.FolderEntry) -> Unit,
    onFolderLongClick: (HomeEntry.FolderEntry) -> Unit,
    onNotificationClick: (AppEntry, AppNotification) -> Unit,
    onSearchClick: () -> Unit,
    onSwipeDown: () -> Unit,
    onLongPressEmpty: () -> Unit,
) {
    val density = LocalDensity.current
    val currentSwipeDown by rememberUpdatedState(onSwipeDown)
    val currentLongPress by rememberUpdatedState(onLongPressEmpty)
    val swipeDown = remember(density) {
        SwipeDownConnection(thresholdPx = with(density) { 56.dp.toPx() }) { currentSwipeDown() }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(onLongPress = { currentLongPress() })
        },
    ) {
        val topGap = maxHeight * 0.16f
        val direction = if (settings.alignRight) LayoutDirection.Rtl else LayoutDirection.Ltr
        // Right-handed layout: mirror the whole list so icons and text hug the right edge.
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            Column(
                Modifier
                    .fillMaxSize()
                    .nestedScroll(swipeDown)
                    .verticalScroll(rememberScrollState())
                    .systemBarsPadding()
                    .padding(bottom = 96.dp),
            ) {
                Spacer(Modifier.height(topGap))
                ClockHeader(settings, Modifier.padding(horizontal = 28.dp))
                Spacer(Modifier.height(28.dp))
                if (entries.isEmpty()) {
                    Text(
                        "Swipe up for all apps.\nLong-press one and pick \u201cAdd to home\u201d.",
                        style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, shadow = TextShadow),
                        modifier = Modifier.padding(horizontal = 28.dp),
                    )
                }
                entries.forEach { entry ->
                    key(entry.key) {
                        when (entry) {
                            is HomeEntry.App -> AppRow(
                                entry = entry.entry,
                                settings = settings,
                                notifications = notifications[entry.entry.notificationKey].orEmpty(),
                                showLabel = settings.homeLabels,
                                onClick = { onAppClick(entry.entry) },
                                onLongClick = { onAppLongClick(entry.entry) },
                                onNotificationClick = { n -> onNotificationClick(entry.entry, n) },
                            )
                            is HomeEntry.FolderEntry -> FolderRow(
                                folder = entry,
                                settings = settings,
                                notifications = notifications,
                                showLabel = settings.homeLabels,
                                onClick = { onFolderClick(entry) },
                                onLongClick = { onFolderLongClick(entry) },
                            )
                        }
                    }
                }
                // Apps that aren't on the home screen but have notifications, Niagara-style.
                if (extraApps.isNotEmpty()) Spacer(Modifier.height(12.dp))
                extraApps.forEach { app ->
                    key("notified:" + app.key) {
                        AppRow(
                            entry = app,
                            settings = settings,
                            notifications = notifications[app.notificationKey].orEmpty(),
                            dimmed = true,
                            onClick = { onAppClick(app) },
                            onLongClick = { onAppLongClick(app) },
                            onNotificationClick = { n -> onNotificationClick(app, n) },
                        )
                    }
                }
            }
        }
        if (settings.showSearchButton) {
            SearchButton(
                onClick = onSearchClick,
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(28.dp),
            )
        }
    }
}

@Composable
private fun ClockHeader(settings: LauncherSettings, modifier: Modifier = Modifier) {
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
    val time = remember(now, is24h) { SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", locale).format(Date(now)) }
    val dateLine = remember(now, is24h) {
        val date = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale).format(Date(now))
        val alarm = LauncherActions.nextAlarmWithinADay(context)?.let {
            SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", locale).format(Date(it))
        }
        if (alarm != null) "$date  \u00b7  \u23F0 $alarm" else date
    }

    Column(modifier) {
        Text(
            time,
            style = TextStyle(
                color = Color.White,
                fontSize = 84.sp,
                lineHeight = 88.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-2).sp,
                shadow = TextShadow,
            ),
            modifier = Modifier.clickable { LauncherActions.openAlarms(context) },
        )
        Text(
            dateLine,
            style = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium, shadow = TextShadow),
            modifier = Modifier.clickable { LauncherActions.openCalendar(context) }.padding(vertical = 4.dp),
        )
    }
}

@Composable
private fun SearchButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color(0xFFD6D6D6).copy(alpha = 0.92f),
        modifier = modifier.size(64.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Search, contentDescription = "Search apps", tint = Color(0xFF1E1E1E))
        }
    }
}

/**
 * Watches drags on the home screen that nothing else used. A long enough pull down
 * calls [onTrigger] once per gesture (to open the notification shade). It consumes
 * nothing, so swiping up still reaches the pager and opens the app drawer.
 */
private class SwipeDownConnection(
    private val thresholdPx: Float,
    private val onTrigger: () -> Unit,
) : NestedScrollConnection {
    private var pulled = 0f
    private var fired = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y > 0f) {
            pulled += available.y
            if (!fired && pulled > thresholdPx) {
                fired = true
                onTrigger()
            }
        } else if (available.y < 0f) {
            pulled = 0f
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        pulled = 0f
        fired = false
        return Velocity.Zero
    }
}
