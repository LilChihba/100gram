"""Mocked host-only tests of the local recheck's fail-closed boundaries.

These do NOT execute a Windows command, launch ADB/QEMU, build APKs, or prove
Windows runtime. The original smoke.py UI assertions remain unchanged.
"""
import importlib.util
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch, call
from types import SimpleNamespace

sys.dont_write_bytecode=True
HERE=Path(__file__).resolve().parent
spec=importlib.util.spec_from_file_location("local_theme_qa", HERE/"local-theme-qa.py")
local=importlib.util.module_from_spec(spec); spec.loader.exec_module(local)


class Guards(unittest.TestCase):
    def test_environment_is_allowlist_and_dedicated_homes(self):
        fake={"SystemRoot":"C:/Windows","HUNDREDGRAM_API_ID":"must-not-inherit",
              "HUNDREDGRAM_API_HASH":"must-not-inherit","HUNDREDGRAM_FIREBASE_JSON":"must-not-inherit",
              "GRADLE_OPTS":"-I private.gradle","JAVA_TOOL_OPTIONS":"private","ANDROID_SERIAL":"real-device",
              "ADB_SERVER_SOCKET":"external","ANDROID_ADB_SERVER_PORT":"5037", "GRADLE_USER_HOME":"private",
              "USERPROFILE":"private", "ORG_GRADLE_PROJECT_signingPassword":"private"}
        with patch.dict(os.environ,fake,clear=True):
            env=local.env_for(Path("sdk"),Path("jdk"),Path("tools/git.exe"),Path("fresh"))
        for k in ("HUNDREDGRAM_API_ID","HUNDREDGRAM_API_HASH","HUNDREDGRAM_FIREBASE_JSON","GRADLE_OPTS",
                  "ANDROID_SERIAL","ADB_SERVER_SOCKET","ANDROID_ADB_SERVER_PORT","ORG_GRADLE_PROJECT_signingPassword"):
            self.assertNotIn(k,env)
        self.assertIn("fresh",env["GRADLE_USER_HOME"])
        self.assertIn("fresh",env["ANDROID_USER_HOME"])
        self.assertNotIn("private",str(env))

    def test_batch_uses_raw_cmd_outer_quotes_not_crt_backslash_escape(self):
        with patch.dict(os.environ,{"SystemRoot":"C:/Windows"}):
            b=local.batch(Path("D:/QA with spaces/gradlew.bat"),"--no-daemon","fixed argument")
        self.assertIn('/d /s /v:off /c ""',b.line)
        self.assertTrue(b.line.endswith('"fixed argument""'))
        self.assertNotIn('\\"',b.line)

    def test_batch_path_rejects_shell_metacharacters(self):
        with self.assertRaises(local.Stop):
            local.batch(Path("bad%path.bat"),"fixed")

    def test_empty_accounts_requires_explicit_all_zero_counts(self):
        self.assertTrue(local.zero_accounts("User UserInfo{0:Owner:13}:\n  Accounts: 0\n"))
        for bad in ("", "No result", "Accounts: 1", "Accounts: 0\nAccounts: 2", "Accounts: unknown"):
            self.assertFalse(local.zero_accounts(bad))

    def test_possible_existing_phone_stops_without_adb(self):
        with patch.object(local,"powershell",return_value="BLOCKED"),patch.object(local,"cmd") as cmd:
            with self.assertRaises(local.Stop):
                local.no_other_devices({})
            cmd.assert_not_called()

    def test_unrecognized_preflight_output_is_not_clear(self):
        with patch.object(local,"powershell",return_value=""):
            with self.assertRaises(local.Stop): local.no_other_devices({})

    def test_every_lab_adb_command_has_private_server_and_exact_serial(self):
        a=SimpleNamespace(serial="emulator-5560",avd="hg-ui-local-0123456789ab-light")
        lab=local.LocalLab(a,Path("sdk/adb.exe"),49210,Mock())
        self.assertEqual(lab.adb,[str(Path("sdk/adb.exe")),"-H","127.0.0.1","-P","49210","-s","emulator-5560"])

    def test_inventory_allows_no_transports_before_start_and_one_expected_after(self):
        valid="List of devices attached\nemulator-5560\tdevice\n"
        with patch.object(local,"cmd",return_value=(0,valid)) as command:
            self.assertTrue(local.other_transport("adb.exe",{},49321))
            self.assertFalse(local.other_transport("adb.exe",{},49321,"emulator-5560"))
            self.assertEqual(command.call_args.args[0],["adb.exe","-H","127.0.0.1","-P","49321","devices"])
        with patch.object(local,"cmd",return_value=(0,valid+"OTHER\tdevice\n")):
            self.assertTrue(local.other_transport("adb.exe",{},49321,"emulator-5560"))

    def test_server_literal_localhost_and_clients_numeric_no_listen_all(self):
        self.assertEqual(local.private_server_args("adb.exe",49210,"token"),
                         ["adb.exe","-L","tcp:localhost:49210","--one-device","hg-no-usb-token","server","nodaemon"])

    def test_listener_must_belong_to_owned_job_and_be_loopback(self):
        owner=Mock(); owner.owns.return_value=False
        rows=[{"LocalAddress":"127.0.0.1","LocalPort":5560,"OwningProcess":92},
              {"LocalAddress":"::1","LocalPort":5561,"OwningProcess":93}]
        with patch.object(local,"powershell",return_value=json.dumps(rows)):
            with self.assertRaises(local.Stop): local.check_listeners(owner,(5560,5561),{})
        owner.owns.return_value=True
        with patch.object(local,"powershell",return_value=json.dumps(rows)) as ps:
            self.assertTrue(local.check_listeners(owner,(5560,5561),{}))
            self.assertIn("LocalAddress",ps.call_args.args[1])
        with patch.object(local,"powershell",return_value=json.dumps(rows[:1])):
            self.assertFalse(local.check_listeners(owner,(5560,5561),{}))
        for address in ("0.0.0.0","::","192.0.2.10","127.0.0.2",None):
            bad=[dict(rows[0],LocalAddress=address),rows[1]]
            with patch.object(local,"powershell",return_value=json.dumps(bad)):
                with self.assertRaises(local.Stop): local.check_listeners(owner,(5560,5561),{})
        for bad in ("", "not JSON", "{}", '[{"LocalPort":5560,"OwningProcess":92}]'):
            with patch.object(local,"powershell",return_value=bad):
                with self.assertRaises(local.Stop): local.check_listeners(owner,(5560,5561),{})

    def test_ownership_recheck_requires_live_process_and_all_listeners(self):
        owner=Mock(); owner.poll.return_value=1
        with patch.object(local,"check_listeners") as check:
            with self.assertRaises(local.Stop): local.require_owned(owner,(5560,),{})
            check.assert_not_called()
        owner.poll.return_value=None
        with patch.object(local,"check_listeners",return_value=False):
            with self.assertRaises(local.Stop): local.require_owned(owner,(5560,),{})
        with patch.object(local,"check_listeners",return_value=True) as check:
            local.require_owned(owner,(5560,),{})
            check.assert_called_once_with(owner,(5560,),{})

    def test_unexpected_preflight_lab_path_is_left_untouched(self):
        with tempfile.TemporaryDirectory() as tmp:
            lab=Path(tmp)/"new-lab"
            local.absent_lab(lab)
            lab.mkdir(); marker=lab/"unexpected.txt"; marker.write_text("mock preflight output")
            with self.assertRaises(local.Stop):local.absent_lab(lab)
            self.assertEqual(marker.read_text(),"mock preflight output")

    def test_lost_transport_blocks_before_identity_or_mutation(self):
        a=SimpleNamespace(serial="emulator-5560",avd="hg-ui-local-0123456789ab-light")
        lab=local.LocalLab(a,Path("adb.exe"),49210,Mock(side_effect=local.Stop("lost ownership")))
        lab.identity=Mock();lab.run=Mock();lab.shell=Mock()
        with self.assertRaises(local.Stop):lab.local_prepare()
        lab.identity.assert_not_called();lab.run.assert_not_called();lab.shell.assert_not_called()

    def test_recheck_after_root_restart_blocks_account_and_radio_commands(self):
        a=SimpleNamespace(serial="emulator-5560",avd="hg-ui-local-0123456789ab-light")
        guard=Mock(side_effect=[None,local.Stop("lost ownership")]); lab=local.LocalLab(a,Path("adb.exe"),49210,guard)
        lab.identity=Mock();lab.run=Mock();lab.shell=Mock(return_value="")
        with self.assertRaises(local.Stop):lab.local_prepare()
        self.assertEqual(guard.call_count,2)
        self.assertEqual(lab.identity.call_count,1)
        lab.shell.assert_called_once_with("pm","list","packages",local.smoke.PKG)
        self.assertEqual(lab.run.call_args_list,[call("root",timeout=30),call("wait-for-device",timeout=45)])

    def test_global_v4_v6_and_uid_egress_verified_and_inserted(self):
        lab=Mock(uid="10123")
        answers={"airplane_mode_on":"1","wifi_on":"0","mobile_data":"0"}
        lab.shell.side_effect=lambda *v: ("package:"+local.smoke.PKG+" uid:10123" if v[0]=="pm" else answers[v[-1]] if v[0]=="settings" else "")
        local.firewall(lab,insert=True,uid=True)
        for table in ("iptables","ip6tables"):
            for action in ("-I","-C"):
                self.assertIn(call(table,action,"OUTPUT","!","-o","lo","-j","REJECT"),lab.shell.call_args_list)
            self.assertIn(call(table,"-C","OUTPUT","-m","owner","--uid-owner","10123","-j","REJECT"),lab.shell.call_args_list)
        answers["wifi_on"]="1"
        with self.assertRaises(local.Stop): local.firewall(lab,uid=True)

    def test_identity_mismatch_never_reaches_root_or_install(self):
        a=SimpleNamespace(serial="emulator-5560",avd="hg-ui-local-0123456789ab-light")
        lab=local.LocalLab(a,Path("adb.exe"),49210,Mock())
        lab.run=Mock(return_value=b"old-real-avd\nOK\n")
        with self.assertRaises(local.Stop): lab.local_prepare()
        lab.run.assert_called_once_with("emu","avd","name",timeout=15)

    def test_existing_package_never_rooted(self):
        a=SimpleNamespace(serial="emulator-5560",avd="hg-ui-local-0123456789ab-light")
        lab=local.LocalLab(a,Path("adb.exe"),49210,Mock())
        lab.identity=Mock(); lab.run=Mock(); lab.shell=Mock(return_value="package:"+local.smoke.PKG)
        with self.assertRaises(local.Stop):lab.local_prepare()
        lab.run.assert_not_called()

    def test_account_nonzero_blocks_before_radio_or_fixture(self):
        a=SimpleNamespace(serial="emulator-5560",avd="hg-ui-local-0123456789ab-light")
        lab=local.LocalLab(a,Path("adb.exe"),49210,Mock())
        lab.identity=Mock(); lab.run=Mock(return_value=b"")
        m={"pm":"", "id":"0", "dumpsys":"Accounts: 1"}
        lab.shell=Mock(side_effect=lambda *v: "UserInfo{0:Owner:13}" if v[:3]==("pm","list","users") else m[v[0]])
        with self.assertRaises(local.Stop): lab.local_prepare()
        self.assertNotIn(call("cmd","connectivity","airplane-mode","enable"),lab.shell.call_args_list)
        self.assertNotIn(call("install"),lab.run.call_args_list)

    def test_prepare_preserves_actual_smoke_setup_and_verifies_uid_before_activity(self):
        a=SimpleNamespace(serial="emulator-5560",avd="hg-ui-local-0123456789ab-light")
        lab=local.LocalLab(a,Path("adb.exe"),49210,Mock())
        calls=[]
        lab.local_prepare=Mock(side_effect=lambda:calls.append("guard"))
        lab.transport_guard=Mock(side_effect=lambda:calls.append("owned"))
        with patch.object(local.smoke.Lab,"prepare",side_effect=lambda:calls.append("existing")),patch.object(local,"firewall",side_effect=lambda *a,**k:calls.append(("firewall",k))):
            lab.prepare()
        self.assertEqual(calls,["guard","owned","existing",("firewall",{"uid":True})])

    def test_changed_apk_refuses_before_any_device_or_host_setup(self):
        with patch.object(local,"sha",return_value="changed"),patch.object(local,"no_other_devices") as inventory:
            with self.assertRaises(local.Stop):
                local.one_stage("light","token",Path("sdk"),Path("apk"),"expected",{},Path("work"),Path("out"),"swiftshader")
            inventory.assert_not_called()

    def test_exact_source_allowlist_and_fresh_tree(self):
        def output(args,*_,**__):
            a=args[3:]
            if a==["rev-parse","HEAD"]:return 0,"qa-head\n"
            if a==["rev-parse","--show-toplevel"]:return 0,str(local.ROOT)+"\n"
            if a[0]=="merge-base":return 0,""
            if a[:2]==["diff","--name-only"]:
                return 0,("Tools/hundredgram/ui-shell-qa/local-theme-qa.py\n" if a[2]==local.HARNESS else
                          ".github/workflows/hundredgram-offline-ui.yml\nTools/hundredgram/ui-shell-qa/smoke.py\n")
            if a[0]=="submodule":return 0,"".join(" 0123456789abcdef sub%d\n"%i for i in range(28))
            if a[0] in ("status","ls-files"):return 0,""
            raise AssertionError(a)
        with patch.object(local,"cmd",side_effect=output): self.assertEqual(local.check_source("git",{}),"qa-head")
        def dirty(args,*a,**kw):
            if args[3]=="status":return 0,"!! [redacted ignored file]"
            return output(args,*a,**kw)
        with patch.object(local,"cmd",side_effect=dirty):
            with self.assertRaises(local.Stop):local.check_source("git",{})
        def product(args,*a,**kw):
            if args[3:6]==["diff","--name-only",local.APP]:return 0,"TMessagesProj/product.java"
            return output(args,*a,**kw)
        with patch.object(local,"cmd",side_effect=product):
            with self.assertRaises(local.Stop):local.check_source("git",{})


if __name__=="__main__":unittest.main()
