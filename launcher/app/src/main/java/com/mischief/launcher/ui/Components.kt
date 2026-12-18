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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.AppInfo
import com.mischief.launcher.data.IconColor
import com.mischief.launcher.data.IconShape
import com.mischief.launcher.data.IconPlate
import androidx.compose.ui.graphics.luminance
import com.mischief.launcher.data.IconStyle
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.launcherApp
import com.mischief.launcher.notifications.AppNotification

private val WorkBadge = Color(0xFF2F7DF6)
private val PlateColor = Color.White.copy(alpha = 0.13f)

fun labelStyle(scale: Float) = TextStyle(
    color = Color.White,
    fontSize = (18 * scale).sp,
    fontWeight = FontWeight.Medium,
    shadow = TextShadow,
)

private fun grayscale() = ColorMatrix().apply { setToSaturation(0f) }

/** Grayscale, then multiplied by [tint]: makes a full-color icon match the accent. */
private fun tintedGrayscale(tint: Color): ColorFilter {
    val m = ColorMatrix(
        floatArrayOf(
            tint.red, 0f, 0f, 0f, 0f,
            0f, tint.green, 0f, 0f, 0f,
            0f, 0f, tint.blue, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    m.timesAssign(grayscale())
    return ColorFilter.colorMatrix(m)
}

private fun IconShape.shape(size: Dp): Shape? = when (this) {
    IconShape.BARE -> null
    IconShape.CIRCLE, IconShape.OUTLINE -> CircleShape
    IconShape.SQUIRCLE -> RoundedCornerShape(size * 0.32f)
}

@Composable
fun NotificationDot(modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).background(MaterialTheme.colorScheme.primary, CircleShape))
}

/**
 * An app icon drawn the way the settings say: monochrome, tinted with the accent or in
 * its own colors; bare or on a circle, squircle or outline; with an optional glow.
 */
@Composable
fun AppIcon(app: AppInfo, settings: LauncherSettings, size: Dp, showDot: Boolean, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val variant = if (settings.iconColor == IconColor.ORIGINAL) IconStyle.COLOR else IconStyle.MONOCHROME
    val loader = LocalContext.current.launcherApp.icons
    val packVersion by loader.packVersion.collectAsState()
    var icon by remember(app.key, variant, packVersion) { mutableStateOf(loader.cached(app, variant)) }
    LaunchedEffect(app.key, variant, packVersion) {
        if (icon == null) icon = loader.load(app, variant)
    }

    val shapeKind = settings.iconShape
    val shape = shapeKind.shape(size)
    val original = settings.iconColor == IconColor.ORIGINAL
    val plated = settings.iconColor != IconColor.ORIGINAL && shape != null && shapeKind != IconShape.OUTLINE
    val whitePlate = plated && settings.iconPlate == IconPlate.WHITE
    val filter = icon?.let {
        // On a white plate a white glyph would vanish: draw it dark (or in the accent, if that's dark enough).
        if (whitePlate) {
            val ink = if (settings.iconColor == IconColor.TINTED && accent.luminance() < 0.55f) accent else Color(0xFF141414)
            return@let ColorFilter.tint(ink)
        }
        when (settings.iconColor) {
            IconColor.ORIGINAL -> null
            IconColor.MONOCHROME -> if (it.isMonochrome) null else ColorFilter.colorMatrix(grayscale())
            IconColor.TINTED -> if (it.isMonochrome) ColorFilter.tint(accent) else tintedGrayscale(accent)
        }
    }

    Box(
        modifier
            .size(size)
            .then(
                if (settings.iconGlow) {
                    // Strength scales how bright the halo is and, a little, how far it reaches.
                    val strength = settings.glowStrength.coerceIn(0.1f, 2f)
                    val alpha = (0.55f * strength).coerceAtMost(1f)
                    val reach = 0.85f * (0.75f + 0.25f * strength)
                    Modifier.drawBehind {
                        drawCircle(
                            Brush.radialGradient(
                                listOf(accent.copy(alpha = alpha), Color.Transparent),
                                center = Offset(this.size.width / 2, this.size.height / 2),
                                radius = this.size.minDimension * reach,
                            ),
                            radius = this.size.minDimension * reach,
                        )
                    }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Monochrome icons sit on a plate; full-color icons are cut to the shape instead.
        val onPlate = !original && shape != null
        val plate = when (settings.iconPlate) {
            IconPlate.GLASS -> PlateColor
            IconPlate.WHITE -> Color.White.copy(alpha = 0.94f)
            IconPlate.BLACK -> Color.Black.copy(alpha = 0.88f)
        }
        Box(
            Modifier
                .fillMaxSize()
                .then(if (plated) Modifier.background(plate, shape!!) else Modifier)
                .then(if (shapeKind == IconShape.OUTLINE) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            icon?.let {
                val inner = when {
                    original && shape != null -> Modifier.fillMaxSize().clip(shape)
                    onPlate -> Modifier.fillMaxSize(0.62f)
                    else -> Modifier.fillMaxSize()
                }
                Image(bitmap = it.bitmap, contentDescription = app.label, modifier = inner, colorFilter = filter)
            }
        }
        if (app.isWorkProfile && !original) {
            Box(Modifier.align(Alignment.BottomEnd).size(size * 0.28f).background(WorkBadge, RoundedCornerShape(3.dp)))
        }
        if (showDot) NotificationDot(Modifier.align(Alignment.TopEnd), size = (size * 0.2f).coerceAtMost(11.dp))
    }
}

/** An app in the drawer or a folder: icon and name. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppRow(
    entry: AppEntry,
    settings: LauncherSettings,
    hasNotification: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 24.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(entry.app, settings, (34 * settings.textScale).dp, showDot = hasNotification)
        Spacer(Modifier.width(18.dp))
        Text(entry.label, style = labelStyle(settings.textScale), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A plate holding up to four of the folder's icons. */
@Composable
fun FolderIcon(folder: HomeEntry.FolderEntry, settings: LauncherSettings, size: Dp, showDot: Boolean) {
    val shape = settings.iconShape.shape(size) ?: RoundedCornerShape(size * 0.3f)
    val mini = settings.copy(iconShape = IconShape.BARE, iconGlow = false)
    Box(Modifier.size(size)) {
        Box(
            Modifier.fillMaxSize()
                .background(PlateColor, shape)
                .then(if (settings.iconShape == IconShape.OUTLINE) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.8f), shape) else Modifier)
                .padding(size * 0.16f),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                folder.apps.take(4).chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { AppIcon(it.app, mini, size * 0.3f, showDot = false) }
                    }
                }
            }
        }
        if (showDot) NotificationDot(Modifier.align(Alignment.TopEnd), size = (size * 0.2f).coerceAtMost(11.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderRow(
    folder: HomeEntry.FolderEntry,
    settings: LauncherSettings,
    hasNotification: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 24.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderIcon(folder, settings, (34 * settings.textScale).dp, hasNotification)
        Spacer(Modifier.width(18.dp))
        Text(folder.folder.name, style = labelStyle(settings.textScale), maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** Does any app in this list have a notification? */
fun HomeEntry.FolderEntry.hasNotification(notifications: Map<String, List<AppNotification>>): Boolean =
    apps.any { notifications[it.notificationKey].orEmpty().isNotEmpty() }
