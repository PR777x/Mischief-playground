package com.mischief.launcher.data

import org.json.JSONObject
import java.util.Base64

/**
 * The parts a theme or preset can put on. Picking a preset only changes the parts that are
 * switched on, so someone happy with their layout can borrow just a preset's colors.
 */
enum class LookPart(val label: String) {
    COLORS("Colors"),
    ICONS("Icons & sizes"),
    CLOCK("Clock"),
    LAYOUT("Layout"),
    /** Not a setting: sets the preset's drawn wallpaper on the home screen. */
    WALLPAPER("Wallpaper"),
}

/** The parts that live in [LauncherSettings] (everything but the wallpaper). */
val SettingParts: Set<LookPart> = setOf(LookPart.COLORS, LookPart.ICONS, LookPart.CLOCK, LookPart.LAYOUT)

/** What tapping a preset puts on until the user says otherwise: all but the wallpaper. */
val DefaultPresetParts: Set<LookPart> = SettingParts

/** These settings with [part] taken from [from]; everything else stays. */
fun LauncherSettings.withPart(part: LookPart, from: LauncherSettings): LauncherSettings = when (part) {
    LookPart.COLORS -> copy(
        accent = from.accent,
        accentFromWallpaper = from.accentFromWallpaper,
        accent2 = from.accent2,
        drawerOwnTheme = from.drawerOwnTheme,
        drawerAccent = from.drawerAccent,
        drawerTint = from.drawerTint,
        drawerDim = from.drawerDim,
        homeSearchAlpha = from.homeSearchAlpha,
        drawerSearchAlpha = from.drawerSearchAlpha,
    )
    LookPart.ICONS -> copy(
        iconColor = from.iconColor,
        iconShape = from.iconShape,
        iconGlow = from.iconGlow,
        glowStrength = from.glowStrength,
        iconPlate = from.iconPlate,
        iconSize = from.iconSize,
        shrinkToFit = from.shrinkToFit,
        iconPack = from.iconPack,
    )
    LookPart.CLOCK -> copy(
        clockFont = from.clockFont,
        clockSize = from.clockSize,
        clockAlign = from.clockAlign,
        clockStacked = from.clockStacked,
        clockPlacement = from.clockPlacement,
    )
    LookPart.LAYOUT -> copy(
        homeLayout = from.homeLayout,
        appsH = from.appsH,
        appsV = from.appsV,
        appsCells = from.appsCells,
        sectionApps = from.sectionApps,
        arcSize = from.arcSize,
        arcTrack = from.arcTrack,
        showSearchButton = from.showSearchButton,
    )
    LookPart.WALLPAPER -> this
}

fun LauncherSettings.withParts(parts: Set<LookPart>, from: LauncherSettings): LauncherSettings =
    parts.fold(this) { acc, part -> acc.withPart(part, from) }

/** Which setting parts would change if [target]'s were put on. */
fun LauncherSettings.changedParts(target: LauncherSettings): Set<LookPart> =
    SettingParts.filterTo(mutableSetOf()) { withPart(it, target) != this }

/**
 * A look as a short code people can paste to each other. Only look fields that differ from
 * the defaults go in, so nothing personal (weather place, focus apps, alarms) ever leaves.
 */
object ThemeCode {
    const val PREFIX = "mischief-theme:1:"

    fun encode(name: String, look: LauncherSettings): String {
        val defaults = LauncherPrefs.encodeSettings(LauncherSettings())
        // Not the icon pack: it names an app on this phone, which others may not have.
        val mine = LauncherPrefs.encodeSettings(LauncherSettings().withParts(SettingParts, look).copy(iconPack = ""))
        val diff = JSONObject()
        for (key in mine.keys()) {
            val value = mine.get(key)
            if (value.toString() != defaults.opt(key)?.toString()) diff.put(key, value)
        }
        val body = JSONObject().put("n", name.take(30)).put("s", diff).toString()
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(body.toByteArray())
    }

    /** The name and look in [text], which may have other words around the code; null if none. */
    fun decode(text: String): Pair<String, LauncherSettings>? = runCatching {
        val start = text.indexOf(PREFIX)
        if (start < 0) return null
        val payload = text.substring(start + PREFIX.length).takeWhile { it.isLetterOrDigit() || it == '-' || it == '_' }
        val body = JSONObject(String(Base64.getUrlDecoder().decode(payload)))
        val look = LauncherPrefs.decodeSettings(body.getJSONObject("s"))
        body.optString("n").ifBlank { "Shared theme" }.take(30) to LauncherSettings().withParts(SettingParts, look).copy(iconPack = "")
    }.getOrNull()
}
