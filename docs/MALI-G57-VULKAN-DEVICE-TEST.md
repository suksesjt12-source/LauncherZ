# Mali-G57 Vulkan Runtime Device Test Protocol

Date: 2026-12-18
Target device: Infinix Hot 50 4G (X6882), Helio G100, Mali-G57 MC2, Android 14
Target app: LauncherZ PR #7 test build
Target game: Naruto Shippuden: Ultimate Ninja Storm Revolution

## Purpose and limits

This protocol validates the existing Amphora Android Vulkan wrapper on the target Mali device and compares presentation policies without changing runtime components.

This is a device test plan, not a benchmark result. A remote CI build cannot measure GPU frame time, device temperature, thermal throttling, visual correctness, or touch behavior.

Do not replace the Android wrapper with the standalone GameNative X11 package. The source audit found that package is not an Android HAL replacement.

## Test matrix

Keep the same APK, runtime archive, game files, game settings, Android display refresh rate, power mode, and test scene for all runs.

| Run | Runtime | Present policy | Purpose |
| --- | --- | --- | --- |
| A1 | Current Amphora runtime + Wrapper-Bionic | FIFO | Reference run |
| B1 | Same exact runtime + Wrapper-Bionic | MAILBOX | Compare presentation policy |
| A2 | Same as A1 | FIFO | Repeat for variance |
| B2 | Same as B1 | MAILBOX | Repeat for variance |

If LauncherZ does not expose a working FIFO/MAILBOX selector in the installed build, do not manually inject undocumented environment variables. Mark the policy comparison as blocked and run only the wrapper compatibility checks below.

The matrix does not isolate wrapper overhead: both policies use the same wrapper. A true wrapper-on/off comparison requires a separately built, Android-HAL-compatible baseline runtime and must not be approximated by substituting the GameNative X11 package.

## Controlled procedure

1. Reboot the phone, disconnect the charger, close background apps, and let the device return near its normal idle temperature.
2. Confirm the runtime identity in LauncherZ matches:
   `test-amphora-wine-11.0-2bd2a4a61806-wp-android-fsync-probe1-fex-727948a-gfx-3e68899e`.
3. Use one fixed game resolution and graphics configuration for every run. Record them before starting.
4. For each run, use the same scene and camera position. Prefer a repeatable battle scene; separately note menu and cutscene behavior because their workloads differ.
5. Warm up for 60 seconds, then record a 5-minute measurement. Repeat each policy twice.
6. Allow the phone to cool toward the same starting temperature before switching policy. Do not compare a cold first run with a heat-soaked later run.
7. Stop if the app crashes, the device becomes uncomfortably hot, or Android reports thermal warnings.

## Record for every run

- Runtime tag and APK version
- Present policy shown by LauncherZ
- Game resolution and graphics settings
- Scene and exact measurement duration
- Average FPS and observed FPS range (use the same measurement method each time)
- Whether frame pacing is steady or visibly uneven
- Starting and ending battery temperature, if available
- Charging state, Android power mode, and display refresh rate
- Visual defects: missing textures, corruption, flicker, black screen
- Input defects: missed touch, delayed response, unexpected cursor
- Crash or hang, with the time it occurred

Do not treat a single FPS counter sample as a result. Compare repeated runs and report the median of the two runs only as a preliminary estimate; more repetitions are needed for a robust benchmark.

## Log capture

Capture LauncherZ/Amphora session logs for each run and label them A1, B1, A2, and B2. Preserve the original logs. Redact account identifiers, file paths containing personal names, and other private data before sharing.

Useful log evidence includes:
- Runtime tag and runtime verification result
- Vulkan loader and physical-device selection
- Wrapper library load success or failure
- Vulkan instance/device creation errors
- Swapchain creation, selected present mode, and swapchain recreation
- Pipeline/shader compilation warnings and errors
- Device-lost, out-of-memory, or process-crash messages

Do not enable verbose logging for the primary FPS measurement if it materially changes performance. Capture a separate diagnostic run when detailed logs are needed.

## Interpretation

- A consistent MAILBOX improvement in frame pacing does not prove the wrapper is faster; it indicates a presentation-policy difference.
- Similar FPS with different pacing may still be a meaningful presentation result.
- A change in FPS accompanied by a temperature rise or different starting conditions is inconclusive.
- Missing textures, swapchain errors, device loss, or crashes are compatibility failures even if FPS is higher.
- If both policies remain near the same FPS ceiling, investigate CPU/GPU workload, frame limiter, synchronization, and input/render scheduling before changing wrapper components.
- Do not claim wrapper overhead or GameNative superiority from this matrix. That requires an Android-compatible controlled baseline.

## Result template

| Metric | A1 FIFO | B1 MAILBOX | A2 FIFO | B2 MAILBOX |
| --- | --- | --- | --- | --- |
| Average FPS | | | | |
| FPS range | | | | |
| Start temperature | | | | |
| End temperature | | | | |
| Frame pacing | | | | |
| Visual/input defects | | | | |
| Crash/hang | | | | |

## Acceptance criteria

The current wrapper remains the selected runtime path unless a reproducible compatibility defect is found and a replacement passes Android ARM64 build checks plus Mali-G57 device testing. Do not swap to the standalone GameNative wrapper based on this test.
