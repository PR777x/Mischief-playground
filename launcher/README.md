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

| Weather + focus | By category | Focus mode | Arrange home | Home menu |
|---|---|---|---|---|
| ![](docs/home-today.png) | ![](docs/drawer-categories.png) | ![](docs/focus-sheet.png) | ![](docs/arrange-sheet.png) | ![](docs/home-menu.png) |

| Sunburst, clock in the arc | Vinyl, left arc | Nebula, top arc | Orbit, big clock in a top arc | Skyline (Row), clock on top |
|---|---|---|---|---|
| ![](docs/arc-sunburst.png) | ![](docs/arc-vinyl.png) | ![](docs/arc-nebula.png) | ![](docs/arc-in-top.png) | ![](docs/row-skyline.png) |

| Aurora (Row), clock middle | Tide (Row), clock steps above | Rain (Column), clock bottom | Curtain (Column) | Prism (Column) |
|---|---|---|---|---|
| ![](docs/row-aurora.png) | ![](docs/row-tide.png) | ![](docs/col-rain.png) | ![](docs/col-curtain.png) | ![](docs/col-prism.png) |

| Pinned preview | Clock placement | Preview in miniature | Drawer filters |
|---|---|---|---|
| ![](docs/settings-pinned.png) | ![](docs/settings-row.png) | ![](docs/mini.png) | ![](docs/drawer-filters.png) |

| Orbit (Arc) | Eclipse (Arc) | Horizon (Row) | Dunes (Row) | Pillar (Column) | Grid (Column) |
|---|---|---|---|---|---|
| ![](docs/wp-arc-orbit.png) | ![](docs/wp-arc-eclipse.png) | ![](docs/wp-row-horizon.png) | ![](docs/wp-row-dunes.png) | ![](docs/wp-column-pillar.png) | ![](docs/wp-column-grid.png) |

| Wallpaper sheet | Theme settings | Sizes that fit | Row in two sections | Picking sections |
|---|---|---|---|---|
| ![](docs/wallpaper-sheet.png) | ![](docs/settings-theme.png) | ![](docs/settings-icons.png) | ![](docs/row-sections.png) | ![](docs/settings-sections.png) |

| Settings menu | Focus schedule |
|---|---|
| ![](docs/settings.png) | ![](docs/settings-focus.png) |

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
    center or right. Tap more than one spot in the position picker to use several at once,
    say the whole bottom plus one app in the very middle. Spots side by side join into one
    row, and **Apps in each section** sets how many go where. The clock and widgets move to
    the clear space between.
- Columns and rows only take the room their icons need, so the rest of the wallpaper stays
  clear. Icons keep the size you pick: when more apps than fit, the row or column scrolls
  and comes to rest on whole icons. A row scrolls edge to edge, and icons fade out as they
  leave, so none is cut off. The search button stays put at the end. While scrolling, the number of slots on show is
  always odd (5, 7, 9…, with the search button counted as one) so one icon sits dead
  center. Spacing between icons is snug, so more fit at each size. Prefer everything on
  screen? Turn on **Shrink to fit**. The icon size slider has marks showing how many
  slots fit with no scrolling at each size ("7" sits at the biggest size seven fit,
  search included); your own count is highlighted, and tapping a mark snaps to it.
- Swipe up anywhere on home for the app drawer. A slow pull opens it once you're under a
  fifth of the way up; a quick short flick opens it right away. Small or slow nudges
  don't, so it won't open by accident.
- When your apps sit at the top, the clock moves to the bottom, out of their way. Or
  place it yourself: **top, middle or bottom** for a column or row (it steps just above or
  below the apps if they'd meet, and a side column leaves it the rest of the width), or
  **inside the arc**, where the clock, date and pills shrink just enough to fit in the
  curve without touching an icon or the search button.
- A big clock over your wallpaper, in a font of your choice. Tap it for alarms, the date
  for your calendar. Optional battery and next-alarm readouts.
- **Weather** next to the date (optional): from Open-Meteo, free and with no account. It
  uses a city you type, or your phone's rough location. °F or °C.
- **A summary line** under the clock (optional): what's next on your calendar today
  ("Standup at 10:30") and your screen time so far.
- **Widgets** under the clock, up to six stacked (your fitness widget and a calendar, say).
  Each keeps its own size and place. Long-press one to set its width, height, side (left,
  center, right) and how far up or down it sits, move it above or below the others, swap it
  or remove it.
  **Move & resize** outlines it right on the home screen, leaving it fully visible: drag it anywhere, pull the
  corner to size it, and watch the live size in the bar above it; tap Done (or Back). Its original spot stays reserved, so moving it never
  shuffles your apps. **Reset size & position** puts it back.
- Apps can offer you their widget too (Icon Pack Studio's **Add widget**, say): the
  launcher asks, then adds it under the others.
- **Now playing**: whatever's playing (Spotify, YouTube Music, podcasts...) shows under the
  clock with its art, title and previous / play-pause / next. Tap it to open the app.
  Needs notification access; turn it off on the Clock page.
- The newest notification shows as a small pill under the clock. Tap it to open it.
  Apps with notifications get a dot (both optional, need notification access).
- Swipe up: app drawer. Long-press empty space: a small menu (add a widget, arrange
  home, focus mode, wallpaper, Customize).
- **Gestures** (Home page): pick what **swipe down** and **double-tap** on empty space do:
  nothing, notifications, quick settings, search, lock the phone, open an app of your
  choice, or open Customize. Swipe down opens notifications unless you change it.
- **Landscape and tablets**: turn the phone sideways (**Rotate with the phone** is on
  unless you turn it off in System) and home reflows into the wider screen with the same layout.
  Tablets always rotate. **Fit wallpaper when sideways** (System) shows the whole wallpaper over a
  soft blurred fill instead of Android's zoomed-in middle; it works for wallpapers set from the
  launcher, since Android doesn't share other wallpapers' pictures with apps.

**App drawer: search first**
- The keyboard is already up when the drawer opens (you can turn that off).
- Your most-used apps sit above the search bar as chips, one tap away. They follow the
  time of day: what you open in the morning shows up in the morning.
- As you type, the best match lands right next to the search bar. Matching handles
  prefixes, word starts, initials ("gm" finds Google Maps) and ignores accents. Apps you
  open more often win ties. Press Go to open the top result, or search the web when
  nothing matches.
- **Calculator**: type a sum (`12*4`, `15% * 80`, `(3+4)^2`) and the answer shows right
  by the search bar. Tap it to copy.
- **Contacts** (off unless you turn it on in App drawer & search, which asks for contacts
  permission): people matching your search show under the apps. Tap to open their card,
  or the phone button to dial. Read on your phone only.
- Below that is every app A–Z, with letter headers and an optional letter strip for
  jumping, or **by category** (Social & chat, Work, Music, Games...). Categories come
  from what each app declares, or a guess from its name; move any app from its
  long-press menu. Your folders, "Recently installed" and Customize are at the end.
- **Your own filters**, pinned along the top of the drawer: tap **+**, name it (Daily,
  Work, Kids...), tick its apps and/or take in a whole category. Tap a filter to show only
  those apps, tap again (or **All**) to go back. Long-press one to edit, reorder or delete.
- Work profile apps are included, with a small badge.

**Suggestions** (top of the drawer, while you're not searching)
- **Suggested for home**: the apps you open most that aren't on your home screen yet,
  with how often you use them. Tap one to add it; tap × to stop suggesting it.
- **Unused apps**: how many apps you haven't opened in 30+ days and how much space they
  take. Tap it for the list, with **Uninstall** or **Keep** (drops it off the list) on each.
  System apps, keyboards, other launchers and your phone and SMS apps are
  never on it.
- **Quick picks** (off unless you turn it on in App drawer & search): a row of apps you'll
  likely open next, just above the search bar, optionally leaning toward the time of day.
- Both work best with **Usage access** turned on, which the drawer asks for once. It lets
  the launcher see how you use your whole phone, including the weeks before you installed
  it. Nothing leaves your phone. Without it, home suggestions come from what you open in
  this launcher, and there's no unused list.

**Focus mode**
- Hides the apps you pick as distracting from home, the drawer and suggestions. Turn it
  on for 30 minutes to "until I turn it off" (long-press home, or Customize), or put it on
  a schedule (say 9 to 5 on weekdays).
- A pill under the clock shows it's on and until when; tap it to turn it off.
- Hidden apps still come up in search, behind a 5-second "Open anyway".

**Hidden apps** (long-press an app → Hide) are gone from home, the drawer and search.
They're listed under Notifications & hidden apps; turn on **Lock hidden apps** and that
list asks for your fingerprint, face or screen lock first (the phone's own, so there's no
extra PIN to forget).

**First run**: a short setup the first time the launcher opens: pick a full look (with its
wallpaper if you like), turn on notification and usage access with a line on what each is
for, and make it your home app. Every step can be skipped. Run it again from System →
**Run first-time setup again**.

**Long-press any app**
- Its own shortcuts (e.g. "New message"), when this is your default launcher.
- Add to / remove from home, arrange home, rename, add to folder, category, hide during
  focus, hide, app info, uninstall.

**Arrange home**: drag your home apps and folders into order (from the handle, or
long-press a row), or remove them.

**Folders** are pop-up lists. Make one from an app's long-press menu ("Add to folder").
On the home screen a folder shows as a little grid of its first four icons.

## Customize

Long-press the home screen, or open **Mischief Launcher** from the app drawer. Settings
open on a short menu grouped by the thing you're changing, so related options sit on one
page: **Theme & colors** (presets, your saved themes, accent, second color, drawer
colors), **Wallpaper** (matching wallpapers, rotating photos, choose your own), **Icons**
(color, shape, plate, glow and its strength, size), **Home layout**, **Clock & today**
(font, size, placement, date, alarm, weather, next event), **App drawer & search**,
**Focus mode**, **Notifications & hidden apps**, and **Home app, backup & updates**.
**Find a setting** at the top searches every option by name (or words like "background",
"halo", "alphabet"): tap a result and its page opens, scrolls to it and flashes it. If
it only shows once another option is on, that option flashes instead.

The theme, wallpaper, icons, home and clock pages keep a preview pinned above the list,
drawn on your actual home wallpaper. Android 13+ doesn't let apps read the wallpaper
image without a broad storage permission, so the launcher keeps a small copy of each
home wallpaper it sets (drawn or rotating) and uses it while it's still the one on your
phone. For a wallpaper set some other way, the preview uses that wallpaper's colors
instead. It never scrolls away: your real home screen in miniature,
laid out at full size and shrunk, beside a few icons at the exact size home draws them
("48 dp on your home · shrunk from 64 so all 7 fit").

- **Put on** chips choose what tapping a look changes: **Colors**, **Icons & sizes**,
  **Clock**, **Layout** and **Wallpaper**. Borrow just a theme's colors, say. Everything a
  look changes can be undone from the snackbar that pops up.
- **Full looks**: Minimal, Bold, Thumb, Zen and Neon each set the whole home screen:
  layout and where the apps sit, icon and clock size, clock font and spot, colors, and
  a matching wallpaper (when Wallpaper is on). Sizes are worked out for your screen's
  width, so a look fits the same on a small phone and a big one.
- **Color themes**: 25 one-tap presets that set two colors, icon look and clock font together:
  Ember, Carnival, Neon, Midnight, Mono, Crimson, Abyss, Synthwave, Phantom, Toxic,
  Sunset, Gilded, Frost, Sakura, Aurora, Vaporwave, Noir, Inferno, Matrix, Royal,
  Deep Sea, Blood Moon, White (white plates, dark glyphs), Black, and Wallpaper (takes its accent from your wallpaper). The second
  color goes into the matching wallpapers, the letter bubble, the arc's scroll marker and
  the previews. Pick it yourself under **Second color** (Auto, any accent, white, silver,
  black or two deep tones).
- **Your themes**: set things how you like, then **Save this look** and name it. Tap a
  saved theme to put it back on; once you change something, **Save changes** or **Save
  as new** appear. Long-press one to rename, save the current look into it, or delete it.
  A theme keeps the whole look (colors, icons and sizes, clock, layout); the Put on chips
  choose which parts come back.
- **Share a look**: **Share this look** (or Share on a saved theme) sends a short
  `mischief-theme:` code. Someone else copies it and taps **Paste a theme code** to put
  it on or keep it. The code holds only the look, never your apps or anything personal.
- **Icon packs**: on the Icons page, pick any installed icon pack made for Nova, ADW,
  Lawnchair and the like. Apps the pack doesn't cover keep their own icon. Choose
  **Original** icon color to see the pack's colors.
- **Icon plate**: glass (see-through), white or black, under the icon shape.
- **Wallpapers to match**: 16 wallpapers the launcher draws itself in your theme's
  colors, five made for each layout (listed first for the one you use):
  - Arc: Orbit, Sunburst, Vinyl, Eclipse, Nebula (all centered on the arc's corner)
  - Row: Horizon, Skyline, Aurora, Tide, Dunes (the horizon sits just past the row)
  - Column: Pillar, Prism, Curtain, Rain, Grid (light falls away from the column)
  - Halo, for anything.
  Each follows your left / center / right and top / bottom choice and where the clock
  is (the moon goes across from the apps, the spotlight lands on the clock), and the
  previews show where your icons will sit. Tap one and pick home screen, lock screen or
  both (home only to start with). Also in the home menu under **Wallpaper**, next to **Choose your own**.
- **Rotate wallpaper**: a random photo from a gallery album, changing on its own every
  hour, 3/6/12 hours, day, 3 days, week, month, or any number of hours or days you set.
  Every photo gets a turn before any repeats, and photos you add to the album later join
  in. Make an album called "Mischief Background Rotation" in your gallery app, then pick
  its folder (usually under Pictures or DCIM) in Android's folder picker; the launcher
  needs no photo permission for this. Or choose **Photos I pick** to hand-pick photos
  through Android's photo picker, which also shows Google Photos (Google no longer lets
  other apps follow a Google Photos album live, so picked photos are a fixed set you can
  add to). Photos are cropped to fill the screen. **Rotates on**: home screen, lock
  screen, or both, with **Same photo on both** ticked or a different photo on each (home
  only to start with). Changes come from an inexact alarm, plus a check whenever you
  return home. Setting a drawn wallpaper on a screen stops rotation on that screen.
- **Accent color**: 13 swatches, gray and black included (with black, buttons and switches use a dark gray so they stay visible; icons and wallpapers use true black), or "From wallpaper". Tints the search button, arc,
  notification dots, letter strip and settings.
- **Icons**: color (monochrome, accent tint, original), shape (bare, circle, squircle,
  outline), and an optional glow in the accent color with a **Glow strength** slider
  (20%–200%).
- **Icon size** (on the Icons page): says how many icons fit in one
  row or column at that size, what size your home apps actually show at, and offers
  **sizes that fit cleanly** for your apps and for one or two more.
- **Search**: how see-through the home search button and the drawer's search bar are,
  from clear to solid, and whether the home search button starts typing or just opens
  the drawer.
- **Clock**: where it goes (top, middle, bottom, away from the apps, or inside the arc), 6 bundled fonts plus 2 system ones, size, left / center / right, stacked
  (hours over minutes) or inline, 12/24-hour, and date / battery / alarm lines. The alarm
  shows AM/PM, the weekday if it isn't today, and which app set it if not your clock app
  (that part can be turned off). Choose how early it appears (1, 3, 8, 12 hours before, or
  within a day) and, under **Alarms from**, untick apps whose alarms you don't want shown.
- **Weather & today**: weather on or off, the place, units, next event, screen time.
- **Home layout**: arc, column or row, and where it goes. Tap a spot on the little phone
  (any of 9 for a column or row, a corner for the arc). Arc size and arc line, search
  button, arrange home, and what swipe down and double-tap do.
- **Widgets**: add or remove home-screen widgets (size, move and reorder them by
  long-pressing one on home).
- **App drawer**: A–Z or by category, keyboard on open, letter strip and its letter size,
  and text size. **App drawer colors** (on Theme & colors): keep the main theme or give
  the drawer its own accent, background color and strength. Sliding along the letter strip swells the letters under
  your finger, with a bubble that follows it and a tick on each letter.
- **Suggestions**: on or off, time of day, usage access, and bringing back apps you
  dismissed or kept.
- **Focus mode**: on now, distracting apps, and a schedule of as many times as you like:
  different hours on different days, two stretches in one day, or an overnight bedtime.
- **Home app**: **Switch home app** opens Android's home app picker, to go back to
  your previous launcher or your phone's own.
- **Notifications** and **hidden apps**.
- **Backup**: save your whole setup (home, folders, renames, settings) to a file, and
  restore it on a new phone or after a reinstall. Widgets aren't included: they belong to
  the phone.
- **Crash report**: appears only after the launcher has crashed. It holds the error and
  your phone model, stays on the phone, and can be shared from there so the cause can be
  found instead of guessed.
- **Updates**: shows your version, checks for a newer one and installs it in place.

Monochrome and accent-tint use each app's themed (Material You) icon where the app has
one, and a greyscale version of its normal icon where it doesn't.

## Install it on your phone

### Option A: download the APK from GitHub (no tools needed)

Every push that changes `launcher/` builds an APK on GitHub Actions.

1. On GitHub, open the repo's **Actions** tab, then the latest **launcher** run.
2. Under **Artifacts**, download `mischief-launcher-apk` and unzip it.
3. Copy the `.apk` to your phone and open it. Allow "install unknown apps" when asked.
4. Open **Mischief Launcher** from your current app drawer, tap **Set as default**.
   Or **Try it first** to look around without switching.

**If Google Play Protect says "Harmful app blocked"**: that's its scanner guessing about
an app that isn't from the Play Store. A home screen app that can see your other apps,
read usage, turn the screen off through Accessibility and install its own updates looks a
lot like apps it distrusts, even though everything here stays on the phone. Tap **Install
anyway** (it may be under "More details"). The launcher keeps its permissions to the ones
its features need, asks for the risky ones only when you turn that feature on, and reads
wallpaper photos through Android's own folder and photo pickers instead of a photo
permission.

### Option B: build it yourself

Open the `launcher/` folder in Android Studio and press Run, or from a terminal with the
Android SDK installed:

```sh
cd launcher
./gradlew assembleRelease      # APK in app/build/outputs/apk/release/
./gradlew installDebug         # straight onto a phone connected over USB
./gradlew testDebugUnitTest    # unit tests
```

### Updating

Once it's installed, the launcher updates itself: when a newer build is out, a card at
the top of the drawer (and in Customize → Updates) offers **Install**. The first time,
Android asks you to allow installs from Mischief Launcher.

This needs the signing secrets below. With them in place, every push to the repo
publishes a GitHub release named `launcher-<number>` with the signed APK, and that's what
the launcher checks. The repo is public, so those APKs are public too.

### Usage, notification or accessibility access on Android 13+

Android blocks "restricted settings" (usage access, notification access, accessibility)
for apps installed from an APK file. If a switch is greyed out or you get "App was denied
access": open **Settings → Apps → Mischief Launcher**, tap the **⋮** menu, choose **Allow
restricted settings**, then try again. On Samsung, if that option isn't there, check that
**Auto Blocker** (Settings → Security and privacy) isn't on.

### Lock the phone from a gesture

Turning the screen off without making you type your PIN next time needs an accessibility
service. Set **Double-tap** (or Swipe down) to **Lock the phone** on the Home page, then **Mischief Launcher:
double-tap to lock** under Accessibility → Installed apps. That service listens to
nothing and reads nothing on screen; it only locks the phone. Needs Android 9+.

### Going back to your old launcher

In Customize, tap **Switch home app** and pick your previous launcher (or your phone's own).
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
    IconLoader.kt              icon loading, themed monochrome icons, icon packs, cache
    IconPacks.kt               finding icon packs and reading their appfilter.xml
    HomeSections.kt            the spots a row uses, sharing apps between them, and where
                               the clock goes around them (unit tested)
    LookParts.kt               the parts of a look (colors, icons, clock, layout),
                               theme share codes (unit tested)
    Calculator.kt              sums typed into search (unit tested)
    ContactSearch.kt           contacts matching a search, with permission
    CrashLog.kt                saves the last crash for Settings → System
    UsageRepository.kt         phone-wide app usage (with usage access), app sizes,
                               screen time today
    WeatherRepository.kt       Open-Meteo weather and city search, cached
    DailySummary.kt            next calendar event and screen time (unit tested)
    WidgetSlot.kt              the home-screen widgets: host, binding, setup, order, places
    WidgetFrame.kt             a widget's size and position, kept on screen (unit tested)
    Categories.kt              drawer categories (unit tested)
    Focus.kt                   focus mode rules and schedule (unit tested)
    IconFit.kt                 icon sizes that fit a row or column (unit tested)
    WallpaperArt.kt            wallpaper styles, which suit which layout, two-tone colors
    WallpaperRotation.kt       rotating wallpaper: albums, shuffle, schedule, cropping
                               (unit tested)
    LauncherPrefs.kt           everything you set up (favorites, folders, settings,
                               launch history), saved as JSON
  notifications/               notification listener and what it publishes to the UI;
                               NowPlaying.kt follows the playing media session
  update/                      in-app updater: GitHub releases, download, install
  lock/LockService.kt          the accessibility service behind double-tap to lock
  ui/
    LauncherScreen.kt          home + drawer pager, menus and dialogs wiring
    HomeScreen.kt              clock (and where it goes), notification pill, swipe-down, search button
    HomePreview.kt             the home screen in miniature, for the settings preview
    ThumbArc.kt                the arc: layout in any corner, spin / fling / snap, arc line, clock inside
    IconStrip.kt               the column / row layouts and the shared icon button
    DrawerScreen.kt            suggestions, search bar, A–Z list
    DrawerTags.kt              your own drawer filters: the chip row and the editor
    AlphabetScroller.kt        the letter strip
    Components.kt              app icons (colors, shapes, glow), rows, folders
    Sheets.kt                  long-press menus, folder pop-ups, dialogs
    WidgetUi.kt                the widgets on home, widget picker, widget and home menus
    NowPlayingUi.kt            the now-playing card
    Onboarding.kt              the first-run setup
    FocusUi.kt                 focus pill, focus sheets, "Open anyway", category picker
    ArrangeHome.kt             drag to reorder the home screen
    Search.kt                  search ranking (unit tested)
    Insights.kt                home suggestions, unused apps, time-of-day chips
                               (unit tested)
    InsightsUi.kt              the suggestion cards and the unused apps sheet
    Theme.kt                   accent colors, wallpaper accent, clock fonts, theme presets
    Wallpapers.kt              drawing the matching wallpapers, gallery, setting them
    settings/                  the Customize screen
  util/LauncherActions.kt      launching apps, shortcuts, system intents
  util/DeviceAuth.kt           fingerprint / face / screen-lock check for hidden apps
app/src/main/res/font/         bundled clock fonts (licenses in licenses/fonts/)
```

**Adding a theme preset**: add a `ThemePreset` to `ThemePresets` (colors) or `FullLooks`
(whole home screen) in `ui/Theme.kt`. A new look setting must also be added to its part in
`data/LookParts.kt`, so presets, saved themes and share codes carry it.

**Adding a wallpaper**: add a value to `WallpaperStyle` in `data/WallpaperArt.kt` and draw
it in `drawWallpaper` in `ui/Wallpapers.kt`, using the palette and keeping it dark where
the apps sit.

**Adding a clock font**: drop the `.ttf` in `res/font/` (lowercase name), add a value to
`ClockFont` in `LauncherPrefs.kt`, and give it a `label` and `family` in `Theme.kt`. Put its
license in `licenses/fonts/`.

## Ideas for what to build next

Roughly easiest first:

- **Gestures**: swipe left/right on home to open chosen apps, or swipe an arc icon to
  dismiss its notification.
- **Labels in column / row**: optional app names next to the icons.
- **Steps or weather details** in the summary line (Health Connect, hourly forecast).
- **Two arcs**: a smaller inner ring for a second set of apps.
- **Icon pack masks**: draw uncovered apps on the pack's own back plate (`iconback`).
- **Widgets on their own page**, swipe right from home.
