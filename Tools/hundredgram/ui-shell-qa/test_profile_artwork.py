"""Contracts for native image-only artwork, player callback, isolated profile section and contrast."""
from pathlib import Path
import math
import re
import unittest

ROOT=Path(__file__).resolve().parents[3]
UI=ROOT/"TMessagesProj/src/main/java/org/telegram/ui"
CELL=(UI/"Cells/ProfileMusicBannerCell.java").read_text()
CACHE=(UI/"Components/ProfileMusicArtwork.java").read_text()
PLAYER=(UI/"Components/AudioPlayerAlert.java").read_text()
PROFILE=(UI/"ProfileActivity.java").read_text()


class ProfileArtworkTest(unittest.TestCase):
    def test_existing_native_art_cache_not_external_request(self):
        self.assertIn("MessageObject.getArtworkUrl(document, small)", CACHE)
        self.assertIn("getImageFromMemory(null, url, null)", CACHE)
        self.assertIn('Utilities.MD5(url) + "." + ImageLoader.getHttpUrlExtension(url, "jpg")', CACHE)
        self.assertIn("FileLoader.MEDIA_DIR_CACHE", CACHE)
        self.assertIn("BitmapFactory.decodeFile(file.getPath(), options)", CACHE)
        for forbidden in ("openConnection(", "preloadArtwork(", "sendRequest(", "getForPath(url)", "getAudioInfo(", "getPathToMessage(", "loadFile(", "playMessage("):
            self.assertNotIn(forbidden, CACHE)
        self.assertIn("getNativeDisk(current)", CELL)
        self.assertIn("if (generation != bindGeneration || !observing) return;", CELL)
        self.assertIn("getNativeMemory(document)", CELL)

    def test_cold_cache_profile_entry_requests_native_art_only(self):
        attach = CELL.split("protected void onAttachedToWindow()", 1)[1].split("protected void onDetachedFromWindow()", 1)[0]
        self.assertIn("refreshArtwork();", attach)
        self.assertIn("else requestNativeArtwork();", CELL)
        request = CELL.split("private void requestNativeArtwork()", 1)[1].split("private void showSharedArtwork", 1)[0]
        self.assertIn("nativeLookupAttempted || document == null || documentKey == null", request)
        self.assertIn("nativeLookupAttempted = true;", request)
        self.assertIn(">= dp(ARTWORK_SIZE_DP)", request)
        self.assertIn("MessageObject.getArtworkUrl(document, false)", request)
        self.assertIn('artwork.setImage(ImageLocation.getForPath(artworkUrl), null, fallback, ARTWORK_THUMB_FILTER, null, null, 0, 1, document);', request)
        for forbidden in ("playMessage(", "loadFile(", "sendRequest(", "getForDocument(document)", "getPathToMessage(", "seekTo(", "openProfileMusic("):
            self.assertNotIn(forbidden, request)
        self.assertIn("nativeLookupAttempted = false;", CELL)  # recycle/rebind starts fresh
        self.assertIn("artwork.getImageReceiver().cancelLoadImage();", CELL)
        self.assertIn("generation != bindGeneration || !observing", CELL)

    def test_player_bound_to_real_document_and_lifecycle(self):
        self.assertIn("imageView.setTag(messageObject)", PLAYER)
        self.assertIn("coverOwner == playing", PLAYER)
        self.assertIn("ProfileMusicArtwork.onNativeCover", PLAYER)
        self.assertIn("account + \":\" + d.dc_id + \":\" + d.id + \":\" + d.access_hash", CACHE)
        self.assertIn("profileMusicArtworkUpdated", CACHE)
        self.assertIn("n.addObserver(this, NotificationCenter.profileMusicArtworkUpdated)", CELL)
        self.assertIn("n.removeObserver(this, NotificationCenter.profileMusicArtworkUpdated)", CELL)
        self.assertIn("documentKey.equals(args[0])", CELL)
        self.assertIn("sharedArtwork = null;", CELL)
        self.assertIn("artwork.setImageBitmap((Bitmap) null);", CELL)

    def test_larger_art_reserves_label_width_and_scales_height(self):
        self.assertIn("CARD_HEIGHT_DP = 110", CELL)
        self.assertIn("ARTWORK_SIZE_DP = 80", CELL)
        self.assertIn("ARTWORK_RADIUS_DP = 14", CELL)
        self.assertIn('ARTWORK_THUMB_FILTER = "80_80"', CELL)
        self.assertIn("card.setMinimumHeight(dp(CARD_HEIGHT_DP))", CELL)
        self.assertIn("new FrameLayout.LayoutParams(-1, -2)", CELL)
        self.assertIn("new LinearLayout.LayoutParams(0, -2, 1f)", CELL)
        self.assertIn("imageParams.width = imageParams.height = side", CELL)
        self.assertIn("text.setSingleLine(true)", CELL)
        self.assertIn("TextUtils.TruncateAt.END", CELL)
        self.assertIn("if (rtl) card.addView(labels, textParams)", CELL)
        self.assertIn("if (!rtl) card.addView(labels, textParams)", CELL)
        self.assertIn("title = label(context, 17, true, rtl)", CELL)
        # Model the exact adaptive width guard in dp, without device/font assumptions.
        for width in (160, 180, 240, 280, 320, 360, 480):
            content = max(0, width - 2*12 - 2*14 - 12)
            side = min(80, max(56, content - 116))
            side = min(side, max(0, content - 56))
            self.assertGreaterEqual(content - side, 56, width)
            self.assertLessEqual(side, 80)
            if width >= 320:
                self.assertEqual(side, 80)

    def test_detached_card_and_real_pixels_drive_gradient(self):
        self.assertIn("setTag(RecyclerListView.TAG_NOT_SECTION)", CELL)
        self.assertIn("setPadding(dp(12), dp(6), dp(12), dp(12))", CELL)
        self.assertLess(PROFILE.index("musicBannerRow = rowCount++"), PROFILE.index("infoStartRow = rowCount"))
        self.assertIn("GradientDrawable.Orientation.TL_BR", CELL)
        self.assertIn("colorFromArtwork(bitmap)", CELL)
        self.assertIn("small.getPixel(", CELL)
        self.assertIn("ColorUtils.calculateContrast", CELL)
        self.assertIn("minContrast(preferred, a, b) >= 4.5", CELL)
        self.assertIn("hasArt ? .36f : .10f", CELL)
        self.assertIn("hasArt ? .15f : .07f", CELL)
        # Synthetic colour grid modelling the same gradient/contrast guard.
        def mix(a,b,x): return tuple(int(k*(1-x)+v*x) for k,v in zip(a,b))
        def lum(c):
            f=lambda v: v/255/12.92 if v/255<=.04045 else ((v/255+.055)/1.055)**2.4
            return sum(w*f(v) for w,v in zip((.2126,.7152,.0722),c))
        def contrast(a,b):
            aa,bb=sorted((lum(a),lum(b))); return (bb+.05)/(aa+.05)
        black=(0,0,0);white=(255,255,255)
        def best(a,b): return max(min(contrast(t,mix(a,b,x/4)) for x in range(5)) for t in (black,white))
        for surface in (black,(24,24,24),(36,40,52),(109,109,109),(128,128,128),white,(218,232,245)):
            for art in ((15,200,180),(250,39,13),(142,60,201),black,white,(120,120,120)):
                a,b=mix(surface,art,.36),mix(surface,art,.15)
                for _ in range(10):
                    if best(a,b)>=4.5: break
                    toward=black if lum(surface)<.18 else white
                    a,b=mix(a,toward,.10),mix(b,toward,.10)
                self.assertGreaterEqual(best(a,b),4.5, (surface,art,a,b))
