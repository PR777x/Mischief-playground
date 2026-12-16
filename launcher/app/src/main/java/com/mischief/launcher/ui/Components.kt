package com.mischief.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.AppInfo
import com.mischief.launcher.data.IconStyle
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.LoadedIcon
import com.mischief.launcher.launcherApp
import com.mischief.launcher.notifications.AppNotification

private val Grayscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
private val WorkBadge = Color(0xFF2F7DF6)

fun labelStyle(scale: Float) = TextStyle(
    color = Color.White,
    fontSize = (19 * scale).sp,
    fontWeight = FontWeight.Medium,
    shadow = TextShadow,
)

@Composable
fun NotificationDot(modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).background(Accent, CircleShape))
}

@Composable
fun AppIcon(app: AppInfo, style: IconStyle, size: Dp, showDot: Boolean, modifier: Modifier = Modifier) {
    if (style == IconStyle.NONE) return
    val loader = LocalContext.current.launcherApp.icons
    var icon by remember(app.key, style) { mutableStateOf(loader.cached(app, style)) }
    LaunchedEffect(app.key, style) {
        if (icon == null) icon = loader.load(app, style)
    }
    Box(modifier.size(size)) {
        icon?.let {
            Image(
                bitmap = it.bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                colorFilter = if (style == IconStyle.MONOCHROME && !it.isMonochrome) Grayscale else null,
            )
        }
        if (app.isWorkProfile && style == IconStyle.MONOCHROME) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(size * 0.36f)
                    .background(WorkBadge, RoundedCornerShape(3.dp)),
            )
        }
        if (showDot) NotificationDot(Modifier.align(Alignment.TopEnd))
    }
}

/** An app on the home screen, in the drawer or in a folder. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppRow(
    entry: AppEntry,
    settings: LauncherSettings,
    notifications: List<AppNotification>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    dimmed: Boolean = false,
    onNotificationClick: ((AppNotification) -> Unit)? = null,
) {
    val hasIcon = settings.iconStyle != IconStyle.NONE
    val labelVisible = showLabel || !hasIcon
    val latest = notifications.firstOrNull()?.takeIf { onNotificationClick != null }
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 28.dp, vertical = 9.dp)
            .alpha(if (dimmed) 0.72f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(entry.app, settings.iconStyle, (30 * settings.textScale).dp, showDot = notifications.isNotEmpty())
        if (labelVisible || latest != null) {
            if (hasIcon) Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f, fill = false)) {
                if (labelVisible) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            entry.label,
                            style = labelStyle(settings.textScale),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!hasIcon && notifications.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            NotificationDot()
                        }
                    }
                }
                if (latest != null && onNotificationClick != null) {
                    NotificationLine(latest, notifications.size, settings.textScale) { onNotificationClick(latest) }
                }
            }
        }
    }
}

@Composable
private fun NotificationLine(n: AppNotification, count: Int, scale: Float, onClick: () -> Unit) {
    val text = listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "New notification" }
    val more = if (count > 1) "  +${count - 1}" else ""
    Text(
        text + more,
        style = TextStyle(color = Color.White.copy(alpha = 0.75f), fontSize = (13.5f * scale).sp, shadow = TextShadow),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable(onClick = onClick).padding(top = 2.dp),
    )
}

/** A rounded outline holding up to four of the folder's icons. */
@Composable
fun FolderIcon(folder: HomeEntry.FolderEntry, style: IconStyle, size: Dp, showDot: Boolean) {
    val miniStyle = if (style == IconStyle.NONE) IconStyle.MONOCHROME else style
    Box(Modifier.size(size)) {
        Box(
            Modifier.fillMaxSize()
                .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(size * 0.3f))
                .padding(size * 0.12f),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                folder.apps.take(4).chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { AppIcon(it.app, miniStyle, size * 0.33f, showDot = false) }
                    }
                }
            }
        }
        if (showDot) NotificationDot(Modifier.align(Alignment.TopEnd))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderRow(
    folder: HomeEntry.FolderEntry,
    settings: LauncherSettings,
    notifications: Map<String, List<AppNotification>>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    showLabel: Boolean = true,
) {
    val hasNotifications = remember(folder, notifications) {
        folder.apps.any { notifications[it.notificationKey].orEmpty().isNotEmpty() }
    }
    val hasIcon = settings.iconStyle != IconStyle.NONE
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 28.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasIcon) {
            FolderIcon(folder, settings.iconStyle, (30 * settings.textScale).dp, hasNotifications)
        }
        if (showLabel || !hasIcon) {
            if (hasIcon) Spacer(Modifier.width(20.dp))
            Text(folder.folder.name, style = labelStyle(settings.textScale), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!hasIcon && hasNotifications) {
                Spacer(Modifier.width(8.dp))
                NotificationDot()
            }
        }
    }
}

/** A row in the long-press menus. */
@Composable
fun SheetRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(20.dp))
        Text(label, color = Color.White, fontSize = 16.sp)
    }
}
