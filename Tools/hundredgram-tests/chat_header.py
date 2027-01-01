#!/usr/bin/env python3
"""Exercise the chat header calculations and check the focused player draw order."""
from pathlib import Path
import subprocess
import tempfile

ui = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram/ui"
chat = (ui / "ChatActivity.java").read_text(encoding="utf-8")
avatar = (ui / "Components/ChatAvatarContainer.java").read_text(encoding="utf-8")
assert "actionBar.setupGlass(glassBackgroundDrawableFactory, chatGlass," in chat
assert "create(chatInputViewsContainer, chatGlass)" in chat
assert "actionBar.setGlassTitleRadius(HundredAppearance.round(" in chat
assert "menu.lazilyAddItem(call," not in chat and "showAudioCallAsIcon" not in chat
assert "headerItem.lazilyAddSubItem(call," in chat
assert "updateCallMenuItems(userFull);" in chat and "updateCallMenuItems(userInfo);" in chat

# The player uses parent coordinates. The progress ring uses cell coordinates.
blur = chat.index("canvas.drawRect(0, 0, getMeasuredWidth(), getMeasuredHeight(), scrimBlurBitmapPaint)")
clip = chat.index("canvas.clipRect(viewClipLeft, viewClipTop, viewClipRight, viewClipBottom)", blur)
translate = chat.index("canvas.translate(chatListView.getLeft() + child.getX()", clip)
player = chat[clip:translate]
for guard in ("cell == scrimView", "video.isRoundVideo()", "isPlayingMessage(video)",
              "!getMediaController().isPiPShown()", "aspectRatioFrameLayout.isDrawingReady()"):
    assert guard in player
assert "drawChild(canvas, videoPlayerContainer, getDrawingTime())" in player
assert chat.index("child.draw(canvas)", translate) < chat.index("cell.setInvalidatesParent(false)", translate)

title = (ui / "ActionBar/SimpleTextView.java").read_text(encoding="utf-8")
maximum = title.split("public int getMaxTextWidth() {", 1)[1].split("}", 1)[0]
emoji_x = title.split("if (rightDrawable != null && rightDrawableOutside) {", 1)[1].split("int dw =", 1)[0]
glass = avatar.split("public void setGlassMode()", 1)[1]
insets = glass.split("if (parentFragment != null) {", 1)[1].split("titleTextView.", 1)[0].strip()
methods = avatar[avatar.index("private int textStart()"):avatar.index("private boolean glassMode;")]
calls = chat[chat.index("private void updateCallMenuItems("):chat.index("private void updateChatTitleRadius(")]
probe = """
class HeaderProbe {
    static class TLRPC { static class UserFull { boolean phone_calls_available, video_calls_available; } }
    static class Menu {
        boolean[] visible = new boolean[2];
        void setSubItemShown(int id, boolean show) { visible[id] = show; }
    }
    Menu headerItem = new Menu();
    Object currentUser = new Object(), parentFragment = new Object();
    int call = 0, video_call = 1, MODE_SAVED = 3, chatMode, VISIBLE = 0;
    boolean glassMode = true, showAvatar;
    class Avatar { int getVisibility() { return showAvatar ? VISIBLE : 8; } }
    Avatar avatarImageView = new Avatar();
    float density;
    int dp(float v) { return (int) Math.ceil(v * density); }
    int avatarSizeInDp, leftPadding, rightAvatarPadding;
    """ + methods + calls + """
    class Status { int getIntrinsicWidth() { return dp(20); } }
    Status rightDrawable = new Status(), rightDrawable2;
    boolean rightDrawableOutside = true;
    int drawablePadding, textOffsetX, textWidth, nextScrollX, paddingRight, measured;
    float scrollingOffset;
    int getMeasuredWidth() { return measured; }
    int getMaxTextWidth() { """ + maximum + """ }
    int statusEnd() {
        """ + emoji_x + """
        return x + rightDrawable.getIntrinsicWidth();
    }
    void run() {
        var info = new TLRPC.UserFull();
        for (int mask = 3; mask >= 0; mask--) {
            info.phone_calls_available = (mask & 1) != 0;
            info.video_calls_available = (mask & 2) != 0;
            updateCallMenuItems(info);
            assert headerItem.visible[call] == info.phone_calls_available;
            assert headerItem.visible[video_call] == (mask == 3);
            updateCallMenuItems(null);
            assert !headerItem.visible[call] && !headerItem.visible[video_call];
        }
        for (float d : new float[]{1, 1.5f, 2.625f, 3, 4}) {
            density = d;
            """ + insets + """
            assert leftPadding >= dp(6 + 4) && dp(avatarSizeInDp) <= dp(46 - 8);
            for (boolean shown : new boolean[]{true, false}) {
                showAvatar = shown;
                if (shown) assert textStart() >= leftPadding + dp(avatarSizeInDp + 6);
                for (int w : new int[]{40, 216, 256, 308, 480}) {
                    int width = dp(w), available = availableTextWidth(width);
                    assert available >= 0;
                    if (available > 0) assert textStart() + available <= width - dp(6 + 12);
                    if (w < 216) continue;
                    assert available >= dp(130);
                    measured = available;
                    drawablePadding = dp(4);
                    for (int nameWidth : new int[]{40, 160, 900}) {
                        textWidth = dp(nameWidth);
                        assert textStart() + statusEnd() <= width - dp(18);
                    }
                }
            }
        }
    }
    public static void main(String[] args) { new HeaderProbe().run(); }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp) / "HeaderProbe.java"
    path.write_text(probe, encoding="utf-8")
    subprocess.run(["java", "-ea", str(path)], check=True)
print("Chat header sizing, call availability, shared glass and focused video draw order passed")
