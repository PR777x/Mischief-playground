# Mischief Launcher

A clean, mostly-empty Android home screen that you can make your own. A big clock, your
favorite apps as a few icons tucked wherever you like (on a curved arc under your thumb,
or in a slim column or row along any edge), and everything else one swipe away behind a
search bar. Layout, colors, icons and the clock are all customizable.
It's your own code, so you can keep adding to it.

Kotlin + Jetpack Compose, no third-party libraries. Android 8.0+ (API 26).

| Arc (default) | Arc, bottom left, Neon | Arc, top right | Column, middle left | Row, bottom |
|---|---|---|---|---|
| ![](docs/home-ember.png) | ![](docs/home-neon.png) | ![](docs/arc-top.png) | ![](docs/column-left.png) | ![](docs/row-bottom.png) |

| Drawer | Suggestions | Unused apps | Picking the layout |
|---|---|---|---|
| ![](docs/drawer.png) | ![](docs/drawer-insights.png) | ![](docs/unused-sheet.png) | ![](docs/settings-layout.png) |

*These previews are rendered off-device with stand-in icons. On your phone you see your
real apps' icons.*

## What it does

**Home screen**
- Your favorite apps as icons only, no names, in one of three layouts:
  - **Arc**: a curve around a corner of the screen. Spin it with your thumb to scroll
    through more apps. It flings, snaps to each icon and ticks under your finger.
    The search button sits in the corner it wraps around.
  - **Column**: a slim vertical line of icons along the left, center or right, at the
    top, middle or bottom.
  - **Row**: a single line of icons across the top, middle or bottom, aligned left,
    center or right.
- Columns and rows only take the room their icons need, so the rest of the wallpaper stays
  clear. With more apps than fit they scroll, and the search button stays put at the end.
- When your apps sit at the top, the clock moves to the bottom, out of their way.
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

**Suggestions** (top of the drawer, while you're not searching)
- **Suggested for home**: the apps you open most that aren't on your home screen yet,
  with how often you use them. Tap one to add it; tap × to stop suggesting it.
- **Unused apps**: how many apps you haven't opened in 30+ days and how much space they
  take. Tap it for the list, with **Uninstall** or **Keep** (drops it off the list) on each.
  System apps, keyboards, launchers (Niagara included) and your phone and SMS apps are
  never on it.
- Both work best with **Usage access** turned on, which the drawer asks for once. It lets
  the launcher see how you use your whole phone, including the weeks before you installed
  it. Nothing leaves your phone. Without it, home suggestions come from what you open in
  this launcher, and there's no unused list.

**Long-press any app**
- Its own shortcuts (e.g. "New message"), when this is your default launcher.
- Add to / remove from home, move earlier / later, rename, add to folder, hide,
  app info, uninstall.

**Folders** are pop-up lists. Make one from an app's long-press menu ("Add to folder").
On the home screen a folder shows as a little grid of its first four icons.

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
- **Home layout**: arc, column or row, and where it goes. Tap a spot on the little phone
  (any of 9 for a column or row, a corner for the arc). Arc size and arc line, search
  button, swipe down for notifications.
- **App drawer**: keyboard on open, letter strip, text size.
- **Suggestions**: on or off, usage access, and bringing back apps you dismissed or kept.
- **Home app**: **Switch home app** opens Android's home app picker, to go back to
  Niagara or your phone's own launcher.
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

In Customize, tap **Switch home app** and pick Niagara (or your phone's own launcher).
That's the same as Android's Settings → Apps → Default apps → Home app. Nothing is lost:
both keep their own setups, and you can switch back any time.

## Signing

Android only installs an update over an app signed with the same key. So that each new
APK installs over the last one and keeps your setup, builds are signed with your own key,
which never goes in the repo:

- **GitHub Actions** reads it from two repository secrets (Settings → Secrets and
  variables → Actions → New repository secret):
  - `MISCHIEF_KEYSTORE_BASE64`: the keystore file, base64-encoded
  - `MISCHIEF_KEYSTORE_PASSWORD`: its password
- **A build on your computer** reads `launcher/signing.properties` (gitignored):

  ```properties
  storeFile=/path/to/mischief-release.jks
  storePassword=...
  keyAlias=mischief
  ```

Without either, the APK is signed with a throwaway debug key: it works, but won't
install over a copy signed with your key (the Actions run shows a warning). Keep a
backup of the keystore and password somewhere safe, like a password manager. If you
lose them, you'll have to uninstall once and set up again.

## Where things are

```
app/src/main/java/com/mischief/launcher/
  MainActivity.kt              the home screen activity
  LauncherApp.kt               app-wide singletons
  data/
    AppRepository.kt           list of installed apps, kept up to date
    IconLoader.kt              icon loading, themed monochrome icons, cache
    UsageRepository.kt         phone-wide app usage (with usage access), app sizes
    LauncherPrefs.kt           everything you set up (favorites, folders, settings,
                               launch history), saved as JSON
  notifications/               notification listener and what it publishes to the UI
  ui/
    LauncherScreen.kt          home + drawer pager, menus and dialogs wiring
    HomeScreen.kt              clock, notification pill, swipe-down, search button
    ThumbArc.kt                the arc: layout in any corner, spin / fling / snap, arc line
    IconStrip.kt               the column / row layouts and the shared icon button
    DrawerScreen.kt            suggestions, search bar, A–Z list
    AlphabetScroller.kt        the letter strip
    Components.kt              app icons (colors, shapes, glow), rows, folders
    Sheets.kt                  long-press menus, folder pop-ups, dialogs
    Search.kt                  search ranking (unit tested)
    Insights.kt                home suggestions and unused apps (unit tested)
    InsightsUi.kt              the suggestion cards and the unused apps sheet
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
- **Labels in column / row**: optional app names next to the icons.
- **Icon packs**: read the `appfilter.xml` of installed icon packs.
- **Widgets**: host one widget on the home screen with `AppWidgetHost`.
- **Backup / restore** of your setup: export `LauncherPrefs` JSON to a file.
