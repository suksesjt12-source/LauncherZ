# LauncherZ

LauncherZ is an Android-first, minimal Windows PC game library and runtime manager.

## Current scope
- Import a game directory using Android's Storage Access Framework (SAF).
- Register and list imported games.
- Manually select an Amphora `.tar.xz` runtime archive.
- Validate the official Amphora `.tar.xz` archive and extract it with byte-based progress reporting.
- Keep runtime execution behind an explicit integration boundary. The app does not pretend a game has launched when the Amphora Android runtime adapter is not yet integrated.

## Build
Open this project in Android Studio or run:

```bash
gradle :app:assembleDebug
```

The GitHub Actions workflow builds a debug APK on pushes and pull requests.

## Runtime integration status
- LauncherZ uses the Amphora SDK from `suksesjt12-source/amphora`, pinned as submodule commit `45a14cc340a65a43ae15f475f8d98a18c28f390a`.
- The SDK recipe pins the custom runtime release built by `suksesjt12-source/amphora-engine`; LauncherZ does not bundle the runtime into its APK.
- Runtime installation, game registration, per-game settings and session launch are delegated to the SDK.
- The Play action requests an SDK session. Actual game compatibility and Mali GPU execution still require on-device validation.

The source repository `amphora-build/amphora-engine` is a BuildStream runtime build system, not an Android launcher SDK artifact by itself. LauncherZ currently provides manual runtime package import and management. Actual Windows process execution requires a compatible Android runtime SDK/bridge and a verified package layout; the Play action remains unavailable until that bridge is integrated and validated on-device.

## Requirements
- Android 8.0 (API 26) or newer
- Android Studio with JDK 17 for local builds
