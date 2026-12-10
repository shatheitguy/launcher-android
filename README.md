# Home — an iOS-style launcher for Android

A home-screen app with an iOS-inspired look: icon pages and a liquid-glass dock, an App Library,
search, folders, edit mode with drag-and-drop, notification badges, widgets and built-in
wallpapers. Original code and artwork; app icons come from your installed apps.

**Download:** the latest APK is on the [Releases](https://github.com/shatheitguy/launcher-android/releases/latest) page.

## Features
- Pages of apps with a dock (4 on phones, 6 on tablets); swipe past the last page for the App Library
- App Library: automatic groups, Suggestions, Recently Added, search and an A–Z list
- Swipe down (or tap the Search pill) to search apps or the web
- Touch and hold: quick actions (app shortcuts when Home is your default), App Info, Remove/Delete
- Edit mode: wobbling icons, drag to rearrange, drop one app on another to make a folder, move across pages and into the dock
- Icons stay where you drop them, gaps included (like iOS 18 and later); dropping on an icon only pushes icons up to the next gap
- Fresh Home Screen starts iOS-style: everyday apps as icons, the rest in category folders
- Home's own widgets: Weather (Open-Meteo, after you allow location), Calendar, Clock and Batteries; plus any Android widget (Small / Medium / Large)
- Original iOS-style icons for generically named apps (Phone, Clock, Camera…); branded apps keep their own logos; third-party icon packs supported
- Notification badges (after allowing notification access)
- Survives rotation and process death: the layout is saved to disk on every change

## Build
```
./gradlew :app:testDebugUnitTest :app:assembleRelease
```
Requires JDK 17 and the Android SDK (compileSdk 34). Release signing uses `keystore.properties`
(git-ignored) or `LAUNCHER_KEYSTORE*` environment variables, and falls back to the debug key.

## Make it your home app
Open Home and tap **Choose…** on the banner (or Settings → Apps → Default apps → Home app).
Android asks you to pick; nothing changes until you do.

Requires Android 8.0+.

## Credits
Text is set in [Inter](https://rsms.me/inter/) by Rasmus Andersson, under the SIL Open Font
License 1.1 (`app/src/main/assets/licenses/Inter-OFL.txt`). Not affiliated with Apple; no Apple
artwork, icons or fonts are used.
