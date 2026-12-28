#!/usr/bin/env python3
"""Execute the real palette policy without Android, against a minimal Theme API fixture."""
from pathlib import Path
import shutil
import subprocess
import tempfile

repo = Path(__file__).resolve().parents[2]
root = repo / "TMessagesProj/src/main/java/org/telegram/ui"
with tempfile.TemporaryDirectory() as tmp:
    p = Path(tmp)
    (p / "Theme.java").write_text("""
package org.telegram.ui.ActionBar;
public class Theme {
    public interface ResourcesProvider { int getColor(int key); default ResourcesProvider getWindowsProvider(){return this;} }
    public static final int key_windowBackgroundWhite=1,key_glass_targetMainTabs=2,key_glass_targetMainTopPanel=3,
      key_glass_tabSelected=4,key_glass_tabSelectedText=5,key_actionBarTabActiveText=6,key_glass_tabUnselected=7,key_actionBarTabUnactiveText=8,
      key_windowBackgroundGray=10,key_actionBarDefault=11,key_windowBackgroundWhiteBlackText=12,key_actionBarDefaultTitle=13,key_actionBarDefaultIcon=14,key_profile_title=15,key_windowBackgroundWhiteGrayText=16,key_windowBackgroundWhiteGrayText2=17,key_windowBackgroundWhiteGrayIcon=18,key_actionBarDefaultSubtitle=19,key_divider=20,key_listSelector=21,key_actionBarDefaultSelector=22;
    public static class ThemeAccent {
      public Object info,overrideWallpaper,pathToFile; public boolean home=true;
      public ThemeInfo parentTheme; public int id;
    }
    public static class ThemeInfo {
      public Object info,pathToFile,overrideWallpaper; public ThemeAccent a=new ThemeAccent(); public String name;
      public ThemeInfo(){this("Custom",4);}
      public ThemeInfo(String n,int id){name=n;a.parentTheme=this;a.id=id;}
      public ThemeAccent getAccent(boolean create){if(create)throw new AssertionError();return a;}}
    public static ThemeInfo darkBlue=new ThemeInfo("Dark Blue",0),night=new ThemeInfo("Night",0),
      blue=new ThemeInfo("Blue",99),day=new ThemeInfo("Day",9),arctic=new ThemeInfo("Arctic Blue",0),active;
    public static ThemeInfo getTheme(String s) {
        switch(s) {
            case "Night": return night; case "Dark Blue": return darkBlue;
            case "Blue": return blue; case "Day": return day; case "Arctic Blue": return arctic;
            default: return null;
        }
    }
    public static ThemeInfo getActiveTheme(){return active;}
    // Mirrors upstream Theme.isHome(): original factory accent ID depends on the built-in theme.
    public static boolean isHome(ThemeAccent a){
        return a.home && (a.parentTheme==blue && a.id==99 || a.parentTheme==day && a.id==9 ||
            (a.parentTheme==night || a.parentTheme==darkBlue) && a.id==0);
    }
    public static int getColor(int k, ResourcesProvider r){return r!=null?r.getColor(k):k;}
}""")
    (p / "Probe.java").write_text("""
package org.telegram.ui;
import static org.telegram.ui.ActionBar.Theme.*;
public class Probe {
    static void expect(boolean a){if(!a)throw new AssertionError();}
    static int c(int k){return HundredGramChatPalette.color(true,null,k);}
    static int g(int k){return HundredGramGraphitePalette.color(null,k);}
    static int p(boolean regular, boolean colored, ResourcesProvider provider, int key){
        return HundredGramGraphitePalette.profileColor(regular,colored,provider,key);
    }
    static void fallback(int k){expect(g(k)==k);expect(p(true,false,null,k)==k);}
    static boolean nativePlugin(){return HundredGramGraphitePalette.useNativePluginColors(active);}
    public static void main(String[] args) {
        expect(c(1)==1); fallback(key_windowBackgroundGray); expect(!nativePlugin());
        for(ThemeInfo info:new ThemeInfo[]{blue,day}) {
            active=info; expect(!nativePlugin()); // existing factory light manager
            int id=info.a.id; info.a.id=4; expect(nativePlugin()); info.a.id=id;
            info.overrideWallpaper=1;expect(nativePlugin());info.overrideWallpaper=null;
        }
        for(ThemeInfo info:new ThemeInfo[]{night,darkBlue}){
            active=info; expect(c(1)==0xff181818 && c(2)==0xff232323 && c(3)==0xff232323);
            expect(c(5)==0xff88bfff && c(8)==0xffcecece && c(55)==55);
            expect(g(key_windowBackgroundGray)==0xff181818 && g(key_actionBarDefault)==0xff181818);
            expect(g(key_windowBackgroundWhite)==0xff232323 && g(key_windowBackgroundWhiteBlackText)==0xfff4f4f4);
            expect(g(key_windowBackgroundWhiteGrayText2)==0xffcecece && g(key_divider)==0xff383838);
            expect(g(55)==55); // unrelated bubble / message / wallpaper key
            expect(!nativePlugin());
            // Exact failed AVD fixture, accent_current_darkblue.attheme=4. Also verify custom high IDs.
            info.a.id=4;expect(!HundredGramGraphitePalette.applies(null));expect(nativePlugin());info.a.id=0;
            info.a.id=101;expect(nativePlugin());info.a.id=0;
            ThemeAccent original=info.a;info.a=null;expect(nativePlugin());info.a=original;
            expect(p(true,false,null,key_windowBackgroundGray)==0xff101010);
            expect(p(true,false,null,key_actionBarDefault)==0xff101010);
            expect(p(true,false,null,key_windowBackgroundWhite)==0xff181818);
            expect(p(true,false,null,key_windowBackgroundWhiteBlackText)==0xfff4f4f4);
            expect(p(true,false,null,key_divider)==0xff383838);
            expect(p(true,true,null,key_windowBackgroundWhite)==key_windowBackgroundWhite); // colored peer
            expect(p(false,false,null,key_windowBackgroundGray)==key_windowBackgroundGray); // non-user
            expect(p(true,false,k->999,key_windowBackgroundWhite)==999); // custom provider
            expect(p(true,false,null,55)==55);
            ResourcesProvider custom=k->999, local=HundredGramGraphitePalette.settings(null);
            expect(HundredGramGraphitePalette.settings(custom)==custom);
            expect(HundredGramGraphitePalette.color(custom,key_windowBackgroundGray)==999);
            expect(local.getColor(key_windowBackgroundGray)==0xff181818 && local.getWindowsProvider()==null);
            expect(HundredGramChatPalette.color(false,null,1)==1);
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
    subprocess.run(javac + ["-d", tmp, str(p/"Theme.java"), str(root/"HundredGramChatPalette.java"), str(root/"HundredGramGraphitePalette.java"), str(p/"Probe.java")], check=True)
    subprocess.run(["java", "-cp", tmp, "org.telegram.ui.Probe"], check=True)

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
print("Chat palette: stock Night/Dark Blue only; custom/light/other fragment, wallpaper, accent and delegated providers preserved. Approximate text contrast %.1f:1 / %.1f:1." % (a,b))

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
assert "userId != 0 && chatId == 0 && !isTopic && !isBot && !isSettings()" in profile
assert "infoStartRow = rowCount;" in profile and "infoEndRow = rowCount - 1;" in profile
info = profile.split("infoStartRow = rowCount;", 1)[1].split("infoEndRow = rowCount - 1;", 1)[0]
for row in ("phoneRow", "userInfoRow", "usernameRow", "identityRow", "birthdayRow"):
    assert row + " = rowCount++" in info
assert "musicBannerRow = rowCount++" not in info
draw_bg = recycler.split("public static void drawBackgroundRect(", 1)[1].split("public void drawBackgroundRect(", 1)[0]
assert "Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider)" in draw_bg
assert "canvas.drawRoundRect" in draw_bg and "sectionBackgroundPath.addRoundRect" in draw_bg
assert contrast(0xf4f4f4,0x181818)>=4.5 and contrast(0xcecece,0x181818)>=4.5
print("Profile info card: actual rounded draw callback bound to scoped provider, #101010/#181818; native rows and gradient/clipping retained.")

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
