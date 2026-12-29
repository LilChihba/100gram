"""Contracts for native image-only artwork, player callback, isolated profile section and contrast."""
from pathlib import Path
import subprocess
import tempfile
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

    def test_compact_art_reserves_label_width_and_scales_height(self):
        self.assertIn("CARD_HEIGHT_DP = 90", CELL)
        self.assertIn("ARTWORK_SIZE_DP = 64", CELL)
        self.assertIn("ARTWORK_RADIUS_DP = 12", CELL)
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
            side = min(64, max(56, content - 116))
            side = min(side, max(0, content - 56))
            self.assertGreaterEqual(content - side, 56, width)
            self.assertLessEqual(side, 64)
            if width >= 320:
                self.assertEqual(side, 64)

    def test_detached_card_and_actual_pixels_drive_palette(self):
        self.assertIn("setTag(RecyclerListView.TAG_NOT_SECTION)", CELL)
        self.assertIn("setPadding(dp(12), dp(6), dp(12), dp(12))", CELL)
        self.assertLess(PROFILE.index("musicBannerRow = rowCount++"), PROFILE.index("infoStartRow = rowCount"))
        self.assertIn("GradientDrawable.Orientation.TL_BR", CELL)
        self.assertIn("colorFromArtwork(bitmap)", CELL)
        self.assertIn("small.getPixel(", CELL)
        self.assertIn("ProfileMusicPalette.analyze(pixels)", CELL)
        self.assertIn("ProfileMusicPalette.gradient(palette, surface, accent)", CELL)
        self.assertIn("minContrast(preferred, a, b) >= 4.5", CELL)
        self.assertIn("final int side = 20;", CELL)
        self.assertIn("sampledArtworkKey = documentKey;", CELL)
        self.assertIn("TextUtils.equals(sampledArtworkKey, documentKey) ? artworkPalette : null", CELL)
        reset = CELL.split("if (changed || document == null) {", 1)[1].split("}", 1)[0]
        self.assertLess(reset.index("sampledArtworkKey = null"), reset.index("artwork.setImageBitmap"))
        self.assertLess(reset.index("artworkPalette = null"), reset.index("artwork.setImageBitmap"))
        self.assertIn("generation != bindGeneration || !observing", CELL)
        self.assertNotIn("hasArt ? .36f : .10f", CELL)

    def test_real_java_palette_with_synthetic_artwork(self):
        # Compile and execute the exact production pure-Java palette, not a Python
        # model of it. Samples are entirely synthetic solid-colour pixel grids.
        source = UI / "Components/ProfileMusicPalette.java"
        harness = r"""
import java.util.Arrays;
import org.telegram.ui.Components.ProfileMusicPalette;
import org.telegram.ui.Components.ProfileMusicPalette.Artwork;

public class PaletteProbe {
    static final int BLACK=0xff000000, WHITE=0xffffffff, DARK=0xff181818, ACCENT=0xff88bfff;
    static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
    static int[] filled(int c) { int[] p = new int[400]; Arrays.fill(p,c); return p; }
    static int[] art(int main) {
        int[] p = filled(BLACK);
        Arrays.fill(p,0,292,BLACK);
        Arrays.fill(p,292,348,WHITE);
        Arrays.fill(p,348,400,main);
        return p;
    }
    static int r(int c) { return (c>>16)&255; }
    static int g(int c) { return (c>>8)&255; }
    static int b(int c) { return c&255; }
    static int chroma(int c) {
        return Math.max(r(c), Math.max(g(c),b(c))) - Math.min(r(c), Math.min(g(c),b(c)));
    }
    static boolean grey(int c) { return r(c)==g(c) && g(c)==b(c); }
    static void ramp(Artwork a, int surface, int accent) {
        int[] c = ProfileMusicPalette.gradient(a,surface,accent);
        double contrast = Math.max(ProfileMusicPalette.minContrast(WHITE,c[0],c[1]),
                                   ProfileMusicPalette.minContrast(BLACK,c[0],c[1]));
        check(contrast >= 4.5,"unreadable ramp");
        check(c[0] != c[1] || surface==accent || a==null, "flat artwork ramp");
    }
    public static void main(String[] args) {
        Artwork violet = ProfileMusicPalette.analyze(art(0xff7040d0));
        check(violet != null && violet.chromatic && violet.hue>250 && violet.hue<270,"black/white defeated violet");
        int[] v = ProfileMusicPalette.gradient(violet,DARK,ACCENT);
        check(b(v[0])>=130 && b(v[0])>r(v[0])+20 && r(v[0])>g(v[0])+10
                 && b(v[1])<b(v[0]) && chroma(v[0])>70,"violet gradient washed out");

        Artwork warm = ProfileMusicPalette.analyze(art(0xffeb7429));
        Artwork cool = ProfileMusicPalette.analyze(art(0xff169dcc));
        int[] w = ProfileMusicPalette.gradient(warm,DARK,ACCENT);
        int[] c = ProfileMusicPalette.gradient(cool,DARK,ACCENT);
        check(r(w[0])>b(w[0])+30 && b(c[0])>r(c[0])+30,"different artwork should change hue");
        check(!Arrays.equals(v,w) && !Arrays.equals(w,c),"palette independent of artwork");
        check(Arrays.equals(v,ProfileMusicPalette.gradient(violet,DARK,0xffff6000)), "theme accent leaks into artwork gradient");

        int[] complementary = filled(0xffff0000);
        Arrays.fill(complementary,200,400,0xff00ffff);
        Artwork split = ProfileMusicPalette.analyze(complementary);
        int[] splitRamp = ProfileMusicPalette.gradient(split,DARK,ACCENT);
        check(split.chromatic && chroma(splitRamp[0])>55,"complementary colours averaged to grey");
        check(Arrays.equals(splitRamp,ProfileMusicPalette.gradient(ProfileMusicPalette.analyze(complementary),DARK,ACCENT)),"nondeterministic cluster");

        int[] wrap = filled(0xffe42028);
        Arrays.fill(wrap,200,400,0xffe42820);
        int red = ProfileMusicPalette.gradient(ProfileMusicPalette.analyze(wrap),DARK,ACCENT)[0];
        check(r(red)>g(red)+55 && r(red)>b(red)+55,"hue wrap failed");

        Artwork black = ProfileMusicPalette.analyze(filled(BLACK));
        Artwork white = ProfileMusicPalette.analyze(filled(WHITE));
        int[] blackRamp = ProfileMusicPalette.gradient(black,DARK,ACCENT);
        int[] whiteRamp = ProfileMusicPalette.gradient(white,DARK,ACCENT);
        check(black!=null && white!=null && !black.chromatic && !white.chromatic,"grayscale is real artwork");
        check(grey(blackRamp[0]) && grey(whiteRamp[0]) && blackRamp[0]!=whiteRamp[0],"neutral image ignored");
        int[] speck = filled(0xff727272); speck[27]=0xffff0000;
        check(!ProfileMusicPalette.analyze(speck).chromatic,"single noise pixel dominated");

        Artwork transparent = ProfileMusicPalette.analyze(filled(0x0010ff10));
        check(transparent==null && ProfileMusicPalette.analyze(null)==null,"transparent image should fall back");
        check(Arrays.equals(ProfileMusicPalette.gradient(transparent,DARK,ACCENT),ProfileMusicPalette.gradient(null,DARK,ACCENT)),"missing artwork fallback");
        check(!Arrays.equals(v,ProfileMusicPalette.gradient(null,DARK,ACCENT)),"previous artwork leaked into fallback");

        int[] themes = {BLACK,DARK,0xff242834,0xff6d6d6d,0xff808080,0xffdae8f5,WHITE};
        int[] samples = {0xffffec00,0xfff03020,0xff02e090,0xff2e2eea,0xffce52f0,0xff159dc0,BLACK,WHITE};
        for(int theme:themes) {
            ramp(null,theme,ACCENT);
            for(int sample:samples) {
                Artwork a = ProfileMusicPalette.analyze(art(sample));
                ramp(a,theme,ACCENT);
            }
        }
        System.out.printf("PASS actual palette: violet %08X-%08X, warm %08X, cool %08X; neutral, fallback, contrast%n",v[0],v[1],w[0],c[0]);
    }
}
"""
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            probe = directory / "PaletteProbe.java"
            probe.write_text(harness)
            subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(directory), str(source), str(probe)], check=True)
            result = subprocess.run(["java", "-cp", str(directory), "PaletteProbe"], check=True, text=True, capture_output=True)
            print(result.stdout.strip())
            self.assertIn("PASS actual palette", result.stdout)
