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
# User-visible entries now open the 100gram settings hub. It retains the private
# manager as a child (verified by integration QA on the assembled UI branch).
for route in routes[:2]:
    assert "presentFragment(new HundredGramSettingsActivity())" in route
    assert "pluginsEntry.setText(org.telegram.messenger.LocaleController.getString(R.string.HgNavModEntry))" in route
assert "presentSettingFragment(new HundredGramSettingsActivity())" in routes[2]
assert "R.drawable.hg_plugin_mark" in routes[2]
assert routes[2].index("SettingCell.Factory.of(10001") < routes[2].index("accountNumbers.clear()")
# The intro entry is a distinct inset-aware footer, not a status-bar/pager overlay.
intro = routes[0]
assert "introRoot.addView(scrollView" in intro
assert re.search(r"introRoot\.addView\(scrollView, new LinearLayout\.LayoutParams\(\s*LayoutHelper\.MATCH_PARENT, 0, 1f\)\)", intro)
assert "pluginsFooter.addView(pluginsEntry" in intro
assert "introRoot.addView(pluginsFooter" in intro
assert intro.index("introRoot.addView(scrollView") < intro.index("introRoot.addView(pluginsFooter")
assert "frameContainerView.addView(pluginsEntry" not in intro
assert "pluginsEntry.setMinHeight(dp(48))" in intro
assert "introRoot.setOnApplyWindowInsetsListener" in intro
assert "root.getRootWindowInsets()" in intro
assert "current.getSystemWindowInsetBottom()" in intro
assert "footer.setPadding(horizontal + left, vertical, horizontal + right, vertical + bottom)" in intro
assert "fragmentView = introRoot" in intro
for bucket in ("values", "values-ru"):
    strings = ET.parse(src / f"res/{bucket}/hg_plugins.xml").getroot()
    keys = [v.get("name") for v in strings]
    assert len(set(keys)) == len(keys)
    assert all(v.text for v in strings)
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
assert "DraftPicker.show(this" in manager
assert "DraftPicker.insertAtCursor(trial, value)" in manager and "trial.setSaveEnabled(false)" in manager
assert not any(x in manager for x in ("addJavascriptInterface", "WebView(", "DexClassLoader", "MessagesController", "ConnectionsManager", "MANAGE_EXTERNAL_STORAGE", "takePersistableUriPermission"))
ET.parse(src / "res/drawable/hg_plugin_mark.xml")
print("100gram manager integration contract passed: 3 hub entries, private manager, EN/RU resources, SAF/link review and local-only effects.")
