package com.mischief.launcher.data

import java.util.Locale

/** The drawer's categories, in the order they're listed. */
enum class AppCategory(val label: String) {
    SOCIAL("Social & chat"),
    PRODUCTIVITY("Work & productivity"),
    MUSIC("Music & audio"),
    VIDEO("Video"),
    PHOTOS("Photos & camera"),
    GAMES("Games"),
    NEWS("News & reading"),
    MAPS("Maps & travel"),
    HEALTH("Health & fitness"),
    MONEY("Money"),
    SHOPPING("Shopping & food"),
    TOOLS("Tools"),
    OTHER("Other"),
}

/** Android's ApplicationInfo.CATEGORY_* values, so this stays plain Kotlin and testable. */
private const val CATEGORY_GAME = 0
private const val CATEGORY_AUDIO = 1
private const val CATEGORY_VIDEO = 2
private const val CATEGORY_IMAGE = 3
private const val CATEGORY_SOCIAL = 4
private const val CATEGORY_NEWS = 5
private const val CATEGORY_MAPS = 6
private const val CATEGORY_PRODUCTIVITY = 7
private const val CATEGORY_ACCESSIBILITY = 8

/**
 * Words in package names and labels that give an app's category away, for the many apps
 * that don't declare one. Checked in order, so more specific words come first.
 */
private val KEYWORDS: List<Pair<AppCategory, List<String>>> = listOf(
    AppCategory.MONEY to listOf("bank", "wallet", "pay", "venmo", "cashapp", "finance", "money", "credit", "invest", "robinhood", "coinbase", "crypto", "budget", "chase", "paypal", "zelle"),
    AppCategory.HEALTH to listOf("health", "fitness", "fit", "workout", "strava", "garmin", "fitbit", "sleep", "meditat", "calm", "headspace", "peloton", "running", "yoga", "diet", "myfitnesspal"),
    AppCategory.SHOPPING to listOf("shop", "amazon", "ebay", "etsy", "walmart", "target", "market", "doordash", "ubereats", "grubhub", "instacart", "starbucks", "mcdonald", "food", "deliver"),
    AppCategory.SOCIAL to listOf("messag", "chat", "whatsapp", "telegram", "signal", "discord", "snapchat", "instagram", "facebook", "twitter", "threads", "reddit", "tiktok", "linkedin", "mastodon", "bluesky", "social", "messenger", "mms", "sms", "dialer", "phone", "contacts", "talk"),
    AppCategory.MUSIC to listOf("music", "spotify", "podcast", "audible", "pandora", "soundcloud", "radio", "audio", "shazam", "tidal", "deezer"),
    AppCategory.VIDEO to listOf("video", "youtube", "netflix", "hulu", "disney", "primevideo", "twitch", "hbo", "max", "plex", "tv", "player", "vlc"),
    AppCategory.PHOTOS to listOf("camera", "photo", "gallery", "snapseed", "lightroom", "picsart", "vsco", "image", "pinterest"),
    AppCategory.MAPS to listOf("maps", "waze", "uber", "lyft", "transit", "airbnb", "booking", "expedia", "airline", "travel", "trip", "navigation", "gps"),
    AppCategory.NEWS to listOf("news", "kindle", "book", "reader", "medium", "feedly", "pocket", "magazine", "weather", "wiki"),
    AppCategory.PRODUCTIVITY to listOf("mail", "gmail", "outlook", "calendar", "docs", "sheets", "slides", "drive", "office", "word", "excel", "notion", "slack", "teams", "zoom", "meet", "notes", "keep", "todo", "task", "evernote", "dropbox", "onenote", "trello", "asana", "authenticator"),
    AppCategory.GAMES to listOf("game", "games", "play.games", "puzzle", "chess", "solitaire", "roblox", "minecraft"),
    AppCategory.TOOLS to listOf("settings", "clock", "calculator", "files", "filemanager", "myfiles", "browser", "chrome", "firefox", "brave", "vpn", "scanner", "flashlight", "recorder", "translate", "assistant", "search", "launcher", "store", "security", "backup", "remote", "smartthings", "home", "wear", "galaxy", "samsung"),
)

/**
 * The category for an app: what it declares, else a good guess from its package name and
 * label, else [AppCategory.OTHER].
 */
fun categorize(declared: Int, isGame: Boolean, packageName: String, label: String): AppCategory {
    if (isGame) return AppCategory.GAMES
    when (declared) {
        CATEGORY_GAME -> return AppCategory.GAMES
        CATEGORY_AUDIO -> return AppCategory.MUSIC
        CATEGORY_VIDEO -> return AppCategory.VIDEO
        CATEGORY_IMAGE -> return AppCategory.PHOTOS
        CATEGORY_SOCIAL -> return AppCategory.SOCIAL
        CATEGORY_NEWS -> return AppCategory.NEWS
        CATEGORY_MAPS -> return AppCategory.MAPS
        CATEGORY_PRODUCTIVITY -> return AppCategory.PRODUCTIVITY
        CATEGORY_ACCESSIBILITY -> return AppCategory.TOOLS
    }
    val words = (packageName + " " + label).lowercase(Locale.ROOT)
    // Split into tokens so "max" matches "com.hbo.max" but not "maxim".
    val tokens = words.split('.', ' ', '_', '-').filter { it.isNotEmpty() }
    for ((category, keys) in KEYWORDS) {
        if (keys.any { key -> if (key.length <= 3) key in tokens else words.contains(key) }) return category
    }
    return AppCategory.OTHER
}

/** A category name saved in settings, or null if it isn't one. */
fun categoryNamed(name: String?): AppCategory? = AppCategory.entries.firstOrNull { it.name == name }
