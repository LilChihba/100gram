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
        check(success.mock.resolves == 0 && success.mock.queries == 0 && success.result.isEmpty());
        success.start(); success.start();
        check(success.mock.resolves == 1 && success.mock.queries == 0);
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
        System.out.println("PASS bounded parser, no query before consent/resolve, one request, denial, cancel, account guard and timeout");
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

    def test_native_authorization_and_scope(self):
        profile = (JAVA / "ui/ProfileActivity.java").read_text()
        action = profile.split("private void requestManualRegistration(", 1)[1].split(
            "private void startManualRegistration(", 1)[0]
        self.assertIn("manualRegistrationAvailable()", action)
        self.assertIn("registrationOwnerActive", action)
        self.assertIn("hg_profile_registration_manual_disclosure", action)
        self.assertIn(".setPositiveButton(", action)
        self.assertIn(".setNegativeButton(", action)
        self.assertEqual(profile.count("startManualRegistration(cell, peer, owner, account);"), 1)
        self.assertIn("resolveRegistrationMonth() != null", action)
        self.assertIn("registrationLookup.start(peer)", profile)
        self.assertIn("cancelManualRegistration(null, false)", profile)
        self.assertIn("account == UserConfig.selectedAccount", profile)
        self.assertIn("getUserConfig().getClientUserId() == owner", profile)
        self.assertIn("cell.isBoundTo(peer)", profile)
        self.assertIn("!isPaused()", profile)
        self.assertIn("registrationLookup.timeout()", profile)
        self.assertIn("hg_profile_registration_manual_source", profile)
        cell = (JAVA / "ui/Cells/ProfileIdentityCell.java").read_text()
        self.assertIn("manualAvailable.getAsBoolean()", cell)
        self.assertIn("this.onUnavailable.accept(this)", cell)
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
            for suffix in ("manual", "manual_title", "manual_disclosure", "manual_confirm",
                           "manual_loading", "manual_unavailable", "manual_source"):
                self.assertTrue(strings["hg_profile_registration_" + suffix])
            disclosure = strings["hg_profile_registration_manual_disclosure"]
            self.assertIn("@ayugrambot", disclosure)
            self.assertIn("ID", disclosure)
            self.assertIn("account" if bucket == "values" else "аккаунтом", disclosure)
            self.assertIn("@ayugrambot", strings["hg_profile_registration_manual_source"])

if __name__ == "__main__":
    unittest.main()
