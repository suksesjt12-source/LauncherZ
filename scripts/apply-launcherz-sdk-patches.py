#!/usr/bin/env python3
"""Apply LauncherZ-owned integration patches to the pinned SDK before compilation."""

from pathlib import Path

TARGET = Path("amphora-sdk/sdk/src/main/kotlin/build/amphora/sdk/settings/EffectiveConfig.kt")

def main() -> None:
    if not TARGET.is_file():
        raise SystemExit(f"Pinned SDK source not found: {TARGET}")

    source = TARGET.read_text(encoding="utf-8")
    old_guard = """if (!isValidEnvEntry(name, value) || isReservedEngineEnv(name) || name in engineKeys) {"""
    new_guard = """if (
                    !isValidEnvEntry(name, value) ||
                    (isReservedEngineEnv(name) && !isAllowedLauncherEnvOverride(name, value)) ||
                    name in engineKeys
                ) {"""

    helper = """        /** The one runtime control LauncherZ is allowed to pass through the protected namespace. */
        internal fun isAllowedLauncherEnvOverride(name: String, value: String): Boolean =
            name == "WINE_ANDROID_PRESENT_MODE" && value in setOf("fifo", "mailbox")

"""

    if "isAllowedLauncherEnvOverride(name, value)" in source:
        print("LauncherZ Present Mode patch already applied.")
        return

    if source.count(old_guard) != 1:
        raise SystemExit("SDK overlay guard did not match exactly once; refusing an unsafe patch.")

    reserved_anchor = """        internal fun isReservedEngineEnv(name: String): Boolean =
            name in RESERVED_ENGINE_KEYS || RESERVED_ENGINE_PREFIXES.any { name.startsWith(it) }

"""
    if source.count(reserved_anchor) != 1:
        raise SystemExit("SDK reserved-environment declaration did not match exactly once.")

    source = source.replace(reserved_anchor, reserved_anchor + helper, 1)
    source = source.replace(old_guard, new_guard, 1)
    TARGET.write_text(source, encoding="utf-8")
    print("Applied LauncherZ-only WINE_ANDROID_PRESENT_MODE allowlist (fifo/mailbox).")

if __name__ == "__main__":
    main()
