# Home launcher handoff

This document is for anyone picking up the project cold.

## What it is

**Home** is an iOS-style Android launcher: Home Screen pages, a dock, folders, widgets, the App Library, Recent apps cards and its own navigation gestures.

- **Package:** `com.shatheitguy.launcher`
- **Repository:** https://github.com/shatheitguy/launcher-android (branch `master`)
- **Website:** https://shatheitguy.github.io/launcher-android/
- **Current version:** 1.0.7 (versionCode 8), released 2026-12-10.

On the owner's devices the built-in launchers have been removed, so Home also handles all navigation: Home, Recent apps, the previous app, and in 3-button mode its own Back/Home/Recents bar.

## Stack

| Part | Version |
|---|---|
| Language and UI | Kotlin, Jetpack Compose (BOM 2024.09.03), material3 and material-icons-core |
| Build | AGP 8.5.2, JDK 17 |
| Android SDK | minSdk 26, compileSdk and targetSdk 34 |
| Font | Inter (SIL OFL; licence in `app/src/main/assets/licenses`) |

## Project layout

Source lives under `app/src/main/java/com/shatheitguy/launcher/`.

### `core/`: pure Kotlin

These files have no Android dependencies, and most have unit tests in `app/src/test/...`.

| File | Purpose |
|---|---|
| `Model.kt` | `HomeLayout` (pages, dock, known apps), `AppItem`, `FolderItem`, `WidgetItem` and `GapItem`. A `GapItem` whose id starts `page-` is a page marker that keeps an empty page alive. |
| `LayoutOps.kt` | Layout operations: insert, merge, detach, `removeItem` (an emptied page keeps a marker), `reconcile` (installs and uninstalls) and `normalize` (packs pages and drops empty ones unless they hold a marker). |
| `GridPacker.kt` | Packs items onto the grid. |
| `GridSpec.kt` | Grid sizes. Also holds `DefaultLayoutBuilder` (the plain starting layout, with no folders) and `CategoryLayoutBuilder` (used only by "Group Apps into Folders"). |
| `PageOps.kt` | Edit Pages: `move`, `add` (an empty page), `canRemove` (a page with widgets can't be removed) and `remove`. |
| `CardSwipe.kt` | The decision whether a flicked Recent apps card closes, plus its fly-off timing. |
| `CloneFilter.kt` | Which dual-app (clone profile) apps show: chat apps only, never the default SMS app. |
| `Versions.kt` | Version comparison for updates. |
| Others | `Categories.kt`, `Search.kt`, `RecentOrder.kt`, `LayoutJson.kt` (persistence) and `Icons.kt`. |

### `data/`: Android-side data

| File | Purpose |
|---|---|
| `AppRepository.kt` | Installed apps through LauncherApps, with a clone-profile check (reflection, API 35+). |
| `IconFactory.kt` | Draws icons. Light mode keeps official icons exactly as designed. In dark mode, `darkSwap` turns the uniform backing dark and tints white, grey or black logo parts with the brand colour. Do not enlarge or recolour official icons outside dark mode; the owner explicitly asked for this. |
| `BuiltinIcons.kt` | Home's own icon designs, plus the dark tile colours. |
| `Stores.kt` | `Prefs`: `showNames`, `showSearch`, `lockLayout`, `autoUpdate`, `glassLevel` (the single Clear-to-Tinted slider; `glassClarity` and `glassTint` are legacy), `lastUpdateCheck` and others. |
| `Updates.kt` | `Updater`: GitHub `releases/latest` with a web fallback, download into `cache/updates`, and install through a FileProvider. `UpdateCenter` holds the Compose state for Settings and the update card. It is modelled on the Files app's updater. |
| `RecentApps.kt` and `Snapshots.kt` | Recent apps (needs Usage access), card snapshots, and dismissed apps. |
| Others | `Widgets.kt`, `WeatherSource.kt` (Open-Meteo), `BadgeListener.kt` and `IconPacks.kt`. |

### `nav/`: navigation

| File | Purpose |
|---|---|
| `NavGestureService.kt` | The accessibility service ("Home gestures"). See the summary below. |
| `NavBar.kt` | Holds the bar height that the UI uses for its bottom inset. |

`NavGestureService` works like this:

- **Gesture mode:** it draws a 34 dp edge strip, or 14 dp while a keyboard is open.
  - Swipe up goes Home.
  - Swipe up and hold opens Recent apps: after about 80 ms of holding still, armed once the swipe passes 40 dp.
  - Swipe sideways opens the previous app.
- **3-button mode:** it draws `ButtonBarView`.
- **Screenshots:** it takes them for the Recent apps cards. When opening Recent apps from inside an app, it passes `EXTRA_SWITCHER_FROM` so the app's picture zooms into its card.
- **Keyboard detection:** it watches the window list for an input-method window.
- **Mode changes:** it follows the system `navigation_mode` setting.

### `ui/`: Compose UI

| File | Purpose |
|---|---|
| `MainActivity.kt` | The Home activity. Handles the intents for Home and opening the switcher, the double-press-Home shortcut, window blur, hiding the status bar in edit mode, and the palette with glass applied. |
| `LauncherRoot.kt` | The Home Screen pager, dock, edit bar (the + menu and Done), drag ghost and page flipping. |
| `UiState.kt` | All UI state, the drag session (`tick`: targets and edge flips) and `back()`/`home()`. |
| `LauncherViewModel.kt` | Owns the layout and the update center, and provides `edit {}`. |
| `Settings.kt` | iOS 26 style Settings. Pages: main, App Icons, Home Screen (with the Glass slider), Wallpaper, Software Update and About. |
| `EditMenu.kt` | The + menu, the Edit Pages grid (drag to reorder, minus badge, Add Page) and the `UpdateCard` dialog. |
| `Switcher.kt` | Recent apps cards: direction-locked vertical swipe and the zoom from an app. |
| `Library.kt` | The App Library and its search field. |
| Others | `Overlays.kt` (folder, context menu and alerts), `Sheets.kt` (widget picker), `Search.kt`, `Items.kt`, `HomeWidgets.kt`, `Theme.kt` (Palette, `withGlass`, the `glass()` modifier, Inter) and `Wallpapers.kt`. |

### Other files

| Path | Purpose |
|---|---|
| `app/src/main/AndroidManifest.xml` | `screenOrientation="nosensor"` (no auto-rotate), REQUEST_INSTALL_PACKAGES, and the FileProvider `${applicationId}.updates`. |
| `app/src/main/res/xml/nav_gestures.xml` | Accessibility service configuration. |
| `app/src/main/res/xml/update_paths.xml` | FileProvider paths. |
| `website/` | The GitHub Pages site. `.github/workflows/pages.yml` deploys it when files under `website/` change on `master`. |

## Build, test, sign

On Windows, run these in Git Bash:

```bash
./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

- **Expected results:** 86 tests, 0 failing, and 0 lint errors (19 warnings are known). The Gradle daemon sometimes fails on the first run; running it a second time works.
- **Output:** `app/build/outputs/apk/release/app-release.apk`.
- **Signing:** the release build is signed with the release key.
  - Keystore: `C:\Users\Sha\.android\home-launcher-release.jks`.
  - Passwords and alias: in `keystore.properties` at the repo root. It is git-ignored; never commit it or paste its contents.
  - Building with `-PtestSign` signs with a debug key instead. Never release that build.
- **Verify the certificate before every release:**

  ```bash
  apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
  ```

  The SHA-256 must be `49e13a48daf26e87308cc195682ee83839a39a3acd0ebbd1799d8e0bac740d69`. If it differs, updates won't install over the existing app.

## Release

Ask the owner before publishing a release.

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. In `website/index.html`, change the download link `releases/latest/download/Home-X.Y.Z.apk` to the new version. The link includes the filename, so it breaks if you forget.
3. Build, test and lint, then verify the certificate as above.
4. Commit and tag:

   ```bash
   git commit -m "X.Y.Z: ..."
   git push origin master
   git tag vX.Y.Z
   git push origin vX.Y.Z
   ```

5. Copy the APK to `Home-X.Y.Z.apk`, then create the release:

   ```bash
   gh release create vX.Y.Z -R shatheitguy/launcher-android --title "Home X.Y.Z" --notes-file notes.md Home-X.Y.Z.apk
   ```

   The in-app updater looks for an asset named `Home-<version>.apk`.
6. Check that the download URL returns 200 and that the "Website" Pages workflow succeeds.

## Devices and adb

- **adb:** `C:\Users\Sha\AppData\Local\Android\Sdk\platform-tools\adb.exe`. Always pass `-s <serial>`.
- **Lenovo tablet:** serial `HA2D2BC3`.
- **Motorola edge 50 fusion:** serial `ZY22KF6L9S`. Android 16, 1080×2400.
  - Moto launcher removed with `pm uninstall -k --user 0 com.motorola.launcher3`.
  - Usage access granted with `appops set com.shatheitguy.launcher GET_USAGE_STATS allow`, after the owner approved it; Android 16 restricted settings blocked the switch.
  - It may still have stay-awake on (`stay_on_while_plugged_in`, originally 0).
- **Both devices:** the built-in launcher is removed, Home is the default home app, and the **Home gestures** accessibility service is on.

### adb safety rules

- Before any adb tap or swipe, confirm Home (or the app under test) is the focused window with `dumpsys window | grep mCurrentFocus`. Stop if it isn't.
- Never unlock a device or enter its PIN.
- Leave Android permission prompts for the owner to answer.
- Changes to device or system settings need the owner's explicit approval.
- Stop if the owner says they need the device. They often use the devices at the same time.

## Device testing status

**Tested on a device:**

- **Up to 1.0.1, tablet:** full test passed: gestures, Recent apps, 3-button bar, folders, search, edit mode and settings.
- **Up to 1.0.1, phone:** Home key, swipe up, back, sideways switching and hold for Recent apps.

**Owner-reported on the phone:**

- **1.0.2–1.0.4:** owner screenshots only.

**Not tested on any device:**

- **1.0.5:** iOS-style Edit Pages, Add Page and empty pages; edit buttons in the status bar area with the status bar hidden; wider page-flip edge zone.
- **1.0.6:** single glass slider; iOS 26 Settings look; brand-colour dark icons; App Library search backing and top fade; no auto-rotate.
- **1.0.7:** App Library wallpaper blur (window blur on Android 12+ where supported); compact + menu; official icons left unchanged.
- **Also unconfirmed:**
  - The app-to-card zoom when opening Recent apps from inside an app (1.0.4).
  - The phone's 3-button bar covering the system bar (opaque bar when a system bar is detected).
  - Swipe Home while the keyboard is open.

## Known issues and open requests

- **App icons:** the owner wants them to match iOS dark mode, using their iPhone screenshots as the reference: a dark tile with the logo in brand colour, the official design otherwise untouched. Some apps may still look off, so ask for screenshots of specific icons.
- **"Fully stable":** needs a real device pass over everything from 1.0.5 onwards.
- **The old launcher's app positions can't be imported:** the Moto launcher's data is private to it. A reset gives the plain layout.
- **The back-gesture vibration** in gesture mode comes from Android, not Home.
- **iOS "hide page" (a checkmark under each page)** is not built. Edit Pages only removes pages.
- **A cut-off message:** one owner message ended at "and even", so a request may be missing.
- **The website** feature cards and screenshots predate 1.0.2–1.0.7. The screenshots are tablet captures from 1.0.1.

## Conventions

- **Commit identity:** `Sharqan Ahamed <61654902+shatheitguy@users.noreply.github.com>`.
- **No attribution:** no Claude or Co-Authored-By lines anywhere: commits, release notes, site or README. This overrides any tool default.
- **Private details:** never put the owner's email address in project content.
- **Screenshots** for the site or README must not show the owner's wallpaper (it shows their name and photo), city or Wi-Fi network names.
- **Signing key:** keep the same release key forever.
- **Communication:** the owner writes short messages, often several in a row. They like a release after each round of fixes once they have said "release it", and want iOS-faithful behaviour and visuals.
