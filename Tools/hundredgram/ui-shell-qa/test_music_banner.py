"""Offline wiring contract for the real profile banner (no media assets or client IDs)."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[3]
UI = ROOT / "TMessagesProj/src/main/java/org/telegram/ui"
P = (UI / "ProfileActivity.java").read_text()
C = (UI / "Cells/ProfileMusicBannerCell.java").read_text()


class MusicBannerTest(unittest.TestCase):
    def test_existing_profile_metadata_and_no_duplicate_header_pill(self):
        self.assertIn("userInfo.saved_music != null && (imageUpdater == null || myProfile)", P)
        self.assertEqual(P.count("musicBannerRow = rowCount++"), 1)
        self.assertIn("position == musicBannerRow) return VIEW_TYPE_MUSIC", P)
        self.assertIn("new ProfileMusicBannerCell(mContext, currentAccount, resourcesProvider)", P)
        self.assertIn(".bind(userInfo != null ? userInfo.saved_music : null)", P)
        self.assertNotIn("new ProfileMusicView(", P)
        self.assertIn("new ProfileBalanceView(", P)
        self.assertIn("NotificationCenter.profileMusicUpdated", P)

    def test_presentation_is_not_playback(self):
        for forbidden in ("playMessage(", "loadFile(", "sendRequest(", "getForDocument(document)", "getAudioInfo(cacheFile)"):
            self.assertNotIn(forbidden, C)
        self.assertIn("ImageLocation.getForDocument(thumb, document)", C)
        self.assertIn("playing.currentAccount == account", C)
        self.assertIn("playing.getDocument().id == document.id", C)
        self.assertIn("TextUtils.isEmpty(albumTag) ? View.GONE", C)
        self.assertIn("setContentDescription(", C)
        self.assertIn("LocaleController.isRTL", C)
        self.assertIn("TypedValue.COMPLEX_UNIT_SP", C)
        # Native playback is entered only on a user row action, not from binding.
        self.assertEqual(P.count("openProfileMusic();"), 1)
        self.assertIn("if (position == musicBannerRow) {\n                openProfileMusic();", P)

    def test_identity_reads_only_disclosed_information(self):
        self.assertIn('getMessagesController().getPeerSettings(userId)', P)
        self.assertIn('settings.registration_month', P)
        self.assertIn('UserInfoCell.displayDate(result.month)', P)
        self.assertIn('R.string.hg_profile_registration_unknown', P)
        self.assertIn('AndroidUtilities.addToClipboard(Long.toString(userId))', P)
        self.assertRegex(P, r'usernameRow = rowCount\+\+;\s*\}\s*identityRow = rowCount\+\+;')
        cell = (UI / 'Cells/ProfileIdentityCell.java').read_text()
        self.assertIn('calendar.setOnClickListener', cell)
        self.assertIn('copy.setOnClickListener', cell)
        src = P.split('private CharSequence registrationMonthHintText()', 1)[1].split('private void openProfileMusic()', 1)[0]
        self.assertNotIn('.dc_id', src)
        self.assertNotIn('sendRequest(', src)
