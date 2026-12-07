# XCL Mod Loader — Android port development project

Based on the uploaded X-Change Life Mod Loader 2.7.2 source archive. The original desktop source is included under `upstream-v2.7.2/` for reference; it has not been compiled into this Android app.

## Implemented in this Android prototype
- Native Android launcher and Jetpack Compose touchscreen UI.
- Android Storage Access Framework permission-based game-folder selection.
- Mod ZIP selection and archive inspection.
- ZIP extraction into `Mods/<archive-name>/` under the selected folder.
- ZIP path traversal and duplicate-entry checks; partial install folder is deleted on failure.
- List and remove extracted mod folders.

## Not yet ported from the original desktop loader
The original loader's database-backed mod model and refresh pipeline are not connected to this prototype. Enable/disable state, load order and dependency validation, profiles, full metadata compatibility checker, Twee/HTML comparison, CSV/JSON database exports, update checker and embedded server are not implemented. A folder being extracted under `Mods/` does not by itself guarantee the game recognizes it. Test with a backup and a known compatible mod before using it on a real save/game installation.

## Build
Open this folder in Android Studio (JDK 17; Android SDK Platform 35). Sync Gradle, then Build > Build Bundle(s) / APK(s) > Build APK(s). Or run `./gradlew assembleDebug` in an environment with Android SDK configured. This workspace did not have the Android SDK/JDK available, so no APK has been built or tested here.

Application ID: `life.xchange.modloader`

## Build APK in GitHub Actions (no local Android SDK required)
1. Create a new GitHub repository from your phone.
2. Upload the contents of this project folder to the repository (including the hidden `.github` folder).
3. Open the repository's **Actions** tab and run **Build Android APK** (or push to `main`).
4. When the workflow succeeds, open its run, scroll to **Artifacts**, and download `xcl-mod-loader-debug-apk`.
5. Extract the artifact ZIP and install `app-debug.apk` on Android. You may need to allow installs from your browser/files app.

This workflow is only a build route for the current development scaffold. It does not turn the unported desktop features into Android features.
