#!/usr/bin/env python3
"""Fast, offline integration contract for entry points and the source of Android manager resources.
Does not stand in for the on-device importer and lifecycle tests."""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

root = pathlib.Path(__file__).resolve().parents[2]
src = root / "TMessagesProj/src/main"
ui = src / "java/org/telegram/ui"
manager = (ui / "hundredgram/PluginManagerActivity.java").read_text()
routes = [(ui / name).read_text() for name in ("IntroActivity.java", "LoginActivity.java", "SettingsActivity.java")]
manifest = ET.parse(src / "AndroidManifest.xml")
ns = "{http://schemas.android.com/apk/res/android}"
target = "org.telegram.ui.hundredgram.PluginManagerActivity"
activity = [node for node in manifest.iter("activity") if node.get(ns+"name") == target]
assert len(activity) == 1 and activity[0].get(ns+"exported") == "false"
assert not activity[0].findall("intent-filter")
# Only authenticated Settings opens the 100gram hub; pre-login screens must
# stay on the original auth flow and never expose the optional local workspace.
for route in routes[:2]:
    assert not any(token in route for token in (
        "HundredGramSettingsActivity", "PluginManagerActivity", "HgNavModEntry",
        "pluginsEntry", "pluginsFooter", "applyPluginFooterInsets", "introRoot"))
assert "fragmentView = scrollView;" in routes[0]
assert "presentSettingFragment(new HundredGramSettingsActivity())" in routes[2]
assert re.search(r"SettingCell\.Factory\.of\(10001, 0, 0, R\.mipmap\.hundredgram_launcher,\s*getString\(R\.string\.HgNavModEntry\)\)\)", routes[2])
assert "HgNavModHint" not in routes[2]
assert "dp(icon == R.mipmap.hundredgram_launcher ? 28 : 24)" in routes[2]
assert "iconView.setLayoutParams(iconParams)" in routes[2]
assert "ImageView.ScaleType.FIT_CENTER" in routes[2]
# Both entry points resolve through the same Android resource. Legacy devices
# select a density bitmap; Android 8+ selects the matching adaptive drawable.
for variant in ("afatDebug", "afatStandalone"):
    app = ET.parse(root / f"TMessagesProj_AppStandalone/src/{variant}/AndroidManifest.xml").getroot().find("application")
    assert app.get(ns + "icon") == "@mipmap/hundredgram_launcher"
for dpi in ("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"):
    assert (src / f"res/mipmap-{dpi}/hundredgram_launcher.png").is_file()
for version in (26, 33):
    icon = ET.parse(src / f"res/mipmap-anydpi-v{version}/hundredgram_launcher.xml").getroot()
    assert icon.tag == "adaptive-icon"
for bucket, title in (("values", "100Gram Settings"), ("values-ru", "Настройки 100Gram")):
    nav = {item.get("name"): item.text for item in
           ET.parse(src / f"res/{bucket}/ui_navigation.xml").getroot()}
    assert nav["HgNavModEntry"] == title and "HgNavModHint" not in nav
assert routes[2].index("SettingCell.Factory.of(10001") < routes[2].index("accountNumbers.clear()")
hub = (ui / "HundredGramSettingsActivity.java").read_text()
assert "PluginManagerActivity.open(getParentActivity())" in hub
assert "HOME(R.string.hg_hub_name, 0), APPEARANCE(R.string.hg_hub_appearance," in hub
assert re.findall(r"^\s*action\(categories, ([^,]+),", hub, re.M) == [
    "R.string.hg_hub_plugins", "Page.APPEARANCE.label"]
# The appearance page owns its controls and both translations.
assert "new AppearancePanel(context, this)" in hub
panel = (ui / "AppearancePanel.java").read_text()
keys = set(re.findall(r"R.string.(hg_look_\w+)", panel))
assert all(f"hg_look_md{i}" in keys for i in range(8))
for locale in ("values", "values-ru"):
    strings = ET.parse(src / f"res/{locale}/hundredgram_appearance.xml").getroot()
    assert {node.get("name") for node in strings if node.text} == keys
assert "() -> open(Page.APPEARANCE)" in hub
assert "if (page == Page.HOME) home(context);" in hub
assert "Browser.openUrl" not in hub and "https://" not in hub
assert not any(token in hub for token in (
    "private void preview(", "private void group(",
    "hg_hub_ghost", "hg_hub_spy", "hg_hub_filters", "hg_hub_source",
    "hg_hub_docs", "hg_hub_custom_"))
for bucket, appearance in (("values", "Appearance"), ("values-ru", "Внешний вид")):
    hub_keys = {x.get("name"): x.text for x in
                ET.parse(src / f"res/{bucket}/hundredgram_hub.xml").getroot()}
    expected = {"hg_hub_categories", "hg_hub_version", "hg_hub_plugins", "hg_hub_appearance"}
    if bucket == "values":
        expected.add("hg_hub_name")
    assert set(hub_keys) == expected
    assert hub_keys["hg_hub_appearance"] == appearance
    if bucket == "values":
        assert hub_keys["hg_hub_name"] == "100Gram"
assert 'context.getString(R.string.hg_hub_name)' in hub
assert 'needShowAlert(getParentActivity().getString(R.string.hundredgram_app_name), ru' in routes[1]
brand = ET.parse(src / "res/values/hundredgram_brand.xml").getroot().find("string")
assert brand.get("name") == "hundredgram_app_name" and brand.get("translatable") == "false" and brand.text == "100Gram"
for bucket in ("values", "values-ru"):
    strings = ET.parse(src / f"res/{bucket}/hg_plugins.xml").getroot()
    keys = [v.get("name") for v in strings]
    assert len(set(keys)) == len(keys)
    assert all(v.text for v in strings)
    visible = {v.get("name"): v.text for v in strings}
    for key in ("hg_entry", "hg_kicker", "hg_format"):
        assert "100Gram" in visible[key] and "100gram" not in visible[key] and "100GRAM" not in visible[key]
    draft = {v.get("name"): v.text for v in ET.parse(src / f"res/{bucket}/hundredgram_drafts.xml").getroot()}
    for key in ("HundredDraftTitle", "HundredDraftEmpty"):
        assert "100Gram" in draft[key] and "100gram" not in draft[key]
    # The manager's copy is split between its original strings and the visual shell.
    localized = {item.get("name") for xml in (src / "res" / bucket).glob("*.xml")
                 for item in ET.parse(xml).getroot().findall("string")}
    needed = set(re.findall(r"R\.string\.((?:hg_|hgs_|HgNav)\w+)", manager + "\n".join(routes)))
    assert not needed.difference(localized), (bucket, needed.difference(localized))
assert "Intent.ACTION_OPEN_DOCUMENT" in manager and "Intent.CATEGORY_OPENABLE" in manager
assert "PluginDownload.fetch(value)" in manager and "store.preview(data)" in manager
assert "store.install(candidate.bytes)" in manager
assert "store.setEnabled(" in manager and "store.setSafeMode(" in manager
assert "store.remove(" in manager and "store.activeCards()" in manager
assert not any(x in manager for x in ("DraftPicker", "scratchpad", "hg_sample", "hg_try_draft", "getAssets()"))
assert "R.string.plugin_ui_manage" in manager and "R.string.plugin_ui_installed" in manager
assert "showPlugin(spec)" in manager and "for (Setting setting : spec.settings)" in manager
assert "store.configure(spec, checked, values)" in manager
assert not any(x in manager for x in ("addJavascriptInterface", "WebView(", "DexClassLoader", "MessagesController", "ConnectionsManager", "MANAGE_EXTERNAL_STORAGE", "takePersistableUriPermission"))
ET.parse(src / "res/drawable/hg_plugin_mark.xml")
print("100gram manager integration contract passed: authenticated-only two-row hub, private manager, EN/RU resources, SAF/link review and local-only effects.")
