# LauncherZ

LauncherZ is an Android-first Windows PC game library and Amphora runtime manager.

## Current scope
- Import a game directory through Android Storage Access Framework (SAF), copy it into app-private storage and show byte-based progress.
- Detect executable files and register the selected game with the Amphora SDK.
- Install and verify the separately packaged Amphora Android ARM64 runtime.
- Show per-game settings from the Amphora SDK catalog.
- Request game sessions through the Amphora SDK; the launcher does not bundle the runtime in its APK.

## Amphora integration
- SDK source: `https://github.com/suksesjt12-source/amphora`
- Pinned SDK submodule commit: `0f45f6212081d63e6c480f40fafc400167faa22c`
- Runtime build source: `https://github.com/suksesjt12-source/amphora-engine`
- The SDK recipe pins runtime `amphora-wine-11.0-a780ff928603-fex-727948a-gfx-9091a9c0` (SHA-256 `241314b7b54544489ad1edc7a59ba048b8b6dd5d7e317da6c93ae00e81914be9`). The archive includes `/lib/libvulkan_wrapper.so` for non-Turnip Vulkan devices; it is installed separately from the launcher APK.
- The Play action delegates session preparation and launch to `sdk.sessions.launch()`.

## Validation status
GitHub Actions verifies that the Android app compiles. A successful APK build does not prove that every Windows game launches or that the Mali Vulkan wrapper works on every device. Runtime execution and GPU behavior still require on-device testing.

## Build
Open this project in Android Studio or run:

```bash
gradle :app:assembleDebug
```

GitHub Actions builds a debug APK on pushes and pull requests.

## Requirements
- Android 8.0 (API 26) or newer (the current app build sets minSdk 31)
- JDK 17
