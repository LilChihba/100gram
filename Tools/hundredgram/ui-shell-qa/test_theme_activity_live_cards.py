"""Host regression for live Chat Settings cards. Synthetic native views; no Android/account/wallpaper access."""
import ast
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]
UI = ROOT / "TMessagesProj/src/main/java/org/telegram/ui"


def method(source, signature):
    start = source.index(signature)
    first = source.index("{", start)
    depth = 1
    end = first + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


class LiveChatSettingsCardsTest(unittest.TestCase):
    def test_section_ownership_and_native_theme_pipeline(self):
        activity = (UI / "ThemeActivity.java").read_text()
        create = method(activity, "public View createView(Context context)")
        self.assertIn("new RecyclerListView(context, getResourceProvider())", create)
        self.assertIn("listView.setSections();", create)
        self.assertIn("listView.setSectionsDrawBackground(true)", create)
        descriptions = method(activity, "public ArrayList<ThemeDescription> getThemeDescriptions()")
        self.assertNotIn("FLAG_CELLBACKGROUNDCOLOR", descriptions)
        self.assertIn("FLAG_LISTGLOWCOLOR", descriptions)
        keys = method(activity, "public void addThemeColorKeys(HashSet<Integer> keys)")
        for key in ("key_windowBackgroundWhite", "key_windowBackgroundGray"):
            self.assertIn("keys.add(Theme." + key + ")", keys)
        hook = method(activity, "public void onThemeColorsChanged()")
        self.assertIn("listView.invalidate()", hook)
        self.assertNotIn("setBackgroundColor(", hook)
        self.assertNotIn("notifyDataSetChanged(", hook)
        layout = (UI / "ActionBar/ActionBarLayout.java").read_text()
        frame = method(layout, "public void setThemeAnimationValue(float value)")
        self.assertIn("description.setColor(color, false, false)", frame)
        self.assertLess(frame.index("ThemeBind.updateAllForFrame("),
                        frame.index("notifyFragmentsThemeColorsChanged()"))
        bind = (UI / "ActionBar/ThemeBind.java").read_text()
        update = method(bind, "private static void visitUpdate(View view)")
        self.assertIn("((Theme.Colorable) view).updateColors()", update)
        self.assertIn("view.invalidate()", update)
        decoration = (UI / "Components/BitmapSectionsItemDecoration.java").read_text()
        self.assertIn("updateBackgroundColor()", method(decoration, "public void onDraw("))
        self.assertIn("parent.getSectionColorForDecoration()", method(decoration, "private int getSectionColor(float alpha)"))
        # Native message preview and its wallpaper retain their original constructor/path.
        self.assertIn("new ThemePreviewMessagesCell(mContext, parentLayout, 0)", activity)
        self.assertIn("new ThemePreviewMessagesCell(context, parentLayout, 0)", activity)

    def test_same_views_follow_theme_and_recycled_rows_stay_unpainted(self):
        # Reuse the established Theme fixture from the real graphite policy regression.
        existing = ast.parse((ROOT / "Tools/hundredgram-tests/graphite_palette.py").read_text())
        theme_stub = next(node.value for node in ast.walk(existing)
                          if isinstance(node, ast.Constant) and isinstance(node.value, str)
                          and "package org.telegram.ui.ActionBar;" in node.value
                          and "public class Theme {" in node.value)
        old = "public static int getColor(int k, ResourcesProvider r){return r!=null?r.getColor(k):k;}"
        self.assertIn(old, theme_stub)
        theme_stub = theme_stub.replace(old, """
    public static int rawWhite = key_windowBackgroundWhite, rawGray = key_windowBackgroundGray;
    public static int getColor(int k, ResourcesProvider r) {
      if (r != null) return r.getColor(k);
      return k == key_windowBackgroundWhite ? rawWhite : k == key_windowBackgroundGray ? rawGray : k;
    }
""")
        activity = (UI / "ThemeActivity.java").read_text()
        recycler = (UI / "Components/RecyclerListView.java").read_text()
        decoration = (UI / "Components/BitmapSectionsItemDecoration.java").read_text()
        description = (UI / "ActionBar/ThemeDescription.java").read_text()
        # The exact legacy write that obscured the correct decoration before this change.
        legacy = re.search(r"else if \(\(changeFlags & FLAG_CELLBACKGROUNDCOLOR\) != 0\) \{\s*(child\.setBackgroundColor\(color\);)", description)
        self.assertIsNotNone(legacy)
        harness = r"""
package org.telegram.ui;
import org.telegram.ui.ActionBar.Theme;
import static org.telegram.ui.ActionBar.Theme.*;
class BasePage {
    int themeUpdates;
    public void onThemeColorsChanged() { themeUpdates++; }
}
class HundredAppearance { static boolean graphite = true; }
public class LiveCardsProbe extends BasePage {
    static final class Color {
        static int alpha(int c) { return c >>> 24; }
    }
    static final class ColorUtils {
        static int setAlphaComponent(int c, int a) { return (c & 0x00ffffff) | (a << 24); }
        static int compositeColors(int fg, int bg) {
            // The regression samples opaque section cards, not animated row opacity.
            if (Color.alpha(fg) != 255) throw new AssertionError("nonopaque fixture");
            return fg;
        }
    }
    static final class Paint {
        int c;
        int getColor() { return c; }
        void setColor(int value) { c = value; }
    }
    static final class Row {
        Integer background; // Synthetic native ColorDrawable, null = section-owned background.
        void setBackgroundColor(int color) { background = color; }
    }
    static void legacyWrite(Row child, int color) {
""" + legacy.group(1) + r"""
    }
    static final class RecyclerListView {
        final ResourcesProvider resourcesProvider;
        int bitmapSectionsBackgroundColorKey = key_windowBackgroundGray;
        int invalidations;
        RecyclerListView(ResourcesProvider rp) { resourcesProvider = rp; }
        void invalidate() { invalidations++; }
""" + method(recycler, "int getSectionColorForDecoration()") + "\n" + method(recycler, "int getSectionsBackgroundColorForDecoration()") + r"""
    }
    static final class Decoration {
        final RecyclerListView parent;
        final Paint backgroundPaint = new Paint();
        Object cornerBitmap, cornerBitmapShader;
        float bitmapRadius = -1;
        Decoration(RecyclerListView list) { parent = list; }
""" + method(decoration, "private void updateBackgroundColor()") + "\n" + method(decoration, "private int getSectionColor(float alpha)") + r"""
        int sample(Row row) {
            updateBackgroundColor();
            return row.background != null ? row.background : getSectionColor(1f);
        }
    }
    RecyclerListView listView;
""" + method(activity, "public void onThemeColorsChanged()") + r"""
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static void assertCards(Decoration d, Row[] rows, int card, int backdrop) {
        for (Row row: rows) {
            check(row.background == null);
            check(d.sample(row) == card);
            check(d.backgroundPaint.getColor() == backdrop);
        }
    }
    public static void main(String[] args) {
        LiveCardsProbe page = new LiveCardsProbe();
        page.onThemeColorsChanged(); // no view yet: safe
        active = day; rawWhite = 0xfffefefe; rawGray = 0xffeeeeee;
        RecyclerListView sameList = new RecyclerListView(HundredGramGraphitePalette.settings(null));
        page.listView = sameList;
        Decoration d = new Decoration(sameList);
        Row[] sameRows = { new Row(), new Row(), new Row(), new Row() }; // visible/hidden/cached/scrap
        assertCards(d, sameRows, rawWhite, rawGray);
        d.cornerBitmap = new Object(); d.cornerBitmapShader = new Object(); d.bitmapRadius = 16f;

        // Theme switch *while the same page and row instances remain alive*.
        active = darkBlue; rawWhite = 0xff1e2935; rawGray = 0xff101923;
        page.onThemeColorsChanged();
        check(page.listView == sameList && sameList.invalidations == 1);
        assertCards(d, sameRows, 0xff232323, 0xff181818);
        check(d.cornerBitmap == null && d.cornerBitmapShader == null && d.bitmapRadius == -1f);

        Row legacy = new Row();
        legacyWrite(legacy, rawWhite);
        check(d.sample(legacy) == 0xff1e2935); // old raw row write obscured the correct card
        assertCards(d, sameRows, 0xff232323, 0xff181818);

        // Only a scope-selected stock dark theme uses graphite; native explicit accents/wallpaper/light retain color.
        active.a.id = 4;
        page.onThemeColorsChanged();
        assertCards(d, sameRows, rawWhite, rawGray);
        active.a.id = 0;
        active.overrideWallpaper = new Object();
        page.onThemeColorsChanged();
        assertCards(d, sameRows, rawWhite, rawGray);
        active.overrideWallpaper = null;
        page.onThemeColorsChanged();
        assertCards(d, sameRows, 0xff232323, 0xff181818);
        active = night;
        page.onThemeColorsChanged();
        assertCards(d, sameRows, 0xff232323, 0xff181818);
        active = day; rawWhite = 0xfffafafa; rawGray = 0xffeeeeee;
        page.onThemeColorsChanged();
        assertCards(d, sameRows, rawWhite, rawGray);
        check(page.listView == sameList && sameList.invalidations == 6);

        ResourcesProvider nativeOverride = k -> k == key_windowBackgroundWhite ? 0xff876543 : 0xff123456;
        RecyclerListView overrideList = new RecyclerListView(HundredGramGraphitePalette.settings(nativeOverride));
        active = night;
        assertCards(new Decoration(overrideList), sameRows, 0xff876543, 0xff123456);
        check(overrideList.resourcesProvider == nativeOverride);
        // An intentional inner preview/background is never cleared or recolored by the list hook.
        Row preview = new Row(); preview.background = 0xffabcdef;
        page.onThemeColorsChanged();
        check(d.sample(preview) == 0xffabcdef);
        System.out.println("PASS live Chat Settings decoration: same list and rows, graphite/light/custom/wallpaper transitions, legacy raw overlay reproduced; no new row fills");
    }
}
"""
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            (out / "Theme.java").write_text(theme_stub, encoding="utf-8")
            (out / "PluginRuntime.java").write_text(
                "package org.telegram.ui.hundredgram; public final class PluginRuntime {"
                " public static int color(int key) { return 0; } }", encoding="utf-8")
            (out / "LiveCardsProbe.java").write_text(harness, encoding="utf-8")
            javac = [shutil.which("javac")] if shutil.which("javac") else ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main"]
            subprocess.run(javac + ["-encoding", "UTF-8", "-d", str(out), str(out / "Theme.java"), str(out / "PluginRuntime.java"),
                str(UI / "HundredGramChatPalette.java"), str(UI / "HundredGramGraphitePalette.java"),
                str(out / "LiveCardsProbe.java")], check=True)
            subprocess.run(["java", "-cp", str(out), "org.telegram.ui.LiveCardsProbe"], check=True)


if __name__ == "__main__":
    unittest.main()
