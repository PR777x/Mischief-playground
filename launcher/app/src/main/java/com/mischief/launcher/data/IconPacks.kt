package com.mischief.launcher.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** An installed icon pack: its package and the name it shows. */
data class IconPackInfo(val packageName: String, val label: String)

/**
 * Icon packs made for other launchers. Almost all of them ship an `appfilter.xml` that maps
 * an app's component ("ComponentInfo{pkg/cls}") to a drawable in the pack, and announce
 * themselves with one of a few well-known intent actions.
 */
object IconPacks {
    val ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "com.anddoes.launcher.THEME",
        "com.fede.launcher.THEME_ICONPACK",
    )

    fun installed(context: Context): List<IconPackInfo> {
        val pm = context.packageManager
        return ACTIONS.flatMap { action ->
            runCatching { pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
        }
            .map { it.activityInfo.packageName to it }
            .distinctBy { it.first }
            .filter { it.first != context.packageName }
            .map { (pkg, ri) -> IconPackInfo(pkg, ri.loadLabel(pm).toString()) }
            .sortedBy { it.label.lowercase() }
    }

    /**
     * "ComponentInfo{com.app/com.app.Main}" → "com.app/com.app.Main"; a class starting with
     * a dot is relative to the package. Null when the text isn't a component.
     */
    fun componentKey(raw: String): String? {
        val inner = raw.trim().removePrefix("ComponentInfo{").removeSuffix("}")
        val slash = inner.indexOf('/')
        if (slash <= 0 || slash == inner.length - 1) return null
        val pkg = inner.substring(0, slash).trim()
        var cls = inner.substring(slash + 1).trim()
        if (cls.startsWith(".")) cls = pkg + cls
        if (pkg.isEmpty() || cls.isEmpty() || cls.contains(' ')) return null
        return "$pkg/$cls"
    }

    /** Reads `<item component=".." drawable=".."/>` entries into component → drawable name. */
    fun parseAppFilter(parser: XmlPullParser): Map<String, String> {
        val out = HashMap<String, String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val component = parser.getAttributeValue(null, "component")
                val drawable = parser.getAttributeValue(null, "drawable")
                val key = component?.let(::componentKey)
                if (key != null && !drawable.isNullOrBlank()) out.putIfAbsent(key, drawable)
            }
            event = parser.next()
        }
        return out
    }
}

/** One icon pack, loaded: finds the pack's drawable for an app's component, if it has one. */
class IconPack private constructor(private val res: Resources, private val pkg: String, private val map: Map<String, String>) {
    /** How many apps the pack has an icon for. */
    val size get() = map.size

    /** Package → an entry, for apps whose launch activity the pack names differently. */
    private val byPackage: Map<String, String> = HashMap<String, String>().also { m ->
        map.keys.forEach { key -> m.putIfAbsent(key.substringBefore('/'), key) }
    }
    private val ids = HashMap<String, Int>()

    @SuppressLint("DiscouragedApi") // Icon packs are looked up by name: that's the format.
    private fun idOf(name: String): Int = ids.getOrPut(name) {
        res.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: res.getIdentifier(name, "mipmap", pkg)
    }

    /** [isOtherApp] says an entry belongs to another app of the same package, whose icon this one mustn't take. */
    fun drawableFor(packageName: String, className: String, densityDpi: Int, isOtherApp: (String) -> Boolean): Drawable? {
        val name = map["$packageName/$className"]
            ?: byPackage[packageName]?.takeUnless(isOtherApp)?.let(map::get)
            ?: return null
        val id = idOf(name)
        if (id == 0) return null
        return runCatching { res.getDrawableForDensity(id, densityDpi, null) }.getOrNull()
    }

    companion object {
        /**
         * Packs keep their list in res/xml/appfilter.xml, res/raw/appfilter.xml (Icon Pack
         * Studio and others) or assets/appfilter.xml. The first one with entries wins.
         */
        @SuppressLint("DiscouragedApi")
        fun load(context: Context, pkg: String): IconPack? {
            val res = runCatching { context.packageManager.getResourcesForApplication(pkg) }.getOrNull() ?: return null
            fun plain(open: () -> java.io.InputStream): Map<String, String> = runCatching {
                open().use { input ->
                    val parser = XmlPullParserFactory.newInstance().newPullParser()
                    parser.setInput(input, null)
                    IconPacks.parseAppFilter(parser)
                }
            }.getOrDefault(emptyMap())
            val sources = listOf<() -> Map<String, String>>(
                {
                    val id = res.getIdentifier("appfilter", "xml", pkg)
                    if (id == 0) emptyMap() else runCatching { res.getXml(id).use { IconPacks.parseAppFilter(it) } }.getOrDefault(emptyMap())
                },
                {
                    val id = res.getIdentifier("appfilter", "raw", pkg)
                    if (id == 0) emptyMap() else plain { res.openRawResource(id) }
                },
                { plain { res.assets.open("appfilter.xml") } },
            )
            for (source in sources) {
                val map = source()
                if (map.isNotEmpty()) return IconPack(res, pkg, map)
            }
            return IconPack(res, pkg, emptyMap())
        }
    }
}
