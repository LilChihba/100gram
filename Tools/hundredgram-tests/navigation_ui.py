#!/usr/bin/env python3
"""Offline source/resource integration checks for the authenticated 100gram pager."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main"
ui = root / "java/org/telegram/ui"
shell = (ui / "MainTabsActivity.java").read_text()
assert not (ui / "HundredGramFeedPlaceholder.java").exists()
pager = (ui / "ViewPagerActivity.java").read_text()
launch = (ui / "LaunchActivity.java").read_text()

keys = ["HgNavChats", "HgNavContacts", "HgNavSettings", "HgNavProfile"]
for bucket, labels in [
    ("values", ["Chats", "Contacts", "Settings", "Profile"]),
    ("values-ru", ["Чаты", "Контакты", "Настройки", "Профиль"]),
]:
    values = {s.get("name"): s.text for s in ET.parse(root / f"res/{bucket}/ui_navigation.xml").getroot()}
    assert [values[k] for k in keys] == labels
    assert set(re.findall(r"R\.string\.(HgNav\w+)", shell)) <= values.keys()
    assert "HgNavFeed" not in values and "HgNavFeedEmpty" not in values
assert "TABS_COUNT = 4" in shell
assert "INDEX_CHATS = 0, INDEX_CONTACTS = 1, INDEX_SETTINGS = 2, INDEX_PROFILE = 3" in shell
assert "tabs = new GlassTabView[TABS_COUNT]" in shell
assert "int[] labels = {R.string.HgNavChats, R.string.HgNavContacts, R.string.HgNavSettings, R.string.HgNavProfile}" in shell
assert "for (int visualPosition = 0; visualPosition < TABS_COUNT; visualPosition++)" in shell
assert "return TABS_COUNT;" in shell
assert "rtlTabs ? TABS_COUNT - 1 - index : index" in shell
assert "return indexToPosition(INDEX_CHATS)" in shell
assert "viewPager.scrollToPosition(startPosition)" in shell
assert "selectTab(viewPager.getCurrentPosition(), false)" in shell
# The pager keeps its selected visual position over view recreation, not across
# app-version upgrades. Verify it reads the same position it saves.
assert "initialFragmentPosition = viewPager.getCurrentPosition()" in pager
assert "viewPager.setPosition(initialFragmentPosition)" in pager
routes = shell[shell.index("BaseFragment createBaseFragmentAt"):shell.index("public void setTabsVisibleByTab")]
for source, dest in [("INDEX_CHATS", "DialogsActivity"), ("INDEX_CONTACTS", "ContactsActivity"),
                     ("INDEX_SETTINGS", "SettingsActivity"), ("INDEX_PROFILE", "ProfileActivity")]:
    assert re.search(r"position == indexToPosition\(" + source + r"\)\) \{[^}]*new " + dest + r"\(", routes)
assert 'args.putBoolean("needPhonebook", true)' in routes
assert 'args.putBoolean("needFinishFragment", false)' in routes
assert "TabAnimation.CONTACTS" in shell and "setOnLongClickListener(this::openContactsSelector)" in shell
assert "new NewContactBottomSheet(this, getContext()).show()" in shell and "presentFragment(new CallLogActivity(args))" in shell
assert "ContactsController.hasContactsPermission()" in shell and ".add(NotificationCenter.contactsPermissionBadgeCheck)" in shell
assert "syncContacts && !hasPermission" in shell and 'showPermissionBadge ? "!" : null' in shell
assert "getClientUserId()" in routes and 'args.putBoolean("my_profile", true)' in routes
assert "GlassTabView.createAvatar" in shell and "getMainUnreadCount()" in shell
assert "updateUserAvatar(currentAccount)" in shell
assert "tabsViewWrapper.setPadding(systemInsets.left, 0, systemInsets.right, navigationBarHeight)" in shell
assert "view.setContentDescription" in shell and "tab.setSelected(selected);" in shell
for value in ["new NewsActivity(", "callsTabShown()", "newsFeedAllowed()", "INDEX_FEED", "HgNavFeed", "HundredGramFeedPlaceholder", "TabAnimation.NEWS"]:
    assert value not in shell
assert "new CallLogActivity(" not in routes
dialogs = (ui / "DialogsActivity.java").read_text()
# The visible root title is the invariant local brand, not an ImageSpan
# hiding the replacement string beneath the upstream Telegram logo.
assert re.search(r"if \(hasMainTabs && searchString == null && !inPreviewMode\) \{"
                 r"[^}]*logoDrawable = null;\s*actionBar\.setTitle\(context\.getString\(R\.string\.hundredgram_app_name\), statusDrawable\);",
                 dialogs)
assert "actionBar.setTitle(getString(R.string.ArchivedChats));" in dialogs
assert "actionBar.setTitle(DialogObject.getName(community));" in dialogs
assert "SpannableStringBuilder ssb = new SpannableStringBuilder(getString(R.string.AppName));" in dialogs
brand = ET.parse(root / "res/values/hundredgram_brand.xml").getroot().find("string")
assert brand.get("name") == "hundredgram_app_name" and brand.get("translatable") == "false" and brand.text == "100gram"
calls = (ui / "CallLogActivity.java").read_text()
assert "presentFragment(new ContactsActivity(null))" in dialogs and "presentFragment(new CallLogActivity())" in dialogs
assert "GroupCallShowInMainTabs" not in calls and "HideCallTab" not in calls
assert re.search(r"if \(!UserConfig.getInstance\(currentAccount\).isClientActivated\(\)\) \{\s*actionBarLayout.addFragmentToStack\(getClientNotActivatedFragment\(\),[^;]+;\s*\} else \{\s*MainTabsActivity", launch)
# Root/header/search chrome must use local providers, never a global Theme override.
assert "canvas.drawColor(HundredGramGraphitePalette.SURFACE)" in shell
settings = (ui / "SettingsActivity.java").read_text()
assert "contentView.setBackgroundColor(HundredGramGraphitePalette.SURFACE)" in settings
assert "actionBarFadeView.setBackgroundColor(HundredGramGraphitePalette.SURFACE)" in settings
assert "actionBarFadeView.setBackground(nativeActionBarFadeBackground)" in settings
contacts = (ui / "ContactsActivity.java").read_text()
assert "ThemeBind.backgroundColor(contentView, Theme.key_windowBackgroundGray, getResourceProvider())" in contacts
assert "simpleActionBar.setBackgroundColor(HundredGramGraphitePalette.SURFACE)" in contacts
assert "simpleActionBar.setBackground(nativeHomeHeaderBackground)" in contacts
assert "return isHundredGramChatSurface() && resourceProvider == null ? homeSearchSurfaceColors : null" in dialogs
assert "hasMainTabs && initialDialogsType == DIALOGS_TYPE_DEFAULT && !onlySelect" in dialogs
assert "folderId == 0 && communityId == 0 && searchString == null && !inPreviewMode" in dialogs
assert "Theme.key_graySection) return HundredGramGraphitePalette.CARD" in dialogs
assert "BlurredBackgroundProviderImpl.topPanel(getHomeChromeColors())" in dialogs
search_pager = (ui / "Components/SearchViewPager.java").read_text()
assert "fragment.getHomeSearchSurfaceColors()" in search_pager
assert "fragment.getHomeSearchCardColors()" in search_pager
assert "fragment.getAllowGlobalSearch(), homeSearchColors" in search_pager
filtered = (ui / "FilteredSearchView.java").read_text()
assert "fragment instanceof DialogsActivity" in filtered
assert "ThemeBind.backgroundColor(this, Theme.key_windowBackgroundWhite, homeSearchColors)" in filtered
search_adapter = (ui / "Adapters/DialogsSearchAdapter.java").read_text()
assert search_adapter.count("ThemeBind.backgroundColor(cell, Theme.key_windowBackgroundWhite, resourcesProvider)") == 3
print("100gram navigation contract passed: 4 live pager routes, 2 locales, restored selection and Back, auth branch, genuine profile, preserved Calls/Contacts, insets/accessibility and scoped graphite root/header/search wiring.")
