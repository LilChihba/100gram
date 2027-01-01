#!/usr/bin/env python3
"""Offline source/resource integration checks for the authenticated 100gram pager."""
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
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
# The visible root title is the custom title or the local brand, not an ImageSpan
# hiding the replacement string beneath the upstream Telegram logo.
assert "if (!isHundredGramChatSurface()) return null;" in dialogs
assert "HgChatLabels.title(currentAccount, HundredAppearance.titleMode)" in dialogs
assert "final String homeBrand = getHomeChatsBrandTitle(context);" in dialogs
assert re.search(r"if \(homeBrand != null\) \{"
                 r"[^}]*logoDrawable = null;\s*if \(HundredAppearance.center\) actionBar\.centerTitle\(\);\s*actionBar\.setTitle\(homeBrand, statusDrawable\);", dialogs)
assert re.search(r"new DialogStoriesCell\(context, this, currentAccount,\s*"
                 r"isArchive\(\) \? DialogStoriesCell.TYPE_ARCHIVE : DialogStoriesCell.TYPE_DIALOGS,\s*"
                 r"getHomeChatsBrandTitle\(context\)\) \{", dialogs)
stories = (ui / "Stories/DialogStoriesCell.java").read_text()
assert "type == TYPE_DIALOGS && !TextUtils.isEmpty(homeBrand)" in stories
assert "homeBrandView.setText(homeBrand)" in stories and "idleTitleView = homeBrandView" in stories
assert "idleTitleView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)" in stories
assert "idleTitleView.getMeasuredWidth()" in stories
assert "idleTitleView.setVisibility(logoAlpha > 0 ? VISIBLE : GONE)" in stories
assert "emojiStatusView.setVisibility(logoAlpha > 0 ? VISIBLE : GONE)" in stories
assert "titleView.setText(currentTitle, !LocaleController.isRTL)" in stories
assert "LocaleController.getString(titleOverlayText, textId)" in stories
assert "telegramLogoView.setImageResource(R.drawable.telegram_logo_2)" in stories
icon_policy = shell.split("private void updateHomeTabIconColors()", 1)[1].split("private void blur3_updateColors()", 1)[0]
assert "HundredGramGraphitePalette.applies(getResourceProvider())" in icon_policy
assert all(f"tabs[{index}].setWhiteInactiveIcon(white)" in icon_policy
           for index in ("INDEX_CHATS", "INDEX_CONTACTS", "INDEX_SETTINGS"))
assert "tabs[INDEX_PROFILE].setWhiteInactiveIcon" not in icon_policy
assert "for (GlassTabView tab : tabs)" in icon_policy and "tab.setWhiteInactiveText(white)" in icon_policy
assert "updateHomeTabIconColors();" in shell.split("private void blur3_updateColors()", 1)[1]
tab = (ui / "Components/glass/GlassTabView.java").read_text()
colors = tab.split("private void applyColors()", 1)[1].split("@Override", 1)[0]
assert "ColorUtils.blendARGB(Color.WHITE, colorSelected, isSelectedAnimator.getFloatValue())" in colors
assert re.search(r"ColorUtils.blendARGB\(whiteInactiveText \? Color.WHITE : colorDefault,\s*colorSelectedText, isSelectedAnimator.getFloatValue\(\)\)", colors)
assert "backupImageView.setColorFilter(filter)" in colors and "textView.setTextColor(colorText)" in colors
assert "imageView.setColorFilter(iconColor == color ? filter : new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN))" in colors
# Run the production tint method against a tiny Android color/filter fixture, rather
# than a second hand-written tint policy. Check the endpoint colors and native avatar.
setter = tab.split("public void setWhiteInactiveIcon(boolean value)", 1)[1].split("private void applyColors()", 1)[0]
probe = """
class TintProbe {
  static class Color {static final int WHITE=0xffffffff;}
  static class ColorUtils {
    static int blendARGB(int a,int b,float f){
      int out=0;
      for(int shift=0;shift<32;shift+=8) out|=((int)(((a>>>shift)&255)*(1-f)+((b>>>shift)&255)*f))<<shift;
      return out;
    }
  }
  static class PorterDuff {enum Mode { SRC_IN }}
  static class PorterDuffColorFilter {
    int color;
    PorterDuffColorFilter(int c,PorterDuff.Mode mode){color=c;}
  }
  static class FakeImage {
    int color;
    void setColorFilter(PorterDuffColorFilter value){color=value.color;}
    void invalidate(){}
  }
  static class FakeText {int color;void setTextColor(int c){color=c;}}
  static class Animator {float f;float getFloatValue(){return f;}}
  boolean whiteInactiveIcon,whiteInactiveText,needUpdateBackupViewColor;
  int colorDefault=0xffcecece,colorSelected=0xff88bfff,colorSelectedText=0xff7799aa;
  FakeImage backupImageView = new FakeImage(), imageView = new FakeImage();
  FakeText textView = new FakeText();
  Animator isSelectedAnimator = new Animator();
  void invalidate(){}
  public void setWhiteInactiveIcon(boolean value)
""" + setter + "\n private void applyColors()" + colors + """
  void verify(int icon,int text,int avatar){
    if(imageView.color!=icon || textView.color!=text || backupImageView.color!=avatar) throw new AssertionError();
  }
  public static void main(String[] args) {
    TintProbe t=new TintProbe();
    t.needUpdateBackupViewColor=true;
    t.setWhiteInactiveIcon(true);
    t.verify(0xffffffff,0xffcecece,0xffcecece);
    t.setWhiteInactiveText(true);
    t.verify(0xffffffff,0xffffffff,0xffcecece);
    t.isSelectedAnimator.f=1f;t.applyColors();
    t.verify(0xff88bfff,0xff7799aa,0xff88bfff);
    // Theme changes clear both local overrides and restore their native values.
    t.isSelectedAnimator.f=0f;t.setWhiteInactiveIcon(false);t.setWhiteInactiveText(false);
    t.verify(0xffcecece,0xffcecece,0xffcecece);
    TintProbe profile=new TintProbe();
    profile.needUpdateBackupViewColor=false;profile.backupImageView.color=0x12345678;
    profile.setWhiteInactiveText(true);
    profile.verify(0xffcecece,0xffffffff,0x12345678);
    profile.isSelectedAnimator.f=1f;profile.applyColors();
    profile.verify(0xff88bfff,0xff7799aa,0x12345678);
    profile.isSelectedAnimator.f=0f;profile.setWhiteInactiveText(false);
    profile.verify(0xffcecece,0xffcecece,0x12345678);
    TintProbe untouched=new TintProbe();
    untouched.needUpdateBackupViewColor=false;untouched.backupImageView.color=0x12345678;
    untouched.applyColors();
    untouched.verify(0xffcecece,0xffcecece,0x12345678);
  }
}
"""
with tempfile.TemporaryDirectory() as test_dir:
    probe_file = Path(test_dir) / "TintProbe.java"
    probe_file.write_text(probe)
    javac = [shutil.which("javac")] if shutil.which("javac") else ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main"]
    subprocess.run(javac + ["-d", test_dir, str(probe_file)], check=True)
    subprocess.run(["java", "-cp", test_dir, "TintProbe"], check=True)
print("Idle header routes and production icon/label tint: inactive icons and all four labels white on home dark only; selected and native avatar untouched.")

assert "actionBar.setTitle(getString(R.string.ArchivedChats));" in dialogs
assert "actionBar.setTitle(DialogObject.getName(community));" in dialogs
assert "SpannableStringBuilder ssb = new SpannableStringBuilder(getString(R.string.AppName));" in dialogs
brand = ET.parse(root / "res/values/hundredgram_brand.xml").getroot().find("string")
assert brand.get("name") == "hundredgram_app_name" and brand.get("translatable") == "false" and brand.text == "100Gram"
calls = (ui / "CallLogActivity.java").read_text()
menu = (ui / "HgNavigation.java").read_text()
assert "HgNavigation.populate(this," in dialogs and "populate(host,out)" in menu
assert "presentFragment(new ContactsActivity(null))" in menu and "presentFragment(new CallLogActivity())" in menu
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
