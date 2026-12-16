# Mischief Launcher

A minimal Android home screen in the spirit of Niagara Launcher: a big clock, a short
list of your favorite apps over your wallpaper, and every other app one swipe away in
an A–Z list. It's your own code, so you can keep adding to it.

Kotlin + Jetpack Compose, no third-party libraries. Android 8.0+ (API 26).

## What it does

**Home screen**
- Big clock and date over your system wallpaper. Tap the clock for alarms, the date for
  your calendar. The next alarm shows if it's within a day.
- Your favorite apps and folders in a vertical list, with monochrome icons.
- The latest notification shows under each app (optional, needs notification access).
  Tap it to open the notification. Apps that aren't on your home screen show up
  below it, dimmed, while they have notifications.
- Swipe up: app drawer. Swipe down: notification shade. Long-press empty space: settings.
- Round search button at the bottom right: opens the drawer with the keyboard up.

**App drawer**
- Every app, A–Z, with letter headers and a letter strip on the right edge. Touch or
  slide along it to jump, with haptic ticks and a big letter bubble.
- Search bar at the bottom, in thumb reach. Matches prefixes, word starts, initials
  ("gm" finds Google Maps), accents ignored. Press Go to open the top result, or
  search the web when nothing matches.
- Your folders, "Recently installed", and launcher settings at the end.
- Work profile apps are included, with a small blue badge.

**Long-press any app**
- Its own shortcuts (e.g. "New message"), when this is your default launcher.
- Add to / remove from home, move up/down, rename, add to folder, hide, app info, uninstall.

**Folders** are pop-up lists. Make one from an app's long-press menu ("Add to folder").
Long-press a folder to open, rename, reorder or delete it.

**Settings**: monochrome / color / no icons, icons-only home, text size, right-handed
layout, 12/24-hour clock, gestures, notifications, hidden apps.

## Install it on your phone

### Option A: download the APK from GitHub (no tools needed)

Every push that changes `launcher/` builds an APK on GitHub Actions.

1. On GitHub, open the repo's **Actions** tab, then the latest **launcher** run.
2. Under **Artifacts**, download `mischief-launcher-debug-apk` and unzip it.
3. Copy the `.apk` to your phone and open it. Allow "install unknown apps" when asked.
4. Open **Mischief Launcher** from your current app drawer, tap **Set as default**.
   Or **Try it first** to look around without switching.

### Option B: build it yourself

Open the `launcher/` folder in Android Studio and press Run, or from a terminal with the
Android SDK installed:

```sh
cd launcher
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew installDebug         # straight onto a phone connected over USB
./gradlew testDebugUnitTest    # unit tests
```

### Notification access on Android 13+

Android blocks "restricted settings" such as notification access for apps installed
from an APK file. If the switch is greyed out: open **Settings → Apps → Mischief
Launcher**, tap the **⋮** menu, choose **Allow restricted settings**, then try again
from the launcher's settings.

### Going back to Niagara

Settings → Apps → Default apps → Home app, pick Niagara. Nothing is lost: both keep
their own setups.

## Where things are

```
app/src/main/java/com/mischief/launcher/
  MainActivity.kt              the home screen activity
  LauncherApp.kt               app-wide singletons
  data/
    AppRepository.kt           list of installed apps, kept up to date
    IconLoader.kt              icon loading, monochrome themed icons, cache
    LauncherPrefs.kt           everything you set up (favorites, folders, settings), saved as JSON
  notifications/               notification listener and what it publishes to the UI
  ui/
    LauncherScreen.kt          home + drawer pager, menus and dialogs wiring
    HomeScreen.kt              clock, favorites, swipe-down, search button
    DrawerScreen.kt            A–Z list, search bar
    AlphabetScroller.kt        the letter strip
    Components.kt              app/folder rows and icons
    Sheets.kt                  long-press menus, folder pop-ups, dialogs
    Search.kt                  search ranking (unit tested)
    Theme.kt                   colors: change `Accent` to recolor everything
    settings/                  settings screen
  util/LauncherActions.kt      launching apps, shortcuts, system intents
```

## Ideas for what to build next

Roughly easiest first:

- **Custom clock font.** Drop a `.ttf` in `app/src/main/res/font/` and use it in
  `ClockHeader` in `HomeScreen.kt`.
- **Accent color picker** in settings, saved in `LauncherSettings`.
- **Double-tap to lock**, via a small accessibility service (`GLOBAL_ACTION_LOCK_SCREEN`).
- **Swipe a home app sideways** to dismiss its notification or open a second app.
- **Drag to reorder** the home list, in place of Move up / Move down.
- **Weather** next to the date (e.g. the free Open-Meteo API plus coarse location).
- **Icon packs**: read the `appfilter.xml` of installed icon packs.
- **Widgets**: host one widget on the home screen with `AppWidgetHost`.
- **Backup / restore** of your setup: export `LauncherPrefs` JSON to a file.
