#!/usr/bin/env python3
"""Offline source/resource integration checks for the authenticated 100gram pager."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main"
ui = root / "java/org/telegram/ui"
shell = (ui / "MainTabsActivity.java").read_text()
page = (ui / "HundredGramFeedPlaceholder.java").read_text()
launch = (ui / "LaunchActivity.java").read_text()

keys = ["HgNavChats", "HgNavFeed", "HgNavSettings", "HgNavProfile", "HgNavFeedEmpty"]
for bucket, labels in [
    ("values", ["Chats", "Feed", "Settings", "Profile", "No feed plugin"]),
    ("values-ru", ["Чаты", "Лента", "Настройки", "Профиль", "Нет плагина ленты"]),
]:
    values = {s.get("name"): s.text for s in ET.parse(root / f"res/{bucket}/ui_navigation.xml").getroot()}
    assert [values[k] for k in keys] == labels
    assert set(re.findall(r"R.string.(HgNav\w+)", shell + page)) <= values.keys()
assert "TABS_COUNT = 4" in shell
assert "INDEX_CHATS = 0, INDEX_FEED = 1, INDEX_SETTINGS = 2, INDEX_PROFILE = 3" in shell
assert "rtlTabs ? TABS_COUNT - 1 - index : index" in shell
assert "return indexToPosition(INDEX_CHATS)" in shell
assert "viewPager.scrollToPosition(startPosition)" in shell
routes = shell[shell.index("BaseFragment createBaseFragmentAt"):shell.index("public void setTabsVisibleByTab")]
for source, dest in [("INDEX_CHATS", "DialogsActivity"), ("INDEX_FEED", "HundredGramFeedPlaceholder"),
                     ("INDEX_SETTINGS", "SettingsActivity"), ("INDEX_PROFILE", "ProfileActivity")]:
    assert re.search(r"position == indexToPosition\(" + source + r"\)\) \{[^}]*new " + dest + r"\(", routes)
assert "getClientUserId()" in routes and 'args.putBoolean("my_profile", true)' in routes
assert "GlassTabView.createAvatar" in shell and "getMainUnreadCount()" in shell
assert "updateUserAvatar(currentAccount)" in shell
assert "tabsViewWrapper.setPadding(systemInsets.left, 0, systemInsets.right, navigationBarHeight)" in shell
assert "view.setContentDescription" in shell and "tab.setSelected(selected);" in shell
for value in ["new NewsActivity(", "callsTabShown()", "newsFeedAllowed()"]:
    assert value not in shell
for disallowed in ["MessagesController", "ConnectionsManager", "PluginStore", "startActivity(", "setOnClickListener", "WebView"]:
    assert disallowed not in page
dialogs = (ui / "DialogsActivity.java").read_text()
calls = (ui / "CallLogActivity.java").read_text()
assert "presentFragment(new ContactsActivity(null))" in dialogs and "presentFragment(new CallLogActivity())" in dialogs
assert "GroupCallShowInMainTabs" not in calls and "HideCallTab" not in calls
assert "HgNavFeedEmpty" in page
assert re.search(r"if \(!UserConfig.getInstance\(currentAccount\).isClientActivated\(\)\) \{\s*actionBarLayout.addFragmentToStack\(getClientNotActivatedFragment\(\),[^;]+;\s*\} else \{\s*MainTabsActivity", launch)
print("100gram navigation contract passed: 4 live pager routes, 2 locales, auth branch, genuine profile, inert feed, insets and accessibility.")
