#!/usr/bin/env python3
"""Offline UI check for a new, empty AOSP emulator. No service credentials or login paths."""
import argparse
import base64
import hashlib
import pathlib
import re
import struct
import subprocess as sp
import tempfile
import time
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[3]
PKG = "org.lilchihba.hundredgram.web"
LAUNCH = PKG + "/org.telegram.ui.LaunchActivity"

def check(ok, msg):
    if not ok:
        raise RuntimeError(msg)

def tl_user_fixture():
    # Current constructor and flag convention are pinned in this checkout's TLRPC.java.
    # Local-only render fixture: no auth key, data center, phone, access hash or session.
    src = (ROOT / "TMessagesProj/src/main/java/org/telegram/tgnet/TLRPC.java").read_text()
    m = re.search(r'class TL_user extends User\s*\{\s*public static final int constructor = 0x([\dA-Fa-f]+);', src)
    check(m, "Cannot identify test User schema")
    name = b"UI Fixture"
    body = bytes([len(name)]) + name
    body += b"\0" * (-len(body) % 4)
    data = struct.pack("<IIIq", int(m[1], 16), (1 << 10) | (1 << 1), 0, 900000001) + body
    root = ET.Element("map")
    ET.SubElement(root, "string", name="user").text = base64.b64encode(data).decode("ascii")
    ET.SubElement(root, "boolean", name="syncContacts", value="false")
    return ET.tostring(root, encoding="utf-8", xml_declaration=True)

class Lab:
    def __init__(self, a):
        self.a = a
        self.adb = ["adb", "-s", a.serial]

    def run(self, *args, timeout=30):
        return sp.check_output(self.adb + list(args), timeout=timeout)

    def shell(self, *args):
        return self.run("shell", *args).decode().strip()

    def screen(self):
        # Write no APK data, dumps or logcat outside the disposable emulator.
        self.shell("uiautomator", "dump", "/data/local/tmp/hg-qa-ui.xml")
        return ET.fromstring(self.run("exec-out", "cat", "/data/local/tmp/hg-qa-ui.xml"))

    def nodes(self, regex, root=None):
        pat = re.compile(regex, re.I)
        tree = root if root is not None else self.screen()
        found = []
        for n in tree.iter("node"):
            values = [n.get(k, "") for k in ("text", "content-desc")]
            if any(pat.fullmatch(s.strip()) for s in values):
                pts = list(map(int, re.findall(r"\d+", n.get("bounds", ""))))
                if len(pts) == 4 and pts[0] < pts[2] and pts[1] < pts[3]:
                    found.append((pts, n))
        return found

    def wait(self, regex, seconds=17, bottom=False):
        until = time.monotonic() + seconds
        while time.monotonic() < until:
            seen = self.nodes(regex)
            if seen:
                return max(seen, key=lambda val: val[0][1]) if bottom else seen[0]
            time.sleep(.35)
        raise RuntimeError("Missing accessible node: " + regex)

    def tap(self, regex, *, bottom=False):
        b,_ = self.wait(regex, bottom=bottom)
        self.shell("input", "tap", str((b[0]+b[2])//2), str((b[1]+b[3])//2))

    def back(self):
        self.shell("input", "keyevent", "KEYCODE_BACK")
        time.sleep(.5)

    def swipe(self):
        _,_,w,h = self.viewport
        self.shell("input", "swipe", str(w//2), str(3*h//4), str(w//2), str(h//3), "350")

    def seek(self, regex):
        for i in range(6):
            if self.nodes(regex):
                self.tap(regex)
                return
            self.swipe()
        raise RuntimeError("Cannot scroll to " + regex)

    def start(self):
        self.shell("am", "start", "-W", "-n", LAUNCH)

    def capture(self, name):
        check("mCurrentFocus" in self.shell("dumpsys", "window", "|", "grep", "mCurrentFocus", "|", "grep", PKG),
              "Refusing screenshot outside isolated lab package")
        b = self.run("exec-out", "screencap", "-p")
        check(b.startswith(b"\x89PNG\r\n\x1a\n") and len(b) > 2048, "Missing Android screenshot")
        (self.a.out / (name+".png")).write_bytes(b)
        print("Captured", name, "png", hashlib.sha256(b).hexdigest()[:16], flush=True)

    def prepare(self):
        check(re.fullmatch(r"emulator-\d+", self.a.serial), "Only local emulator targets allowed")
        check(self.run("emu","avd","name").decode().splitlines()[0] == self.a.avd and
              re.fullmatch(r"hg-ui-[\w-]+", self.a.avd), "Not named disposable QA AVD")
        check("1" in (self.shell("getprop","ro.kernel.qemu"), self.shell("getprop","ro.boot.qemu")), "Not emulator")
        check(not self.shell("pm","list","packages",PKG), "Refusing to overwrite an installed app")
        self.run("root")
        self.run("wait-for-device")
        check(self.shell("id","-u") == "0", "Needs fresh AOSP emulator; never a production device")
        self.shell("cmd","connectivity","airplane-mode","enable")
        self.shell("svc","wifi","disable")
        self.shell("svc","data","disable")
        # No production Telegram or other network requests, including during fixture setup.
        self.run("install","-t",str(self.a.apk),timeout=120)
        out = self.shell("pm","list","packages","-U",PKG)
        m = re.fullmatch(r"package:"+re.escape(PKG)+r" uid:(\d+)",out)
        check(m is not None, "Missing or ambiguous installed lab UID")
        uid = m[1]
        for table in ("iptables","ip6tables"):
            rule = ["OUTPUT","-m","owner","--uid-owner",uid,"-j","REJECT"]
            self.shell(table,"-I",*rule)
            self.shell(table,"-C",*rule)
        self.shell("input","keyevent","KEYCODE_WAKEUP")
        self.shell("wm","dismiss-keyguard")
        size = re.findall(r"(\d+)x(\d+)", self.shell("wm","size"))[-1]
        self.viewport = 0,0,int(size[0]),int(size[1])
        self.a.out.mkdir(parents=True,exist_ok=True)
        self.start()

    def seed_local_view(self):
        # This is not authentication. Use only a newly created empty package on an offline AVD.
        self.shell("am","force-stop",PKG)
        pref = "/data/user/0/"+PKG+"/shared_prefs/"
        # No copying/reading private app data. Install just this generated mock profile into the fresh lab.
        with tempfile.TemporaryDirectory() as tmp:
            f = pathlib.Path(tmp)/"userconfing.xml"
            f.write_bytes(tl_user_fixture())
            self.run("push",str(f),"/data/local/tmp/hg-fixture.xml")
        uid = self.shell("stat","-c","%u", "/data/user/0/"+PKG)
        check(re.fullmatch(r"[1-9]\d{3,}",uid), "Invalid package UID")
        self.shell("mkdir","-p",pref)
        self.shell("cp","/data/local/tmp/hg-fixture.xml", pref+"userconfing.xml")
        self.shell("chown",uid+":"+uid,pref,pref+"userconfing.xml")
        self.shell("chmod","600",pref+"userconfing.xml")
        self.shell("restorecon","-R",pref)
        self.start()

    def run_tests(self):
        self.prepare()
        self.wait(r"100gram(?:\s*·.*)?|100gram.*plugins|start messaging")
        self.capture("onboarding")
        self.seed_local_view()
        self.wait(r"Chats(?:[, ].*)?",bottom=True)
        self.capture("tabs")
        print("PASS clean launch and actual root screen seeded from a synthetic offline user (not login)", flush=True)

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--serial",required=True)
    p.add_argument("--avd",required=True)
    p.add_argument("--apk",required=True,type=pathlib.Path)
    p.add_argument("--out",required=True,type=pathlib.Path)
    Lab(p.parse_args()).run_tests()
