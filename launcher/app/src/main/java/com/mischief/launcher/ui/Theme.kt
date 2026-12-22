package com.mischief.launcher.ui

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mischief.launcher.R
import com.mischief.launcher.data.ClockFont
import com.mischief.launcher.data.WallpaperStyle
import com.mischief.launcher.data.VAnchor
import com.mischief.launcher.data.HAnchor
import com.mischief.launcher.data.HomeLayout
import com.mischief.launcher.data.ClockPlacement
import com.mischief.launcher.data.ClockAlign
import com.mischief.launcher.data.IconColor
import com.mischief.launcher.data.IconShape
import com.mischief.launcher.data.IconPlate
import com.mischief.launcher.data.LauncherSettings

val SheetColor = Color(0xFF151515)

/** Keeps white text readable over any wallpaper. */
val TextShadow = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 2f), blurRadius = 8f)

/** Swatches offered in settings. Add your own here. */
val AccentSwatches: List<Color> = listOf(
    Color(0xFFFF3B3B), Color(0xFFFF2E8A), Color(0xFFB44DFF), Color(0xFF6C7BFF),
    Color(0xFF2FB8FF), Color(0xFF1DE9B6), Color(0xFF39FF88), Color(0xFFC6FF3D),
    Color(0xFFFFC53D), Color(0xFFFF8A3D), Color(0xFFEDEDED), Color(0xFF8E8E93), Color(0xFF000000),
)

/**
 * The accent as Material controls use it. A black (or nearly black) accent would hide buttons,
 * switches and the search icon on the black UI, so those get a dark gray lift; icons, glows
 * and wallpapers still use the color exactly as picked (see [rawAccent]).
 */
fun legibleAccent(accent: Color): Color =
    if (accent.luminance() >= 0.03f) accent else Color(com.mischief.launcher.data.mixArgb(accent.toArgb(), 0xFFFFFFFF.toInt(), 0.3f))

/** The accent exactly as picked (or from the wallpaper), for drawing rather than controls. */
@Composable
fun rawAccent(settings: LauncherSettings): Color = rememberAccent(settings)

@Composable
fun LauncherTheme(accent: Color = AccentSwatches.first(), content: @Composable () -> Unit) {
    val controls = legibleAccent(accent)
    val colors = darkColorScheme(
        primary = controls,
        onPrimary = if (ColorUtils.calculateLuminance(controls.toArgb()) > 0.5) Color.Black else Color.White,
        secondary = controls,
        secondaryContainer = controls.copy(alpha = 0.30f).compositeOver(Color(0xFF1A1A1A)),
        onSecondaryContainer = Color.White,
        surfaceVariant = Color(0xFF2A2A2A),
        onSurfaceVariant = Color(0xFFBDBDBD),
        background = Color.Black,
        onBackground = Color.White,
        surface = SheetColor,
        onSurface = Color.White,
        surfaceContainerLow = SheetColor,
        surfaceContainer = SheetColor,
        surfaceContainerHigh = Color(0xFF202020),
        surfaceContainerHighest = Color(0xFF2A2A2A),
    )
    MaterialTheme(colorScheme = colors, content = content)
}

/** The accent to use: the chosen swatch, or one taken from the wallpaper. */
@Composable
fun rememberAccent(settings: LauncherSettings): Color {
    val context = LocalContext.current
    var wallpaperAccent by remember { mutableStateOf(wallpaperAccent(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { wallpaperAccent = wallpaperAccent(context) }
    return if (settings.accentFromWallpaper) wallpaperAccent ?: Color(settings.accent) else Color(settings.accent)
}

/** The wallpaper's main color, brightened enough to stand out on dark backgrounds. */
fun wallpaperAccent(context: Context): Color? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
    val colors = runCatching {
        WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
    }.getOrNull() ?: return null
    val candidates = listOfNotNull(colors.secondaryColor, colors.tertiaryColor, colors.primaryColor)
    val hsl = FloatArray(3)
    // Prefer the most colorful of the wallpaper's colors.
    val best = candidates.maxByOrNull { c ->
        ColorUtils.colorToHSL(c.toArgb(), hsl)
        hsl[1]
    } ?: return null
    ColorUtils.colorToHSL(best.toArgb(), hsl)
    hsl[1] = hsl[1].coerceAtLeast(0.55f)
    hsl[2] = hsl[2].coerceIn(0.55f, 0.7f)
    return Color(ColorUtils.HSLToColor(hsl))
}

val ClockFont.label: String
    get() = when (this) {
        ClockFont.BEBAS -> "Bebas"
        ClockFont.ANTON -> "Anton"
        ClockFont.RIGHTEOUS -> "Righteous"
        ClockFont.MONOTON -> "Monoton"
        ClockFont.CREEPSTER -> "Creepster"
        ClockFont.MAJOR_MONO -> "Major Mono"
        ClockFont.SYSTEM_BOLD -> "System bold"
        ClockFont.SYSTEM_LIGHT -> "System light"
    }

val ClockFont.family: FontFamily
    get() = when (this) {
        ClockFont.BEBAS -> FontFamily(Font(R.font.bebas_neue))
        ClockFont.ANTON -> FontFamily(Font(R.font.anton))
        ClockFont.RIGHTEOUS -> FontFamily(Font(R.font.righteous))
        ClockFont.MONOTON -> FontFamily(Font(R.font.monoton))
        ClockFont.CREEPSTER -> FontFamily(Font(R.font.creepster))
        ClockFont.MAJOR_MONO -> FontFamily(Font(R.font.major_mono))
        ClockFont.SYSTEM_BOLD, ClockFont.SYSTEM_LIGHT -> FontFamily.SansSerif
    }

val ClockFont.weight: FontWeight
    get() = when (this) {
        ClockFont.SYSTEM_BOLD -> FontWeight.Black
        ClockFont.SYSTEM_LIGHT -> FontWeight.Thin
        else -> FontWeight.Normal
    }

/** The theme's second color: the one picked, or a neighbor of [accent] on the color wheel. */
fun secondColor(settings: LauncherSettings, accent: Color): Color =
    if (settings.accent2 != 0 && !settings.accentFromWallpaper) Color(settings.accent2)
    else Color(com.mischief.launcher.data.rotateHue(accent.toArgb(), 38f))

/**
 * A ready-made look. Picking one sets these options (only the parts switched on in
 * [LauncherSettings.presetParts]); everything stays adjustable afterwards. A full look also
 * sets sizes and layout, and can bring a drawn [wallpaper] in its own colors.
 */
class ThemePreset(
    val name: String,
    val wallpaper: WallpaperStyle? = null,
    val full: Boolean = false,
    /** The look on top of the current settings, for a screen [screenDp] wide. */
    private val build: (LauncherSettings, Float) -> LauncherSettings,
) {
    constructor(name: String, apply: (LauncherSettings) -> LauncherSettings) : this(name, null, false, { s, _ -> apply(s) })

    fun apply(settings: LauncherSettings, screenDp: Float = 411f): LauncherSettings = build(settings, screenDp)
}

/** An icon size that's the same share of the screen on any phone, inside the slider's range. */
fun iconSizeFor(screenDp: Float, share: Float): Float =
    (screenDp * share).coerceIn(com.mischief.launcher.data.IconFit.SLIDER_MIN, com.mischief.launcher.data.IconFit.SLIDER_MAX)

/** A clock size that's the same share of the screen on any phone, inside the slider's range. */
fun clockSizeFor(screenDp: Float, share: Float): Float = (screenDp * share).coerceIn(56f, 160f)

/**
 * Whole looks: colors, icon style and size, clock, layout and a wallpaper to match. Sizes are
 * shares of the screen's width, so a look sits the same on a small phone and a big one.
 */
val FullLooks: List<ThemePreset> = listOf(
    ThemePreset("Minimal", WallpaperStyle.GRID, full = true) { it, w ->
        it.copy(
            accent = 0xFFEDEDED.toInt(), accent2 = 0xFF5A5A5A.toInt(), accentFromWallpaper = false, homeSearchAlpha = 0f,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.BARE, iconPlate = IconPlate.GLASS, iconGlow = false,
            iconSize = iconSizeFor(w, 0.097f), shrinkToFit = false,
            clockFont = ClockFont.SYSTEM_LIGHT, clockSize = clockSizeFor(w, 0.19f), clockAlign = ClockAlign.START,
            clockStacked = false, clockPlacement = ClockPlacement.AUTO,
            homeLayout = HomeLayout.COLUMN, appsH = HAnchor.RIGHT, appsV = VAnchor.CENTER, appsCells = emptySet(), sectionApps = emptyMap(), showSearchButton = false,
        )
    },
    ThemePreset("Bold", WallpaperStyle.HORIZON, full = true) { it, w ->
        it.copy(
            accent = 0xFFFF3B3B.toInt(), accent2 = 0xFFFF8A00.toInt(), accentFromWallpaper = false, homeSearchAlpha = 0.16f,
            iconColor = IconColor.TINTED, iconShape = IconShape.CIRCLE, iconPlate = IconPlate.GLASS, iconGlow = false,
            iconSize = iconSizeFor(w, 0.146f), shrinkToFit = false,
            clockFont = ClockFont.ANTON, clockSize = clockSizeFor(w, 0.37f), clockAlign = ClockAlign.START,
            clockStacked = true, clockPlacement = ClockPlacement.TOP,
            homeLayout = HomeLayout.ROW, appsH = HAnchor.CENTER, appsV = VAnchor.BOTTOM, appsCells = emptySet(), sectionApps = emptyMap(), showSearchButton = true,
        )
    },
    ThemePreset("Thumb", WallpaperStyle.ORBIT, full = true) { it, w ->
        it.copy(
            accent = 0xFF2FB8FF.toInt(), accent2 = 0xFF1B3BFF.toInt(), accentFromWallpaper = false, homeSearchAlpha = 0.16f,
            iconColor = IconColor.TINTED, iconShape = IconShape.CIRCLE, iconPlate = IconPlate.GLASS, iconGlow = true, glowStrength = 1f,
            iconSize = iconSizeFor(w, 0.117f),
            clockFont = ClockFont.BEBAS, clockSize = clockSizeFor(w, 0.25f), clockAlign = ClockAlign.START,
            clockStacked = false, clockPlacement = ClockPlacement.IN_ARC,
            homeLayout = HomeLayout.ARC, appsH = HAnchor.RIGHT, appsV = VAnchor.BOTTOM, appsCells = emptySet(), sectionApps = emptyMap(), arcSize = 0.82f, showSearchButton = true,
        )
    },
    ThemePreset("Zen", WallpaperStyle.RAIN, full = true) { it, w ->
        it.copy(
            accent = 0xFF9BD5B0.toInt(), accent2 = 0xFF2F5D50.toInt(), accentFromWallpaper = false, homeSearchAlpha = 0f,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.SQUIRCLE, iconPlate = IconPlate.GLASS, iconGlow = false,
            iconSize = iconSizeFor(w, 0.107f), shrinkToFit = false,
            clockFont = ClockFont.SYSTEM_LIGHT, clockSize = clockSizeFor(w, 0.23f), clockAlign = ClockAlign.CENTER,
            clockStacked = false, clockPlacement = ClockPlacement.TOP,
            homeLayout = HomeLayout.COLUMN, appsH = HAnchor.LEFT, appsV = VAnchor.BOTTOM, appsCells = emptySet(), sectionApps = emptyMap(), showSearchButton = false,
        )
    },
    ThemePreset("Neon", WallpaperStyle.NEBULA, full = true) { it, w ->
        it.copy(
            accent = 0xFF39FF88.toInt(), accent2 = 0xFF00B3FF.toInt(), accentFromWallpaper = false, homeSearchAlpha = 0.16f,
            iconColor = IconColor.TINTED, iconShape = IconShape.OUTLINE, iconPlate = IconPlate.GLASS, iconGlow = true, glowStrength = 1.4f,
            iconSize = iconSizeFor(w, 0.117f),
            clockFont = ClockFont.MONOTON, clockSize = clockSizeFor(w, 0.27f), clockAlign = ClockAlign.START,
            clockStacked = false, clockPlacement = ClockPlacement.AUTO,
            homeLayout = HomeLayout.ARC, appsH = HAnchor.LEFT, appsV = VAnchor.BOTTOM, appsCells = emptySet(), sectionApps = emptyMap(), arcSize = 0.82f, showSearchButton = true,
        )
    },
)

val ThemePresets: List<ThemePreset> = listOf(
    ThemePreset("Ember") {
        it.copy(accent = 0xFFFF3B3B.toInt(), accent2 = 0xFFFF8A00.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.BEBAS,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.CIRCLE, iconGlow = false)
    },
    ThemePreset("Carnival") {
        it.copy(accent = 0xFFFF2E63.toInt(), accent2 = 0xFFFFC53D.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.CREEPSTER,
            iconColor = IconColor.TINTED, iconShape = IconShape.BARE, iconGlow = true)
    },
    ThemePreset("Neon") {
        it.copy(accent = 0xFF39FF88.toInt(), accent2 = 0xFF00B3FF.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.MONOTON,
            iconColor = IconColor.TINTED, iconShape = IconShape.OUTLINE, iconGlow = true)
    },
    ThemePreset("Midnight") {
        it.copy(accent = 0xFF6C7BFF.toInt(), accent2 = 0xFF2A1B6B.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.SYSTEM_LIGHT,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.SQUIRCLE, iconGlow = false)
    },
    ThemePreset("Mono") {
        it.copy(accent = 0xFFEDEDED.toInt(), accent2 = 0xFF5A5A5A.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.MAJOR_MONO,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.BARE, iconGlow = false)
    },
    ThemePreset("Crimson") {
        it.copy(accent = 0xFFD7263D.toInt(), accent2 = 0xFF3D0010.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.CREEPSTER,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.CIRCLE, iconGlow = true)
    },
    ThemePreset("Abyss") {
        it.copy(accent = 0xFF2FB8FF.toInt(), accent2 = 0xFF1B3BFF.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.SYSTEM_LIGHT,
            iconColor = IconColor.TINTED, iconShape = IconShape.CIRCLE, iconGlow = true)
    },
    ThemePreset("Synthwave") {
        it.copy(accent = 0xFFFF2E8A.toInt(), accent2 = 0xFF7B2FFF.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.MONOTON,
            iconColor = IconColor.TINTED, iconShape = IconShape.OUTLINE, iconGlow = true)
    },
    ThemePreset("Phantom") {
        it.copy(accent = 0xFFB44DFF.toInt(), accent2 = 0xFF2E0F5C.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.MAJOR_MONO,
            iconColor = IconColor.TINTED, iconShape = IconShape.BARE, iconGlow = true)
    },
    ThemePreset("Toxic") {
        it.copy(accent = 0xFFC6FF3D.toInt(), accent2 = 0xFF00A86B.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.BEBAS,
            iconColor = IconColor.TINTED, iconShape = IconShape.OUTLINE, iconGlow = false)
    },
    ThemePreset("Sunset") {
        it.copy(accent = 0xFFFF8A3D.toInt(), accent2 = 0xFFFF2E63.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.RIGHTEOUS,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.SQUIRCLE, iconGlow = false)
    },
    ThemePreset("Gilded") {
        it.copy(accent = 0xFFFFC53D.toInt(), accent2 = 0xFF5C3A00.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.SYSTEM_LIGHT,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.BARE, iconGlow = false)
    },
    ThemePreset("Frost") {
        it.copy(accent = 0xFF9FE8FF.toInt(), accent2 = 0xFF3D6BFF.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.ANTON,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.SQUIRCLE, iconGlow = false)
    },
    ThemePreset("Sakura") {
        it.copy(accent = 0xFFFF9EC7.toInt(), accent2 = 0xFF9B5CFF.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.RIGHTEOUS,
            iconColor = IconColor.TINTED, iconShape = IconShape.CIRCLE, iconGlow = false)
    },
    ThemePreset("Aurora") {
        it.copy(accent = 0xFF3DFFB4.toInt(), accent2 = 0xFF8A4DFF.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.SYSTEM_LIGHT,
            iconColor = IconColor.TINTED, iconShape = IconShape.CIRCLE, iconGlow = true)
    },
    ThemePreset("Vaporwave") {
        it.copy(accent = 0xFFFF71CE.toInt(), accent2 = 0xFF01CDFE.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.MONOTON,
            iconColor = IconColor.TINTED, iconShape = IconShape.OUTLINE, iconGlow = true)
    },
    ThemePreset("Noir") {
        it.copy(accent = 0xFFE0E0E0.toInt(), accent2 = 0xFF3A3A3A.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.BEBAS,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.BARE, iconGlow = false)
    },
    ThemePreset("Inferno") {
        it.copy(accent = 0xFFFF5A1F.toInt(), accent2 = 0xFFB0002B.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.ANTON,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.CIRCLE, iconGlow = true)
    },
    ThemePreset("Matrix") {
        it.copy(accent = 0xFF00FF66.toInt(), accent2 = 0xFF004D1F.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.MAJOR_MONO,
            iconColor = IconColor.TINTED, iconShape = IconShape.BARE, iconGlow = true)
    },
    ThemePreset("Royal") {
        it.copy(accent = 0xFFC9A44C.toInt(), accent2 = 0xFF3A1C71.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.RIGHTEOUS,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.SQUIRCLE, iconGlow = false)
    },
    ThemePreset("Deep Sea") {
        it.copy(accent = 0xFF00E5FF.toInt(), accent2 = 0xFF0033AA.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.SYSTEM_LIGHT,
            iconColor = IconColor.TINTED, iconShape = IconShape.CIRCLE, iconGlow = false)
    },
    ThemePreset("Blood Moon") {
        it.copy(accent = 0xFFFF1E1E.toInt(), accent2 = 0xFF4A0000.toInt(), iconPlate = IconPlate.GLASS, accentFromWallpaper = false, clockFont = ClockFont.CREEPSTER,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.CIRCLE, iconGlow = true)
    },
    ThemePreset("White") {
        it.copy(accent = 0xFFFFFFFF.toInt(), accent2 = 0xFFB8C4D6.toInt(), accentFromWallpaper = false, clockFont = ClockFont.SYSTEM_LIGHT,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.CIRCLE, iconPlate = IconPlate.WHITE, iconGlow = false)
    },
    ThemePreset("Black") {
        it.copy(accent = 0xFF8C8C8C.toInt(), accent2 = 0xFF000000.toInt(), accentFromWallpaper = false, clockFont = ClockFont.ANTON,
            iconColor = IconColor.MONOCHROME, iconShape = IconShape.SQUIRCLE, iconPlate = IconPlate.BLACK, iconGlow = false)
    },
    ThemePreset("Wallpaper") {
        it.copy(accentFromWallpaper = true, accent2 = 0, iconPlate = IconPlate.GLASS, clockFont = ClockFont.ANTON,
            iconColor = IconColor.ORIGINAL, iconShape = IconShape.SQUIRCLE, iconGlow = false)
    },
)
