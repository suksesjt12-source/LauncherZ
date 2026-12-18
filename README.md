# LauncherZ

LauncherZ is the user-facing Android application for managing and launching Windows PC games with the Amphora runtime.

## Application ownership

LauncherZ is the only user-facing application. Amphora is not installed or presented as a second launcher.

The Amphora source is included in this repository as the amphora-sdk Git submodule and consumed as an internal Gradle build dependency:

- **LauncherZ app** (app module): UI, game-folder import, runtime installation progress, settings screens and Play action.
- **Amphora SDK** (sdk module in the included build): runtime lifecycle, game library, settings resolution, prefixes, sessions and logs.
- **Amphora Engine**: builds the Wine/Proton runtime archive consumed by LauncherZ.
- **Wrapper Bionic**: Vulkan compatibility layer packaged in the runtime for supported Mali devices.

The SDK remains a reusable code module internally; it is not a separate app. LauncherZ owns the integration and its release APK.

## Current scope

- Import a game directory through Android Storage Access Framework (SAF), copy it into app-private storage and show byte-based progress.
- Detect executable files and register the selected game with the Amphora library.
- Download, verify, and install the Amphora Android ARM64 runtime directly inside LauncherZ; no separate runtime APK or manual archive picker is required.
- Check the signed Amphora runtime channel in the background and apply compatible runtime updates from LauncherZ while preserving the prior runtime until the update is committed.
- Show per-game settings from the Amphora settings catalog.
- Launch game sessions through the internal Amphora session controller.
- Keep the runtime archive separate from the LauncherZ APK.

## Runtime integration

- SDK source: https://github.com/suksesjt12-source/amphora
- Pinned SDK submodule commit: 0f45f6212081d63e6c480f40fafc400167faa22c
- Runtime build source: https://github.com/suksesjt12-source/amphora-engine
- The LauncherZ Android build resolves the latest published Amphora Engine runtime release, downloads its ARM64 archive, verifies the archive size and SHA-256, and validates the runtime manifest plus Vulkan Wrapper before packaging.
- The build writes an app-level `amphora/recipe.json` override so both LauncherZ and the embedded SDK select the exact runtime archive bundled into that APK. CI verifies the recipe and archive inside the final APK.
- The APK stages the bundled archive into the SDK sideload directory; the SDK performs its own SHA-256, manifest, ABI, file-count and extracted-size checks before marking the runtime ready.
- The SDK also checks the signed runtime update channel; LauncherZ can apply a verified compatible update when the runtime is ready and no game session is being launched.
- The runtime archive remains separate from the LauncherZ source tree and is packaged as an APK asset, not as a second app or separate runtime APK.
- The Play action delegates session preparation and launch to sdk.sessions.launch().

## Validation

LauncherZ CI validates the embedded Amphora SDK source (Spotless, SDK lint and SDK unit tests) before compiling the LauncherZ APK. A successful APK build verifies packaging and runtime integrity, not game compatibility or GPU performance. Mali-specific behavior still requires device validation on the Infinix Hot 50 4G (Mali-G57 MC2).

## Build

Run gradle :app:assembleDebug from the repository root. GitHub Actions runs the SDK checks and builds the LauncherZ debug APK.

## Requirements

- Android 12 (API 31) or newer (the current app build sets minSdk 31)
- JDK 21 for the combined CI pipeline
