"""Host regression for the actual pure Java estimator and tap-only identity tooltip."""
from pathlib import Path
import runpy
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[3]
JAVA = ROOT / "TMessagesProj/src/main/java/org/telegram/messenger/hundredgram"
UI = ROOT / "TMessagesProj/src/main/java/org/telegram/ui"
GEN = ROOT / "Tools/hundredgram/registration-date/build_aggregate.py"

PROBE = """
package org.telegram.messenger.hundredgram;
public final class Probe {
    static final int NOW = 2026 * 12 + 11;
    static RegistrationDateEstimate.Result resolve(long id, String a, String b) {
        return RegistrationDateEstimate.resolveAt(id, a, b, NOW);
    }
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) {
        int[][] rs = RegistrationDateBands.RANGES;
        check(rs.length > 0);
        int prev = -1;
        for (int[] r : rs) {
            check(r.length == 3 && r[0] >= prev && r[0] < r[1]);
            prev = r[1];
            // Use only aggregate boundaries, not real source account identifiers.
            for (long id : new long[]{r[0] * 1000000L, r[1] * 1000000L - 1}) {
                var estimate = resolve(id, null, null);
                check(estimate != null && !estimate.official);
                check(estimate.month.equals(String.format(java.util.Locale.ROOT,
                    "%02d.%04d", r[2] % 12 + 1, r[2] / 12)));
                var exact = resolve(id, "4.2022", "07.2020");
                check(exact.official && exact.month.equals("04.2022"));
                var fallback = resolve(id, "13.2022", "07.2020");
                check(fallback.official && fallback.month.equals("07.2020"));
            }
        }
        check(resolve(1, null, null) == null);
        check(resolve(Long.MAX_VALUE, null, null) == null);
        check(resolve(0, "04.2022", null) == null);
        check(resolve(-42, "04.2022", null) == null);
        check(resolve(Long.MAX_VALUE, "04.2027", null) == null);
        check(resolve(Long.MAX_VALUE, "4.2022", null).official);
        check(resolve(rs[rs.length - 1][1] * 1000000L, null, null) == null);
        for (int i = 1; i < rs.length; i++) {
            if (rs[i-1][1] < rs[i][0]) {
                check(resolve(rs[i-1][1] * 1000000L, null, null) == null);
            }
        }
        System.out.println("PASS official priority, valid fallback, approximate interior, gaps, boundaries and unavailable");
    }
}
"""

class DateTooltipTest(unittest.TestCase):
    def test_java(self):
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            probe = out / "Probe.java"
            probe.write_text(PROBE, encoding="utf-8")
            subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(out),
                            str(JAVA / "RegistrationDateEstimate.java"),
                            str(JAVA / "RegistrationDateBands.java"), str(probe)], check=True)
            subprocess.run(["java", "-cp", str(out), "org.telegram.messenger.hundredgram.Probe"], check=True)

    def test_aggregate_generator_synthetic(self):
        gen = runpy.run_path(str(GEN))
        ranges, stats = gen["build"]([(1_100_000, 24260), (2_200_000, 24261), (4_900_000, 24262)])
        self.assertEqual(ranges, [[2, 4, 24261]])
        self.assertEqual(stats["observations"], 3)
        # A supported holdout at +8 months invalidates the entire nearby block.
        ranges, stats = gen["build"]([(100_000_000, 24260), (110_000_000, 24260),
                                     (120_000_000, 24268), (130_000_000, 24260),
                                     (140_000_000, 24260)])
        self.assertEqual(ranges, [])
        self.assertEqual(stats["excluded_coarse_blocks"], 1)

    def test_tooltip_wiring_and_locales(self):
        p = (UI / "ProfileActivity.java").read_text()
        body = p.split("private RegistrationDateEstimate.Result resolveRegistrationMonth()", 1)[1].split(
            "private ProfileIdentityCell registrationOwner;", 1)[0]
        self.assertIn("RegistrationDateEstimate.resolve(", body)
        self.assertIn("fallback.registration_month", body)
        self.assertIn("UserInfoCell.displayDate(result.month)", body)
        self.assertIn("if (result.official)", body)
        self.assertNotIn("showDialog(", body)
        for token in ("sendRequest(", "Browser.", "Http", ".dc_id"):
            self.assertNotIn(token, body)
        cell = (UI / "Cells/ProfileIdentityCell.java").read_text()
        self.assertIn("calendar.setOnClickListener", cell)
        self.assertIn("showRegistrationHint(onCalendar.get(), hintHost.get(),", cell)
        self.assertIn("host.addView(hint", cell)
        self.assertIn("calendar.announceForAccessibility(message)", cell)
        self.assertIn("holder.getItemViewType() == VIEW_TYPE_IDENTITY) return true", p)
        self.assertIn("!(child instanceof ProfileIdentityCell)", p)
        overlay = (UI / "Cells/ProfileRegistrationHint.java").read_text()
        self.assertIn("message.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES)", overlay)
        self.assertIn("message.setText(text)", overlay)
        self.assertIn("anchor.getLocationInWindow(anchorLocation)", overlay)
        self.assertIn("positionBubble()", overlay)
        self.assertIn("requestClose();", overlay)
        self.assertNotIn("PopupWindow", cell)
        self.assertNotIn("PopupWindow", overlay)
        self.assertNotIn("getParentActivity() == null", body)
        self.assertIn("onDetachedFromWindow()", cell)
        self.assertIn("dismissProfileRegistrationHints();", p)
        for bucket in ("values", "values-ru"):
            xml = ROOT / "TMessagesProj/src/main/res" / bucket / "hundredgram_profile.xml"
            strings = {n.attrib["name"]: n.text for n in ET.parse(xml).getroot()}
            for subject in ("self", "peer"):
                for kind in ("exact", "estimate"):
                    key = f"hg_profile_registration_{subject}_{kind}"
                    self.assertIn("%1$s", strings[key])
                    marker = "примерно" if bucket == "values-ru" else "approximately"
                    self.assertEqual(marker in strings[key], kind == "estimate")
            self.assertTrue(strings["hg_profile_registration_estimate_note"])

    def test_hint_placement_java(self):
        placement_probe = """
package org.telegram.ui.Cells;
public final class PlacementProbe {
    static void same(int[] actual, int... wanted) {
        if (!java.util.Arrays.equals(actual, wanted))
            throw new AssertionError(java.util.Arrays.toString(actual));
    }
    public static void main(String[] args) {
        // Screen near middle or bottom: above, right-aligned, caret points down.
        same(ProfileRegistrationHintPosition.place(360, 720, 306, 430, 42, 48, 260, 100,
                false, 12, 7, 14), 88, 323, 327, 1);
        // Calendar at top: place below, with the same horizontal anchoring.
        same(ProfileRegistrationHintPosition.place(360, 720, 306, 35, 42, 48, 260, 100,
                false, 12, 7, 14), 88, 90, 327, -1);
        // Right-to-left uses physical left alignment and does not rely on supportsRtl.
        same(ProfileRegistrationHintPosition.place(360, 720, 12, 40, 42, 48, 260, 100,
                true, 12, 7, 14), 12, 95, 33, -1);
        // Large-font bubble: clamp to the viewport even where neither side fits.
        int[] q = ProfileRegistrationHintPosition.place(320, 220, 280, 100, 40, 48, 296, 196,
                false, 12, 7, 14);
        if (q[0] < 12 || q[1] < 12 || q[0] + 296 > 308 || q[1] + 196 > 208 || q[3] != 0)
            throw new AssertionError("viewport clip/incorrect caret");
        System.out.println("PASS anchor placement above/below, RTL, clipping and large fonts");
    }
}
"""
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            probe = out / "PlacementProbe.java"
            probe.write_text(placement_probe, encoding="utf-8")
            subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(out),
                            str(UI / "Cells/ProfileRegistrationHintPosition.java"), str(probe)], check=True)
            subprocess.run(["java", "-cp", str(out), "org.telegram.ui.Cells.PlacementProbe"], check=True)

if __name__ == "__main__":
    unittest.main()
