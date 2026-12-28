"""Synthetic-only manual lookup regression. Never loads a profile, logs in, or contacts a bot."""
from pathlib import Path
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[3]
JAVA = ROOT / "TMessagesProj/src/main/java/org/telegram"
HG = JAVA / "messenger/hundredgram"

PROBE = r"""
package org.telegram.messenger.hundredgram;
import java.util.*;
import java.util.function.*;
public final class ManualLookupProbe {
    static final Calendar NOW = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT);
    static {
        NOW.clear(); NOW.set(2026, 11, 1);
    }
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    static String json(String flag, String date) {
        return "{\"flag\":\"" + flag + "\",\"date\":\"" + date + "\"}";
    }
    static String parse(String... data) {
        return ManualRegistrationLookup.parseResults(Arrays.asList(data), NOW);
    }
    static final class Mock implements ManualRegistrationLookup.Transport<String> {
        int resolves, queries, cancels;
        String query;
        Consumer<String> resolved;
        Consumer<List<String>> response;
        public void resolve(Consumer<String> complete) {
            resolves++; resolved = complete;
        }
        public void query(String bot, String text, Consumer<List<String>> complete) {
            check(bot.equals("synthetic bot")); queries++; query = text; response = complete;
        }
        public void cancel() { cancels++; }
    }
    static final class Test {
        final Mock mock = new Mock();
        final List<String> result = new ArrayList<>();
        boolean active = true;
        final ManualRegistrationLookup<String> lookup =
            new ManualRegistrationLookup<>(mock, () -> active, result::add);
        void start() { lookup.start(Long.MAX_VALUE); } // synthetic non-account sentinel, never transmitted
        void resolved() { mock.resolved.accept("synthetic bot"); }
        void reply(String... values) { mock.response.accept(Arrays.asList(values)); }
        void unavailable() { check(result.size() == 1 && result.get(0) == null); }
    }
    public static void main(String[] args) {
        check("04.2017".equals(parse(json("EXACT", "09.04.2017"))));
        check("02.2020".equals(parse("{\"date\": \"29.02.2020\", \"flag\":\"INTERPOLATED\"}")));
        check(parse(json("LT", "09.04.2017")) == null);
        check(parse(json("ET", "09.04.2017")) == null);
        check(parse(json("EXACT", "29.02.2019")) == null);
        check(parse(json("EXACT", "01.07.2013")) == null);
        check(parse(json("EXACT", "13.13.2024")) == null);
        check(parse(json("EXACT", "02.12.2026")) == null);
        check(parse(json("EXACT", "01.04.2017") + " extra") == null);
        check(parse((char)11 + json("EXACT", "01.04.2017")) == null);
        check(parse("{\"flag\":\"EXACT\",\"flag\":\"EXACT\",\"date\":\"01.04.2017\"}") == null);
        check("04.2017".equals(parse("{\"flag\":\"EXACT\",\"date\":\"01.04.2017\",\"url\":\"https://invalid.example\",\"metadata\":{\"ignore\":[true,null,12.5]}}")));
        check(parse("{\"flag\":\"EXACT\",\"date\":\"01.04.2017\",\"url\": }") == null);
        check(parse("{\"flag\":\"EXACT\",\"date\":\"01.04.2017\",\"unused\":1,\"unused\":2}") == null);
        check(parse("{\"flag\":true,\"date\":\"01.04.2017\"}") == null);
        check(parse("{\"flag\":\"EXACT\",\"date\":\"01.04.2017\",\"nested\":[[[[[1]]]]]}") == null);
        check(parse("failed", null, "{}", "x".repeat(257)) == null);
        check(parse(json("EXACT", "01.04.2017"), json("INTERPOLATED", "01.05.2017")) == null);
        check(ManualRegistrationLookup.parseResults(Collections.nCopies(17, json("EXACT","01.04.2017")), NOW) == null);
        Test success = new Test();
        // Merely binding the calendar accessibility action creates no request; only the real tap dispatcher starts it.
        final int[] local = {0};
        Runnable localHint = () -> local[0]++;
        check(success.mock.resolves == 0 && success.mock.queries == 0 && success.result.isEmpty());
        ManualRegistrationLookup.dispatchCalendarTap(false, false, false, success::start, localHint);
        ManualRegistrationLookup.dispatchCalendarTap(false, true, false, success::start, localHint);
        ManualRegistrationLookup.dispatchCalendarTap(true, false, false, success::start, localHint);
        check(local[0] == 3 && success.mock.resolves == 0 && success.mock.queries == 0);
        ManualRegistrationLookup.dispatchCalendarTap(true, true, false, success::start, localHint);
        ManualRegistrationLookup.dispatchCalendarTap(true, true, true, success::start, localHint);
        // Even a duplicate start at the transaction boundary is ignored.
        success.start();
        check(local[0] == 3 && success.mock.resolves == 1 && success.mock.queries == 0);
        success.resolved(); success.resolved();
        check(success.mock.queries == 1);
        check(success.mock.query.equals("regdate " + Long.MAX_VALUE));
        success.reply(json("EXACT","01.04.2017"));
        check(success.result.equals(Arrays.asList("04.2017")));
        success.reply(json("EXACT","01.05.2017")); success.lookup.timeout();
        check(success.result.size() == 1 && success.mock.resolves == 1 && success.mock.queries == 1);
        Test identityDenied = new Test();
        identityDenied.start(); identityDenied.mock.resolved.accept(null);
        identityDenied.unavailable(); check(identityDenied.mock.queries == 0);
        Test serverDenied = new Test();
        serverDenied.start(); serverDenied.resolved(); serverDenied.reply();
        serverDenied.unavailable(); check(serverDenied.mock.queries == 1 && serverDenied.mock.resolves == 1);
        Test malformed = new Test();
        malformed.start(); malformed.resolved(); malformed.reply("failed", "start me");
        malformed.unavailable();
        Test cancel = new Test();
        cancel.start(); cancel.lookup.cancel(); cancel.resolved();
        check(cancel.mock.queries == 0 && cancel.result.isEmpty() && cancel.mock.cancels == 1);
        Test detached = new Test();
        detached.start(); detached.resolved(); detached.active = false;
        detached.reply(json("EXACT","01.04.2017"));
        check(detached.result.isEmpty() && detached.mock.cancels == 1);
        Test otherAccount = new Test();
        otherAccount.start(); otherAccount.active = false; otherAccount.resolved();
        check(otherAccount.mock.queries == 0 && otherAccount.result.isEmpty());
        Test timeout = new Test();
        timeout.start(); timeout.resolved(); timeout.lookup.timeout();
        timeout.unavailable(); timeout.reply(json("EXACT","01.04.2017"));
        check(timeout.result.size() == 1 && timeout.mock.cancels == 1 && timeout.mock.queries == 1);
        System.out.println("PASS icon-only calendar tap, no bind/clipped/stale-action/duplicate request, bounded parser, denial, cancel, account guard and timeout");
    }
}
"""

class ManualRegistrationTest(unittest.TestCase):
    def test_java(self):
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            probe = out / "ManualLookupProbe.java"
            probe.write_text(PROBE, encoding="utf-8")
            subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(out),
                            str(HG / "ManualRegistrationLookup.java"), str(probe)], check=True)
            subprocess.run(["java", "-cp", str(out),
                            "org.telegram.messenger.hundredgram.ManualLookupProbe"], check=True)

    def test_actual_icon_visibility_and_stale_action_gate(self):
        # Compile the actual two small production methods against a synthetic view,
        # not a copy of the gate or an Android account/network.
        cell = (JAVA / "ui/Cells/ProfileIdentityCell.java").read_text()
        start = cell.index("    private void refreshRegistrationAction()")
        end = cell.index("    public void setRegistrationLookupRunning", start)
        methods = cell[start:end]
        harness = r"""
import java.util.function.BooleanSupplier;
public final class IconGateProbe {
    static final int VISIBLE = 0;
    static final class R {
        static final class string {
            static final int hg_profile_registration = 1, hg_profile_registration_manual_calendar = 2;
        }
    }
    static String getString(int resource) { return resource == 2 ? "external disclosure" : "local date"; }
    static int dp(int value) { return value; }
    static final class TextUtils {
        static boolean equals(CharSequence a, CharSequence b) { return java.util.Objects.equals(a, b); }
    }
    static final class TextDetailCell { static final int TRAILING_ACTION_SIZE_DP = 48; }
    static final class Rect {
        int w, h;
        int width() { return w; }
        int height() { return h; }
    }
    static final class Icon {
        int width = 48, height = 48, visibleWidth = 48, visibleHeight = 48, visibility = VISIBLE;
        boolean enabled = true, shown = true, hasVisibleRect = true;
        CharSequence description = "local date";
        void setContentDescription(CharSequence text) { description = text; }
        CharSequence getContentDescription() { return description; }
        boolean isEnabled() { return enabled; }
        boolean isShown() { return shown; }
        int getVisibility() { return visibility; }
        int getWidth() { return width; }
        int getHeight() { return height; }
        boolean getLocalVisibleRect(Rect out) {
            out.w = visibleWidth; out.h = visibleHeight; return hasVisibleRect;
        }
    }
    long boundId = 1; // synthetic sentinel only
    boolean lookupRunning, externalActionAdvertised, eligible, attached = true;
    final BooleanSupplier externalAvailable = () -> eligible;
    final Icon calendar = new Icon();
    boolean isBoundTo(long id) { return attached && id > 0 && id == boundId; }
    static void check(boolean yes) { if (!yes) throw new AssertionError(); }
""" + methods + r"""
    public static void main(String[] args) {
        IconGateProbe p = new IconGateProbe();
        p.refreshRegistrationAction();
        check(!p.isExternalActionAdvertised());
        // Known to unknown: first old-labelled tap must remain local.
        p.eligible = true;
        check(!p.isExternalActionAdvertised());
        p.refreshRegistrationAction();
        check(p.isExternalActionAdvertised());
        p.calendar.enabled = false; check(!p.isExternalActionAdvertised()); p.calendar.enabled = true;
        p.calendar.shown = false; check(!p.isExternalActionAdvertised()); p.calendar.shown = true;
        p.calendar.visibility = 8; check(!p.isExternalActionAdvertised()); p.calendar.visibility = VISIBLE;
        p.calendar.visibleWidth = 47; check(!p.isExternalActionAdvertised()); p.calendar.visibleWidth = 48;
        p.calendar.visibleHeight = 47; check(!p.isExternalActionAdvertised()); p.calendar.visibleHeight = 48;
        p.calendar.height = 47; check(!p.isExternalActionAdvertised()); p.calendar.height = 48;
        p.calendar.hasVisibleRect = false; check(!p.isExternalActionAdvertised()); p.calendar.hasVisibleRect = true;
        p.attached = false; check(!p.isExternalActionAdvertised()); p.attached = true;
        p.lookupRunning = true; check(!p.isExternalActionAdvertised()); p.lookupRunning = false;
        p.calendar.description = "local date"; check(!p.isExternalActionAdvertised());
        p.refreshRegistrationAction(); check(p.isExternalActionAdvertised());
        p.eligible = false; check(!p.isExternalActionAdvertised());
        p.refreshRegistrationAction();
        check(!p.externalActionAdvertised && p.calendar.description.equals("local date"));
        System.out.println("PASS actual icon gate: stale state, description, attachment, enabled, in-flight, clipping");
    }
}
"""
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            probe = out / "IconGateProbe.java"
            probe.write_text(harness, encoding="utf-8")
            subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(out), str(probe)], check=True)
            subprocess.run(["java", "-cp", str(out), "IconGateProbe"], check=True)

    def test_native_authorization_and_scope(self):
        profile = (JAVA / "ui/ProfileActivity.java").read_text()
        action = profile.split("private void requestManualRegistration(", 1)[1].split(
            "private void startManualRegistration(", 1)[0]
        self.assertIn("externalRegistrationAvailable()", action)
        self.assertIn("registrationOwnerActive", action)
        self.assertIn("cell.isExternalActionAdvertised()", action)
        self.assertIn("registrationLookup != null", action)
        self.assertNotIn("showDialog(", action)
        self.assertNotIn("registrationConfirmation", profile)
        self.assertEqual(profile.count("startManualRegistration(cell, peer, owner, account);"), 1)
        self.assertEqual(profile.count("ProfileActivity.this::requestManualRegistration"), 1)
        eligibility = profile.split("private boolean externalRegistrationAvailable()", 1)[1].split(
            "private void requestManualRegistration(", 1)[0]
        self.assertIn("resolveRegistrationMonth() == null", eligibility)
        self.assertNotIn("startManualRegistration(", eligibility)
        self.assertNotIn("sendRequest(", eligibility)
        self.assertEqual(profile.count("new TelegramRegistrationDateTransport(account)"), 1)
        self.assertIn("cell.setRegistrationLookupRunning(true)", profile)
        self.assertIn("previous.setRegistrationLookupRunning(false)", profile)
        self.assertIn("registrationLookup.start(peer)", profile)
        self.assertIn("cancelManualRegistration(null, false)", profile)
        self.assertIn("account == UserConfig.selectedAccount", profile)
        self.assertIn("getUserConfig().getClientUserId() == owner", profile)
        self.assertIn("cell.isBoundTo(peer)", profile)
        self.assertIn("!isPaused()", profile)
        self.assertIn("registrationLookup.timeout()", profile)
        self.assertIn("hg_profile_registration_manual_source", profile)
        cell = (JAVA / "ui/Cells/ProfileIdentityCell.java").read_text()
        self.assertIn("externalAvailable.getAsBoolean()", cell)
        tap = cell.split("calendar.setOnClickListener(v -> {", 1)[1].split("calendar.setFocusable", 1)[0]
        self.assertIn("advertisedBeforeTap = isExternalActionAdvertised()", tap)
        self.assertLess(tap.index("advertisedBeforeTap"), tap.index("refreshRegistrationAction()"))
        self.assertIn("dispatchCalendarTap(advertisedBeforeTap, isExternalActionAdvertised(), lookupRunning,", tap)
        self.assertIn("this.onUnavailable.accept(this)", tap)
        self.assertEqual(cell.count("this.onUnavailable.accept(this)"), 1)
        bind = cell.split("public void bind(long id)", 1)[1].split("public boolean isExternalActionAdvertised()", 1)[0]
        self.assertIn("refreshRegistrationAction()", bind)
        self.assertNotIn("onUnavailable.accept", bind)
        self.assertNotIn("dispatchCalendarTap", bind)
        self.assertIn("externalActionAdvertised = external", bind)
        self.assertIn("R.string.hg_profile_registration_manual_calendar", bind)
        self.assertIn("calendar.setContentDescription(getString(external ?", bind)
        self.assertNotIn("externalNotice", cell)
        self.assertNotIn("actionGroup", cell)
        self.assertNotIn("manual_notice", cell)
        gate = cell.split("public boolean isExternalActionAdvertised()", 1)[1].split(
            "public void setRegistrationLookupRunning", 1)[0]
        self.assertIn("!externalActionAdvertised", gate)
        self.assertIn("!externalAvailable.getAsBoolean()", gate)
        self.assertIn("!calendar.isEnabled()", gate)
        self.assertIn("!calendar.isShown()", gate)
        self.assertIn("!isBoundTo(boundId)", gate)
        self.assertIn("calendar.getContentDescription()", gate)
        self.assertIn("calendar.getLocalVisibleRect(visible)", gate)
        self.assertIn("visible.width() == calendar.getWidth()", gate)
        self.assertIn("visible.height() == calendar.getHeight()", gate)
        self.assertIn("calendar.getWidth() == size", gate)
        self.assertIn("calendar.getHeight() == size", gate)
        self.assertIn("calendar.setEnabled(!running)", cell)
        self.assertIn("onDetach.accept(this)", cell)
        self.assertNotIn("sendRequest(", cell)
        transport = (HG / "TelegramRegistrationDateTransport.java").read_text()
        state = (HG / "ManualRegistrationLookup.java").read_text()
        self.assertIn('BOT_USERNAME = "ayugrambot"', state)
        self.assertIn("BOT_ID = 6247153446L", state)
        self.assertNotIn("exteraAuthBot", state + transport)
        self.assertIn("resolved.peer.user_id == ManualRegistrationLookup.BOT_ID", transport)
        self.assertIn("user.bot && !user.deleted", transport)
        self.assertIn("req.peer = new TLRPC.TL_inputPeerEmpty()", transport)
        self.assertIn("req.flags = 0", transport)
        self.assertIn("req.offset = \"\"", transport)
        self.assertIn("TL_botInlineMessageText", transport)
        self.assertEqual(transport.count("connections.sendRequest("), 2)
        self.assertEqual(transport.count("RequestFlagFailOnServerErrors"), 2)
        self.assertEqual(transport.count("RequestFlagDoNotWaitFloodWait"), 2)
        self.assertIn("connections.cancelRequest(", transport)
        for forbidden in ("TL_messages_send", ".putUser(", ".putUsersAndChats", "saveBotCache", "Browser.", "Http", "FileLog"):
            self.assertNotIn(forbidden, transport)
        connection = (JAVA / "tgnet/ConnectionsManager.java").read_text()
        self.assertIn('query.startsWith("regdate ")', connection)
        self.assertIn("if (BuildVars.LOGS_ENABLED && !sensitiveRequest)", connection)

    def test_localized_disclosure(self):
        for bucket in ("values", "values-ru"):
            path = ROOT / "TMessagesProj/src/main/res" / bucket / "hundredgram_profile.xml"
            strings = {n.attrib["name"]: n.text for n in ET.parse(path).getroot()}
            for suffix in ("manual_calendar", "manual_loading", "manual_unavailable", "manual_source"):
                self.assertTrue(strings["hg_profile_registration_" + suffix])
            disclosure = strings["hg_profile_registration_manual_calendar"]
            self.assertIn("@ayugrambot", disclosure)
            self.assertIn("ID", disclosure)
            self.assertIn("account" if bucket == "values" else "аккаунт", disclosure)
            self.assertIn("third-party" if bucket == "values" else "сторонн", disclosure)
            self.assertNotIn("hg_profile_registration_manual_notice", strings)
            self.assertNotIn("hg_profile_registration_manual_confirm", strings)
            self.assertIn("@ayugrambot", strings["hg_profile_registration_manual_source"])

if __name__ == "__main__":
    unittest.main()
