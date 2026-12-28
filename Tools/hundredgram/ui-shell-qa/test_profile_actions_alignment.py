"""Synthetic-only layout contract for profile username QR and identity calendar."""
from pathlib import Path
import math
import re
import unittest

ROOT = Path(__file__).resolve().parents[3]
UI = ROOT / "TMessagesProj/src/main/java/org/telegram/ui"
DETAIL = (UI / "Cells/TextDetailCell.java").read_text()
IDENTITY = (UI / "Cells/ProfileIdentityCell.java").read_text()
PROFILE = (UI / "ProfileActivity.java").read_text()
HELPER = (UI / "Components/LayoutHelper.java").read_text()


def dp_constant(name):
    match = re.search(r"\b" + name + r"\s*=\s*(\d+);", DETAIL)
    if not match:
        raise AssertionError("Missing shared action-slot dimension: " + name)
    return int(match.group(1))


def qr_bounds(width, height, size, inset, rtl):
    # FrameLayout physical END | CENTER_VERTICAL, as resolved by LayoutHelper.
    left = inset if rtl else width - inset - size
    top = (height - size) // 2
    return (left, top, left + size, top + size)


def calendar_bounds(width, height, size, inset, rtl):
    # Only the weighted two-line ID copy area and the fixed calendar end slot.
    copy_width = width - size - inset
    left = inset if rtl else copy_width
    top = (height - size) // 2
    copy = (inset + size, width) if rtl else (0, copy_width)
    return (left, top, left + size, top + size), copy


class ProfileActionAlignmentTest(unittest.TestCase):
    def test_native_cells_share_slot_and_physical_rtl(self):
        self.assertEqual(dp_constant("TRAILING_ACTION_SIZE_DP"), 48)
        self.assertEqual(dp_constant("TRAILING_ACTION_END_INSET_DP"), 12)
        self.assertRegex(DETAIL, r"createFrameRelatively\(TRAILING_ACTION_SIZE_DP,\s*TRAILING_ACTION_SIZE_DP,\s*Gravity.END \| Gravity.CENTER_VERTICAL,\s*0,\s*0,\s*TRAILING_ACTION_END_INSET_DP,\s*0\)")
        self.assertIn("getAbsoluteGravity(gravity)", HELPER)
        self.assertIn("LocaleController.isRTL ? endMargin : startMargin", HELPER)
        self.assertIn("LocaleController.isRTL ? startMargin : endMargin", HELPER)
        self.assertIn("imageView.setScaleType(ImageView.ScaleType.CENTER)", DETAIL)
        self.assertIn("imageView.setPadding(0, 0, 0, 0)", DETAIL)
        self.assertIn("calendar.setScaleType(ImageView.ScaleType.CENTER)", IDENTITY)
        self.assertIn("calendar.setPadding(0, 0, 0, 0)", IDENTITY)
        self.assertRegex(IDENTITY, r"LayoutParams cal = new LayoutParams\(dp\(TextDetailCell.TRAILING_ACTION_SIZE_DP\),\s*dp\(TextDetailCell.TRAILING_ACTION_SIZE_DP\)\)")
        self.assertIn("if (rtl) cal.leftMargin = dp(TextDetailCell.TRAILING_ACTION_END_INSET_DP)", IDENTITY)
        self.assertIn("else cal.rightMargin = dp(TextDetailCell.TRAILING_ACTION_END_INSET_DP)", IDENTITY)
        self.assertRegex(IDENTITY, r"if \(!rtl\) addView\(copy, cp\);\s*addView\(calendar, cal\);\s*if \(rtl\) addView\(copy, cp\);")
        self.assertNotIn("actionGroup", IDENTITY)
        self.assertNotIn("externalNotice", IDENTITY)
        self.assertNotIn("labelMax", IDENTITY)
        self.assertNotIn("onMeasure(", IDENTITY)
        self.assertEqual(IDENTITY.count("copy.addView("), 2)
        self.assertIn("copy.addView(number)", IDENTITY)
        self.assertIn("copy.addView(caption)", IDENTITY)
        self.assertIn("setLayoutDirection(LAYOUT_DIRECTION_LTR)", IDENTITY)
        self.assertIn("setGravity(Gravity.CENTER_VERTICAL)", IDENTITY)
        self.assertIn("new LayoutParams(0, -2, 1f)", IDENTITY)
        self.assertIn("view.setEllipsize(TextUtils.TruncateAt.END)", IDENTITY)
        self.assertIn("view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT))", PROFILE)

    def test_synthetic_geometry(self):
        size_dp = dp_constant("TRAILING_ACTION_SIZE_DP")
        inset_dp = dp_constant("TRAILING_ACTION_END_INSET_DP")
        for density in (1, 1.5, 2, 2.625, 3, 3.5, 4):
            dp = lambda value: math.ceil(value * density)
            size, inset = dp(size_dp), dp(inset_dp)
            for width_dp in (200, 240, 280, 320, 360, 600, 840):
                width = dp(width_dp)
                for qr_height_dp, identity_height_dp in ((60, 60), (60, 90), (100, 133), (144, 60)):
                    for rtl in (False, True):
                        # Known/unknown are the same icon-only geometry; content can grow vertically.
                        qr_h, identity_h = dp(qr_height_dp) + 1, dp(identity_height_dp)
                        qr = qr_bounds(width, qr_h, size, inset, rtl)
                        cal, copy = calendar_bounds(width, identity_h, size, inset, rtl)
                        self.assertEqual((qr[0], qr[2]), (cal[0], cal[2]))
                        self.assertEqual(copy[1] - copy[0], width - size - inset)
                        self.assertEqual(copy[0] if rtl else copy[1], cal[2] if rtl else cal[0])
                        for box, h in ((qr, qr_h), (cal, identity_h)):
                            left, top, right, bottom = box
                            self.assertEqual((right - left, bottom - top), (size, size))
                            self.assertEqual(left if rtl else width - right, inset)
                            self.assertLessEqual(abs(top + bottom - h), 1)
                            self.assertGreaterEqual(top, 0)
                            self.assertLessEqual(bottom, h)
                            self.assertGreaterEqual(size, dp(48))

    def test_native_actions_and_accessibility_preserved(self):
        self.assertIn("R.drawable.header_qr_24", PROFILE)
        self.assertIn("detailCell.setImage(drawable, LocaleController.getString(R.string.GetQRCode))", PROFILE)
        self.assertIn("detailCell.setImageClickListener(ProfileActivity.this::onTextDetailCellImageClicked)", PROFILE)
        self.assertIn("presentFragment(new QrShareActivity(args))", PROFILE)
        self.assertIn("imageView.setOnClickListener(clickListener)", DETAIL)
        self.assertIn("imageView.setContentDescription(imageContentDescription)", DETAIL)
        self.assertIn("R.drawable.msg_calendar", IDENTITY)
        self.assertIn("calendar.setContentDescription(getString(R.string.hg_profile_registration))", IDENTITY)
        self.assertIn("calendar.setOnClickListener", IDENTITY)
        self.assertIn("copy.setOnClickListener", IDENTITY)
        self.assertIn("externalAvailable.getAsBoolean()", IDENTITY)
        self.assertIn("this.onUnavailable.accept(this)", IDENTITY)
        self.assertIn("cell.isExternalActionAdvertised()", PROFILE)
        self.assertIn("R.string.hg_profile_registration_manual_calendar", IDENTITY)
        self.assertIn("calendar.getContentDescription()", IDENTITY)
        self.assertNotIn("manual_notice", IDENTITY)
        self.assertNotIn("sendRequest(", IDENTITY)


if __name__ == "__main__":
    unittest.main()
