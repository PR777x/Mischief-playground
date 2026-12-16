# Mischief Launcher

A clean, mostly-empty Android home screen that you can make your own. A big clock up top,
your favorite apps as icons on a curved arc right under your thumb, and everything else
one swipe away behind a search bar. Colors, icons and the clock are all customizable.
It's your own code, so you can keep adding to it.

Kotlin + Jetpack Compose, no third-party libraries. Android 8.0+ (API 26).

| Ember (default) | Neon, left-handed | Carnival | Drawer | Customize |
|---|---|---|---|---|
| ![](docs/home-ember.png) | ![](docs/home-neon.png) | ![](docs/home-carnival.png) | ![](docs/drawer.png) | ![](docs/settings.png) |

*These previews are rendered off-device with stand-in icons. On your phone the arc shows
your real apps' icons.*

## What it does

**Home screen: the thumb arc**
- Your favorite apps sit on a curve around the bottom corner, icons only, no names.
  Spin the arc with your thumb to scroll through more of them. It flings, snaps to each
  icon and ticks under your finger.
- The arc moves to the other corner for left-handed use.
- The round search button sits where the arc pivots. Tap it to start typing straight away.
- A big clock over your wallpaper, in a font of your choice. Tap it for alarms, the date
  for your calendar. Optional battery and next-alarm readouts.
- The newest notification shows as a small pill under the clock. Tap it to open it.
  Apps with notifications get a dot (both optional, need notification access).
- Swipe up: app drawer. Swipe down: notification shade. Long-press empty space: Customize.

**App drawer: search first**
- The keyboard is already up when the drawer opens (you can turn that off).
- Your most-used apps sit above the search bar as chips, one tap away.
- As you type, the best match lands right next to the search bar. Matching handles
  prefixes, word starts, initials ("gm" finds Google Maps) and ignores accents. Apps you
  open more often win ties. Press Go to open the top result, or search the web when
  nothing matches.
- Below that is every app A–Z, with letter headers and an optional letter strip for
  jumping. Your folders, "Recently installed" and Customize are at the end.
- Work profile apps are included, with a small badge.

**Long-press any app**
- Its own shortcuts (e.g. "New message"), when this is your default launcher.
- Add to / remove from the arc, move earlier / later on the arc, rename, add to folder,
  hide, app info, uninstall.

**Folders** are pop-up lists. Make one from an app's long-press menu ("Add to folder").
On the arc a folder shows as a little grid of its first four icons.

## Customize

Long-press the home screen, or open **Mischief Launcher** from the app drawer.
A live preview at the top shows each change as you make it.

- **Themes**: one-tap presets that set color, icon look and clock font together:
  Ember, Carnival, Neon, Midnight, Mono, and Wallpaper (takes its accent from your wallpaper).
- **Accent color**: 11 swatches, or "From wallpaper". Tints the search button, arc,
  notification dots, letter strip and settings.
- **Icons**: color (monochrome, accent tint, original), shape (bare, circle, squircle,
  outline), size, and an optional glow in the accent color.
- **Clock**: 6 bundled fonts plus 2 system ones, size, left / center / right, stacked
  (hours over minutes) or inline, 12/24-hour, and date / battery / alarm lines.
- **Home arc**: right or left hand, arc size, show the arc line, search button,
  swipe down for notifications.
- **App drawer**: keyboard on open, letter strip, text size.
- **Notifications** and **hidden apps**.

Monochrome and accent-tint use each app's themed (Material You) icon where the app has
one, and a greyscale version of its normal icon where it doesn't.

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
from Customize.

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
    IconLoader.kt              icon loading, themed monochrome icons, cache
    LauncherPrefs.kt           everything you set up (favorites, folders, settings,
                               launch history), saved as JSON
  notifications/               notification listener and what it publishes to the UI
  ui/
    LauncherScreen.kt          home + drawer pager, menus and dialogs wiring
    HomeScreen.kt              clock, notification pill, swipe-down, search button
    ThumbArc.kt                the arc: layout, spin / fling / snap, arc line
    DrawerScreen.kt            suggestions, search bar, A–Z list
    AlphabetScroller.kt        the letter strip
    Components.kt              app icons (colors, shapes, glow), rows, folders
    Sheets.kt                  long-press menus, folder pop-ups, dialogs
    Search.kt                  search ranking (unit tested)
    Theme.kt                   accent colors, wallpaper accent, clock fonts, theme presets
    settings/                  the Customize screen
  util/LauncherActions.kt      launching apps, shortcuts, system intents
app/src/main/res/font/         bundled clock fonts (licenses in licenses/fonts/)
```

**Adding a theme preset**: add a `ThemePreset` to `ThemePresets` in `ui/Theme.kt`.

**Adding a clock font**: drop the `.ttf` in `res/font/` (lowercase name), add a value to
`ClockFont` in `LauncherPrefs.kt`, and give it a `label` and `family` in `Theme.kt`. Put its
license in `licenses/fonts/`.

## Ideas for what to build next

Roughly easiest first:

- **Weather** next to the date (e.g. the free Open-Meteo API plus coarse location).
- **A daily summary card** (calendar's next event, weather, steps), like the one Niagara
  shows, above the arc.
- **Double-tap to lock**, via a small accessibility service (`GLOBAL_ACTION_LOCK_SCREEN`).
- **Gestures**: swipe the arc's icons to dismiss their notification, double-tap or
  swipe left/right on home to open chosen apps.
- **Drag to reorder** icons on the arc, in place of Move earlier / later.
- **Two arcs**: a smaller inner ring for a second set of apps.
- **Icon packs**: read the `appfilter.xml` of installed icon packs.
- **Widgets**: host one widget on the home screen with `AppWidgetHost`.
- **Backup / restore** of your setup: export `LauncherPrefs` JSON to a file.
