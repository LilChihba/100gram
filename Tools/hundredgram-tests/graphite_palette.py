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
    public static class ThemeAccent {public Object info,overrideWallpaper,pathToFile; public boolean home=true;}
    public static class ThemeInfo {public Object info,pathToFile,overrideWallpaper; public ThemeAccent a=new ThemeAccent();
      public ThemeAccent getAccent(boolean create){if(create)throw new AssertionError();return a;}}
    public static ThemeInfo darkBlue=new ThemeInfo(),night=new ThemeInfo(),active;
    public static ThemeInfo getTheme(String s){return "Night".equals(s)?night:darkBlue;}
    public static ThemeInfo getActiveTheme(){return active;}
    public static boolean isHome(ThemeAccent a){return a.home;}
    public static int getColor(int k, ResourcesProvider r){return r!=null?r.getColor(k):k;}
}""")
    (p / "Probe.java").write_text("""
package org.telegram.ui;
import static org.telegram.ui.ActionBar.Theme.*;
public class Probe {
    static void expect(boolean a){if(!a)throw new AssertionError();}
    static int c(int k){return HundredGramChatPalette.color(true,null,k);}
    static int g(int k){return HundredGramGraphitePalette.color(null,k);}
    static void fallback(int k){expect(g(k)==k);}
    public static void main(String[] args) {
        expect(c(1)==1); fallback(key_windowBackgroundGray);
        for(ThemeInfo info:new ThemeInfo[]{night,darkBlue}){
            active=info; expect(c(1)==0xff181818 && c(2)==0xff232323 && c(3)==0xff232323);
            expect(c(5)==0xff88bfff && c(8)==0xffcecece && c(55)==55);
            expect(g(key_windowBackgroundGray)==0xff181818 && g(key_actionBarDefault)==0xff181818);
            expect(g(key_windowBackgroundWhite)==0xff232323 && g(key_windowBackgroundWhiteBlackText)==0xfff4f4f4);
            expect(g(key_windowBackgroundWhiteGrayText2)==0xffcecece && g(key_divider)==0xff383838);
            expect(g(55)==55); // unrelated bubble / message / wallpaper key
            ResourcesProvider custom=k->999, local=HundredGramGraphitePalette.settings(null);
            expect(HundredGramGraphitePalette.settings(custom)==custom);
            expect(HundredGramGraphitePalette.color(custom,key_windowBackgroundGray)==999);
            expect(local.getColor(key_windowBackgroundGray)==0xff181818 && local.getWindowsProvider()==null);
            expect(HundredGramChatPalette.color(false,null,1)==1);
            expect(HundredGramChatPalette.color(true,k->123,1)==123);
            info.a.home=false;expect(c(2)==2); fallback(key_windowBackgroundGray);info.a.home=true;
            info.info=1;expect(c(1)==1);fallback(key_windowBackgroundGray);info.info=null;
            info.pathToFile=1;expect(c(1)==1);fallback(key_windowBackgroundGray);info.pathToFile=null;
            info.overrideWallpaper=1;expect(c(1)==1);fallback(key_windowBackgroundGray);info.overrideWallpaper=null;
            info.a.overrideWallpaper=1;expect(c(1)==1);fallback(key_windowBackgroundGray);info.a.overrideWallpaper=null;
            info.a.pathToFile=1;expect(c(1)==1);fallback(key_windowBackgroundGray);info.a.pathToFile=null;
            info.a.info=1;expect(c(1)==1);fallback(key_windowBackgroundGray);info.a.info=null;
        }
        active=new ThemeInfo();expect(c(1)==1 && c(2)==2); fallback(key_windowBackgroundGray);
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
