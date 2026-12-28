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

    @patch.object(smoke.Lab,"run")
    @patch("smoke.sp.run", return_value=sp.CompletedProcess([],1,b"device offline"))
    def test_no_retry_or_xml_on_transport_error(self, run, read):
        with self.assertRaisesRegex(RuntimeError,"Unexpected UIAutomator response"):
            self.lab.screen()
        self.assertEqual(run.call_count,1)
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


class IndependentStagesTest(unittest.TestCase):
    def lab(self):
        lab = smoke.Lab(argparse.Namespace(serial="emulator-5560"))
        for method in ("prepare","fresh","capture","onboarding","plugins","nav","light","dark","custom","russian","arabic"):
            setattr(lab,method,Mock())
        return lab

    def test_scenario_failure_preserves_fail_status_but_runs_unrelated_areas(self):
        lab = self.lab()
        lab.plugins.side_effect = RuntimeError("no import affordance")
        with contextlib.redirect_stdout(io.StringIO()), self.assertRaisesRegex(RuntimeError,"Failed isolated UI scenarios: manager"):
            lab.run_tests()
        self.assertEqual(lab.fresh.call_count,8)
        lab.arabic.assert_called_once()
        lab.capture.assert_called_once_with("diagnostic-manager")

    def test_failed_reset_or_firewall_check_stops_all_work(self):
        lab = self.lab()
        lab.fresh.side_effect = RuntimeError("cannot assure isolation")
        with self.assertRaisesRegex(RuntimeError,"cannot assure isolation"):
            lab.run_tests()
        lab.onboarding.assert_not_called()
        lab.capture.assert_not_called()


if __name__ == "__main__":
    unittest.main()
