"""Exercise the actual production DialogsActivity Back method in a host fixture."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]
SOURCE = ROOT / "TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java"


class EmptySearchBackTest(unittest.TestCase):
    def test_expanded_search_and_predictive_back(self):
        src = SOURCE.read_text()
        start = src.index("    public boolean onBackPressed(boolean invoked) {")
        end = src.index("\n    @Override", start)
        method = src[start:end]
        self.assertIn("else if (searching || animatorSearchVisible.getValue())", method)
        self.assertIn("public void onSearchExpand() {\n                searching = true;", src)

        # Compile the complete production Back method, with lightweight stand-ins
        # only for Android views and unrelated native dialog/selection branches.
        # No mock replacement of the actual search condition or collapse body.
        fixture = """
class Base {
    int passed;
    public boolean onBackPressed(boolean invoked) { passed++; return true; }
}
class SearchBackProbe extends Base {
    static class View { static final int VISIBLE=0; }
    static class Peer { boolean onBackPressed(boolean invoked) { return true; } }
    static class Right {
        boolean hasFragment(){return false;}
        Peer getFragment(){return new Peer();}
        void finishPreview(){}
    }
    static class Options { void dismiss(){} }
    static class Tabs {
        boolean isEditing(){return false;} void setIsEditing(boolean value){}
        int getVisibility(){return View.VISIBLE;}
        boolean isAnimatingIndicator(){return false;}
        boolean isFirstTabSelected(){return true;}
        void selectFirstTab(){}
    }
    static class ActionBar { boolean isActionModeShowed(){return false;} }
    static class SearchPager {
        int getVisibility(){return View.VISIBLE;}
        void updateTabs(){}
        void hideActionMode(){}
    }
    static class Animator {
        boolean value;
        boolean getValue(){ return value; }
    }
    static class Comment { boolean isPopupShowing(){return false;} void hidePopup(boolean value){} }
    static class Stories {
        boolean isFullExpanded(){return false;}
        boolean scrollToFirst(){return false;}
    }
    boolean searching, tabsAnimationInProgress, startedTracking;
    int clearText, collapse, clearFocus;
    Right rightSlidingDialogContainer=new Right();
    Options filterOptions=null;
    Tabs filterTabsView=null;
    ActionBar actionBar=null;
    SearchPager searchViewPager=null;
    Animator animatorSearchVisible=new Animator();
    Comment commentView=null;
    Stories dialogStoriesCell=new Stories();
    boolean hasShownSheet(){return false;}
    void closeSheet(){}
    void showDoneItem(boolean v){}
    void hideActionMode(boolean v){}
    class InputText { void clear(){ clearText++; } }
    class EditText {
        InputText getText(){return new InputText();}
        void clearFocus(){clearFocus++;}
    }
    class SearchField { EditText editText=new EditText(); }
    SearchField fragmentSearchField=new SearchField();
    class Watcher {
        void toggleSearch(boolean value){
            if(value)throw new AssertionError("Back should only collapse");
            collapse++;
            searching=false;
            animatorSearchVisible.value=false;
        }
    }
    Watcher fragmentSearchFieldWatcher=new Watcher();
""" + method + """
    static void expect(boolean search, boolean animated, boolean invoked,
                       boolean passthrough, int sideEffects) {
        SearchBackProbe p=new SearchBackProbe();
        p.searching=search; p.animatorSearchVisible.value=animated;
        boolean passed=p.onBackPressed(invoked);
        if(passed!=passthrough || p.passed!=(passthrough?1:0))
            throw new AssertionError("wrong Back result");
        if(p.clearText!=sideEffects || p.collapse!=sideEffects || p.clearFocus!=sideEffects)
            throw new AssertionError("wrong collapse side effects");
        if(!invoked && (p.searching!=search || p.animatorSearchVisible.value!=animated))
            throw new AssertionError("predictive Back query mutated search state");
        if(sideEffects==1){
            if(!p.onBackPressed(true) || p.passed!=1 || p.collapse!=1)
                throw new AssertionError("search should collapse exactly once");
        }
    }
    public static void main(String[] args) {
        // Empty query without results (animation never starts), normal results,
        // animated-only transition, and idle native fallback.
        expect(true,false,true,false,1);
        expect(true,false,false,false,0);
        expect(true,true,true,false,1);
        expect(true,true,false,false,0);
        expect(false,true,true,false,1);
        expect(false,true,false,false,0);
        expect(false,false,true,true,0);
        expect(false,false,false,true,0);
    }
}
"""
        with tempfile.TemporaryDirectory() as test_dir:
            java = Path(test_dir) / "SearchBackProbe.java"
            java.write_text(fixture)
            javac = ([shutil.which("javac")] if shutil.which("javac") else
                     ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main"])
            subprocess.run(javac + ["-d", test_dir, str(java)], check=True)
            subprocess.run(["java", "-cp", test_dir, "SearchBackProbe"], check=True)


if __name__ == "__main__":
    unittest.main()
