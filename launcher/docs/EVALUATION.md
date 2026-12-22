# Mischief Launcher: pre-launch review

December 2026, at version 0.3.78. This replaces the review done at 0.3.64. It covers the code,
manifest, build and release setup, plus rendered screens and unit tests. **Nothing here was
tested on a phone**; section 4 lists what only a phone can show.

## 1. Where it stands

The features are there. Almost everything the last review called missing has been built: icon
packs, now playing, first-run setup, gesture choices, a lock on hidden apps, contacts and sums
in search, landscape and tablets, several widgets, full-look presets with undo, and theme codes.

What's left is mostly about other people using it: how it's released, a license and privacy
page, more kinds of phones, accessibility and translations.

| Audience | Ready? |
|---|---|
| You | Yes |
| A few friends, by APK | Nearly: do section 3a |
| A public release on GitHub | Not yet: 3a, 3b and section 4 |
| Google Play | Not yet: all of the above and 3c |

## 2. Fixed in this review

**Row layout**
- A row with more apps than fit was cut off short of the screen's edges. It now scrolls edge to
  edge, fades icons as they leave, and rests on whole icons.
- The position picker takes several spots for a row (say, the whole bottom plus the center),
  with a count for each section.

**Bugs**
- The in-app updater was handing out the debug build: larger, slower and open to debugging
  tools. It now gets the release build, and lint runs before each release.
- If the saved setup couldn't be read, it was silently replaced. A copy is now kept.
- A bad theme code or edited backup could set sizes that broke home. Values are now limited.
- Theme codes carried the sender's icon pack, which others may not have.
- An app update with a new icon, or an updated or reinstalled icon pack, didn't show until
  the launcher restarted.
- With an icon pack, two apps from the same package could swap icons.
- If no photo could be opened, wallpaper rotation tried again every minute.
- A wallpaper set while the phone was sideways was cut to the sideways shape.
- Updates: tapping Install twice could start two downloads, and a failed check stopped further
  checks for 6 hours. Downloads are now checked for size, app and version before installing.
- Google backup included widget ids and a wallpaper copy that mean nothing on a new phone. Now
  it only holds the setup.
- Pressing Home didn't close the wallpaper sheet.
- Moving a slider saved the whole setup on every step, on the main thread.
- Sideways, the camera cutout could cover home icons and the drawer's letters.
- TalkBack now names the position picker's spots and the color swatches.

## 3. What's left before launch

### 3a. Before sharing with anyone

1. **Separate your test builds from releases.** Every push to a `claude/**` branch becomes the
   newest release, so everyone who installs the app gets work in progress. Publish only from
   `main` or from a tag.
2. **Add a LICENSE.** The repo is public without one, so legally nobody else may use the code.
   MIT or Apache-2.0 for "do what you like", GPL-3.0 to keep changes open.
3. **Write a privacy page.** The launcher can read notifications, usage, calendar, contacts and
   rough location. It's a strong story, since nearly all of it stays on the phone: weather
   sends a place to Open-Meteo, and the updater asks GitHub. (`docs/PRIVACY.md` at the top of the
   repo belongs to another project.)
4. **Back up the signing key** in two places. Without it, nobody can update.

### 3b. Before a public release

1. **Its own repo.** It shares one with another project. The version number is the commit
   count, so set it by hand first: a lower number after the move would block every update.
2. **Android developer verification.** Since September 30, 2026, apps in Brazil, Indonesia,
   Singapore and Thailand must come from a verified developer to install normally on certified
   phones. The rest of the world follows in 2027. Register the package name and key.
3. **Screen tests in the repo.** The tests that render each layout live outside it, so CI can't
   catch a crash like the widget picker's.
4. **Accessibility.** App names are read twice in lists. Some targets are under 48dp:
   widget handles, the ✕ on suggestions, swatches, the letter strip. Text set in code should be
   tried at the largest font size.
5. **Translations.** Nearly all text is in the Kotlin code; `strings.xml` has 3 strings.
6. **First-run "Pick a look"** replaces the wallpaper on each tap, with no way back. Start with
   that switch off, or only apply it on Next.
7. **Help.** An FAQ (Play Protect, restricted settings, going back to the old launcher) and a
   "send crash report" button that opens a filled-in GitHub issue.

### 3c. Only for Google Play

- Target Android 16 (API 36); it's 35 now. Required for new apps since August 31, 2026.
- A Play build without the updater and `REQUEST_INSTALL_PACKAGES`.
- The Data safety form, and disclosures for accessibility, usage, notifications, contacts and
  calendar.
- For a new personal account, a closed test before going public. Check the current rule.

### 3d. Smaller, any time

- The clock recalculates screen time and the next event every minute, even when home is hidden.
- If the phone's screen lock is removed, hidden apps show without a check.
- An arc still takes a single corner; only rows can use several spots.

## 4. Try on a real phone

- Row: swipe with 10+ apps, several spots with a widget, and rotating.
- Updating from inside the app to this version, and the setup surviving it.
- "Add widget" from another app, the hidden-apps lock, contacts search.
- A Samsung, a Pixel, and a Xiaomi or OnePlus; Android 8 and the newest.
- 300+ apps, a work profile, the largest font, a small screen, and right-to-left languages.
