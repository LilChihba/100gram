"""Shared host fixture for the actual 100Gram palette and live card tests."""
import re

THEME = """
package org.telegram.ui.ActionBar;
import android.util.SparseIntArray;

public class Theme {
    // EXTRA_KEYS
    public interface ResourcesProvider { int getColor(int key); default ResourcesProvider getWindowsProvider(){return this;} }
    public static final int key_windowBackgroundWhite=1,key_glass_targetMainTabs=2,key_glass_targetMainTopPanel=3,
      key_glass_tabSelected=4,key_glass_tabSelectedText=5,key_actionBarTabActiveText=6,key_glass_tabUnselected=7,key_actionBarTabUnactiveText=8,
      key_windowBackgroundGray=10,key_actionBarDefault=11,key_windowBackgroundWhiteBlackText=12,key_actionBarDefaultTitle=13,key_actionBarDefaultIcon=14,key_profile_title=15,key_windowBackgroundWhiteGrayText=16,key_windowBackgroundWhiteGrayText2=17,key_windowBackgroundWhiteGrayIcon=18,key_actionBarDefaultSubtitle=19,key_divider=20,key_listSelector=21,key_actionBarDefaultSelector=22,
      key_graySection=100,key_dialogTextBlack=101,key_chats_name=102,key_windowBackgroundWhiteGrayText3=103,key_windowBackgroundWhiteGrayText4=104,key_windowBackgroundWhiteGrayText5=105,key_windowBackgroundWhiteGrayText6=106,key_windowBackgroundWhiteGrayText7=107,key_windowBackgroundWhiteGrayText8=108,key_windowBackgroundWhiteHintText=109,key_dialogTextGray=110,key_dialogTextGray2=111,key_dialogTextGray3=112,key_graySectionText=113,key_profile_tabText=114,key_chats_message=115,key_chats_date=116,key_settings_listSelector=117,key_windowBackgroundWhiteBlueText=118,key_windowBackgroundWhiteBlueText2=119,key_windowBackgroundWhiteBlueText3=120,key_windowBackgroundWhiteBlueText4=121,key_windowBackgroundWhiteBlueText5=122,key_windowBackgroundWhiteBlueText6=123,key_windowBackgroundWhiteBlueText7=124,key_windowBackgroundWhiteBlueIcon=125,key_windowBackgroundWhiteBlueHeader=126,key_windowBackgroundWhiteBlueButton=127,key_windowBackgroundWhiteValueText=128,key_windowBackgroundWhiteLinkText=129,key_windowBackgroundWhiteLinkSelection=130,key_chat_messageLinkIn=131,key_chat_linkSelectBackground=132,key_profile_tabSelectedText=133,key_text_RedRegular=134,key_avatar_nameInMessageGreen=135,key_emptyListPlaceholder=136,key_switchTrack=137,key_switchTrackChecked=138,key_switch2TrackChecked=139;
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
    public static SparseIntArray currentColors, colorsBeforeGraphite;
    public static int rawWhite = key_windowBackgroundWhite, rawGray = key_windowBackgroundGray;
    public static int getColor(int k, ResourcesProvider r) {
        if (r != null) return r.getColor(k);
        // Recreate the table for each fixture state, including edits to accent and wallpaper.
        SparseIntArray colors = new SparseIntArray();
        colors.put(key_windowBackgroundWhite, rawWhite);
        colors.put(key_windowBackgroundGray, rawGray);
        // PUBLISH_TABLE
        return currentColors.get(k, k);
    }
}"""


def write_fixture(out, ui):
    (out / "SparseIntArray.java").write_text("""
package android.util;
public class SparseIntArray {
    private final java.util.Map<Integer,Integer> values = new java.util.HashMap<>();
    public SparseIntArray clone() {
        SparseIntArray copy = new SparseIntArray();
        copy.values.putAll(values);
        return copy;
    }
    public void put(int key, int value) { values.put(key, value); }
    public int get(int key, int fallback) { return values.getOrDefault(key, fallback); }
}
""")
    # Keep the original numbered keys used by the policy tests, and import the remaining
    # actual key names so a typo in a production reference fails javac.
    source = (ui / "ActionBar/Theme.java").read_text()
    keys = re.findall(r"public static final int (key_\w+) =", source)
    start = source.index("if (org.telegram.ui.HundredGramGraphitePalette.applies(null))", source.index("public static void refreshThemeColors(boolean"))
    end = source.index("currentColors = colors;", start) + len("currentColors = colors;")
    theme = THEME.replace("// PUBLISH_TABLE", source[start:end])
    known = set(re.findall(r"(key_\w+)=", THEME))
    extra = [key for key in keys if key not in known]
    fields = ", ".join(f"{key}={i}" for i, key in enumerate(extra, 200))
    (out / "Theme.java").write_text(theme.replace("// EXTRA_KEYS", "public static final int " + fields + ";"))
