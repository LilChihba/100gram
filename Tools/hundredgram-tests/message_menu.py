#!/usr/bin/env python3
"""Exercise ChatActivity's gesture and popup decisions without a Telegram login."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
source = (root / "TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java").read_text(encoding="utf-8")
assert "createMenu(view, false, true, x, y, true)" in source
assert "createMenu(cell, false, false, x, y, true)" in source
assert "createMenu(view, true, false, x, y, false)" in source
start = source.index("final boolean focusMenu =")
decision = source[start:source.index("if (getParentActivity() == null)", start)]
start = source.index("int gap = dp(6);", start)
position = source[start:source.index("final int finalPopupX", start)].rstrip()
assert position.endswith("}")
assert "dimBehindView(v, focusMenu, true)" in source

probe = """
class MenuProbe {
    static class HundredAppearance { static boolean messageMenuBlur; }
    static class ChatMessageCell {
        int screenY;
        void getLocationOnScreen(int[] xy) { xy[1] = screenY; }
    }
    static int dp(int value) { return value; }

    enum Result { SELECT, MENU, BLUR }
    static Result route(boolean single, boolean longpress, boolean suggestEdit, int type) {
        Object v = new ChatMessageCell();
        boolean onchainOfferCard = false;
        """ + decision + """
            return focusMenu ? Result.BLUR : Result.MENU;
        }
        return Result.SELECT;
    }

    static void layout(int top, int bottom, int height, int touch) {
        ChatMessageCell v = new ChatMessageCell();
        v.screenY = top;
        float y = touch - top;
        int[] location = new int[2];
        int minY = 40, menuBottom = 800, popupY;
        var scrimPopupContainerLayout = new Object() {
            int getMeasuredHeight() { return height; }
        };
        """ + position[:-1] + """
        assert popupY >= minY && popupY < menuBottom && menuBottom <= 800;
        if (Math.max(800 - bottom, top - minY) >= Math.min(height, 176) + 6) {
            assert menuBottom <= top - 6 || popupY >= bottom + 6;
        } else {
            assert menuBottom < touch || popupY > touch;
        }
    }

    public static void main(String[] args) {
        for (boolean enabled : new boolean[]{true, false}) {
            HundredAppearance.messageMenuBlur = enabled;
            for (int type : new int[]{2, 4, 6, 9}) {
                assert route(false, true, false, type) == Result.SELECT;
                assert route(true, false, false, type) == (enabled ? Result.BLUR : Result.MENU);
                assert route(true, false, true, type) == Result.MENU;
            }
            assert route(false, true, false, 20) == Result.MENU;
        }
        layout(445, 478, 395, 460);
        for (int top = 40; top < 800; top += 20) {
            for (int bottom = top + 20; bottom <= 800; bottom += 20) {
                for (int height : new int[]{96, 220, 400, 900}) {
                    layout(top, bottom, height, top + 5);
                    layout(top, bottom, height, bottom - 5);
                }
            }
        }
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp) / "MenuProbe.java"
    path.write_text(probe, encoding="utf-8")
    subprocess.run(["java", "-ea", str(path)], check=True)
print("Message selection, tap menu and popup bounds passed")
