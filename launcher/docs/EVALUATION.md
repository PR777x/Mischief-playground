# Mischief Launcher: feature and release-readiness review

December 2026, at version 0.3.64. I reviewed the code (about 11,900 lines of Kotlin, 11 test
files), the manifest, the build and the release setup. Nothing here was tested on a phone.

## Where it stands

For one person it's already a full launcher:
- **Home**: arc, column and row layouts that fit or scroll, a clock you can place, notification
  peek, focus pill, one widget you can move and resize, and a search button.
- **Drawer**: A–Z with the letter strip, categories with custom filter tags, insights,
  suggestions, and hiding or uninstalling apps.
- **Look**: 25 presets, saved themes of your own, the drawer's own theme, icon color, shape,
  plate and glow, eight clock fonts, and 16 drawn wallpapers.
- **Wallpaper rotation**: from a folder or picked photos, separately for home and lock screen.
- **Focus**: a schedule plus focus mode.
- **Today**: weather, next event, screen time and alarm.
- **Settings**: a "find a setting" search.
- **Upkeep**: backup and restore, an in-app updater, a crash report, and signed CI builds.

What's missing falls into two groups. Some features people expect when they switch launchers
aren't there yet. And some work is needed before strangers can install and trust it.

---

## 1. Presets: turn them into whole looks

Today a preset sets only colors, font, icon color, shape, plate and glow (see
`ui/Theme.kt` → `ThemePresets`). Your idea is right: a preset should be able to carry the
whole look. Suggested fields:

| Add to a preset | Why |
|---|---|
| Icon size, plus shrink-to-fit | "Minimal" means small icons, "Bold" means big ones |
| Clock size, font, placement, alignment, stacked | The clock is the face of the home screen |
| Layout (arc, column, row) and position | "Thumb arc" and "Clean column" are looks in themselves |
| Search button on or off, and its opacity | Part of how clean the screen looks |
| Matching drawn wallpaper (style + palette) | A preset that also sets the background feels finished |
| Drawer theme and dim | So the drawer matches |

To make that work for other people:
- **Apply only parts of a preset.** When you tap a preset, show checkboxes for "Colors",
  "Icons & sizes", "Clock", "Layout" and "Wallpaper". Someone who has set up their layout
  can then borrow just the colors. Remember the choice.
- **Size presets that work on any screen.** Store icon and clock size relative to screen
  width, or snap them to the slider's slot marks, so a preset looks the same on a small phone
  and a large one.
- **A few full looks to start**: Minimal (small icons, thin clock, no glow), Bold (big
  icons, stacked big clock), Thumb (arc, clock inside it), Zen (column, focus defaults),
  Neon (glow on, dark wallpaper).
- **Share a theme** as a short text code or a file (the backup code already writes this
  JSON), so people can trade looks. Later, a gallery page in the README.
- **Undo after applying a preset**: a snackbar that puts back the previous look in one tap.
  This matters more once presets change sizes and layout.

Effort: small to medium. `withLookOf` / `sameLookAs` and saved themes already handle most
of the plumbing. Mostly it's choosing which fields belong to each part.

## 2. Features people expect from a launcher

Ranked by how often people ask for them in launcher reviews and forums, and how hard each
is here.

| Feature | Status | Notes | Effort |
|---|---|---|---|
| **Icon packs** (the common ADW/Nova format) | Missing | The most-asked-for launcher feature. Read `appfilter.xml` from installed packs and offer them under Icons. | Medium |
| **Now playing / media controls** on home | Missing | Notification access is already granted, so `MediaSessionManager` can show the playing track with play/pause/skip (Niagara does this). | Small–medium |
| **First-run setup** | Missing | A 3–4 step walk-through: set as home, pick a layout or preset, then notification and usage access, each explained. Right now a new user lands on an empty home with a hint line. | Medium |
| **Gesture choices** | Partial | Swipe down and double-tap are fixed. Let people pick an action for swipe down, swipe up, double-tap and two-finger swipe (notifications, search, lock, open an app, nothing). | Small–medium |
| **Hidden apps behind a lock** | Partial | Hidden apps exist. Add an optional fingerprint/PIN to see them (`BiometricPrompt`). | Small |
| **Richer search** | Missing | Search finds apps and hands off to the web. Add contacts, a calculator, unit conversion and Android Settings pages to drawer search. | Medium |
| **Landscape, tablets, foldables** | Missing | Nothing handles wide screens. At minimum, test landscape and keep the arc and strip usable. | Medium |
| **More than one widget / a widget page** | Missing | Already listed under "not yet" in the README. A swipe-right page of stacked widgets is the common pattern. | Medium–large |
| **App shortcuts and notification dots** | Present | Already there. Make sure long-press shortcuts handle pinned shortcuts too. | — |
| **Material You colors** | Present | "Accent from wallpaper" covers it. | — |
| **Themed (monochrome) icons** from Android 13 | Present | `IconLoader` already uses the monochrome layer when an app has one. | — |

The ones I'd do first:
1. Now playing.
2. First-run setup.
3. Icon packs.
4. Preset scopes from section 1.

Between them they cover what people try in the first five minutes.

## 3. Making it ready for other people

### 3a. Pick how people will get it

This decides several of the items below.

| Route | What it needs | Trade-off |
|---|---|---|
| **GitHub Releases** (what you do now), optionally with [Obtainium](https://github.com/ImranR98/Obtainium) for updates | Public repo (already), a license, release notes | Easiest, and the in-app updater keeps working. Play Protect still warns, and see Android developer verification below. |
| **F-Droid** | An open-source license, building from source, and the self-updater switched off in F-Droid builds | Trusted by the audience that tries launchers, but slow to review. |
| **Google Play** | All of the Play items in 3b | Biggest reach and no install warnings, but it's the most work, and the self-updater has to go. |

**Android developer verification.** Google announced that apps installed outside Play on
certified Android phones must come from a verified developer. It began in a few countries in
2026 and is meant to go worldwide from 2027. Before you share APKs widely, check the current
rules and register your package name and signing key. Otherwise other people's phones may
refuse the install, whichever of the three routes you choose.

### 3b. Google Play requirements, if you go there

- **Remove the self-updater** from Play builds. Play doesn't allow apps to update
  themselves outside Play, and `REQUEST_INSTALL_PACKAGES` is only for apps whose core
  purpose needs it. Make the updater a build flavor: `github` keeps it, `play` drops the
  permission and the code.
- **Raise targetSdk to 36.** It's 35 now, and Play requires targeting a recent Android
  version for new apps and updates.
- **Privacy policy**, hosted at a public URL, plus the **Data safety** form. You read
  location (weather), calendar, usage stats and notifications. Nearly all of that stays on
  the phone; say so plainly. Coordinates go to Open-Meteo, and the update check goes to
  GitHub.
- **Accessibility service declaration** for double-tap to lock: a prominent in-app
  disclosure before sending people to Accessibility settings, and the Play Console form.
  Many launchers do this, but reviews are strict.
- **Usage access** and **notification listener**: explain each in the app before asking.
  The usage page already does some of this.
- **New personal developer accounts** have had to run a closed test with a group of testers
  (12 when last changed) for 14 days before going public. Check the current rule.
- **Store listing**: icon, feature graphic, screenshots (the `docs/` renders are a good
  start), and a short description.

### 3c. Things to fix whichever route you pick

- **Remove the Niagara mentions.** "Go back to Niagara or your phone's own launcher" in
  Settings → System, and a code comment in `LauncherActions.kt`. Other people may not use
  Niagara, and naming another product in the UI is best avoided.
- **Add a LICENSE.** The repo is public with no license, so legally nobody else may use or
  build on it. MIT or Apache-2.0 if you want it open; GPL-3.0 if you want changes to stay
  open. Font licenses are already kept in `licenses/fonts`.
- **Give the launcher its own repo.** It currently shares `Mischief-playground` with other
  projects, the default branch is an old `claude/...` branch, and releases are tagged
  `launcher-N`. A dedicated repo with `main`, a README up front, issues and a CHANGELOG
  reads as a real project.
- **Keep version codes increasing.** The versionCode is the git commit count. Squashing
  history or moving to a new repo would reset it, and phones would refuse the update. Set
  the version explicitly, or start from an offset that is higher than the current count.
- **Back up the signing key** in two places. If it's lost, nobody can update over the
  installed app, ever. (The README says this; it's worth repeating.)
- **Translations.** Almost every piece of text is written straight into the Kotlin code;
  `strings.xml` holds 3 strings. To translate it, the text has to move into string
  resources. Also check right-to-left languages (the arc and the letter strip).
- **Accessibility.**
  - TalkBack labels on every icon. 13 images have no description: decorative ones are
    fine, but icon buttons and app icons need their names.
  - Test with large font and display size.
  - Keep touch targets at 48dp or more (the letter strip and corner dots are small).
- **Device coverage.** Try at least:
  - Phones: a Pixel, a Samsung (One UI), and a Xiaomi or OnePlus.
  - Android versions: 8 and the newest.
  - Hard cases: a small screen, 300+ apps, a work profile, dual apps or Secure Folder, and
    a phone with no Google services.

  The widget-picker crash came from exactly this kind of difference between phones.
- **Crash reports from other people.** The local crash report works for you. For testers,
  consider an opt-in "send crash report" that opens an email or a GitHub issue with the text
  filled in. That keeps the no-tracking promise, with no analytics library.
- **Tests that catch regressions.** The screen tests I've been running (Robolectric +
  Roborazzi) live in a scratch folder, not in the repo. Moving them in would let CI catch
  crashes like the widget picker one, and broken settings pages, before a release.
- **Help and support.**
  - A short FAQ: the Play Protect warning, Android 13+ "restricted settings" for sideloaded
    apps, and how to switch back to your old launcher.
  - Issue templates for bugs (they could ask for the crash report text).
  - A one-line privacy statement in the app.
- **Performance check** with many apps: cold start time, drawer scroll smoothness and
  memory. A baseline profile (an androidx tool) makes the first launch noticeably faster.

## Suggested order

1. **Now, small:** remove the Niagara text, add a LICENSE, add preset scopes and full-look
   presets with icon and clock sizes, and add undo after applying a preset.
2. **Before sharing with friends:** first-run setup, now playing, gesture choices, an opt-in
   crash report, an FAQ, and real screen tests in CI.
3. **Before a public release:** a dedicated repo, developer verification, translations
   ready, a TalkBack pass, landscape, and device testing.
4. **If you go to Play:** the `play` flavor without the updater, targetSdk 36, privacy
   policy, Data safety, the accessibility disclosure, and the closed test.
5. **Then:** icon packs, a widget page, richer search, and a theme gallery.
