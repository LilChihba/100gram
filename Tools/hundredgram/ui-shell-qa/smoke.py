#!/usr/bin/env python3
"""Offline UI check for a new, empty AOSP emulator. No service credentials or login paths."""
import argparse
import base64
import contextlib
import hashlib
import pathlib
import re
import sqlite3
import sys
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

FIXTURE_ID = 900000001
FIXTURE_USERNAME = "hundredgram_ui_fixture"
FIXTURE_TITLE = "Synthetic metadata title"
FIXTURE_ARTIST = "Synthetic metadata artist"


def constructor(name):
    # Derive constructor IDs from the pinned TL schema, rather than a stale layer.
    src = (ROOT / "TMessagesProj/src/main/java/org/telegram/tgnet/TLRPC.java").read_text()
    m = re.search(r'class ' + re.escape(name) + r' extends \w+\s*\{\s*public static final int constructor = 0x([\dA-Fa-f]+);', src)
    check(m, "Cannot identify test schema: " + name)
    return int(m[1], 16)


def tl_bytes(value):
    b = value.encode("utf-8") if isinstance(value, str) else value
    check(len(b) < 254, "Only short TL fixture fields are supported")
    v = bytes([len(b)]) + b
    return v + b"\0" * (-len(v) % 4)


def tl_user_fixture():
    # Local-only render fixture: no auth key, data center, phone, access hash or session.
    data = struct.pack("<IIIq", constructor("TL_user"), (1 << 10) | (1 << 1) | (1 << 3), 0, FIXTURE_ID)
    data += tl_bytes("UI Fixture") + tl_bytes(FIXTURE_USERNAME)
    root = ET.Element("map")
    ET.SubElement(root, "string", name="user").text = base64.b64encode(data).decode("ascii")
    ET.SubElement(root, "boolean", name="syncContacts", value="false")
    return ET.tostring(root, encoding="utf-8", xml_declaration=True)


def tl_full_fixture():
    """Only public-model metadata, no audio bytes, remote reference, auth or playable asset."""
    b = struct.pack("<IIIqII", constructor("TL_userFull"), 0, 1 << 21, FIXTURE_ID,
                    constructor("TL_peerSettings"), 1 << 15)
    b += tl_bytes("04.2022")
    b += struct.pack("<III", constructor("TL_peerNotifySettings"), 0, 0)
    # Document flags zero: neither thumbnails nor video covers. No real size, date, hash,
    # DC or file reference; cannot identify an external document. Synthetic ID is local only.
    b += struct.pack("<IIqq", constructor("TL_document"), 0, 900000002, 0)
    b += tl_bytes(b"") + struct.pack("<I", 0) + tl_bytes("audio/mpeg")
    b += struct.pack("<qIII", 0, 0, 0x1cb5c415, 1)
    b += struct.pack("<III", constructor("TL_documentAttributeAudio"), 3, 0)
    return b + tl_bytes(FIXTURE_TITLE) + tl_bytes(FIXTURE_ARTIST)


class TransportError(RuntimeError):
    """The specific disposable emulator became unreachable, not a UI assertion."""



class IsolationError(RuntimeError):
    """Do not continue with other scenarios after unverified setup/reset."""


class Lab:
    def __init__(self, a):
        self.a = a
        self.adb = ["adb", "-s", a.serial]
        self.dump_number = 0

    @staticmethod
    def transport_message(message):
        return re.search(r"device (?:[^\n]* )?(?:offline|not found)|no devices/emulators found|error: closed|transport error",
                         message, re.I) is not None

    def run(self, *args, timeout=30):
        try:
            return sp.check_output(self.adb + list(args), stderr=sp.PIPE, timeout=timeout)
        except sp.CalledProcessError as err:
            if self.transport_message((err.stderr or b"").decode(errors="replace")):
                raise TransportError("ADB directly reported loss of the isolated device") from err
            raise
        except sp.TimeoutExpired as err:
            if not self.device_reachable():
                raise TransportError("ADB timed out and isolated device is unreachable") from err
            raise

    def shell(self, *args):
        return self.run("shell", *args).decode().strip()

    def screen(self):
        # Activity replacement during cold start can momentarily have no window root.
        # Retry ONLY that response. Each attempt gets its own never-before-read path.
        for attempt in range(5):
            self.dump_number += 1
            path = "/data/local/tmp/hg-qa-ui-%d.xml" % self.dump_number
            try:
                dump = sp.run(self.adb+["shell","uiautomator","dump",path],
                              stdout=sp.PIPE, stderr=sp.STDOUT, timeout=30)
            except sp.TimeoutExpired as err:
                if not self.device_reachable():
                    raise TransportError("UIAutomator timed out and isolated device is unreachable") from err
                raise
            message = dump.stdout.decode(errors="replace").lower()
            if "null root node" in message:
                if attempt < 4:
                    time.sleep(.65*(attempt+1))
                    continue
                break
            if dump.returncode == 0 and "dumped to:" in message:
                return ET.fromstring(self.run("exec-out","cat",path))
            # Never rerun a failed hierarchy in-place. Only a positive transport
            # report permits the host to restart this specific disposable scenario.
            err = RuntimeError("Unexpected UIAutomator response, exit %s" % dump.returncode)
            if dump.returncode != 0 and self.transport_message(message):
                raise TransportError("UIAutomator lost the isolated emulator") from err
            raise err
        # Expose only booleans. Never print dumps, crash logs, identifiers or preference data.
        def probe(*args):
            return sp.run(self.adb+list(args), stdout=sp.PIPE, stderr=sp.STDOUT, timeout=12).stdout.decode(errors="replace")
        alive = bool(re.fullmatch(r"[0-9 ]+",probe("shell","pidof",PKG).strip()))
        focused = any(PKG in line for line in probe("shell","dumpsys","window","windows").splitlines()
                      if "mCurrentFocus" in line)
        crash = ("Process: "+PKG+",") in probe("logcat","-b","crash","-d","-t","120")
        raise RuntimeError("No current UI root after five fresh attempts (alive=%s, app_has_focus=%s, app_crash_recorded=%s)" %
                           (alive,focused,crash))

    def device_reachable(self):
        try:
            state = sp.run(self.adb+["get-state"], stdout=sp.PIPE, stderr=sp.PIPE, timeout=8)
            return state.returncode == 0 and state.stdout.strip() == b"device"
        except (sp.SubprocessError, OSError):
            return False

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

    def clickable_bounds(self, regex, root):
        return sorted({tuple(bounds) for bounds,n in self.nodes(regex,root)
                       if n.get("clickable")=="true" and n.get("enabled")=="true" and n.get("package")==PKG},
                      key=lambda b:(b[1],b[0]))

    def wait(self, regex, seconds=17, bottom=False, enabled=False):
        until = time.monotonic() + seconds
        while time.monotonic() < until:
            seen = self.nodes(regex)
            if enabled:
                seen = [(bounds,n) for bounds,n in seen if n.get("enabled") == "true"]
            if seen:
                return max(seen, key=lambda val: val[0][1]) if bottom else seen[0]
            self.dismiss_permission()
            time.sleep(.35)
        raise RuntimeError("Missing accessible node: " + regex)

    def dismiss_permission(self):
        for n in self.screen().iter("node"):
            if n.get("package") in ("com.android.permissioncontroller","com.google.android.permissioncontroller") and n.get("resource-id","").endswith(":id/permission_deny_button"):
                a,b,c,d = map(int,re.findall(r"\d+",n.get("bounds","")))
                self.shell("input","tap",str((a+c)//2),str((b+d)//2))
                return

    def tap(self, regex, *, bottom=False):
        b,_ = self.wait(regex, bottom=bottom, enabled=True)
        self.shell("input", "tap", str((b[0]+b[2])//2), str((b[1]+b[3])//2))

    def back(self):
        self.shell("input", "keyevent", "KEYCODE_BACK")
        time.sleep(.5)

    def swipe(self):
        _,_,w,h = self.viewport
        self.shell("input", "swipe", str(w//2), str(3*h//4), str(w//2), str(h//3), "350")

    def top(self):
        _,_,w,h = self.viewport
        for _ in range(3):
            self.shell("input", "swipe", str(w//2), str(h//3), str(w//2), str(4*h//5), "200")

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
        uid = self.uid = m[1]
        for table in ("iptables","ip6tables"):
            rule = ["OUTPUT","-m","owner","--uid-owner",uid,"-j","REJECT"]
            self.shell(table,"-I",*rule)
            self.shell(table,"-C",*rule)
        self.shell("input","keyevent","KEYCODE_WAKEUP")
        self.shell("wm","dismiss-keyguard")
        # Prevent unattended AVD suspend and long framework animations during UIAutomator.
        self.shell("svc","power","stayon","true")
        self.shell("settings","put","system","screen_off_timeout","2147483647")
        for scale in ("window_animation_scale","transition_animation_scale","animator_duration_scale"):
            self.shell("settings","put","global",scale,"0")
        size = re.findall(r"(\d+)x(\d+)", self.shell("wm","size"))[-1]
        self.viewport = 0,0,int(size[0]),int(size[1])
        self.a.out.mkdir(parents=True,exist_ok=True)
        self.prepared = True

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

    def seed_full_profile(self):
        # Wait for the app itself to create its real database, on this exclusively synthetic
        # AVD. Then mutate exactly one local TL user_settings row while it is stopped.
        # This does not read or copy any real account or connected-device database.
        self.wait(self.TAB_NAMES[0], bottom=True)
        check(getattr(self,"prepared",False) and self.run("emu","avd","name").decode().splitlines()[0] == self.a.avd,
              "Refusing metadata fixture outside the prepared disposable AVD")
        for table in ("iptables","ip6tables"):
            self.shell(table,"-C","OUTPUT","-m","owner","--uid-owner",self.uid,"-j","REJECT")
        self.shell("am", "force-stop", PKG)
        path = "/data/user/0/" + PKG + "/files/cache4.db"
        uid = self.shell("stat", "-c", "%u", path)
        check(uid == self.uid, "Synthetic cache database owner differs from lab package")
        with tempfile.TemporaryDirectory() as tmp:
            local = pathlib.Path(tmp) / "cache4.db"
            self.run("pull", path, str(local))
            has_wal = self.shell("test","-f",path+"-wal","&&","echo","yes","||","echo","no") == "yes"
            if has_wal:
                self.run("pull", path + "-wal", str(local) + "-wal")
            with contextlib.closing(sqlite3.connect(local)) as db:
                db.execute("INSERT OR REPLACE INTO user_settings(uid,info,pinned) VALUES(?,?,0)",
                           (FIXTURE_ID, tl_full_fixture()))
                db.commit()
                checkpoint = db.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchone()
                check(checkpoint is not None and checkpoint[0] == 0, "Synthetic DB checkpoint failed")
                check(db.execute("PRAGMA journal_mode=DELETE").fetchone()[0] == "delete",
                      "Synthetic DB remains in WAL mode")
            self.run("push", str(local), "/data/local/tmp/hg-qa-cache.db")
        self.shell("cp", "/data/local/tmp/hg-qa-cache.db", path)
        self.shell("chown", uid + ":" + uid, path)
        self.shell("chmod", "600", path)
        self.shell("restorecon", path)
        self.shell("rm", "-f", path + "-wal", path + "-shm", "/data/local/tmp/hg-qa-cache.db")
        self.start()

    def fixture_settings(self, language="en", custom=False):
        # App-owned testing AVD only. Replace these generated preference maps without reading
        # any pre-existing values. Never run on an authenticated installation.
        self.shell("am","force-stop",PKG)
        p = "/data/user/0/"+PKG+"/shared_prefs/"
        uid = self.shell("stat","-c","%u","/data/user/0/"+PKG)
        check(re.fullmatch(r"[1-9]\d{3,}",uid), "Invalid emulator UID")
        self.shell("mkdir","-p",p)
        self.shell("chown",uid+":"+uid,p)
        self.shell("restorecon",p)
        for file in ("mainconfig","themeconfig"):
            m = ET.Element("map")
            if file == "mainconfig":
                ET.SubElement(m,"string",name="language").text = language
                # The synthetic owner previously chose not to be asked. This does not grant
                # POST_NOTIFICATIONS (and never touches a real installation).
                ET.SubElement(m,"long",name="askNotificationsAfter",value="-2")
            elif custom:
                # A non-default built-in accent on the stock night theme.
                ET.SubElement(m,"int",name="accent_current_darkblue.attheme",value="4")
            b = ET.tostring(m,encoding="utf-8",xml_declaration=True)
            with tempfile.TemporaryDirectory() as t:
                f = pathlib.Path(t)/"fixture.xml"
                f.write_bytes(b)
                self.run("push",str(f),"/data/local/tmp/hg-pref.xml")
            path = p+file+".xml"
            self.shell("cp","/data/local/tmp/hg-pref.xml",path)
            self.shell("chown",uid+":"+uid,path)
            self.shell("chmod","600",path)
            self.shell("restorecon",path)

    def sample(self, region):
        # AOSP raw screencap: header plus RGBA/RGBX. No external screenshot decoder.
        raw = self.run("exec-out", "screencap")
        w,h,fmt = struct.unpack_from("<III",raw)
        head = len(raw)-4*w*h
        check(fmt in (1,2) and head in (12,16) and w>100 and h>100, "Unsupported framebuffer")
        x0,y0,x1,y1 = region
        points = []
        for y in range(int(h*y0),int(h*y1),max(h//95,1)):
            for x in range(int(w*x0),int(w*x1),max(w//95,1)):
                k = head + 4*(y*w+x)
                points.append(tuple(raw[k:k+3]))
        return points

    @staticmethod
    def gray_ratio(points, c, tolerance):
        return sum(max(abs(v-c) for v in pix)<=tolerance for pix in points)/max(len(points),1)

    def visit_hub(self):
        self.tap(self.TAB_NAMES[1],bottom=True)
        self.tap("100gram")
        self.wait(self.APPEARANCE)

    def verify_graphite(self, name, *, expect=True):
        time.sleep(1)
        self.capture(name)
        points = self.sample((.04,.10,.96,.87))
        graphite = self.gray_ratio(points,24,4) + self.gray_ratio(points,35,4)
        print(name, "graphite canvas/card share %.3f" % graphite, flush=True)
        check(graphite > .35 if expect else graphite < .30,
              name + (" did not use neutral graphite surfaces" if expect else " unexpectedly uses default graphite"))

    def fresh(self, *, signed=False, language="en", dark=False, custom=False, large=False):
        # Only the app installed by prepare(), on the very same isolated, disposable AVD.
        check(getattr(self,"prepared",False) and self.run("emu","avd","name").decode().splitlines()[0] == self.a.avd,
              "Refusing scenario reset outside the freshly prepared emulator")
        info = self.shell("pm","list","packages","-U",PKG)
        check(info == "package:"+PKG+" uid:"+self.uid, "Refusing reset: lab UID changed")
        self.shell("am","force-stop",PKG)
        check(self.shell("pm","clear","--user","0",PKG)=="Success", "Cannot reset isolated render fixture")
        for table in ("iptables","ip6tables"):
            self.shell(table,"-C","OUTPUT","-m","owner","--uid-owner",self.uid,"-j","REJECT")
        self.shell("cmd","uimode","night","yes" if dark else "no")
        self.shell("settings","put","system","font_scale","1.5" if large else "1.0")
        if signed or language != "en" or custom:
            self.fixture_settings(language,custom)
        if signed:
            self.seed_local_view()
        else:
            self.start()

    def light(self):
        self.wait(self.TAB_NAMES[0],bottom=True)
        time.sleep(1)
        self.capture("chats-light")
        check(self.gray_ratio(self.sample((.04,.24,.25,.68)),24,7)<.2, "Light Chats canvas unexpectedly graphite")
        self.tap(self.TAB_NAMES[2],bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        self.verify_graphite("profile-light",expect=False)
        self.tap(self.TAB_NAMES[1],bottom=True)
        self.wait("100gram")
        self.verify_graphite("settings-light",expect=False)
        self.tap("100gram")
        self.wait(self.APPEARANCE)
        self.verify_graphite("hub-light",expect=False)
        self.seek(self.PLUGINS)
        self.plugin_switch(True)
        self.verify_graphite("plugins-light",expect=False)

    def dark(self):
        self.wait(self.TAB_NAMES[0],bottom=True)
        time.sleep(2)
        self.capture("chats-dark")
        check(self.gray_ratio(self.sample((.04,.24,.25,.68)),24,6)>.45, "Default dark Chats canvas is not near #181818")
        check(self.gray_ratio(self.sample((.04,.045,.95,.092)),24,7)>.24, "Default dark header mismatches graphite")
        rect,_ = self.wait(self.TAB_NAMES[1],bottom=True)
        vw,vh = self.viewport[2:]
        pill = self.sample((rect[0]/vw,rect[1]/vh,rect[2]/vw,rect[3]/vh))
        check(self.gray_ratio(pill,35,8)>.16, "Bottom pill did not retain the raised graphite surface")
        self.tap(self.TAB_NAMES[2],bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        self.verify_graphite("profile-dark")
        self.tap(self.TAB_NAMES[1],bottom=True)
        self.wait("100gram")
        self.verify_graphite("settings-dark")
        self.tap("100gram")
        self.wait(self.APPEARANCE)
        self.verify_graphite("hub-dark")
        self.seek(self.PLUGINS)
        self.plugin_switch(True)
        self.verify_graphite("plugins-dark")

    def custom(self):
        self.wait(self.TAB_NAMES[0],bottom=True)
        time.sleep(1)
        self.capture("chats-custom")
        check(self.gray_ratio(self.sample((.04,.24,.25,.68)),24,5)<.5, "Explicit accent is being replaced by default graphite")
        self.tap(self.TAB_NAMES[2],bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        self.verify_graphite("profile-custom",expect=False)
        self.tap(self.TAB_NAMES[1],bottom=True)
        self.wait("100gram")
        self.verify_graphite("settings-custom",expect=False)
        self.tap("100gram")
        self.wait(self.APPEARANCE)
        self.verify_graphite("hub-custom",expect=False)
        self.seek(self.PLUGINS)
        self.plugin_switch(True)
        self.verify_graphite("plugins-custom",expect=False)

    def russian(self):
        self.wait(r"Чаты",bottom=True)
        self.wait(r"Настройки",bottom=True)
        self.wait(r"Профиль",bottom=True)
        self.visit_hub()
        self.wait("Плагины")
        self.wait("Внешний вид")
        self.capture("hub-large")
        self.hub(deep=True)

    def arabic(self):
        chats = self.wait(self.TAB_NAMES[0],bottom=True)[0]
        settings = self.wait(self.TAB_NAMES[1],bottom=True)[0]
        profile = self.wait(self.TAB_NAMES[2],bottom=True)[0]
        check(chats[0] > settings[0] > profile[0], "RTL tabs failed to mirror their order")
        self.visit_hub()
        self.capture("hub-rtl")
        backs = [n for n in self.screen().iter("node") if n.get("class")=="android.widget.ImageButton"
                 and n.get("clickable")=="true" and n.get("content-desc")]
        check(any(int(re.findall(r"\d+",b.get("bounds",""))[0]) > self.viewport[2]//2 for b in backs),
              "RTL navigation prefix/back button did not mirror")

    ENGINE = r"Enable plugin system|Включить систему плагинов"
    FILE = r"Choose a file|Выбрать файл"
    TAB_NAMES = (r"Chats|Чаты",r"Settings|Настройки",r"Profile|Профиль")
    PLUGINS = r"Plugins|Плагины"
    APPEARANCE = r"Appearance|Внешний вид"
    FORBIDDEN = (r"(?s).*(?:ghost mode|режим призрака|\bspy\b|шпион|\bfilters\b|фильтры|"
                 r"\bcustomization\b|кастомизация|github|https?://|telegram channel|телеграм-канал).*")
    FEED = r"Feed|Лента|No feed plugin|Нет плагина ленты"
    def plugin_switch(self, checked):
        _,row = self.wait(self.ENGINE)
        check(row.get("class") == "android.widget.Switch" and row.get("checkable") == "true"
              and row.get("checked") == str(checked).lower(), "Engine switch semantics/state")

    def plugin_flow(self):
        self.seek(r"Plugins|Плагины")
        self.plugin_switch(True)
        self.capture("plugins")
        self.tap(self.ENGINE)
        self.plugin_switch(False)
        check(not self.nodes(self.FILE), "Paused screen still shows import action without disclosure")
        self.tap(r"About plugins|О плагинах")
        self.tap(r"Manage plugins|Управление плагинами")
        self.plugin_switch(False)
        self.tap(r"From GitHub link|По ссылке GitHub")
        self.wait(r"Public GitHub file|Публичный файл на GitHub")
        self.tap(r"Cancel|Отмена")
        self.tap(self.ENGINE)
        self.plugin_switch(True)
        # Import using the real Android system file picker, with a known local fixture.
        self.run("push", str(ROOT/"examples/welcome.100gram"), "/sdcard/Download/qa-welcome.100gram")
        self.tap(self.FILE)
        if not self.nodes(r"qa-welcome(?:\.100gram)?"):
            self.tap(r"Show roots|Show navigation drawer|Open navigation drawer|Открыть меню|Показать корневые папки")
            self.tap(r"Downloads|Загрузки")
        self.tap(r"qa-welcome(?:\.100gram)?")
        self.wait(r"Review installation|Проверка перед установкой")
        self.tap(r"Install disabled|Установить выключенным")
        self.seek(r"Enable|Включить")
        # Mutation and repaint run asynchronously. A disabled or stale Details button
        # does not prove a dialog opened. Await persisted state and dismiss *the dialog*.
        self.wait(r"Disable|Выключить",enabled=True)
        print("PASS SAF fixture installed and explicitly enabled",flush=True)
        self.seek(r"Plugin details|О плагине")
        self.wait(r"(?s).*org\.hundredgram\.welcome.*")
        self.tap(r"OK|ОК")
        self.wait(r"Disable|Выключить",enabled=True)
        print("PASS installed fixture metadata dialog opened and closed",flush=True)
        self.top()
        self.tap(self.ENGINE)
        self.plugin_switch(False)
        self.back()
        self.wait(self.APPEARANCE)
        self.seek(r"Plugins|Плагины")
        self.plugin_switch(False)
        self.tap(self.ENGINE)
        self.plugin_switch(True)
        self.seek(r"Disable|Выключить")  # Still enabled after global pause; restore it to disabled.
        self.back()
        self.wait(self.APPEARANCE)
        print("PASS master switch accessibility, persisted global pause, URL review dialog, SAF file import, explicit item enable, round trip")

    def hub(self, deep=False):
        self.wait(self.APPEARANCE)
        version = re.search(r"(?m)^\s*versionName=(.+?)\s*$", self.shell("dumpsys","package",PKG))
        check(version, "Package manager did not report a real version")
        self.wait(r"(?:Version|Версия) "+re.escape(version[1]))
        tree = self.screen()
        # A noncompressed UIAutomator tree may include a non-actionable
        # child TextView as well as the actual clickable row container.
        plugins = self.clickable_bounds(self.PLUGINS,tree)
        appearance = self.clickable_bounds(self.APPEARANCE,tree)
        check(len(plugins)==1 and len(appearance)==1 and plugins[0][1] < appearance[0][1],
              "Hub must have exactly the Plugins and Appearance actionable rows in order")
        actionable = self.clickable_bounds(r"(?s).+",tree)
        check(not [r for r in actionable if r[1] >= plugins[0][1] and r not in plugins+appearance],
              "Unexpected additional actionable hub row")
        check(not self.nodes(self.FORBIDDEN,tree), "Legacy hub links/categories are still exposed")
        if deep:
            # Search the small hub for any legacy section hidden below the fold.
            self.swipe()
            check(not self.nodes(self.FORBIDDEN), "Legacy hub content remains below the fold")
            self.seek(self.APPEARANCE)
            limit = time.monotonic() + 17
            while time.monotonic() < limit:
                current = self.screen()
                if self.nodes(self.APPEARANCE,current) and not self.nodes(self.PLUGINS,current):
                    break
                time.sleep(.4)
            self.capture("appearance")
            tree = self.screen()
            check(not self.nodes(self.PLUGINS,tree), "Appearance did not open a separate page")
            for n in tree.iter("node"):
                check(n.get("checkable") != "true" and n.get("class") not in
                      ("android.widget.Switch","android.widget.SeekBar","android.widget.ToggleButton"),
                      "Appearance unexpectedly offers settings not implemented in this build")
            self.back()
            self.wait(self.PLUGINS)
            self.wait(self.APPEARANCE)

    def nav(self):
        labels = self.TAB_NAMES
        self.wait(labels[0],bottom=True)
        rects = []
        tree = self.screen()
        for label in labels:
            shown = self.nodes(label, tree)
            check(shown, "Missing accessible tab " + label)
            rect = max(shown, key=lambda val: val[0][1])[0]
            check(rect[1] > self.viewport[3] * .6 and rect[3] < self.viewport[3], "Tab hidden by system bar or not in bottom pill")
            rects.append(rect)
        centers = [(r[0]+r[2])//2 for r in rects]
        check(centers == sorted(centers) and len(set(centers)) == 3, "Incorrect visible bottom tab order")
        check(not self.nodes(self.FEED,tree), "Removed Feed tab is still exposed")
        self.capture("tabs")
        self.tap(labels[2], bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        _,selected = self.wait(labels[2],bottom=True)
        check(selected.get("selected")=="true", "The selected Profile tab was not exposed to accessibility")
        self.tap(labels[1], bottom=True)
        self.tap("100gram")
        self.hub(deep=True)
        self.capture("hub")
        self.back()
        self.wait(r"100gram")
        self.tap(labels[0], bottom=True)
        print("PASS three accessibility-labelled tabs, expected order/bounds, no Feed, synthetic profile, Settings and Android Back")

    def no_prelogin_entry(self):
        tree = self.screen()
        parents = {child:parent for parent in tree.iter() for child in parent}
        for _,n in self.nodes(r"(?s).*(?:100gram|plugin(?:s| manager)?|плагин(?:ы|ов)?).*",tree):
            while n is not None:
                check(n.get("clickable") != "true", "Signed-out screen exposes a 100gram/plugin action")
                n = parents.get(n)

    def onboarding(self):
        self.wait(r"Start messaging|Начать общение")
        self.no_prelogin_entry()
        self.capture("onboarding")
        self.tap(r"Start messaging|Начать общение")
        self.wait(r"Your phone(?: number)?|Phone number|Ваш номер телефона|Номер телефона")
        self.no_prelogin_entry()
        self.capture("phone")
        # No phone digits, submission, QR scanning, authentication or signup.
        print("PASS no mod/plugin controls on real onboarding and phone-number entry")

    def plugins(self):
        self.visit_hub()
        self.plugin_flow()

    CALENDAR = r"Registration date|Дата регистрации"
    COPY_ID = r"(?s).*(?:Copy Telegram ID:|Скопировать Telegram ID:)\s*"+str(FIXTURE_ID)

    def profile(self, metadata=False):
        self.tap(self.TAB_NAMES[2],bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        self.wait(r"(?s).*\b"+re.escape(FIXTURE_USERNAME)+r"\b.*")
        rect,node = self.wait(self.COPY_ID,enabled=True)
        check(node.get("clickable")=="true", "Numeric Telegram ID has no accessible copy action")
        self.tap(self.COPY_ID)
        self.wait(self.CALENDAR,enabled=True)
        if metadata:
            # One accessible metadata banner, not a second playback action or fake album.
            music = r"(?s).*"+re.escape(FIXTURE_TITLE)+r".*"+re.escape(FIXTURE_ARTIST)+r".*"
            self.wait(music)
            check(len(self.nodes(music))==1, "Duplicate synthetic profile music banners")
            self.capture("profile-music")
        else:
            check(not self.nodes(r"(?s).*(?:Profile music|Synthetic metadata title|Музыка в профиле).*"),
                  "Empty profile has phantom saved music metadata")
            self.capture("profile-empty")
        self.tap(self.CALENDAR)
        if metadata:
            self.wait(r"(?s).*(?:Apr(?:il)?|апрел).*2022.*")
        else:
            self.wait(r"Registration date unavailable|Дата регистрации недоступна")
        self.capture("profile-date" if metadata else "profile-date-unavailable")
        self.tap(r"OK|ОК")
        self.wait(self.CALENDAR)

    def profile_metadata(self):
        self.seed_full_profile()
        self.profile(metadata=True)

    def isolated_setup(self, setup, **kwargs):
        try:
            setup(**kwargs)
        except TransportError:
            raise
        except (RuntimeError, ET.ParseError, sp.SubprocessError) as err:
            raise IsolationError(str(err)) from err

    def run_tests(self):
        self.isolated_setup(self.prepare)  # Hard precondition: never continue after missing egress isolation.
        stages = (
            ("entry",{},self.onboarding), ("manager",dict(signed=True),self.plugins),
            ("navigation",dict(signed=True),self.nav), ("light",dict(signed=True),self.light),
            ("dark",dict(signed=True,dark=True),self.dark),
            ("accent",dict(signed=True,dark=True,custom=True),self.custom),
            ("large-ru",dict(signed=True,language="ru",large=True),self.russian),
            ("rtl-ar",dict(signed=True,language="ar"),self.arabic),
            ("profile-empty",dict(signed=True),self.profile),
            ("profile-metadata",dict(signed=True,dark=True),self.profile_metadata),
        )
        chosen = getattr(self.a, "stage", None)
        failures = []
        for label,options,exercise in stages:
            if chosen and label != chosen:
                continue
            self.isolated_setup(self.fresh, **options)  # Reset/isolation failure is fatal.
            try:
                exercise()
                print("PASS isolated scenario:",label,flush=True)
            except TransportError:
                raise
            except (RuntimeError, ET.ParseError, sp.SubprocessError) as err:
                failures.append(label)
                print("FAIL isolated scenario:",label,type(err).__name__,str(err),flush=True)
                # Capture only inside this app on the synthetic AVD (e.g. skip an open system picker).
                try:
                    self.capture("diagnostic-"+label)
                except (RuntimeError, sp.SubprocessError):
                    pass
        check(not failures,"Failed isolated UI scenarios: "+", ".join(failures))

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--serial",required=True)
    p.add_argument("--avd",required=True)
    p.add_argument("--apk",required=True,type=pathlib.Path)
    p.add_argument("--out",required=True,type=pathlib.Path)
    p.add_argument("--stage",choices=("entry","manager","navigation","light","dark","accent","large-ru","rtl-ar","profile-empty","profile-metadata"))
    lab = Lab(p.parse_args())
    try:
        lab.run_tests()
    except TransportError as err:
        print("EMULATOR_TRANSPORT_LOST:", err, file=sys.stderr)
        sys.exit(86)
    except IsolationError as err:
        print("FATAL_ISOLATION_SETUP:", err, file=sys.stderr)
        sys.exit(90)
