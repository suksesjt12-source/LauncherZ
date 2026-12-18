#!/usr/bin/env python3
"""Apply LauncherZ-owned settings integration to the pinned Amphora SDK."""

from pathlib import Path

ROOT = Path("amphora-sdk/sdk/src/main")
CATALOG = ROOT / "kotlin/build/amphora/sdk/settings/CatalogDisplay.kt"
STRINGS = ROOT / "res/values/strings.xml"
ZH_STRINGS = ROOT / "res/values-zh-rCN/strings.xml"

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
                if (it != "application") env("WINE_ANDROID_PRESENT_MODE", it)
            },
        ),
    )
"""

EN_ADDITIONS = [
    '<string name="amphora_set_present_mode_summary">Select how Android presents rendered game frames.</string>',
    '<string name="amphora_set_present_mode_rationale">Application preserves the game\'s requested mode. FIFO presents frames in order and may wait for display refresh. Mailbox favors the newest completed frame and may discard older queued frames. Actual behavior depends on the Android display path and driver.</string>',
]

ZH_ADDITIONS = [
    '<string name="amphora_component_wine" translatable="false">Wine</string>',
    '<string name="amphora_component_fex" translatable="false">FEX</string>',
    '<string name="amphora_component_dxvk" translatable="false">DXVK</string>',
    '<string name="amphora_component_vkd3d" translatable="false">vkd3d-proton</string>',
    '<string name="amphora_group_d3d_title" translatable="false">Direct3D</string>',
    '<string name="amphora_group_gl_title" translatable="false">Vulkan 封装层与 OpenGL</string>',
]

def add_resources(path: Path, additions: list[str]) -> None:
    data = path.read_text(encoding="utf-8")
    data = data.replace(chr(92) + "'s", "&apos;s")
    missing = [line for line in additions if line.split('"')[1] not in data]
    if not missing:
        print(f"Resource keys already present: {path}")
        return
    if data.count("</resources>") != 1:
        raise SystemExit(f"Resource closing tag did not match exactly once: {path}")
    data = data.replace("</resources>", "    " + "\n    ".join(missing) + "\n</resources>", 1)
    path.write_text(data, encoding="utf-8")
    print(f"Added {len(missing)} resource entries: {path}")

def main() -> None:
    if not CATALOG.is_file() or not STRINGS.is_file() or not ZH_STRINGS.is_file():
        raise SystemExit("Pinned SDK display catalog or localized string resources are missing.")

    catalog = CATALOG.read_text(encoding="utf-8")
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

    add_resources(STRINGS, EN_ADDITIONS)
    add_resources(ZH_STRINGS, ZH_ADDITIONS)

if __name__ == "__main__":
    main()
