#!/usr/bin/env python3
"""Execute the real palette policy without Android, against a minimal Theme API fixture."""
from pathlib import Path
import shutil
import subprocess
import tempfile

from graphite_fixture import write_fixture

repo = Path(__file__).resolve().parents[2]
root = repo / "TMessagesProj/src/main/java/org/telegram/ui"
with tempfile.TemporaryDirectory() as tmp:
    p = Path(tmp)
    (p / "PluginRuntime.java").write_text("""
package org.telegram.ui.hundredgram;
public final class PluginRuntime { public static int color(int key) { return 0; } }
""")
    write_fixture(p, root)
    sheet = (root / "ActionBar/BottomSheet.java").read_text()
    start = sheet.index("    private int resolveNavigationBarColor()")
    resolve_bar = sheet[start:sheet.index("\n    }", start)+6]
    assert sheet.count("backgroundPaint.setColor(resolveNavigationBarColor());") == 2
    assert "blendARGB(color, resolveNavigationBarColor(), t)" in sheet
    (p / "Probe.java").write_text("""
package org.telegram.ui;
import org.telegram.ui.ActionBar.Theme;
import static org.telegram.ui.ActionBar.Theme.*;
class HundredAppearance { static boolean graphite = true; }
public class Probe {
    ResourcesProvider resourcesProvider;
    int navBarColorKey=key_windowBackgroundGray, backgroundColorKey=key_dialogBackground, navBarColor=0xff121212;
    Object themedBackgroundFilter=new Object();
    class Shadow {
        Object filter=themedBackgroundFilter;
        Object getColorFilter(){return filter;}
    }
    Shadow shadowDrawable=new Shadow();
    int getThemedColor(int key){return getColor(key,resourcesProvider);}
""" + resolve_bar + """
    void checkNavigation() {
        expect(resolveNavigationBarColor()==0xff232323);
        backgroundColorKey=key_dialogGiftsBackground;
        expect(resolveNavigationBarColor()==0xff181818);
        backgroundColorKey=key_dialogBackground;
        shadowDrawable.filter=null;
        expect(resolveNavigationBarColor()==0xff181818);
        shadowDrawable.filter=themedBackgroundFilter;
        resourcesProvider=k->777;
        expect(resolveNavigationBarColor()==777);
        resourcesProvider=null;
        HundredAppearance.graphite=false;
        expect(resolveNavigationBarColor()==key_windowBackgroundGray);
        HundredAppearance.graphite=true;
        navBarColorKey=-1;
        expect(resolveNavigationBarColor()==navBarColor);
    }
    static void expect(boolean a){if(!a)throw new AssertionError();}
    static int c(int k){return HundredGramChatPalette.color(true,null,k);}
    static int g(int k){return HundredGramGraphitePalette.color(null,k);}
    static int p(boolean regular, boolean colored, ResourcesProvider provider, int key){
        return HundredGramGraphitePalette.profileColor(regular,colored,provider,key);
    }
    static int body(boolean user, ResourcesProvider delegated, int key){
        return HundredGramGraphitePalette.profileBodyColor(user,delegated,key);
    }
    static void fallback(int k){
        expect(g(k)==k); expect(p(true,false,null,k)==k);
        expect(!HundredGramGraphitePalette.profileBodyApplies(true)&&body(true,null,k)==k&&body(true,key->777,k)==777);
    }
    static boolean nativePlugin(){return HundredGramGraphitePalette.useNativePluginColors(active);}
    public static void main(String[] args) {
        expect(c(1)==1); fallback(key_windowBackgroundGray); expect(!nativePlugin());
        for(ThemeInfo info:new ThemeInfo[]{blue,day}) {
            active=info; expect(!nativePlugin()); // existing factory light manager
            expect(!HundredGramGraphitePalette.profileBodyApplies(true));
            expect(body(true,key->777,key_windowBackgroundGray)==777);
            int id=info.a.id; info.a.id=4; expect(nativePlugin()); info.a.id=id;
            info.overrideWallpaper=1;expect(nativePlugin());info.overrideWallpaper=null;
        }
        for(ThemeInfo info:new ThemeInfo[]{night,darkBlue}){
            active=info; expect(c(1)==0xff181818 && c(2)==0xff232323 && c(3)==0xff232323);
            expect(colorsBeforeGraphite != null);
            expect(colorsBeforeGraphite.get(key_windowBackgroundWhite, -1)==rawWhite);
            expect(colorsBeforeGraphite.get(key_windowBackgroundGray, -1)==rawGray);
            new Probe().checkNavigation();
            expect(c(5)==0xff88bfff && c(8)==0xffcecece && c(55)==55);
            expect(g(key_windowBackgroundGray)==0xff181818 && g(key_actionBarDefault)==0xff181818);
            expect(g(key_windowBackgroundWhite)==0xff232323 && g(key_windowBackgroundWhiteBlackText)==0xfff4f4f4);
            expect(g(key_windowBackgroundWhiteGrayText2)==0xffcecece && g(key_divider)==0xff383838);
            expect(g(55)==55); // unrelated bubble / message / wallpaper key
            for(int key : new int[]{key_windowBackgroundGray, key_dialogBackgroundGray,
                    key_dialogGiftsBackground, key_premiumGradientBackground1, key_premiumGradientBackground4,
                    key_actionBarDefaultSubmenuSeparator}) {
                expect(getColor(key, null)==0xff181818 && g(key)==getColor(key,null));
            }
            for(int key : new int[]{key_windowBackgroundWhite, key_dialogBackground,
                    key_actionBarDefaultSubmenuBackground, key_graySection, key_glass_targetMainTopPanel,
                    key_glass_targetMainTabs, key_chat_emojiPanelBackground, key_chat_messagePanelBackground}) {
                expect(getColor(key, null)==0xff232323);
                expect(getColor(key,HundredGramGraphitePalette.settings(null))==0xff232323);
                expect(getColor(key,k->777)==777);
            }
            for(int key : new int[]{key_chat_wallpaper, key_chat_inBubble, key_chat_outBubble,
                    key_premiumGradient1, key_starsGradient1}) expect(getColor(key,null)==key);
            HundredAppearance.graphite=false;
            fallback(key_windowBackgroundGray);
            expect(g(key_dialogBackground)==key_dialogBackground && c(1)==1);
            expect(colorsBeforeGraphite == null);
            HundredAppearance.graphite=true;
            expect(!nativePlugin());
            // Exact failed AVD fixture, accent_current_darkblue.attheme=4. Also verify custom high IDs.
            info.a.id=4;expect(!HundredGramGraphitePalette.applies(null));expect(nativePlugin());info.a.id=0;
            info.a.id=101;expect(nativePlugin());info.a.id=0;
            ThemeAccent original=info.a;info.a=null;expect(nativePlugin());info.a=original;
            expect(p(true,false,null,key_windowBackgroundGray)==0xff181818);
            expect(p(true,false,null,key_actionBarDefault)==0xff181818);
            expect(p(true,false,null,key_windowBackgroundWhite)==0xff232323);
            expect(p(true,false,null,key_windowBackgroundWhiteBlackText)==0xfff4f4f4);
            expect(p(true,false,null,key_divider)==0xff383838);
            expect(p(true,true,null,key_windowBackgroundWhite)==0xff232323); // native fallback uses the global table
            expect(p(false,false,null,key_windowBackgroundGray)==0xff181818); // non-user
            expect(p(true,false,k->999,key_windowBackgroundWhite)==999); // custom provider
            expect(p(true,false,null,55)==55);
            // Self and other user pages share the same body policy; a chat-derived provider
            // and the presence of a decorative peer hero are not inputs to this body decision.
            expect(HundredGramGraphitePalette.profileBodyApplies(true));
            expect(!HundredGramGraphitePalette.profileBodyApplies(false));
            for(ResourcesProvider delegated:new ResourcesProvider[]{null,key->777}) {
                expect(body(true,delegated,key_windowBackgroundGray)==0xff181818);
                expect(body(true,delegated,key_actionBarDefault)==0xff181818);
                expect(body(true,delegated,key_windowBackgroundWhite)==0xff232323);
                expect(body(true,delegated,key_windowBackgroundWhiteBlackText)==0xfff4f4f4);
                expect(body(true,delegated,key_windowBackgroundWhiteGrayText2)==0xffcecece);
                expect(body(true,delegated,key_divider)==0xff383838);
                expect(body(true,delegated,key_windowBackgroundWhiteBlueText)==key_windowBackgroundWhiteBlueText);
                expect(body(true,delegated,55)==(delegated==null?55:777)); // unrelated message key
            }
            expect(body(false,key->777,key_windowBackgroundWhite)==777); // channels/topics/settings
            expect(p(true,true,key->777,key_windowBackgroundGray)==777); // native colored hero
            expect(p(true,false,key->777,key_windowBackgroundWhite)==777); // native chat-derived hero
            ResourcesProvider custom=k->999, local=HundredGramGraphitePalette.settings(null);
            expect(HundredGramGraphitePalette.settings(custom)==custom);
            expect(HundredGramGraphitePalette.color(custom,key_windowBackgroundGray)==999);
            expect(local.getColor(key_windowBackgroundGray)==0xff181818 && local.getWindowsProvider()==null);
            expect(HundredGramChatPalette.color(false,null,1)==0xff232323);
            expect(HundredGramChatPalette.color(true,k->123,1)==123);
            info.a.home=false;expect(c(2)==2); fallback(key_windowBackgroundGray);expect(nativePlugin());info.a.home=true;
            info.info=1;expect(c(1)==1);fallback(key_windowBackgroundGray);expect(nativePlugin());info.info=null;
            info.pathToFile=1;expect(c(1)==1);fallback(key_windowBackgroundGray);expect(nativePlugin());info.pathToFile=null;
            info.overrideWallpaper=1;expect(c(1)==1);fallback(key_windowBackgroundGray);expect(nativePlugin());info.overrideWallpaper=null;
            info.a.overrideWallpaper=1;expect(c(1)==1);fallback(key_windowBackgroundGray);expect(nativePlugin());info.a.overrideWallpaper=null;
            info.a.pathToFile=1;expect(c(1)==1);fallback(key_windowBackgroundGray);expect(nativePlugin());info.a.pathToFile=null;
            info.a.info=1;expect(c(1)==1);fallback(key_windowBackgroundGray);expect(nativePlugin());info.a.info=null;
        }
        active=new ThemeInfo();expect(c(1)==1 && c(2)==2); fallback(key_windowBackgroundGray); expect(nativePlugin());
        active=arctic; expect(nativePlugin());
        expect(HundredGramGraphitePalette.settings(null).getColor(key_windowBackgroundWhite)==key_windowBackgroundWhite);
    }
}""")
    javac = [shutil.which("javac")] if shutil.which("javac") else ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main"]
    subprocess.run(javac + ["-d", tmp, str(p/"Theme.java"), str(p/"SparseIntArray.java"), str(p/"PluginRuntime.java"), str(root/"HundredGramChatPalette.java"), str(root/"HundredGramGraphitePalette.java"), str(p/"Probe.java")], check=True)
    subprocess.run(["java", "-cp", tmp, "org.telegram.ui.Probe"], check=True)

theme_src = (root / "ActionBar/Theme.java").read_text()
refresh = theme_src.split("public static void refreshThemeColors(boolean bg, boolean messages)", 1)[1]
assert refresh.index("accent.fillAccentColors") < refresh.index("HundredGramGraphitePalette.applyTo(colors)") < refresh.index("currentColors = colors;") < refresh.index("applyCommonTheme();")
assert "colorsBeforeGraphite != null ? colorsBeforeGraphite.clone() : currentColors" in theme_src
assert "Theme.refreshThemeColors(false, true)" in (root / "AppearancePanel.java").read_text()
print("Global graphite: direct reads, settings, sheets, menus, bars, gradients and toggle passed.")

def luminance(rgb):
    x = [(rgb >> shift & 255) / 255.0 for shift in (16,8,0)]
    lin = [value / 12.92 if value <= 0.04045 else ((value + 0.055) / 1.055)**2.4 for value in x]
    return sum(a*b for a,b in zip(lin,[0.2126,0.7152,0.0722]))
def contrast(text, bg):
    return (luminance(text)+0.05)/(luminance(bg)+0.05)
a = contrast(0xcecece,0x232323)
# Native selected glass adds a 9% blue selection overlay to the pill.
b = contrast(0x88bfff,0x2c3137)
assert min(a,b)>=4.5
print("Chat palette: stock Night/Dark Blue only; custom/light, wallpaper, accent and delegated providers preserved. Approximate text contrast %.1f:1 / %.1f:1." % (a,b))

assert contrast(0xf4f4f4,0x232323)>=4.5 and contrast(0xcecece,0x181818)>=4.5
assert contrast(0xcecece,0x232323)>=4.5
print("Settings/profile graphite: contrast safe; wallpaper, remote and accent overrides and delegated providers preserved.")

# The production callback, not just its Theme helper, must use the scoped palette
# for a rounded section. Section grouping and per-peer gradient draw stay native.
profile = (root / "ProfileActivity.java").read_text()
recycler = (root / "Components/RecyclerListView.java").read_text()
draw = profile.split("private void drawBackdropCard(", 1)[1].split("private class TopView", 1)[0]
assert "RecyclerListView.drawBackgroundRect(canvas, rect, topRadius, bottomRadius," in draw
assert "alpha * (1f - colored), getResourceProvider());" in draw
assert "backdrop.drawSection(canvas, rect, topRadius, bottomRadius, alpha * colored" in draw
assert "listView.setSectionsBackgroundDrawer" in profile
assert "drawBackdropCard(canvas, listView, rect, topRadius, bottomRadius, alpha)" in profile
assert "resourcesProvider != null || !isHundredGramUserProfile() ? resourcesProvider : profileSurfaceColors" in profile
assert "peerColor != null || getBackdropProgress() > 0f" in profile
scope = profile.split("private boolean isHundredGramUserProfile()", 1)[1].split("private boolean drawsGraphiteProfileBody", 1)[0]
assert "userId != 0 && chatId == 0 && !isTopic && !isSettings()" in scope
assert all(x not in scope for x in ("isBot", "myProfile", "hasMainTabs", "contact", "peerColor", "resourcesProvider"))
body_guard = profile.split("private boolean drawsGraphiteProfileBody()", 1)[1].split("@Override", 1)[0]
assert "HundredGramGraphitePalette.profileBodyApplies(isHundredGramUserProfile())" in body_guard
assert "HundredGramGraphitePalette.profileBodyColor(isHundredGramUserProfile(), resourcesProvider, key)" in profile
assert "if (drawsGraphiteProfileBody()) {\n            RecyclerListView.drawBackgroundRect(canvas, rect, topRadius, bottomRadius, alpha, profileBodyChromeColors);\n            return;" in draw
screen = profile.split("private void drawScreenBackground(Canvas canvas)", 1)[1].split("public boolean hasOverlappingRendering", 1)[0]
assert "if (drawsGraphiteProfileBody())" in screen
assert screen.index("profileBodyChromeColors.getColor(Theme.key_windowBackgroundGray)") < screen.index("backdrop.draw(canvas, colored)")
assert "canvas.drawRect(0, 0, getMeasuredWidth(), getMeasuredHeight(), grayPaint);\n                    return;" in screen
content = profile.split("private int getContentColor(int key)", 1)[1].split("private void updateContentLight", 1)[0]
assert "if (drawsGraphiteProfileBody()) {\n            return profileBodyChromeColors.getColor(key);" in content
capture = profile.split("iBlur3Capture = (c, p) ->", 1)[1].split("setupHeaderGlass();", 1)[0]
assert "if (graphiteBody)" in capture and "profileBodyChromeColors.getColor(Theme.key_windowBackgroundGray)" in capture
assert "topView.drawForCapture(canvas)" in capture and "captureHeaderImage(avatarsViewPager" in capture
hero = profile.split("private class TopView", 1)[1].split("private class OverlaysView", 1)[0]
assert "canvas.clipRect(0, 0, getMeasuredWidth(), y1)" in hero
assert "backdrop.draw(canvas, progressToGradient)" in hero
assert "StarGiftPatterns.drawProfileAnimatedPattern" in hero
assert "infoStartRow = rowCount;" in profile and "infoEndRow = rowCount - 1;" in profile
info = profile.split("infoStartRow = rowCount;", 1)[1].split("infoEndRow = rowCount - 1;", 1)[0]
for row in ("phoneRow", "userInfoRow", "usernameRow", "identityRow", "birthdayRow"):
    assert row + " = rowCount++" in info
assert "musicBannerRow = rowCount++" not in info
draw_bg = recycler.split("public static void drawBackgroundRect(", 1)[1].split("public void drawBackgroundRect(", 1)[0]
assert "Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider)" in draw_bg
assert "canvas.drawRoundRect" in draw_bg and "sectionBackgroundPath.addRoundRect" in draw_bg
assert contrast(0xf4f4f4,0x232323)>=4.5 and contrast(0xcecece,0x232323)>=4.5
print("Profile body/info: all user routes, including other peers with explicit chat providers; #181818/#232323 uniform body/card and native decorative hero, exact draw/card/capture branches retained.")

# Verify the actual standalone manager's color selection invokes the tested accent predicate,
# applies theme colors on that branch, and keeps the original fixed light and graphite paths.
manager = (root / "hundredgram/PluginManagerActivity.java").read_text()
palette = manager.split("protected void onCreate(Bundle state)", 1)[1].split("LinearLayout outer", 1)[0]
assert "HundredGramGraphitePalette.useNativePluginColors(activeTheme)" in palette
assert "currentAccentId >" not in palette
native = palette.split("if (HundredGramGraphitePalette.useNativePluginColors(activeTheme))", 1)[1].split("if (HundredGramGraphitePalette.applies(null))", 1)[0]
assert "bg = Theme.getColor(Theme.key_windowBackgroundGray)" in native
assert "panel = Theme.getColor(Theme.key_windowBackgroundWhite)" in native
assert "bg = night ? Color.BLACK : 0xFFF2F2F7" in palette
assert "bg = HundredGramGraphitePalette.SURFACE" in palette and "panel = HundredGramGraphitePalette.CARD" in palette
print("Plugin manager theme: exact non-home built-in accent #4 regression fixed; factory light/dark, explicit themes, wallpaper and native panel bindings checked.")

# Confirm actual root/list/section bindings of native settings destinations, not just
# a uniform constant in the helper. No chat or wallpaper preview is recolored.
helper = (root / "HundredGramGraphitePalette.java").read_text()
assert "PROFILE_SURFACE = SURFACE" in helper and "PROFILE_CARD = CARD" in helper
fade = profile.split("private void updateHeaderFadeColor()", 1)[1].split("private void drawBackdropCard(", 1)[0]
assert "ColorUtils.blendARGB(color, backdrop.getTopColor(), colored)" in fade
assert "profileBodyChromeColors.getColor(Theme.key_windowBackgroundGray), getHeaderSimpleFactor()" in fade
local_lists = ["ThemeActivity.java","SessionsActivity.java","LanguageSelectActivity.java","LiteModeSettingsActivity.java","FiltersSetupActivity.java","PrivacyControlActivity.java","PrivacyUsersActivity.java","NotificationsCustomSettingsActivity.java","DataAutoDownloadActivity.java","SaveToGallerySettingsActivity.java","ProxyListActivity.java","FilterCreateActivity.java","ChangeUsernameActivity.java","CacheControlActivity.java"]
for name in local_lists:
    activity = (root / name).read_text()
    assert "HundredGramGraphitePalette.settings(super.getResourceProvider())" in activity, name
    assert "new RecyclerListView(context, getResourceProvider())" in activity, name
for name in ("NotificationsSettingsActivity.java", "PrivacySettingsActivity.java", "DataSettingsActivity.java"):
    activity = (root / name).read_text()
    assert "HundredGramGraphitePalette.settings(super.getResourceProvider())" in activity
    assert "new RecyclerListView(context, getResourceProvider())" in activity
for name in ("UserInfoActivity.java", "PasskeysActivity.java", "AutoDeleteMessagesActivity.java"):
    assert "HundredGramGraphitePalette.settings(super.getResourceProvider())" in (root / name).read_text()
auto = (root / "AutoDeleteMessagesActivity.java").read_text()
assert "new SectionsScrollView(getContext(), mainContainer, getResourceProvider())" in auto
assert "ThemeBind.backgroundColor(checkBoxContainer, Theme.key_windowBackgroundWhite, getResourceProvider())" in auto
sound = (root / "NotificationsSoundActivity.java").read_text()
assert "HundredGramGraphitePalette.settings(resourcesProvider)" in sound
assert "new RecyclerListView(context, getResourceProvider())" in sound
usage = (root / "DataUsage2Activity.java").read_text()
assert "HundredGramGraphitePalette.settings(resourcesProvider)" in usage
assert "super(context, DataUsage2Activity.this.getResourceProvider())" in usage
theme = (root / "ThemeActivity.java").read_text()
assert "new ThemePreviewMessagesCell(context, parentLayout, 0)" in theme and "new ThemePreviewMessagesCell(mContext, parentLayout, 0)" in theme
hub = (root / "HundredGramSettingsActivity.java").read_text()
assert "int base = getThemedColor(Theme.key_windowBackgroundGray)" in hub
assert "int white = getThemedColor(Theme.key_windowBackgroundWhite)" in hub
assert "boolean dark = !HundredGramGraphitePalette.applies(getResourceProvider())" in hub
assert "HundredGramGraphitePalette.SURFACE" not in hub and "HundredGramGraphitePalette.CARD" not in hub
print("Uniform graphite: profile and direct/subordinate settings use #181818 roots, #232323 cards; native chat preview, hero and custom providers retained.")

# Static nested UI types cannot dereference a nonexistent Activity.this. The folder
# bottom sheet keeps its own inherited provider, and RoundingCell has explicit injection
# with the existing Context-only public constructor preserved for other call sites.
filter_create = (root / "FilterCreateActivity.java").read_text()
invites = filter_create.split("public static class FilterInvitesBottomSheet", 1)[1]
assert "ThemeBind.backgroundColor(view, Theme.key_windowBackgroundGray, FilterInvitesBottomSheet.this.resourcesProvider)" in invites
assert "ThemeBind.backgroundColor(view, Theme.key_windowBackgroundGray, getResourceProvider())" not in invites
rounding = usage.split("public static class RoundingCell", 1)[1].split("class Cell extends FrameLayout", 1)[0]
assert "DataUsage2Activity.this" not in rounding
assert "private final Theme.ResourcesProvider resourcesProvider;" in rounding
assert "public RoundingCell(Context context) {\n            this(context, null);" in rounding
assert "public RoundingCell(Context context, Theme.ResourcesProvider resourcesProvider)" in rounding
assert rounding.count("Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider)") == 2
assert "new RoundingCell(getContext(), ListView.this.resourcesProvider)" in usage
print("Static provider regression: sheet owns its provider, data-usage rounding cell retains native constructor and receives list provider.")
