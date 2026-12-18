#!/usr/bin/env python3
"""Apply LauncherZ-owned settings integration to the pinned Amphora SDK."""

from pathlib import Path

ROOT = Path("amphora-sdk/sdk/src/main")
CATALOG = ROOT / "kotlin/build/amphora/sdk/settings/CatalogDisplay.kt"
STRINGS = ROOT / "res/values/strings.xml"

SETTING = """    add(
        SettingSpec(
            id = "display.presentMode",
            group = g,
            level = SettingLevel.Basic,
            type =
            SettingType.Choice(
                listOf(
                    ChoiceOption("application", "Application"),
                    ChoiceOption("fifo", "FIFO"),
                    ChoiceOption("mailbox", "Mailbox"),
                ),
            ),
            default = "application",
            scope = SettingScope.Both,
            doc =
            SettingDoc(
                title = "Vulkan Present Mode",
                titleRes = null,
                summary = "Select how Android presents rendered game frames.",
                summaryRes = R.string.amphora_set_present_mode_summary,
                rationale =
                "Application preserves the game's requested mode. FIFO presents frames in order and may wait " +
                    "for display refresh. Mailbox favors the newest completed frame and may discard older " +
                    "queued frames. Actual behavior depends on the Android display path and driver.",
                rationaleRes = R.string.amphora_set_present_mode_rationale,
                verify = "Effective Config lists WINE_ANDROID_PRESENT_MODE when FIFO or Mailbox is selected.",
            ),
            targets = listOf("WINE_ANDROID_PRESENT_MODE (Android Vulkan swapchain policy)"),
            effect = {
                if (it == "application") {
                    env.remove("WINE_ANDROID_PRESENT_MODE")
                } else {
                    env("WINE_ANDROID_PRESENT_MODE", it)
                }
            },
        ),
    )
"""

def main() -> None:
    if not CATALOG.is_file() or not STRINGS.is_file():
        raise SystemExit("Pinned SDK display catalog or string resources are missing.")

    catalog = CATALOG.read_text(encoding="utf-8")
    strings = STRINGS.read_text(encoding="utf-8")

    setting_id = 'id = "display.presentMode"'
    if setting_id not in catalog:
        anchor = '''    val g = SettingGroup.Display
    add(
        SettingSpec(
            id = "display.frameRate",'''
        if catalog.count(anchor) != 1:
            raise SystemExit("Display catalog insertion point did not match exactly once.")
        catalog = catalog.replace(
            anchor,
            '''    val g = SettingGroup.Display
''' + SETTING + '''    add(
        SettingSpec(
            id = "display.frameRate",''',
            1,
        )
        CATALOG.write_text(catalog, encoding="utf-8")
        print("Added per-game/global Vulkan Present Mode setting.")
    else:
        print("Vulkan Present Mode setting already present.")

    additions = [
        '<string name="amphora_set_present_mode_summary">Select how Android presents rendered game frames.</string>',
        '<string name="amphora_set_present_mode_rationale">Application preserves the game\'s requested mode. FIFO presents frames in order and may wait for display refresh. Mailbox favors the newest completed frame and may discard older queued frames. Actual behavior depends on the Android display path and driver.</string>',
    ]
    missing = [line for line in additions if line.split('"')[1] not in strings]
    if missing:
        if strings.count("</resources>") != 1:
            raise SystemExit("SDK strings resource closing tag did not match exactly once.")
        strings = strings.replace("</resources>", "    " + "\\n    ".join(missing) + "\\n</resources>", 1)
        STRINGS.write_text(strings, encoding="utf-8")
        print("Added localized fallback descriptions for Vulkan Present Mode.")
    else:
        print("Vulkan Present Mode strings already present.")

if __name__ == "__main__":
    main()
