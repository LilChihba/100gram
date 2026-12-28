"""Fixture-only tests for safe hierarchy capture. No Android device is required."""
import argparse
import contextlib
import io
import subprocess as sp
import unittest
from unittest.mock import Mock, patch
from xml.etree import ElementTree as ET
import smoke


class RelaunchTest(unittest.TestCase):
    def setUp(self):
        self.lab = smoke.Lab(argparse.Namespace(serial="emulator-5560"))

    @patch("smoke.time.sleep")
    @patch.object(smoke.Lab, "run", return_value=b'<hierarchy><node text="Fresh"/></hierarchy>')
    @patch("smoke.sp.run")
    def test_only_reads_current_successful_path(self, run, read, delay):
        run.side_effect = [sp.CompletedProcess([],1,b"ERROR: null root node returned by UiTestAutomationBridge."),
                           sp.CompletedProcess([],0,b"UI hierarchy dumped to: /tmp/file")]
        tree = self.lab.screen()
        self.assertEqual(tree.find("node").get("text"),"Fresh")
        self.assertNotEqual(run.call_args_list[0].args[0][-1],run.call_args_list[1].args[0][-1])
        read.assert_called_once_with("exec-out","cat",run.call_args_list[1].args[0][-1])
        delay.assert_called_once()

    @patch.object(smoke.Lab,"device_reachable",return_value=False)
    @patch.object(smoke.Lab,"run")
    @patch("smoke.sp.run", return_value=sp.CompletedProcess([],1,b"device offline"))
    def test_no_retry_or_xml_on_transport_error(self, run, read, reachable):
        with self.assertRaisesRegex(smoke.TransportError,"UIAutomator lost the isolated emulator"):
            self.lab.screen()
        self.assertEqual(run.call_count,1)
        read.assert_not_called()

    @patch.object(smoke.Lab,"device_reachable",return_value=True)
    @patch.object(smoke.Lab,"run")
    @patch("smoke.sp.run", side_effect=sp.TimeoutExpired("UIAutomator",30))
    def test_reachable_uiautomator_timeout_is_explicit_host_check_not_inplace_retry(self, run, read, reachable):
        with self.assertRaisesRegex(smoke.HierarchyTimeout,"ADB immediately appeared reachable"):
            self.lab.screen()
        self.assertEqual(run.call_count,1)
        read.assert_not_called()

    @patch.object(smoke.Lab,"device_reachable",return_value=True)
    @patch.object(smoke.Lab,"run")
    @patch("smoke.sp.run", return_value=sp.CompletedProcess([],1,b"unexpected failure"))
    def test_dump_failure_with_live_device_is_not_transport(self, run, read, reachable):
        with self.assertRaisesRegex(RuntimeError,"Unexpected UIAutomator response") as err:
            self.lab.screen()
        self.assertNotIsInstance(err.exception, smoke.TransportError)
        read.assert_not_called()

    @patch("smoke.time.sleep")
    @patch.object(smoke.Lab,"run")
    @patch("smoke.sp.run")
    def test_persistent_null_root_is_a_failure_not_a_pass(self, run, read, delay):
        run.side_effect = ([sp.CompletedProcess([],0,b"null root node")]*5 +
                           [sp.CompletedProcess([],1,b""),sp.CompletedProcess([],0,b"mCurrentFocus=null"),
                            sp.CompletedProcess([],0,b"Process: "+smoke.PKG.encode()+b", PID: 8700")])
        with self.assertRaisesRegex(RuntimeError,"alive=False, app_has_focus=False, app_crash_recorded=True"):
            self.lab.screen()
        self.assertEqual(delay.call_count,4)
        read.assert_not_called()

    @patch.object(smoke.Lab,"run",return_value=b"<broken>")
    @patch("smoke.sp.run", return_value=sp.CompletedProcess([],0,b"UI hierarchy dumped to: /tmp/file"))
    def test_malformed_xml_does_not_retry(self, run, read):
        with self.assertRaises(ET.ParseError):
            self.lab.screen()
        self.assertEqual(run.call_count,1)


    @patch("smoke.sp.check_output")
    def test_explicit_adb_offline_is_transport_error(self, run):
        run.side_effect = sp.CalledProcessError(1, ["adb"], stderr=b"error: device offline")
        with self.assertRaises(smoke.TransportError):
            self.lab.run("shell","test")

    @patch("smoke.sp.check_output")
    def test_nontransport_adb_command_failure_remains_fatal_setup(self, run):
        run.side_effect = sp.CalledProcessError(1, ["adb"], stderr=b"iptables: Bad rule")
        with self.assertRaises(smoke.IsolationError):
            self.lab.isolated_setup(lambda: self.lab.run("shell","iptables","-C"))

    def test_count_only_actual_unique_clickable_hub_rows(self):
        tree = ET.fromstring(f"""
            <hierarchy>
                <node package="{smoke.PKG}" content-desc="Плагины" clickable="true" enabled="true" bounds="[10,80][200,140]">
                    <node package="{smoke.PKG}" text="Плагины" clickable="false" enabled="true" bounds="[20,80][100,140]"/>
                </node>
                <node package="{smoke.PKG}" content-desc="Внешний вид" clickable="true" enabled="true" bounds="[10,140][200,200]"/>
            </hierarchy>
        """)
        self.assertEqual(self.lab.clickable_bounds("Плагины",tree),[(10,80,200,140)])
        self.assertEqual(self.lab.clickable_bounds("Внешний вид",tree),[(10,140,200,200)])
        ET.SubElement(tree,"node",{"package":smoke.PKG,"text":"Плагины","clickable":"true","enabled":"true","bounds":"[20,210][200,270]"})
        self.assertEqual(len(self.lab.clickable_bounds("Плагины",tree)),2)


class IndependentStagesTest(unittest.TestCase):
    def lab(self):
        lab = smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        for method in ("prepare","fresh","capture","start","wait","prepare_component_probe","component_probe","onboarding","plugins","nav","light","dark","custom","russian","arabic","profile","profile_metadata","profile_estimate","peer_profile","peer_profile_rtl"):
            setattr(lab,method,Mock())
        return lab

    def test_scenario_failure_preserves_fail_status_but_runs_unrelated_areas(self):
        lab = self.lab()
        lab.plugins.side_effect = RuntimeError("no import affordance")
        with contextlib.redirect_stdout(io.StringIO()), self.assertRaisesRegex(RuntimeError,"Failed isolated UI scenarios: manager"):
            lab.run_tests()
        self.assertEqual(lab.fresh.call_count,13)
        lab.arabic.assert_called_once()
        lab.profile_metadata.assert_called_once()
        lab.component_probe.assert_called_once()
        lab.capture.assert_called_once_with("diagnostic-manager")

    def test_reachable_start_timeout_fails_only_that_scenario(self):
        lab=self.lab()
        def start():
            if lab.start.call_count==1:
                raise sp.TimeoutExpired("synthetic start command",30)
        lab.start.side_effect=start
        with contextlib.redirect_stdout(io.StringIO()), self.assertRaisesRegex(RuntimeError,"Failed isolated UI scenarios: entry"):
            lab.run_tests()
        lab.onboarding.assert_not_called()
        lab.plugins.assert_called_once()
        lab.component_probe.assert_called_once()

    def test_failed_reset_or_firewall_check_stops_all_work(self):
        lab = self.lab()
        lab.fresh.side_effect = RuntimeError("cannot assure isolation")
        with self.assertRaisesRegex(smoke.IsolationError,"cannot assure isolation"):
            lab.run_tests()
        lab.onboarding.assert_not_called()
        lab.capture.assert_not_called()


    def test_stage_selection_only_runs_requested_scenario(self):
        lab = self.lab()
        lab.a.stage = "profile-metadata"
        with contextlib.redirect_stdout(io.StringIO()):
            lab.run_tests()
        lab.fresh.assert_called_once_with(signed=True,dark=True,rich=True,bootstrap=True)
        lab.profile_metadata.assert_called_once()
        lab.nav.assert_not_called()

    def test_reachable_hierarchy_timeout_skips_unsafe_diagnostic(self):
        lab=self.lab()
        lab.a.stage="manager"
        lab.plugins.side_effect=smoke.HierarchyTimeout("host must check QEMU")
        with self.assertRaises(smoke.HierarchyTimeout):
            lab.run_tests()
        lab.capture.assert_not_called()

    def test_transport_loss_is_distinct_from_app_assertion(self):
        lab = self.lab()
        lab.a.stage = "manager"
        lab.plugins.side_effect = smoke.TransportError("disconnected")
        with self.assertRaises(smoke.TransportError):
            lab.run_tests()
        lab.capture.assert_not_called()


class SearchBackSafetyTest(unittest.TestCase):
    def state(self, *, focus=True, root=False, active=True, close=True, ime=False):
        return dict(app_focus=focus,root_tabs=root,search_active=active,close_icon=close,ime=ime)

    def lab(self, observations):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.search_observation=Mock(side_effect=observations)
        lab.exact_app_focus=Mock(return_value=True)
        lab.back=Mock()
        lab.capture=Mock()
        return lab

    @patch("smoke.time.sleep")
    def test_keyboard_then_search_two_backs_only_after_active_state(self, pause):
        keyboard=self.state(ime=True)
        search=self.state()
        root=self.state(root=True,active=False,close=False)
        lab=self.lab([keyboard,search,search,search,root])
        with contextlib.redirect_stdout(io.StringIO()):
            lab.restore_root_after_search("search-dark","Search Chats")
        self.assertEqual(lab.back.call_count,2)
        lab.capture.assert_called_once_with("search-dark-after-back")

    @patch("smoke.time.sleep")
    def test_first_back_may_restore_root_without_second_press(self, pause):
        lab=self.lab([self.state(ime=True),self.state(root=True,active=False,close=False)])
        with contextlib.redirect_stdout(io.StringIO()):
            lab.restore_root_after_search("search-dark","Search Chats")
        lab.back.assert_called_once()
        lab.capture.assert_called_once_with("search-dark-after-back")

    @patch("smoke.time.sleep")
    def test_app_focus_loss_prevents_any_extra_press(self, pause):
        lab=self.lab([self.state(ime=True),self.state(focus=False,active=False,close=False)])
        with contextlib.redirect_stdout(io.StringIO()), self.assertRaisesRegex(RuntimeError,"refusing another Back"):
            lab.restore_root_after_search("search-dark","Search Chats")
        lab.back.assert_called_once()
        lab.capture.assert_not_called()

    @patch("smoke.time.sleep")
    def test_refuses_ambiguous_second_back_after_keyboard_dismissal(self, pause):
        search=self.state()
        lab=self.lab([self.state(ime=True),search,search,self.state(active=False,close=False)])
        with contextlib.redirect_stdout(io.StringIO()), self.assertRaisesRegex(RuntimeError,"ambiguous additional Back"):
            lab.restore_root_after_search("search-dark","Search Chats")
        lab.back.assert_called_once()
        lab.capture.assert_not_called()

class MetadataFixtureTest(unittest.TestCase):
    def test_local_fixture_has_public_metadata_only(self):
        import base64
        import struct
        root = ET.fromstring(smoke.tl_user_fixture())
        data = base64.b64decode(root.find("./string").text)
        self.assertEqual(struct.unpack_from("<IIIq",data),
                         (smoke.constructor("TL_user"), (1<<10)|(1<<1)|(1<<3), 0, smoke.FIXTURE_ID))
        self.assertIn(smoke.FIXTURE_USERNAME.encode(),data)
        blob = smoke.tl_full_fixture()
        self.assertEqual(struct.unpack_from("<IIIqII",blob),
                         (smoke.constructor("TL_userFull"),0,1<<21,smoke.FIXTURE_ID,
                          smoke.constructor("TL_peerSettings"),1<<15))
        self.assertIn(smoke.tl_bytes("04.2022"),blob)
        self.assertIn(smoke.tl_bytes(smoke.FIXTURE_TITLE),blob)
        self.assertIn(smoke.tl_bytes(smoke.FIXTURE_ARTIST),blob)
        self.assertIn(struct.pack("<IIqq",smoke.constructor("TL_document"),0,900000002,0),blob)
        self.assertLess(len(blob),512)


    def test_rich_fixture_has_only_reserved_profile_metadata(self):
        import base64
        import struct
        root=ET.fromstring(smoke.tl_user_fixture(full=True))
        data=base64.b64decode(root.find("./string").text)
        self.assertIn(smoke.tl_bytes("12025550100"),data)
        blob=smoke.tl_full_fixture(rich=True)
        self.assertEqual(struct.unpack_from("<IIIqII",blob)[2],(1<<21)|(1<<5))
        self.assertIn(struct.pack("<IIIII",smoke.constructor("TL_birthday","TMessagesProj/src/main/java/org/telegram/tgnet/tl/TL_account.java"),1,17,7,1994),blob)

    def test_artwork_is_generated_and_names_are_native_cache_keys_only(self):
        import struct, zlib
        png=smoke.artwork_png()
        self.assertEqual(png[:8],b"\x89PNG\r\n\x1a\n")
        length=struct.unpack_from(">I",png,8)[0]
        self.assertEqual(struct.unpack_from(">II",png,16),(64,64))
        self.assertEqual(png[12:16],b"IHDR")
        start=8+12+length
        self.assertEqual(png[start+4:start+8],b"IDAT")
        n=struct.unpack_from(">I",png,start)[0]
        pixels=zlib.decompress(png[start+8:start+8+n])
        self.assertEqual(tuple(pixels[1:4]),smoke.ART_CYAN)
        self.assertEqual(tuple(pixels[32*(1+64*3)+1:32*(1+64*3)+4]),smoke.ART_ORANGE)
        for name in smoke.artwork_cache_names():
            self.assertRegex(name,r"^[0-9a-f]{32}\.jpg$")
        self.assertEqual(len(set(smoke.artwork_cache_names())),2)


    def test_metadata_launch_seeds_one_local_user_after_stock_onboarding_cache(self):
        import pathlib
        import sqlite3
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560",avd="hg-ui-test"))
        lab.uid="10234"
        lab.prepared=True
        lab.bootstrap_cache=True
        lab.wait=Mock()
        lab.seed_local_view=Mock()
        def shell(*args):
            if args[:2]==("stat","-c"):
                return lab.uid
            if args[:4]==("pm","list","packages","-U"):
                return "package:"+smoke.PKG+" uid:"+lab.uid
            if args[:2]==("test","-s"):
                return "ready"
            if args[:2]==("test","-f") or args[:2]==("test","-d"):
                return "no"
            return ""
        lab.shell=Mock(side_effect=shell)
        written=[]
        def run(*args,**kwargs):
            if args==("emu","avd","name"):
                return b"hg-ui-test\nOK"
            if args[0]=="pull":
                with contextlib.closing(sqlite3.connect(args[2])) as db, db:
                    db.execute("CREATE TABLE user_settings(uid INTEGER PRIMARY KEY, info BLOB, pinned INTEGER)")
            if args[0]=="push" and args[-1]=="/data/local/tmp/hg-qa-cache.db":
                with contextlib.closing(sqlite3.connect(args[1])) as db, db:
                    written.extend(db.execute("SELECT uid,info,pinned FROM user_settings").fetchall())
            return b""
        lab.run=Mock(side_effect=run)
        lab.seed_full_profile()
        self.assertEqual(written,[(smoke.FIXTURE_ID,smoke.tl_full_fixture(rich=True),0)])
        lab.wait.assert_called_once_with(r"Start messaging|Начать общение",bottom=False)
        lab.seed_local_view.assert_called_once_with(full=True,user_id=smoke.FIXTURE_ID)
        self.assertIn(unittest.mock.call("iptables","-C","OUTPUT","-m","owner","--uid-owner",lab.uid,"-j","REJECT"),lab.shell.call_args_list)
        self.assertIn(unittest.mock.call("ip6tables","-C","OUTPUT","-m","owner","--uid-owner",lab.uid,"-j","REJECT"),lab.shell.call_args_list)


    def test_synthetic_peer_metadata_has_no_auth_or_phone_and_native_color(self):
        import struct
        peer=smoke.tl_peer_fixture()
        self.assertEqual(struct.unpack_from("<IIIq",peer),(smoke.constructor("TL_user"),
                         (1<<1)|(1<<3)|(1<<11)|(1<<12),1<<9,smoke.PEER_FIXTURE_ID))
        self.assertIn(smoke.tl_bytes(smoke.PEER_FIXTURE_USERNAME),peer)
        self.assertTrue(peer.endswith(struct.pack("<III",smoke.constructor("TL_peerColor"),1,smoke.PEER_COLOR_ID)))
        full=smoke.tl_peer_full_fixture()
        self.assertEqual(struct.unpack_from("<IIIqII",full),(smoke.constructor("TL_userFull"),0,0,
                         smoke.PEER_FIXTURE_ID,smoke.constructor("TL_peerSettings"),1<<15))
        self.assertIn(smoke.tl_bytes("03.2017"),full)
        self.assertRegex(smoke.peer_colors_fixture(),r"^#42\{-?\d+,-?\d+\}$")

    def test_peer_cache_seed_writes_only_three_generated_records(self):
        import sqlite3
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.patch_fixture_db=Mock()
        lab.fixture_settings=Mock()
        lab.seed_local_view=Mock()
        def patch(write_rows):
            with contextlib.closing(sqlite3.connect(":memory:")) as db, db:
                db.execute("CREATE TABLE users(uid INTEGER PRIMARY KEY,name TEXT,status INTEGER,data BLOB)")
                db.execute("CREATE TABLE contacts(uid INTEGER PRIMARY KEY,mutual INTEGER)")
                db.execute("CREATE TABLE user_settings(uid INTEGER PRIMARY KEY,info BLOB,pinned INTEGER)")
                write_rows(db)
                self.assertEqual(db.execute("SELECT uid,data FROM users").fetchall(),
                                 [(smoke.PEER_FIXTURE_ID,smoke.tl_peer_fixture())])
                self.assertEqual(db.execute("SELECT uid,mutual FROM contacts").fetchall(),
                                 [(smoke.PEER_FIXTURE_ID,1)])
                self.assertEqual(db.execute("SELECT uid,info FROM user_settings").fetchall(),
                                 [(smoke.PEER_FIXTURE_ID,smoke.tl_peer_full_fixture())])
        lab.patch_fixture_db.side_effect=patch
        lab.seed_peer_profile()
        lab.fixture_settings.assert_called_once_with(language="en",peer=True)
        lab.seed_local_view.assert_called_once_with()


class V7AlignmentAndTintTest(unittest.TestCase):
    def test_icon_only_calendar_shares_row_without_caption_gap(self):
        smoke.Lab.check_icon_only_calendar_layout([0,40,340,90],[340,41,388,89])
        smoke.Lab.check_icon_only_calendar_layout([60,40,400,90],[12,41,60,89],rtl=True)
        with self.assertRaises(RuntimeError):
            smoke.Lab.check_icon_only_calendar_layout([0,40,210,90],[340,41,388,89])
        with self.assertRaises(RuntimeError):
            smoke.Lab.check_icon_only_calendar_layout([0,40,340,90],[340,95,388,143])

    def test_action_bounds_equal_both_directions(self):
        for rtl,qr,calendar in (
            (False,[340,100,388,148],[340,156,388,204]),
            (True,[12,100,60,148],[12,156,60,204]),
        ):
            smoke.Lab.check_profile_action_alignment(qr,calendar,1,(0,0,400,700),rtl)
        for shifted in ([334,156,382,204],[340,140,388,188],[340,156,382,204]):
            with self.assertRaises(RuntimeError):
                smoke.Lab.check_profile_action_alignment([340,100,388,148],shifted,1,(0,0,400,700),False)

    def test_stock_tabs_measure_separate_icon_and_label_tints(self):
        import struct
        w,h=100,100
        rect=[10,20,90,68]
        pixels=bytearray(bytes((35,35,35,255))*w*h)
        def paint(box,color):
            x0,y0,x1,y1=box
            for y in range(y0,y1):
                for x in range(x0,x1):
                    k=4*(y*w+x)
                    pixels[k:k+4]=bytes(color+(255,))
        def frame():
            return struct.pack("<III",w,h,1)+pixels
        paint((44,26,56,40),(255,255,255))
        paint((30,52,70,62),(206,206,206)) # old inactive label color must not pass
        icon,label=smoke.Lab.tab_color_counts(frame(),rect,1,selected=False)
        self.assertGreater(icon,100)
        self.assertEqual(label,0)
        paint((30,52,70,62),(255,255,255))
        self.assertEqual(smoke.Lab.tab_color_counts(frame(),rect,1,selected=False),(168,400))
        self.assertEqual(smoke.Lab.tab_color_counts(frame(),rect,1,selected=False,avatar=True),(None,400))
        paint((44,26,56,40),(136,191,255))
        paint((30,52,70,62),(136,191,255))
        self.assertEqual(smoke.Lab.tab_color_counts(frame(),rect,1,selected=True),(168,400))

    def test_bootstrap_initializes_stock_native_cache_before_local_identity(self):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560",avd="hg-ui-test"))
        lab.prepared=True
        lab.uid="10234"
        lab.run=Mock(return_value=b"hg-ui-test\nOK")
        def shell(*args):
            if args[:4]==("pm","list","packages","-U"):
                return "package:"+smoke.PKG+" uid:"+lab.uid
            if args[:2]==("pm","clear"):
                return "Success"
            return ""
        lab.shell=Mock(side_effect=shell)
        lab.fixture_settings=Mock()
        lab.start=Mock()
        lab.seed_local_view=Mock()
        lab.fresh(signed=True,dark=True,language="ar",large=True,bootstrap=True)
        self.assertTrue(lab.bootstrap_cache)
        self.assertEqual(lab.fixture_language,"ar")
        lab.start.assert_not_called()  # Launch belongs to scenario, not isolation reset.
        lab.fixture_settings.assert_called_once_with("en",False)
        lab.seed_local_view.assert_not_called()
        for table in ("iptables","ip6tables"):
            self.assertIn(unittest.mock.call(table,"-C","OUTPUT","-m","owner","--uid-owner",lab.uid,"-j","REJECT"),lab.shell.call_args_list)

class InstrumentationGuardTest(unittest.TestCase):
    def test_probe_install_requires_fresh_target_and_blocks_both_uids(self):
        qa=Mock()
        qa.is_file.return_value=True
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560",avd="hg-ui-probe",probe_apk=qa))
        lab.prepared=True
        lab.uid="10234"
        installed=[]
        def shell(*args):
            if args[:4]==("pm","list","packages","-U"):
                pid=args[4]
                return "package:"+pid+" uid:"+("10234" if pid==smoke.PKG else "10235")
            if args[:3]==("pm","list","packages"):
                return "" if not installed else "package:"+smoke.PROBE_PKG
            if args[:2]==("pm","clear"):
                return "Success"
            return ""
        def run(*args,**kwargs):
            if args==("emu","avd","name"):
                return b"hg-ui-probe\nOK"
            if args[0]=="install":
                installed.append(True)
            return b""
        lab.shell=Mock(side_effect=shell)
        lab.run=Mock(side_effect=run)
        lab.prepare_component_probe()
        self.assertTrue(lab.probe_prepared)
        self.assertEqual(installed,[True])
        self.assertIn(unittest.mock.call("pm","clear","--user","0",smoke.PKG),lab.shell.call_args_list)
        for table in ("iptables","ip6tables"):
            for op,uid in (("-I","10235"),("-C","10235"),("-C","10234")):
                self.assertIn(unittest.mock.call(table,op,"OUTPUT","-m","owner","--uid-owner",uid,"-j","REJECT"),lab.shell.call_args_list)

    def test_instrumentation_failure_not_masked_by_shell_success(self):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.probe_prepared=True
        lab.run=Mock(return_value=b"INSTRUMENTATION_RESULT: hg_probe=FAIL\nINSTRUMENTATION_CODE: 0\n")
        with self.assertRaisesRegex(RuntimeError,"Actual native component instrumentation failed"):
            lab.component_probe()
        lab.run.assert_called_once_with("shell","am","instrument","-w","-r",smoke.PROBE_NAME,timeout=140)

class CalendarOverlayTest(unittest.TestCase):
    @patch("smoke.time.sleep")
    def test_requires_visible_anchored_message_and_underlying_calendar(self, delay):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.viewport=(0,0,1080,1920)
        lab.shell=Mock()
        lab.capture=Mock()
        lab.screen=Mock(return_value=ET.fromstring("<hierarchy/>"))
        lab.nodes=Mock(side_effect=[[],[],[([900,800,1020,920],{"clickable":"true"})],
                                    [([900,800,1020,920],{})],[],[],[],[([900,800,1020,920],{})]])
        lab.wait=Mock(return_value=([450,925,1000,1050],{}))
        with contextlib.redirect_stdout(io.StringIO()):
            lab.check_calendar_tooltip([900,800,1020,920],"Official date","profile-date")
        self.assertEqual(lab.shell.call_args_list,[unittest.mock.call("input","tap","960","860"),
                                                  unittest.mock.call("input","tap","725","987")])
        lab.wait.assert_called_once_with("Official date",seconds=6)
        lab.capture.assert_called_once_with("profile-date")

    def test_unknown_external_action_is_read_only(self):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.shell=Mock()
        lab.capture=Mock()
        lab.tap=Mock()
        lab.wait=Mock(side_effect=[([900,800,1020,920],{"clickable":"true"}),
                                   ([0,800,900,920],{"clickable":"true"})])
        lab.screen=Mock(return_value=ET.fromstring('<hierarchy><node content-desc="Registration via @ayugrambot"/><node text="Telegram ID"/></hierarchy>'))
        lab.nodes=Mock(return_value=[])
        with contextlib.redirect_stdout(io.StringIO()):
            lab.verify_unknown_registration_disclosure()
        self.assertEqual(lab.wait.call_args_list,[unittest.mock.call(lab.UNKNOWN_CALENDAR,enabled=True),
                                                  unittest.mock.call(lab.COPY_ID,enabled=True)])
        lab.tap.assert_not_called()
        lab.shell.assert_not_called()
        lab.capture.assert_called_once_with("profile-date-unavailable")

    @patch("smoke.time.sleep")
    def test_refuses_calendar_tap_for_unknown_external_action(self, delay):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.shell=Mock()
        lab.capture=Mock()
        lab.screen=Mock(return_value=ET.fromstring("<hierarchy/>"))
        lab.nodes=Mock(return_value=[])
        with self.assertRaisesRegex(RuntimeError,"Refusing calendar tap"):
            lab.check_calendar_tooltip([900,800,1020,920],"Official date","profile-date")
        lab.shell.assert_not_called()

    @patch("smoke.time.sleep")
    def test_does_not_accept_missing_visible_message(self, delay):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.shell=Mock()
        lab.capture=Mock()
        lab.screen=Mock(return_value=ET.fromstring("<hierarchy/>"))
        lab.nodes=Mock(side_effect=[[],[],[([900,800,1020,920],{"clickable":"true"})]])
        lab.wait=Mock(side_effect=RuntimeError("missing visible tooltip"))
        with self.assertRaisesRegex(RuntimeError,"missing visible tooltip"):
            lab.check_calendar_tooltip([900,800,1020,920],"Official date","profile-date")


class UniformV6GeometryTest(unittest.TestCase):
    def test_brand_case_is_exact_under_case_insensitive_node_matcher(self):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        tree=ET.fromstring('<hierarchy>'+''.join('<node text="'+s+'" bounds="[1,1][10,10]"/>' for s in ("100Gram","100gram","100Gram Settings","100gram Settings","Настройки 100Gram","Настройки 100gram"))+'</hierarchy>')
        self.assertEqual([n.get("text") for _,n in lab.nodes(lab.BRAND,tree)],["100Gram"])
        self.assertEqual([n.get("text") for _,n in lab.nodes(lab.MOD_ENTRY,tree)],["100Gram Settings","Настройки 100Gram"])

    def synthetic_frame(self,art_size):
        import struct
        w,h=400,700
        pixels=bytearray(bytes((24,24,24,255))*(w*h))
        for y in range(220,220+art_size):
            color=smoke.ART_CYAN if y < 220+art_size//2 else smoke.ART_ORANGE
            for x in range(40,40+art_size):
                k=4*(y*w+x)
                pixels[k:k+4]=bytes(color+(255,))
        return struct.pack("<III",w,h,1)+pixels

    def test_artwork_extent_matches_compact_64dp_and_90dp_card(self):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.run=Mock(return_value=self.synthetic_frame(64))
        lab.shell=Mock(return_value="Physical density: 160")
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(lab.artwork_extent([10,200,390,308]),(64,64,108))
            with self.assertRaisesRegex(RuntimeError,"not near the compact 90dp"):
                lab.artwork_extent([10,200,390,328])
            for size in (50,80):
                lab.run.return_value=self.synthetic_frame(size)
                with self.assertRaisesRegex(RuntimeError,"not near 64dp"):
                    lab.artwork_extent([10,200,390,308])

    def test_profile_requires_uniform_factory_card_and_base(self):
        lab=smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        lab.viewport=(0,0,400,700)
        lab.wait=Mock(return_value=([10,270,330,330],{}))
        lab.sample=Mock(side_effect=[[(35,35,35)]*20,[(35,35,35)]*20,[(24,24,24)]*20])
        with contextlib.redirect_stdout(io.StringIO()):
            lab.verify_profile_info_dark()
            lab.sample=Mock(side_effect=[[(24,24,24)]*20,[(24,24,24)]*20,[(16,16,16)]*20])
            with self.assertRaisesRegex(RuntimeError,"not distinctly graphite"):
                lab.verify_profile_info_dark()


if __name__ == "__main__":
    unittest.main()
