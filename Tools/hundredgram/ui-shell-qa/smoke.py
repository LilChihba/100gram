#!/usr/bin/env python3
"""Offline UI check for a new, empty AOSP emulator. No service credentials or login paths."""
import argparse
import base64
import contextlib
import hashlib
import pathlib
import re
import sqlite3
import statistics
import sys
import struct
import subprocess as sp
import tempfile
import time
import urllib.parse
import zlib
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[3]
PKG = "org.lilchihba.hundredgram.web"
PROBE_PKG = "org.lilchihba.hundredgram.qa.probe"
PROBE_NAME = PROBE_PKG + "/.UiProbe"
LAUNCH = PKG + "/org.telegram.ui.LaunchActivity"

def check(ok, msg):
    if not ok:
        raise RuntimeError(msg)

FIXTURE_ID = 900000001  # falls in a gap of the anonymized date estimator
ESTIMATE_FIXTURE_ID = 3000000  # public aggregate-band boundary, not a source account
PEER_FIXTURE_ID = 900000003  # synthetic local peer only
PEER_FIXTURE_NAME = "UI Peer Fixture"
PEER_FIXTURE_USERNAME = "hundredgram_ui_peer"
PEER_COLOR_ID = 42
FIXTURE_USERNAME = "hundredgram_ui_fixture"
FIXTURE_TITLE = "Synthetic metadata title"
FIXTURE_ARTIST = "Synthetic metadata artist"
FIXTURE_PHONE = "12025550100"  # fictional NANP 555-0100, profile metadata only
ART_CYAN = (0, 210, 230)
ART_ORANGE = (255, 115, 0)


def constructor(name, relative="TMessagesProj/src/main/java/org/telegram/tgnet/TLRPC.java"):
    # Derive constructor IDs from the pinned TL schema, rather than a stale layer.
    src = (ROOT / relative).read_text()
    m = re.search(r'class ' + re.escape(name) + r' extends \w+\s*\{\s*public static final int constructor = 0x([\dA-Fa-f]+);', src)
    check(m, "Cannot identify test schema: " + name)
    return int(m[1], 16)


def tl_bytes(value):
    b = value.encode("utf-8") if isinstance(value, str) else value
    check(len(b) < 254, "Only short TL fixture fields are supported")
    v = bytes([len(b)]) + b
    return v + b"\0" * (-len(v) % 4)


def tl_user_fixture(full=False,user_id=FIXTURE_ID):
    # Local-only render fixture: no auth key, data center, access hash or session.
    # Only the rich-profile scenario adds a reserved fictional phone as metadata.
    flags = (1 << 10) | (1 << 1) | (1 << 3) | ((1 << 4) if full else 0)
    data = struct.pack("<IIIq", constructor("TL_user"), flags, 0, user_id)
    data += tl_bytes("UI Fixture") + tl_bytes(FIXTURE_USERNAME)
    if full:
        data += tl_bytes(FIXTURE_PHONE)
    root = ET.Element("map")
    ET.SubElement(root, "string", name="user").text = base64.b64encode(data).decode("ascii")
    ET.SubElement(root, "boolean", name="syncContacts", value="false")
    return ET.tostring(root, encoding="utf-8", xml_declaration=True)


def tl_full_fixture(rich=False):
    """Only public-model metadata, no audio bytes, remote reference, auth or playable asset."""
    b = struct.pack("<IIIqII", constructor("TL_userFull"), 0, (1 << 21) | ((1 << 5) if rich else 0), FIXTURE_ID,
                    constructor("TL_peerSettings"), 1 << 15)
    b += tl_bytes("04.2022")
    b += struct.pack("<III", constructor("TL_peerNotifySettings"), 0, 0)
    if rich:
        b += struct.pack("<IIIII", constructor("TL_birthday","TMessagesProj/src/main/java/org/telegram/tgnet/tl/TL_account.java"),
                         1, 17, 7, 1994)
    # Document flags zero: neither thumbnails nor video covers. No real size, date, hash,
    # DC or file reference; cannot identify an external document. Synthetic ID is local only.
    b += struct.pack("<IIqq", constructor("TL_document"), 0, 900000002, 0)
    b += tl_bytes(b"") + struct.pack("<I", 0) + tl_bytes("audio/mpeg")
    b += struct.pack("<qIII", 0, 0, 0x1cb5c415, 1)
    b += struct.pack("<III", constructor("TL_documentAttributeAudio"), 3, 0)
    return b + tl_bytes(FIXTURE_TITLE) + tl_bytes(FIXTURE_ARTIST)


def tl_peer_fixture():
    # A synthetic ordinary contact, not own user/bot/channel. It carries no phone,
    # session, access hash, account auth or remote media. Profile accent is a local
    # native metadata value.
    flags = (1 << 1) | (1 << 3) | (1 << 11) | (1 << 12)
    return (struct.pack("<IIIq",constructor("TL_user"),flags,1<<9,PEER_FIXTURE_ID)
            + tl_bytes(PEER_FIXTURE_NAME) + tl_bytes(PEER_FIXTURE_USERNAME)
            + struct.pack("<III",constructor("TL_peerColor"),1,PEER_COLOR_ID))


def tl_peer_full_fixture():
    return (struct.pack("<IIIqII",constructor("TL_userFull"),0,0,PEER_FIXTURE_ID,
                        constructor("TL_peerSettings"),1<<15)
            + tl_bytes("03.2017") + struct.pack("<III",constructor("TL_peerNotifySettings"),0,0))


def peer_colors_fixture():
    # Native MessagesController.PeerColor string format, two decorative colors,
    # no background image or Telegram-supplied data.
    signed=lambda argb: argb-(1<<32) if argb & (1<<31) else argb
    return "#%d{%d,%d}" % (PEER_COLOR_ID,signed(0xff975cc8),signed(0xff335b94))


def artwork_png():
    """Neutral synthetic image (not album art from any work). PNG bytes, no external dependencies."""
    def chunk(kind,data):
        return struct.pack(">I",len(data)) + kind + data + struct.pack(">I",zlib.crc32(kind+data)&0xffffffff)
    size=64
    pixels=b"".join(b"\0" + bytes(ART_CYAN if y < size//2 else ART_ORANGE)*size for y in range(size))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR",struct.pack(">IIBBBBB",size,size,8,2,0,0,0)) +
            chunk(b"IDAT",zlib.compress(pixels)) + chunk(b"IEND",b""))


def artwork_cache_names():
    # Match the existing native MessageObject artwork cache key; never open a URL.
    term=urllib.parse.quote_plus(FIXTURE_ARTIST+" - "+FIXTURE_TITLE)
    value="athumb://itunes.apple.com/search?term="+term+"&entity=song&limit=4"
    return tuple(hashlib.md5((value+suffix).encode()).hexdigest()+".jpg" for suffix in ("","&s=1"))


class TransportError(RuntimeError):
    """The specific disposable emulator became unreachable, not a UI assertion."""


class HierarchyTimeout(RuntimeError):
    """UIAutomator timed out while ADB still appeared reachable; host must confirm fault."""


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
                # The last get-state may briefly say device before QEMU crashes.
                # Do not retry or take a diagnostic on this possibly dying AVD.
                raise HierarchyTimeout("UIAutomator dump timed out after 30s; ADB immediately appeared reachable") from err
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
        # Dispatch only. The scenario independently waits for its real foreground UI.
        self.shell("am", "start", "-n", LAUNCH)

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

    def seed_local_view(self, full=False, user_id=FIXTURE_ID, launch=True):
        # This is not authentication. Use only a newly created empty package on an offline AVD.
        check(getattr(self,"prepared",False) and self.run("emu","avd","name").decode().splitlines()[0] == self.a.avd,
              "Refusing user fixture outside the prepared disposable AVD")
        check(self.shell("pm","list","packages","-U",PKG) == "package:"+PKG+" uid:"+self.uid,
              "Refusing user fixture: package UID changed")
        for table in ("iptables","ip6tables"):
            self.shell(table,"-C","OUTPUT","-m","owner","--uid-owner",self.uid,"-j","REJECT")
        self.shell("am","force-stop",PKG)
        pref = "/data/user/0/"+PKG+"/shared_prefs/"
        # No copying/reading private app data. Install just this generated mock profile into the fresh lab.
        with tempfile.TemporaryDirectory() as tmp:
            f = pathlib.Path(tmp)/"userconfing.xml"
            f.write_bytes(tl_user_fixture(full,user_id))
            self.run("push",str(f),"/data/local/tmp/hg-fixture.xml")
        uid = self.shell("stat","-c","%u", "/data/user/0/"+PKG)
        check(uid==self.uid, "Synthetic preference owner differs from lab package")
        self.shell("mkdir","-p",pref)
        # SharedPreferences would recover an older generated backup over the newly
        # seeded fixture. Only the exact synthetic file is replaced on this AVD.
        self.shell("rm","-f",pref+"userconfing.xml.bak")
        self.shell("cp","/data/local/tmp/hg-fixture.xml", pref+"userconfing.xml")
        self.shell("chown",uid+":"+uid,pref,pref+"userconfing.xml")
        self.shell("chmod","600",pref+"userconfing.xml")
        self.shell("restorecon","-R",pref)
        self.shell("rm","-f","/data/local/tmp/hg-fixture.xml")
        if launch:
            self.start()

    def patch_fixture_db(self, write_rows):
        # Wait for the app itself to create its real database, on this exclusively synthetic
        # AVD. Mutate only generated rows while it is stopped.
        # This does not read or copy any real account or connected-device database.
        # A stock signed-out launch creates MessagesStorage from ApplicationLoader.
        # Seed the generated local user only once, AFTER patching that fresh cache.
        # Earlier neutral runs lost their synthetic local shell on a second launch.
        self.wait(r"Start messaging|Начать общение" if getattr(self,"bootstrap_cache",False)
                  else self.TAB_NAMES[self.CHATS], bottom=not getattr(self,"bootstrap_cache",False))
        check(getattr(self,"prepared",False) and self.run("emu","avd","name").decode().splitlines()[0] == self.a.avd,
              "Refusing metadata fixture outside the prepared disposable AVD")
        check(self.shell("pm","list","packages","-U",PKG) == "package:"+PKG+" uid:"+self.uid,
              "Refusing metadata fixture: package UID changed")
        for table in ("iptables","ip6tables"):
            self.shell(table,"-C","OUTPUT","-m","owner","--uid-owner",self.uid,"-j","REJECT")
        path = "/data/user/0/" + PKG + "/files/cache4.db"
        if getattr(self,"bootstrap_cache",False):
            # Initialization is asynchronous; wait only for this known disposable app cache.
            deadline=time.monotonic()+15
            while self.shell("test","-s",path,"&&","echo","ready","||","echo","pending")!="ready":
                check(time.monotonic()<deadline,"Signed-out bootstrap did not create its native cache")
                time.sleep(.5)
            time.sleep(1)
        self.shell("am", "force-stop", PKG)
        uid = self.shell("stat", "-c", "%u", path)
        check(uid == self.uid, "Synthetic cache database owner differs from lab package")
        with tempfile.TemporaryDirectory() as tmp:
            local = pathlib.Path(tmp) / "cache4.db"
            self.run("pull", path, str(local))
            has_wal = self.shell("test","-f",path+"-wal","&&","echo","yes","||","echo","no") == "yes"
            if has_wal:
                self.run("pull", path + "-wal", str(local) + "-wal")
            with contextlib.closing(sqlite3.connect(local)) as db:
                write_rows(db)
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

    def seed_full_profile(self):
        def write_rows(db):
            db.execute("INSERT OR REPLACE INTO user_settings(uid,info,pinned) VALUES(?,?,0)",
                       (FIXTURE_ID, tl_full_fixture(rich=True)))
        self.patch_fixture_db(write_rows)
        # Populate only the generated native artwork cache keys. No network request,
        # media file, external fetch or real cover artwork.
        cache = "/data/user/0/"+PKG+"/cache/"
        external = "/sdcard/Android/data/"+PKG+"/cache/"
        check(self.shell("stat","-c","%u",cache) == self.uid, "Synthetic artwork cache owner differs")
        # AndroidUtilities.getCacheDir prefers own external cache when mounted and writable.
        # Seed both exact package-specific paths if present; never scan shared storage.
        external_exists=self.shell("test","-d",external,"&&","echo","yes","||","echo","no")=="yes"
        with tempfile.TemporaryDirectory() as tmp:
            cover = pathlib.Path(tmp)/"synthetic.png"
            cover.write_bytes(artwork_png())
            self.run("push",str(cover),"/data/local/tmp/hg-qa-cover.png")
        for basename in artwork_cache_names():
            target=cache+basename
            self.shell("cp","/data/local/tmp/hg-qa-cover.png",target)
            self.shell("chown",self.uid+":"+self.uid,target)
            self.shell("chmod","600",target)
            self.shell("restorecon",target)
            if external_exists:
                self.shell("cp","/data/local/tmp/hg-qa-cover.png",external+basename)
        self.shell("rm","-f","/data/local/tmp/hg-qa-cover.png")
        # First and only synthetic signed-in-style launch for the new bootstrap route.
        # No auth/session bytes; preserve the injected cache and recheck UID and egress.
        self.seed_local_view(full=True,user_id=FIXTURE_ID)

    def seed_peer_profile(self):
        # Native contacts cache contains exactly one additional synthetic peer.
        # No Android contact permission, sign-in or account addition.
        def write_rows(db):
            db.execute("INSERT OR REPLACE INTO users(uid,name,status,data) VALUES(?,?,0,?)",
                       (PEER_FIXTURE_ID, PEER_FIXTURE_NAME.lower()+";;;"+PEER_FIXTURE_USERNAME, tl_peer_fixture()))
            db.execute("INSERT OR REPLACE INTO contacts(uid,mutual) VALUES(?,1)",(PEER_FIXTURE_ID,))
            db.execute("INSERT OR REPLACE INTO user_settings(uid,info,pinned) VALUES(?,?,0)",
                       (PEER_FIXTURE_ID,tl_peer_full_fixture()))
        self.patch_fixture_db(write_rows)
        self.fixture_settings(language=getattr(self,"fixture_language","en"),peer=True)
        self.seed_local_view()

    def fixture_settings(self, language="en", custom=False, peer=False):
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
                if peer:
                    ET.SubElement(m,"string",name="profilePeerColors").text=peer_colors_fixture()
            elif custom:
                # A non-default built-in accent on the stock night theme.
                ET.SubElement(m,"int",name="accent_current_darkblue.attheme",value="4")
            b = ET.tostring(m,encoding="utf-8",xml_declaration=True)
            with tempfile.TemporaryDirectory() as t:
                f = pathlib.Path(t)/"fixture.xml"
                f.write_bytes(b)
                self.run("push",str(f),"/data/local/tmp/hg-pref.xml")
            path = p+file+".xml"
            self.shell("rm","-f",path+".bak")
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

    def visit_contacts(self):
        self.tap(self.TAB_NAMES[self.CONTACTS],bottom=True)
        self.wait(r"Search contacts|Search people by username|Поиск контактов|Поиск людей по имени пользователя")

    def wait_mod_entry(self):
        self.wait(self.MOD_ENTRY)
        check(not self.nodes(r"Interface and plugins|Интерфейс и плагины"),
              "Settings 100Gram row still exposes the removed description")

    def visit_hub(self):
        self.tap(self.TAB_NAMES[self.SETTINGS],bottom=True)
        self.wait_mod_entry()
        self.tap(self.MOD_ENTRY)
        self.wait(self.APPEARANCE)

    def verify_graphite(self, name, *, expect=True):
        time.sleep(1)
        self.capture(name)
        points = self.sample((.04,.10,.96,.87))
        surface = self.gray_ratio(points,24,4)
        cards = self.gray_ratio(points,35,4)
        graphite = surface + cards
        header = self.gray_ratio(self.sample((.04,.028,.96,.076)),24,6)
        print(name, "#181818 surface share %.3f; #232323 card share %.3f; header %.3f" %
              (surface,cards,header), flush=True)
        check((graphite > .35 and surface > .04 and header > .15) if expect else graphite < .30,
              name + (" did not use neutral graphite surfaces/header" if expect else " unexpectedly uses default graphite"))

    def exact_app_focus(self):
        # Only a boolean from the isolated emulator; never print any window records.
        return any(re.search(r"\b"+re.escape(PKG)+r"/",line) for line in
                   self.shell("dumpsys","window").splitlines() if "mCurrentFocus=" in line)

    def search_observation(self,search):
        state={"app_focus":self.exact_app_focus(),"root_tabs":False,
               "search_active":False,"close_icon":False,"ime":False}
        if not state["app_focus"]:
            return state
        tree=self.screen()
        roots=[]
        for label in self.TAB_NAMES:
            candidates=[(b,n) for b,n in self.nodes(label,tree)
                        if b[1]>self.viewport[3]*.62 and n.get("clickable")=="true" and n.get("package")==PKG]
            roots.append(candidates)
        state["root_tabs"]=all(roots) and any(n.get("selected")=="true" for b,n in roots[self.CHATS])
        # Keyboard visibility from native IME state, not the mere existence of a configured keyboard.
        input_state=self.shell("dumpsys","input_method")
        shown=re.findall(r"\bmInputShown=(true|false)\b",input_state,re.I)
        if shown:
            state["ime"]=shown[-1].lower()=="true"
        else:
            state["ime"]=any("inputmethod" in n.get("package","").lower() for n in tree.iter("node"))
        fields=self.nodes(search,tree)
        if fields:
            field=max(fields,key=lambda p:(p[0][3]-p[0][1])*(p[0][2]-p[0][0]))
            rect,edit=field
            focused=any(n.get("focused")=="true" and "EditText" in n.get("class","") for _,n in fields)
            # FragmentSearchField's native clickable close ImageView has no label.
            # It is GONE in idle root. Only examine this search bar's right end.
            center_y=(rect[1]+rect[3])/2
            for n in tree.iter("node"):
                if n.get("package")!=PKG or n.get("class")!="android.widget.ImageView" or n.get("clickable")!="true":
                    continue
                q=list(map(int,re.findall(r"\d+",n.get("bounds",""))))
                if len(q)==4 and q[0]<q[2] and q[1]<q[3] and (q[0]+q[2])/2>self.viewport[2]*.75 and abs((q[1]+q[3])/2-center_y)<max(16,(rect[3]-rect[1])*.55):
                    state["close_icon"]=True
                    break
            state["search_active"]=not state["root_tabs"] and (focused or state["close_icon"] or state["ime"])
        return state

    @staticmethod
    def returned_root(state):
        return state["app_focus"] and state["root_tabs"] and not state["ime"] and not state["close_icon"]

    def wait_search_settle(self,search,*,keyboard_consumption_can_need_second_back):
        # Wait between Back presses, never drive a transitional/missing root by spamming Back.
        until=time.monotonic()+10
        stable_search=0
        while time.monotonic()<until:
            state=self.search_observation(search)
            if not state["app_focus"]:
                print("Search Back focus lost",state,flush=True)
                raise RuntimeError("Search Back left the isolated app; refusing another Back")
            if self.returned_root(state):
                return state
            if (keyboard_consumption_can_need_second_back and not state["ime"]
                    and state["search_active"] and not state["root_tabs"]):
                stable_search+=1
                if stable_search>=2:
                    return state
            else:
                stable_search=0
            time.sleep(.65)
        print("Search Back settle timeout state",state,flush=True)
        raise RuntimeError("Back did not restore root Chats after embedded search within settle deadline")

    def restore_root_after_search(self,name,search):
        before=self.search_observation(search)
        print(name,"before Back",before,flush=True)
        check(before["app_focus"] and before["search_active"] and not before["root_tabs"],
              "No verified focused native search before Back")
        check(self.exact_app_focus(),"Search lost app foreground before Back")
        self.back()
        after=self.wait_search_settle(search,keyboard_consumption_can_need_second_back=before["ime"])
        print(name,"after first Back settled",after,flush=True)
        if not self.returned_root(after):
            # One additional Back is allowed ONLY if the first consumed the actual
            # keyboard, and native search remains visibly active. No third Back.
            fresh=self.search_observation(search)
            if not fresh["app_focus"]:
                print("Search Back focus lost before possible second press",fresh,flush=True)
                raise RuntimeError("Search Back left the isolated app; refusing another Back")
            if self.returned_root(fresh):
                after=fresh
            else:
                check(before["ime"] and not fresh["ime"] and fresh["search_active"] and not fresh["root_tabs"],
                      "Refusing ambiguous additional Back")
                check(self.exact_app_focus(),"Search lost app foreground before second Back")
                self.back()
                after=self.wait_search_settle(search,keyboard_consumption_can_need_second_back=False)
                print(name,"after second Back settled",after,flush=True)
        check(self.returned_root(after),"Back did not restore exact focused root Chats")
        check(self.exact_app_focus(),"App lost foreground before post-Back screenshot")
        self.capture(name+"-after-back")
        print("PASS search Back restored exact root Chats, selected tab and hidden IME",flush=True)

    def verify_root_search(self,name,*,expect):
        # Native embedded root search, no text entered and no real query.
        search=r"Search Chats|Поиск чатов|Search|Поиск"
        check(self.exact_app_focus(),"Search refused outside isolated app foreground")
        self.tap(search)
        deadline=time.monotonic()+18
        while time.monotonic()<deadline:
            state=self.search_observation(search)
            check(state["app_focus"],"Search open left isolated app")
            if state["search_active"] and not state["root_tabs"]:
                break
            time.sleep(.4)
        else:
            raise RuntimeError("Embedded native Chats search did not become visible")
        self.capture(name)
        # Exclude IME and focus/IME suggestion strips; sample flat search canvas.
        base=self.sample((.04,.14,.95,.55))
        ratio=self.gray_ratio(base,24,4)
        header=self.gray_ratio(self.sample((.04,.028,.96,.076)),24,6)
        print(name, "#181818 search canvas share %.3f, header %.3f" % (ratio,header),flush=True)
        check((ratio>.35 and header>.15) if expect else ratio<.30,
              name+" did not preserve the intended search canvas/header")
        self.restore_root_after_search(name,search)

    @staticmethod
    def tab_color_counts(raw, rect, scale, *, selected, avatar=False):
        w,h,fmt=struct.unpack_from("<III",raw)
        off=len(raw)-4*w*h
        check(fmt in (1,2) and off in (12,16) and scale>0,"Unsupported tab color framebuffer")
        x0,y0,x1,y1=rect
        center=(x0+x1)/2
        # GlassTabView actual icon 24dp at top 4dp, native label starts 28.33dp.
        target=(136,191,255) if selected else (255,255,255)
        tolerance=18 if selected else 12
        def count(box):
            a,b,c,d=box
            n=0
            for y in range(max(0,int(b)),min(h,int(d))):
                for x in range(max(0,int(a)),min(w,int(c))):
                    k=off+4*(y*w+x)
                    if max(abs(raw[k+i]-target[i]) for i in range(3))<=tolerance: n+=1
            return n
        icon=None if avatar else count((center-13*scale,y0+3*scale,center+13*scale,min(y1,y0+28*scale)))
        label=count((x0+2*scale,y0+28*scale,x1-2*scale,y1-1*scale))
        return icon,label

    def verify_stock_tab_colors(self, selected):
        tree=self.screen()
        raw=self.run("exec-out","screencap")
        density=re.findall(r"density:\s*(\d+)",self.shell("wm","density"),re.I)
        scale=int(density[-1])/160 if density else 1
        minimum=max(5,int(3*scale*scale))
        for index,pattern in enumerate(self.TAB_NAMES):
            candidates=[(b,n) for b,n in self.nodes(pattern,tree)
                        if n.get("clickable")=="true" and b[1]>self.viewport[3]*.6]
            check(candidates,"Missing actionable native tab for color sample")
            rect,node=max(candidates,key=lambda x:(x[0][3]-x[0][1])*(x[0][2]-x[0][0]))
            active=index==selected
            check(node.get("selected")==str(active).lower(),"Unexpected selection during tint test")
            icon,label=self.tab_color_counts(raw,rect,scale,selected=active,avatar=index==self.PROFILE)
            print("Tab %d %s target pixels: icon %s label %d"%(index,"selected" if active else "inactive",icon,label),flush=True)
            check(label>=minimum and (icon is None or icon>=minimum),
                  "Missing expected stock-dark tab icon/label color")
        # Profile avatar pixels are deliberately excluded; only its label is compared.

    def verify_card_surface(self, label):
        rect,_=self.wait(label)
        blank=self.bounds_region(rect,(.62,.24,.82,.77))
        share=self.gray_ratio(self.sample(blank),35,4)
        print("Nested card #232323 share %.3f" % share,flush=True)
        check(share>.35,"Nested stock graphite card is not near #232323")

    def fresh(self, *, signed=False, language="en", dark=False, custom=False, large=False, rich=False, estimated=False, bootstrap=False):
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
            self.fixture_settings("en" if bootstrap else language,custom)
        self.fixture_id=ESTIMATE_FIXTURE_ID if estimated else FIXTURE_ID
        self.fixture_language=language
        self.bootstrap_cache=bootstrap
        check(not bootstrap or signed,"Metadata bootstrap requires a later synthetic local shell")
        if signed and not bootstrap:
            self.seed_local_view(full=rich,user_id=self.fixture_id,launch=False)
        # Activity launch is a scenario exercise, not an isolation precondition.
        # A reachable emulator/App start timeout must not suppress unrelated stages.

    def light(self):
        self.wait(self.TAB_NAMES[self.CHATS],bottom=True)
        time.sleep(1)
        self.capture("chats-light")
        check(self.gray_ratio(self.sample((.04,.24,.25,.68)),24,7)<.2, "Light Chats canvas unexpectedly graphite")
        self.verify_root_search("search-light",expect=False)
        self.visit_contacts()
        self.verify_graphite("contacts-light",expect=False)
        self.tap(self.TAB_NAMES[self.PROFILE],bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        self.verify_graphite("profile-light",expect=False)
        self.tap(self.TAB_NAMES[self.SETTINGS],bottom=True)
        self.wait_mod_entry()
        self.verify_graphite("settings-light",expect=False)
        self.tap(self.MOD_ENTRY)
        self.wait(self.APPEARANCE)
        self.verify_graphite("hub-light",expect=False)
        self.seek(self.PLUGINS)
        self.plugin_switch(True)
        self.verify_graphite("plugins-light",expect=False)

    def dark(self):
        self.wait(self.TAB_NAMES[self.CHATS],bottom=True)
        time.sleep(2)
        self.capture("chats-dark")
        check(self.gray_ratio(self.sample((.04,.24,.25,.68)),24,6)>.45, "Default dark Chats canvas is not near #181818")
        check(self.gray_ratio(self.sample((.04,.045,.95,.092)),24,7)>.24, "Default dark header mismatches graphite")
        rect,_ = self.wait(self.TAB_NAMES[self.SETTINGS],bottom=True)
        vw,vh = self.viewport[2:]
        pill = self.sample((rect[0]/vw,rect[1]/vh,rect[2]/vw,rect[3]/vh))
        check(self.gray_ratio(pill,35,8)>.16, "Bottom pill did not retain the raised graphite surface")
        self.verify_stock_tab_colors(self.CHATS)
        self.verify_root_search("search-dark",expect=True)
        self.visit_contacts()
        self.verify_graphite("contacts-dark")
        self.tap(self.TAB_NAMES[self.PROFILE],bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        self.verify_profile_info_dark("profile-dark")
        self.verify_stock_tab_colors(self.PROFILE)
        self.tap(self.TAB_NAMES[self.SETTINGS],bottom=True)
        self.wait_mod_entry()
        self.verify_graphite("settings-dark")
        self.tap(self.MOD_ENTRY)
        self.wait(self.APPEARANCE)
        self.verify_graphite("hub-dark")
        self.verify_card_surface(self.PLUGINS)
        self.seek(self.PLUGINS)
        self.plugin_switch(True)
        self.verify_graphite("plugins-dark")
        self.verify_card_surface(self.ENGINE)

    def custom(self):
        self.wait(self.TAB_NAMES[self.CHATS],bottom=True)
        time.sleep(1)
        self.capture("chats-custom")
        check(self.gray_ratio(self.sample((.04,.24,.25,.68)),24,5)<.5, "Explicit accent is being replaced by default graphite")
        self.verify_root_search("search-custom",expect=False)
        self.visit_contacts()
        self.verify_graphite("contacts-custom",expect=False)
        self.tap(self.TAB_NAMES[self.PROFILE],bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        self.verify_graphite("profile-custom",expect=False)
        self.tap(self.TAB_NAMES[self.SETTINGS],bottom=True)
        self.wait_mod_entry()
        self.verify_graphite("settings-custom",expect=False)
        self.tap(self.MOD_ENTRY)
        self.wait(self.APPEARANCE)
        self.verify_graphite("hub-custom",expect=False)
        self.seek(self.PLUGINS)
        self.plugin_switch(True)
        self.verify_graphite("plugins-custom",expect=False)

    def russian(self):
        self.wait(r"Чаты",bottom=True)
        self.wait(r"Контакты",bottom=True)
        self.wait(r"Настройки",bottom=True)
        self.wait(r"Профиль",bottom=True)
        self.visit_hub()
        self.wait("Плагины")
        self.wait("Внешний вид")
        self.capture("hub-large")
        self.hub(deep=True)

    def arabic(self):
        chats = self.wait(self.TAB_NAMES[self.CHATS],bottom=True)[0]
        contacts = self.wait(self.TAB_NAMES[self.CONTACTS],bottom=True)[0]
        settings = self.wait(self.TAB_NAMES[self.SETTINGS],bottom=True)[0]
        profile = self.wait(self.TAB_NAMES[self.PROFILE],bottom=True)[0]
        check(chats[0] > contacts[0] > settings[0] > profile[0], "RTL tabs failed to mirror their order")
        self.visit_hub()
        self.capture("hub-rtl")
        backs = [n for n in self.screen().iter("node") if n.get("class")=="android.widget.ImageButton"
                 and n.get("clickable")=="true" and n.get("content-desc")]
        check(any(int(re.findall(r"\d+",b.get("bounds",""))[0]) > self.viewport[2]//2 for b in backs),
              "RTL navigation prefix/back button did not mirror")

    ENGINE = r"Enable plugin system|Включить систему плагинов"
    FILE = r"Choose a file|Выбрать файл"
    CHATS, CONTACTS, SETTINGS, PROFILE = range(4)
    TAB_NAMES = (r"Chats|Чаты",r"Contacts|Контакты",r"Settings|Настройки",r"Profile|Профиль")
    BRAND = r"(?-i:100Gram)"
    MOD_ENTRY = r"(?-i:100Gram Settings|Настройки 100Gram)"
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
        self.wait(self.BRAND)  # Exact case, distinct from the native settings row.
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

    def verify_chats_title_or_offline(self):
        tree=self.screen()
        def header(regex):
            return [(b,n) for b,n in self.nodes(regex,tree) if b[1] < self.viewport[3]*.20]
        check(not header(r"Telegram"),"Root Chats title still uses the old Telegram brand")
        if header(self.BRAND):
            print("PASS root Chats title 100Gram",flush=True)
        else:
            # Offline native "Waiting for network" is custom-drawn and may be absent from
            # UIAutomator. Previous exact screenshot proved that visible state. Keep brand
            # evidence separate from independent navigation; never claim an unseen title.
            if header(r"Waiting for network|Connecting(?:…|\.\.\.)?|Updating(?:…|\.\.\.)?|Ожидание сети|Соединение(?:…|\.\.\.)?|Обновление(?:…|\.\.\.)?"):
                print("Root Chats is showing native offline connection status; stable brand additionally source-tested",flush=True)
            else:
                def assure_offline_title():
                    check(self.shell("settings","get","global","airplane_mode_on")=="1",
                          "Refusing inaccessible-title exception outside isolated airplane mode")
                    for table in ("iptables","ip6tables"):
                        self.shell(table,"-C","OUTPUT","-m","owner","--uid-owner",self.uid,"-j","REJECT")
                self.isolated_setup(assure_offline_title)
                check(self.nodes(r"Search Chats|Поиск чатов|Search|Поиск",tree),
                      "Unrecognized root UI without accessible title")
                self.capture("chats-title-offline")
                print("UNVERIFIED accessible header in isolated offline UI; inspect synthetic PNG for native connection status. Navigation tested separately.",flush=True)

    def nav(self):
        labels = self.TAB_NAMES
        self.wait(labels[0],bottom=True)
        self.verify_chats_title_or_offline()
        rects = []
        tree = self.screen()
        for label in labels:
            shown = self.nodes(label, tree)
            check(shown, "Missing accessible tab " + label)
            rect = max(shown, key=lambda val: val[0][1])[0]
            check(rect[1] > self.viewport[3] * .6 and rect[3] < self.viewport[3], "Tab hidden by system bar or not in bottom pill")
            rects.append(rect)
        centers = [(r[0]+r[2])//2 for r in rects]
        check(centers == sorted(centers) and len(set(centers)) == 4, "Incorrect visible bottom tab order")
        check(not self.nodes(self.FEED,tree), "Removed Feed tab is still exposed")
        self.capture("tabs")
        self.visit_contacts()
        self.capture("contacts")
        _,selected = self.wait(labels[self.CONTACTS],bottom=True)
        check(selected.get("selected")=="true", "The selected Contacts tab was not exposed to accessibility")
        self.tap(labels[self.PROFILE], bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        _,selected = self.wait(labels[self.PROFILE],bottom=True)
        check(selected.get("selected")=="true", "The selected Profile tab was not exposed to accessibility")
        self.tap(labels[self.SETTINGS], bottom=True)
        self.wait_mod_entry()
        self.tap(self.MOD_ENTRY)
        self.hub(deep=True)
        self.capture("hub")
        self.back()
        self.wait_mod_entry()
        self.tap(labels[self.CHATS], bottom=True)
        print("PASS four accessibility-labelled tabs including native Contacts, expected order/bounds, no Feed, synthetic profile, Settings and Android Back")

    def no_prelogin_entry(self):
        tree = self.screen()
        parents = {child:parent for parent in tree.iter() for child in parent}
        for _,n in self.nodes(r"(?s).*(?:100Gram|plugin(?:s| manager)?|плагин(?:ы|ов)?).*",tree):
            while n is not None:
                check(n.get("clickable") != "true", "Signed-out screen exposes a 100Gram/plugin action")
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
    # Exact unsupported-date disclosure pattern is set to the final UI copy;
    # this target must NEVER be tapped by QA, even while network-blocked.
    UNKNOWN_CALENDAR = (r"Registration date via the third-party bot @ayugrambot\.\s*Tap to send the selected profile ID\.\s*The request is associated with your Telegram account\."
                        r"|Дата регистрации через стороннего бота @ayugrambot\.\s*Нажатие передаст числовой ID выбранного профиля\.\s*Запрос связан с вашим аккаунтом Telegram\.")
    REGISTRATION_LOADING = r"Requesting an external estimate…|Запрашиваем внешнюю оценку…"
    @property
    def COPY_ID(self):
        return r"(?s).*(?:Copy Telegram ID:|Скопировать Telegram ID:)\s*"+str(getattr(self,"fixture_id",FIXTURE_ID))

    def bounds_region(self, rect, fractions):
        x0,y0,x1,y1=rect
        w,h=self.viewport[2:]
        a,b,c,d=fractions
        return ((x0+(x1-x0)*a)/w,(y0+(y1-y0)*b)/h,(x0+(x1-x0)*c)/w,(y0+(y1-y0)*d)/h)

    def verify_profile_info_dark(self, screenshot=None, copy_regex=None):
        rect,_=self.wait(copy_regex or self.COPY_ID,enabled=True)
        if screenshot:
            self.capture(screenshot)
        # Sample blank far end of the ID copy row, not text, icon or divider.
        middle=self.bounds_region(rect,(.45,.20,.63,.79))
        far=self.bounds_region(rect,(.65,.20,.9,.79))
        info=self.sample(middle)+self.sample(far)
        _,vh=self.viewport[2:]
        outside=self.sample((.003,(rect[1]+(rect[3]-rect[1])*.25)/vh,.022,(rect[1]+(rect[3]-rect[1])*.75)/vh))
        info_share=self.gray_ratio(info,35,3)
        outer_share=self.gray_ratio(outside,24,3)
        print("Profile info card #232323 ratio %.3f, outer #181818 ratio %.3f"%(info_share,outer_share),flush=True)
        check(info_share>.45 and outer_share>.45, "Profile info card and canvas are not distinctly graphite")

    def artwork_extent(self, rect):
        raw=self.run("exec-out","screencap")
        w,h,fmt=struct.unpack_from("<III",raw)
        off=len(raw)-4*w*h
        check(fmt in (1,2) and off in (12,16),"Unsupported artwork framebuffer")
        x0,y0,x1,y1=rect
        density=re.findall(r"density:\s*(\d+)",self.shell("wm","density"),re.I)
        scale=int(density[-1])/160 if density else 1
        bounds=[]
        # Only the left, deliberately generated two-color cover; no protected artwork.
        step=max(1,int(scale))
        for y in range(max(0,y0),min(h,y1),step):
            for x in range(max(0,x0),min(w,x0+int((x1-x0)*.38)),step):
                k=off+4*(y*w+x)
                p=tuple(raw[k:k+3])
                if any(max(abs(a-b) for a,b in zip(p,c))<=24 for c in (ART_CYAN,ART_ORANGE)):
                    bounds.append((x,y))
        check(bounds,"Synthetic artwork color extent unavailable")
        aw=(max(x for x,_ in bounds)-min(x for x,_ in bounds)+step)/scale
        ah=(max(y for _,y in bounds)-min(y for _,y in bounds)+step)/scale
        card_height=(y1-y0)/scale
        print("Music card outer height %.1fdp; rendered art %.1fx%.1fdp"%(card_height,aw,ah),flush=True)
        # 90dp content plus the existing separate-card 6dp/12dp outer spacing.
        # Default-font metadata fixture: deliberately reject the old 128dp outer banner.
        check(100<=card_height<=118,"Music banner is not near the compact 90dp card size")
        if w/scale>=320:
            check(59<=aw<=70 and 59<=ah<=70,"Regular-width music artwork is not near 64dp square")
        else:
            check(min(aw,ah)>=48,"Compact music artwork disappeared")
        return aw,ah,card_height

    def verify_artwork(self, music):
        rect,_=self.wait(music)
        area=self.bounds_region(rect,(.015,.08,.36,.92))
        def share(pixels,target):
            return sum(max(abs(a-b) for a,b in zip(p,target))<=24 for p in pixels)/max(1,len(pixels))
        until=time.monotonic()+15
        while True:
            colors=self.sample(area)
            cyan,orange=share(colors,ART_CYAN),share(colors,ART_ORANGE)
            if cyan>.025 and orange>.025:
                break
            check(time.monotonic()<until,"Synthetic local cover artwork did not render in the music banner")
            time.sleep(.6)
        print("PASS local cover pixels cyan %.3f, orange %.3f"%(cyan,orange),flush=True)
        self.artwork_extent(rect)
        # Avoid the thumbnail and text by sampling the far-end rounded-card interior.
        upper=self.sample(self.bounds_region(rect,(.32,.12,.44,.22)))
        lower=self.sample(self.bounds_region(rect,(.82,.64,.92,.78)))
        def median_rgb(points):
            check(len(points)>0,"Music color sample is empty")
            return tuple(round(statistics.median(p[i] for p in points)) for i in range(3))
        top,bottom=median_rgb(upper),median_rgb(lower)
        check(sum(abs(a-b) for a,b in zip(top,bottom))>=12, "Music banner background has no discernible gradient")
        print("PASS distinct music gradient sample",top,bottom,flush=True)
        return rect

    def check_calendar_tooltip(self, rect, expected, shot):
        # Final profile tooltip is an in-tree, accessible anchored overlay, not
        # a non-focusable external PopupWindow. Do not accept an announcement
        # alone: the visible message itself must be rendered and accessible.
        before=self.screen()
        check(not self.nodes(expected,before),"Registration message visible before tapping")
        check(not self.nodes(self.UNKNOWN_CALENDAR,before),"Refusing unknown-date external action")
        # Only the exact native local-date label is tappable by this QA path.
        # Unknown-date calendars now initiate the optional external provider.
        check(any(b==rect and n.get("clickable")=="true" for b,n in self.nodes(self.CALENDAR,before)),
              "Refusing calendar tap unless the exact local-date action is visible")
        self.shell("input","tap",str((rect[0]+rect[2])//2),str((rect[1]+rect[3])//2))
        time.sleep(.35)
        self.capture(shot)
        hint,_=self.wait(expected,seconds=6)
        tree=self.screen()
        check(self.nodes(self.CALENDAR,tree), "Calendar overlay obscured the whole profile accessibility tree")
        check(not self.nodes(r"OK|ОК",tree),"Registration date uses a modal OK dialog instead of a contextual tooltip")
        check(not self.nodes(self.REGISTRATION_LOADING,tree),"Known local date unexpectedly triggered external lookup")
        # The caret/card can be either above or below the icon and horizontally
        # clamped. Require an adjacent anchor, not a fullscreen message.
        w,h=self.viewport[2:]
        vertical_gap=max(0,rect[1]-hint[3],hint[1]-rect[3])
        horizontal_gap=max(0,rect[0]-hint[2],hint[0]-rect[2])
        check(vertical_gap<h*.12 and horizontal_gap<w*.12
              and hint[2]-hint[0]<w*.94 and hint[3]-hint[1]<h*.36,
              "Registration message is not a small anchor-adjacent tooltip")
        # The real text bubble itself is dismissible; its click must not route
        # through to the underlying row. This is safe only on the synthetic lab.
        self.shell("input","tap",str((hint[0]+hint[2])//2),str((hint[1]+hint[3])//2))
        time.sleep(.35)
        closed=self.screen()
        check(not self.nodes(expected,closed) and self.nodes(self.CALENDAR,closed),
              "Tapping contextual registration text did not dismiss it back to this profile")
        print("PASS calendar reveals and dismisses in-tree contextual registration message",flush=True)

    @staticmethod
    def check_icon_only_calendar_layout(copy,calendar,rtl=False):
        check(abs((copy[1]+copy[3])-(calendar[1]+calendar[3]))<=4,
              "Copy/calendar are not vertically centered in the same row")
        check(abs((copy[0]-calendar[2]) if rtl else (copy[2]-calendar[0]))<=2,
              "Icon-only calendar row overlaps or reserves visible caption space")

    def verify_unknown_registration_disclosure(self):
        # The unknown-date calendar is a real external request action. Inspect
        # only; NEVER tap it or attempt a bot query. Native host transport mocks
        # exercise request/cancel/deduplication behavior separately.
        calendar,node=self.wait(self.UNKNOWN_CALENDAR,enabled=True)
        check(node.get("clickable")=="true","Unavailable date action is not accessible")
        copy,_=self.wait(self.COPY_ID,enabled=True)
        self.check_icon_only_calendar_layout(copy,calendar)
        root=self.screen()
        check(not any("@ayugrambot" in n.get("text","") for n in root.iter("node")),
              "Unexpected visible external caption on the identity row")
        check(not self.nodes(self.CALENDAR,root),"Unknown date is mislabeled as a purely local calendar")
        check(not self.nodes(self.REGISTRATION_LOADING,root),"Opening profile started an external estimate")
        self.capture("profile-date-unavailable")
        print("PASS icon-only external lookup with complete accessible description, no visible caption; never tapped",flush=True)

    def profile(self, metadata=False, estimated=False):
        self.tap(self.TAB_NAMES[self.PROFILE],bottom=True)
        self.wait(r"UI Fixture(?:[, ].*)?")
        user_rect,_=self.wait(r"(?s).*\b"+re.escape(FIXTURE_USERNAME)+r"\b.*")
        rect,node = self.wait(self.COPY_ID,enabled=True)
        check(node.get("clickable")=="true", "Numeric Telegram ID has no accessible copy action")
        check(user_rect[1]<rect[1],"Telegram ID row is not below the username")
        unknown=not metadata and not estimated
        calendar_rect,calendar_node=self.wait(self.UNKNOWN_CALENDAR if unknown else self.CALENDAR,enabled=True)
        check(calendar_node.get("clickable")=="true","Calendar is not an independent accessible action")
        check(calendar_rect[0]>=rect[2]-8 and (unknown or
              abs((calendar_rect[1]+calendar_rect[3])-(rect[1]+rect[3]))<max(1,rect[3]-rect[1])),
              "Registration calendar is not independently aligned to the right of ID")
        # A registration date must never be shown in a separate row before the tap.
        registration_text=r"(?s).*(?:You created your account:\s*April 2022|Вы создали свой аккаунт:\s*апрел[^0-9]*2022).*"
        estimate_text=(r"(?s).*(?:You created your account approximately\s+December 2013.*Estimated from public Telegram ID ranges.*several months"
                       r"|Вы создали свой аккаунт примерно[^0-9]*декабр[^0-9]*2013.*Оценка по открытым диапазонам Telegram ID.*несколько месяцев).*")
        check(not self.nodes(registration_text) and not self.nodes(estimate_text),
              "Calendar date is already visible without tapping")
        if metadata:
            # One accessible metadata banner, not a second playback action or fake album.
            music = r"(?s).*"+re.escape(FIXTURE_TITLE)+r".*"+re.escape(FIXTURE_ARTIST)+r".*"
            self.wait(music)
            check(len({tuple(b) for b,_ in self.nodes(music)})==1, "Duplicate synthetic profile music banners")
            music_rect=self.verify_artwork(music)
            phone_rect,_=self.wait(r"(?s).*(?:555[^0-9]*0100|12025550100).*")
            birthday_rect,_=self.wait(r"(?s).*(?:Jul(?:y)?[^0-9]*17|17[^0-9]*Jul(?:y)?|17[^0-9]*июл).*")
            check(music_rect[3]<=phone_rect[1]+8 and phone_rect[1]<user_rect[1]<rect[1]<birthday_rect[1],
                  "Music banner must be separate above the ordered phone/username/ID/birthday information")
            self.verify_profile_info_dark()
            self.capture("profile-music")
        else:
            check(not self.nodes(r"(?s).*(?:Profile music|Synthetic metadata title|Музыка в профиле).*"),
                  "Empty profile has phantom saved music metadata")
            self.capture("profile-estimated" if estimated else "profile-empty")
        if unknown:
            self.verify_unknown_registration_disclosure()
            return   # No calendar click or external request for unsupported synthetic IDs.
        # Supported local estimate: real anchored date popup, still entirely offline.
        if estimated:
            self.tap(self.COPY_ID)
            calendar_rect,_=self.wait(self.CALENDAR,enabled=True)
        self.check_calendar_tooltip(calendar_rect,registration_text if metadata else estimate_text,
                                    "profile-date" if metadata else "profile-date-estimated")

    def profile_metadata(self):
        self.seed_full_profile()
        self.profile(metadata=True)

    def profile_estimate(self):
        self.profile(estimated=True)

    @staticmethod
    def check_profile_action_alignment(qr,calendar,scale,viewport,rtl):
        # Both independent native buttons have 48dp touch targets and the same logical
        # end inset. Use whole accessible control bounds, not glyphs or text children.
        for rect in (qr,calendar):
            check(all(abs(size/scale-48)<=2 for size in (rect[2]-rect[0],rect[3]-rect[1])),
                  "QR/calendar hit area is not 48x48dp")
        check(abs((qr[0]+qr[2])-(calendar[0]+calendar[2]))<=4*scale,
              "QR and calendar centers are not on the same vertical line")
        edge=0 if rtl else 2
        check(abs(qr[edge]-calendar[edge])<=2*scale,"QR/calendar trailing insets differ")
        check(qr[3]<=calendar[1]+2*scale,"Independent QR/calendar hit areas overlap or are out of order")
        w=viewport[2]
        check((qr[0]+qr[2])/2 < w/2 if rtl else (qr[0]+qr[2])/2 > w/2,
              "QR/calendar controls are not on the logical trailing edge")

    def verify_peer_action_alignment(self, username_rect, calendar_rect, copy_rect, *,rtl=False):
        tree=self.screen()
        density=re.findall(r"density:\s*(\d+)",self.shell("wm","density"),re.I)
        scale=int(density[-1])/160 if density else 1
        # GetQRCode is a native ImageView description. For a locale without a
        # bundled translation, fallback is English; otherwise select the sole
        # described 48dp clickable image adjoining this synthetic username row.
        matches=[]
        uy=(username_rect[1]+username_rect[3])/2
        for n in tree.iter("node"):
            if n.get("class")!="android.widget.ImageView" or n.get("clickable")!="true" or n.get("enabled")!="true" or not n.get("content-desc"):
                continue
            b=list(map(int,re.findall(r"\d+",n.get("bounds",""))))
            if len(b)==4 and abs((b[1]+b[3])/2-uy)<30*scale and all(abs(size/scale-48)<=2 for size in (b[2]-b[0],b[3]-b[1])):
                matches.append((b,n))
        check(len(matches)==1,"No unique accessible QR action beside synthetic username")
        qr,node=matches[0]
        if not rtl:
            check("qr" in node.get("content-desc","").lower(),"Native username action lacks QR description")
        self.check_profile_action_alignment(qr,calendar_rect,scale,self.viewport,rtl)
        cy=(calendar_rect[1]+calendar_rect[3])/2
        check(abs(cy-(copy_rect[1]+copy_rect[3])/2)<=4*scale,
              "Calendar is not vertically centered with the ID action")
        print("PASS QR/calendar same center X, independent 48dp hit bounds and logical end alignment"+(" RTL" if rtl else " LTR"),flush=True)

    def peer_profile(self,rtl=False):
        self.seed_peer_profile()
        self.visit_contacts()
        # Open only this exact local synthetic contact, then its native chat header.
        # There is no remote account, no message send, no contact sync, and app UID
        # egress remains denied in both IP stacks.
        self.tap(r"(?s).*\b"+re.escape(PEER_FIXTURE_NAME)+r"\b.*")
        until=time.monotonic()+20
        title=r"(?s).*\b"+re.escape(PEER_FIXTURE_NAME)+r"\b.*"
        while time.monotonic()<until:
            tree=self.screen()
            candidates=[(b,n) for b,n in self.nodes(title,tree) if n.get("clickable")=="true"
                         and b[1]<self.viewport[3]*.20]
            if candidates and not self.nodes(self.TAB_NAMES[self.CONTACTS],tree):
                b=candidates[0][0]
                self.shell("input","tap",str((b[0]+b[2])//2),str((b[1]+b[3])//2))
                break
            time.sleep(.4)
        else:
            raise RuntimeError("Neutral peer chat header did not render from seeded local contact")
        copy=r"(?s).*(?:Copy Telegram ID:|Скопировать Telegram ID:)\s*"+str(PEER_FIXTURE_ID)
        username=r"(?s).*\b"+re.escape(PEER_FIXTURE_USERNAME)+r"\b.*"
        # Large fonts can place the profile identity below the initial viewport.
        # Scroll only within this known synthetic peer profile and never tap QR.
        for _ in range(3):
            current=self.screen()
            if self.nodes(copy,current) and self.nodes(username,current):
                break
            self.swipe()
        copy_rect,_=self.wait(copy,enabled=True)
        username_rect,_=self.wait(username)
        calendar,node=self.wait(self.CALENDAR,enabled=True)
        check(node.get("clickable")=="true","Peer calendar is not actionable")
        self.verify_peer_action_alignment(username_rect,calendar,copy_rect,rtl=rtl)
        if rtl:
            self.capture("peer-profile-rtl")
        else:
            self.verify_profile_info_dark("peer-profile-dark",copy_regex=copy)
            exact=r"(?s).*(?:Account created:\s*March 2017|Аккаунт создан:\s*март[^0-9]*2017).*"
            self.check_calendar_tooltip(calendar,exact,"peer-profile-date")

    def peer_profile_rtl(self):
        self.peer_profile(rtl=True)

    def prepare_component_probe(self):
        # Only the exact freshly installed neutral target on the disposable AVD.
        # A separate instrumentation package has no INTERNET permission; block its
        # UID in both stacks too, even though instrumentation uses target process UID.
        check(getattr(self,"prepared",False) and self.run("emu","avd","name").decode().splitlines()[0] == self.a.avd,
              "Refusing component instrumentation outside disposable AVD")
        check(self.shell("pm","list","packages","-U",PKG)=="package:"+PKG+" uid:"+self.uid,
              "Refusing instrumentation: target UID changed")
        self.shell("am","force-stop",PKG)
        check(self.shell("pm","clear","--user","0",PKG)=="Success","Cannot clear disposable probe target")
        check(not self.shell("pm","list","packages",PROBE_PKG),"Existing probe package is forbidden")
        check(self.a.probe_apk is not None and self.a.probe_apk.is_file(),"Missing separately-built instrumentation APK")
        self.run("install","-t",str(self.a.probe_apk),timeout=120)
        out=self.shell("pm","list","packages","-U",PROBE_PKG)
        uid=re.fullmatch(r"package:"+re.escape(PROBE_PKG)+r" uid:(\d+)",out)
        check(uid is not None and uid[1]!=self.uid,"Ambiguous component probe UID")
        for table in ("iptables","ip6tables"):
            rule=["OUTPUT","-m","owner","--uid-owner",uid[1],"-j","REJECT"]
            self.shell(table,"-I",*rule)
            self.shell(table,"-C",*rule)
            self.shell(table,"-C","OUTPUT","-m","owner","--uid-owner",self.uid,"-j","REJECT")
        self.shell("cmd","uimode","night","no")
        self.shell("settings","put","system","font_scale","1.0")
        self.probe_prepared=True

    def component_probe(self):
        check(getattr(self,"probe_prepared",False),"Component probe isolation not prepared")
        result=self.run("shell","am","instrument","-w","-r",PROBE_NAME,timeout=140).decode("utf-8","replace").strip()
        # Instrumentation status is machine checked; shell exit code alone is not a pass.
        for line in result.splitlines():
            if line.startswith(("PASS actual","FAIL actual")):
                print(line,flush=True)
        check("INSTRUMENTATION_RESULT: hg_probe=PASS" in result and "INSTRUMENTATION_CODE: -1" in result,
              "Actual native component instrumentation failed:\n"+result[-2000:])
        # Only exact generated test renders in the empty target's package cache.
        for name in ("ltr","rtl-large","narrow-large","music"):
            path="/data/user/0/"+PKG+"/cache/hg-qa-component-"+name+".png"
            check(self.shell("stat","-c","%u",path)==self.uid,"Synthetic component render owner mismatch")
            image=self.run("exec-out","cat",path)
            check(image.startswith(b"\x89PNG\r\n\x1a\n") and len(image)>500,"Missing real component render")
            (self.a.out/("component-"+name+".png")).write_bytes(image)
            print("Captured synthetic native component",name,"sha",hashlib.sha256(image).hexdigest()[:16],flush=True)

    def await_initial_ui(self, options):
        self.start()
        if options.get("signed") and not options.get("bootstrap"):
            self.wait(self.TAB_NAMES[self.CHATS],seconds=45,bottom=True)
        else:
            self.wait(r"Start messaging|Начать общение",seconds=45)

    def isolated_setup(self, setup, **kwargs):
        try:
            setup(**kwargs)
        except (TransportError,HierarchyTimeout):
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
            ("profile-metadata",dict(signed=True,dark=True,rich=True,bootstrap=True),self.profile_metadata),
            ("profile-estimate",dict(signed=True,estimated=True),self.profile_estimate),
            ("peer-profile",dict(signed=True,dark=True,bootstrap=True),self.peer_profile),
            ("peer-profile-rtl",dict(signed=True,dark=True,language="ar",large=True,bootstrap=True),self.peer_profile_rtl),
            ("component-probe",{},self.component_probe),
        )
        chosen = getattr(self.a, "stage", None)
        failures = []
        for label,options,exercise in stages:
            if chosen and label != chosen:
                continue
            if label=="component-probe":
                self.isolated_setup(self.prepare_component_probe)
            else:
                self.isolated_setup(self.fresh, **options)  # Reset/isolation failure is fatal.
            try:
                if label!="component-probe":
                    self.await_initial_ui(options)  # Launch/render failure belongs to this scenario.
                exercise()
                print("PASS isolated scenario:",label,flush=True)
            except (TransportError,IsolationError,HierarchyTimeout):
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
    p.add_argument("--probe-apk",type=pathlib.Path)
    p.add_argument("--stage",choices=("entry","manager","navigation","light","dark","accent","large-ru","rtl-ar","profile-empty","profile-metadata","profile-estimate","peer-profile","peer-profile-rtl","component-probe"))
    lab = Lab(p.parse_args())
    try:
        lab.run_tests()
    except TransportError as err:
        print("EMULATOR_TRANSPORT_LOST:", err, file=sys.stderr)
        sys.exit(86)
    except HierarchyTimeout as err:
        print("UIAUTOMATOR_TIMEOUT_REACHABLE:", err, file=sys.stderr)
        sys.exit(87)
    except IsolationError as err:
        print("FATAL_ISOLATION_SETUP:", err, file=sys.stderr)
        sys.exit(90)
