#!/usr/bin/env python3
"""Opt-in Windows-only local release recheck. Never use a real device or private APK.

Read LOCAL_THEME_QA.md first. Default is read-only preflight; the exact existing
light/accent exercises are reused, not replaced with the assertions in this file.
"""
import argparse
import ctypes as ct
import contextlib
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess as sp
import sys
import time
from types import SimpleNamespace
import uuid
import zipfile

sys.dont_write_bytecode = True
import smoke
from verify_apk_content import compare

APP = "b08cd21b178fa85c040fcc9c40da7edbbe61d9b4"
HARNESS = "e937d0430493f6962a0a31048387cd72f8a2e116"
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
IMAGE = "system-images;android-33;default;x86_64"
STAGES = ("light", "accent")
OWN_FILES = {"local-theme-qa.py", "test_local_theme_qa.py", "LOCAL_THEME_QA.md"}
GIB = 1024**3


class Stop(RuntimeError):
    """Fatal guard/setup failure. Never proceed to another device."""


class HostFailure(RuntimeError):
    """Failed to establish owned emulator transport; not an app assertion."""


def need(ok, explanation):
    if not ok:
        raise Stop(explanation)


def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def cmd(args, env, *, timeout=60, cwd=ROOT, stdin=None, label="tool", check=True):
    # Never print raw output from process inventories, account checks or build config.
    executable = str(args.exe) if isinstance(args, Batch) else None
    invocation = args.line if isinstance(args, Batch) else [os.fspath(x) for x in args]
    proc = sp.run(invocation, executable=executable, cwd=cwd, env=env, input=stdin,
                  stdout=sp.PIPE, stderr=sp.STDOUT, timeout=timeout,
                  creationflags=getattr(sp, "CREATE_NO_WINDOW", 0))
    if check:
        need(proc.returncode == 0, f"{label} failed (exit {proc.returncode})")
    return proc.returncode, proc.stdout.decode("utf-8", errors="replace")


class Batch:
    def __init__(self, exe, line):
        self.exe,self.line=exe,line


def batch(path, *args):
    # No inherited shell/startup hooks, only fixed commands and validated paths.
    values = [str(path), *map(str, args)]
    need(not any(re.search(r'[&|<>^%!"\r\n]', v) for v in values), "Unsafe Windows batch argument")
    exe = Path(os.environ["SystemRoot"])/"System32/cmd.exe"
    # cmd.exe /S /C uses its own outer-quote grammar, not CRT escaping.
    raw = f'"{exe}" /d /s /v:off /c ""{path}" {sp.list2cmdline(values[1:])}"'
    return Batch(exe, raw)


def env_for(sdk, java, git, lab):
    # Explicit allowlist: never inherit API/Firebase vars, proxy credentials,
    # JAVA/GRADLE options, signing vars, Android/ADB homes or Gradle init scripts.
    env = {k: os.environ[k] for k in ("SystemRoot", "WINDIR", "COMSPEC", "PATHEXT",
                                     "NUMBER_OF_PROCESSORS", "PROCESSOR_ARCHITECTURE") if k in os.environ}
    system = Path(os.environ["SystemRoot"])
    home = lab / "home"
    env.update(COMSPEC=str(system / "System32/cmd.exe"), PATH=os.pathsep.join(map(str, (java / "bin", git.parent, git.parent.parent / "usr/bin",
                                            sdk / "platform-tools", system / "System32", system))),
               JAVA_HOME=str(java), HOME=str(home), USERPROFILE=str(home),
               APPDATA=str(home / "roaming"), LOCALAPPDATA=str(home / "local"),
               HOMEDRIVE=home.drive, HOMEPATH=str(home)[len(home.drive):],
               JAVA_TOOL_OPTIONS='-Duser.home="' + str(home) + '" -Dfile.encoding=UTF-8',
               TEMP=str(lab / "tmp"), TMP=str(lab / "tmp"),
               GRADLE_USER_HOME=str(lab / "gradle"), ANDROID_HOME=str(sdk), ANDROID_SDK_ROOT=str(sdk),
               ANDROID_USER_HOME=str(home / ".android"), ANDROID_EMULATOR_HOME=str(home / ".android"),
               ANDROID_SDK_HOME=str(home), ANDROID_AVD_HOME=str(lab / "avd"),
               ANDROID_EMULATOR_NO_CRASH_REPORT="1", ADB_MDNS_AUTO_CONNECT="0", PYTHONUTF8="1",
               PYTHONDONTWRITEBYTECODE="1", GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL="NUL",
               GIT_OPTIONAL_LOCKS="0", GIT_NO_LAZY_FETCH="1")
    return env


def check_source(git, env):
    def g(*args, cwd=ROOT):
        return cmd([git, "-C", cwd, *args], env, timeout=180, label="source verification")[1].rstrip("\r\n")
    head = g("rev-parse", "HEAD")
    need(Path(g("rev-parse", "--show-toplevel")).resolve() == ROOT, "Use the separate QA checkout")
    g("merge-base", "--is-ancestor", APP, head)
    g("merge-base", "--is-ancestor", HARNESS, head)
    # The exact QA harness may differ from app SHA by the already-approved #77
    # tests. No production diff, and only this wrapper's three files after #77.
    delta = g("diff", "--name-only", HARNESS, head).splitlines()
    need(set(delta) <= {"Tools/hundredgram/ui-shell-qa/" + p for p in OWN_FILES}, "Unexpected delta after #77")
    prod = g("diff", "--name-only", APP, head).splitlines()
    need(all(p.startswith("Tools/hundredgram/ui-shell-qa/") or p==".github/workflows/hundredgram-offline-ui.yml" for p in prod), "Product/workflow changed from b08cd21")
    links = g("submodule", "status", "--recursive")
    need(len(links.splitlines()) >= 28 and all(x.startswith(" ") for x in links.splitlines()), "Pinned submodules incomplete")
    def clean(path):
        # Includes ignored local.properties, keys, Firebase JSON, init scripts,
        # generated APKs and build overrides. Never print filenames or read them.
        need(not g("status", "--porcelain=v1", "--untracked-files=all", "--ignored=matching", cwd=path),
             "Use a truly fresh full checkout (dirty/ignored files present)")
        for entry in g("ls-files", "--stage", "-z", cwd=path).split("\0"):
            if entry.startswith("160000 "):
                sub = path / entry.split("\t", 1)[1]
                need(sub.is_dir() and not sub.is_symlink() and sub.resolve().is_relative_to(path), "Invalid submodule path")
                clean(sub)
    clean(ROOT)
    return head


def powershell(env, script):
    exe = Path(os.environ["SystemRoot"]) / "System32/WindowsPowerShell/v1.0/powershell.exe"
    return cmd([exe, "-NoProfile", "-NonInteractive", "-Command", "$ErrorActionPreference='Stop';" + script],
               env, timeout=40, label="read-only Windows preflight")[1].strip()


def no_other_devices(env):
    # No ADB device inventory is needed on the user's existing server. ADB/AVD
    # or possible mobile PnP presence is a hard stop, not an invitation to kill it.
    result = powershell(env, """
$p=@(Get-Process | Where-Object { $_.ProcessName -match '^(adb|emulator|qemu-system.*)$' }).Count
$d=@(Get-PnpDevice -PresentOnly | Where-Object { $_.Class -eq 'WPD' -or ($_.InstanceId -like 'USB*' -and ($_.FriendlyName -match 'Android|ADB|Samsung.*(Phone|Mobile|USB)|MTP|iPhone|Pixel|Portable Device|Smartphone')) }).Count
$l=@(Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -eq 5037 -or ($_.LocalPort -ge 5554 -and $_.LocalPort -le 5683) }).Count
if ($p -or $d -or $l) { 'BLOCKED' } else { 'CLEAR' }
""")
    need(result == "CLEAR", "Existing adb/emulator or possible connected phone detected; stop, never touch it")


def free_port(port):
    try:
        with socket.socket() as sock:
            if hasattr(socket, "SO_EXCLUSIVEADDRUSE"):
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            sock.bind(("127.0.0.1", port))
            return sock.getsockname()[1]
    except OSError as err:
        raise Stop("Expected exclusively unused loopback port") from err


def absent_lab(lab):
    # Some SDK versions may initialize their configured homes even during a
    # nominally read-only command. Never adopt or remove that unexpected path.
    need(not os.path.lexists(lab), "Preflight created/unexpected scratch path; stop without cleanup")


def tools_preflight(sdk, java, git, env, lab):
    required = ("emulator/emulator.exe", "platform-tools/adb.exe", "cmdline-tools/latest/bin/avdmanager.bat",
                "platforms/android-36/android.jar", "build-tools/36.0.0/aapt2.exe",
                "build-tools/36.0.0/apksigner.bat", "cmake/3.22.1/bin/cmake.exe",
                "ndk/27.2.12479018/source.properties", "system-images/android-33/default/x86_64/system.img",
                "system-images/android-33/default/x86_64/userdata.img", "system-images/android-33/default/x86_64/source.properties")
    missing = [p for p in required if not (sdk / p).is_file()]
    need(not missing, "Missing public SDK prerequisites: " + ", ".join(missing))
    for exe in ("java.exe", "javac.exe", "keytool.exe"):
        need((java / "bin" / exe).is_file(), "JDK 17 tools missing")
    version = cmd([java / "bin/java.exe", "-version"], env, label="JDK check")[1]
    need(re.search(r'version "17(?:[.\"]|$)', version), "JDK 17 required")
    img = (sdk / "system-images/android-33/default/x86_64/source.properties").read_text(encoding="utf-8")
    for key, value in (("SystemImage.Abi", "x86_64"), ("SystemImage.TagId", "default"), ("AndroidVersion.ApiLevel", "33")):
        need(re.search(r"(?m)^"+re.escape(key)+r"\s*=\s*"+re.escape(value)+r"\s*$", img), "AOSP image metadata mismatch")
    rc, accel = cmd([sdk / "emulator/emulator.exe", "-accel-check"], env, label="read-only acceleration", check=False)
    absent_lab(lab)
    need(rc == 0 and re.search(r"(?mi)^\s*accel:\s*\n\s*0\s*$", accel), "No verified usable acceleration (do not enable/install it here)")
    need(shutil.disk_usage(lab.parent).free >= 40*GIB and shutil.disk_usage(ROOT).free >= 40*GIB,
         "At least 40 GiB free on scratch and checkout volumes recommended for a fresh native build")
    ram = powershell(env, "$o=Get-CimInstance Win32_OperatingSystem; [string]$o.TotalVisibleMemorySize+':'+[string]$o.FreePhysicalMemory").split(":")
    need(len(ram)==2 and all(v.isdecimal() for v in ram) and int(ram[0])*1024 >= 15*GIB and int(ram[1])*1024 >= 8*GIB,
         "Need ~16 GiB total and at least 8 GiB currently free RAM for the neutral build")
    no_other_devices(env)
    gpu = cmd([sdk / "emulator/emulator.exe", "-help-gpu"], env, check=False)[1]
    absent_lab(lab)
    return "swiftshader" if re.search(r"(?:^|[\s,])swiftshader(?:[\s,:)]|$)", gpu) else "swiftshader_indirect"


def check_apk(sdk, java, env, built, work):
    # Exactly one APK freshly built in a previously pristine checkout, with a
    # new isolated Gradle/Android home. Never accept arbitrary owner APK input.
    sources = list((ROOT / "TMessagesProj/build/generated/source/buildConfig").rglob("BuildConfig.java"))
    generated = [p.read_text(encoding="utf-8") for p in sources]
    generated = [s for s in generated if "HUNDREDGRAM_API_ID" in s]
    need(generated and all(re.search(r"\bHUNDREDGRAM_API_ID\s*=\s*0\s*;", s) and
                           re.search(r'\bHUNDREDGRAM_API_HASH\s*=\s*""\s*;', s) for s in generated),
         "Unverified neutral API BuildConfig; no APK may be installed")
    signed = work / "neutral-target.apk"
    key = work / "disposable.p12"
    tools = sdk / "build-tools/36.0.0"
    def cert(apk):
        out = cmd(batch(tools / "apksigner.bat", "verify", "--verbose", "--print-certs", apk), env, timeout=180, label="neutral signature verification")[1]
        ds = re.findall(r"(?m)^Signer #1 certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", out)
        need(len(ds) == 1 and "Verified using v2 scheme (APK Signature Scheme v2): true" in out, "Invalid neutral APK signature")
        return ds[0]
    before = cert(built)
    cmd([java / "bin/keytool.exe", "-genkeypair", "-noprompt", "-storetype", "PKCS12", "-keystore", key,
         "-storepass", "android", "-keypass", "android", "-alias", "androiddebugkey", "-keyalg", "RSA", "-keysize", "2048",
         "-validity", "2", "-dname", "CN=100Gram disposable local neutral QA"], env, timeout=120, label="new throwaway lab key")
    cmd(batch(tools / "apksigner.bat", "sign", "--ks", key, "--ks-key-alias", "androiddebugkey", "--ks-pass", "pass:android",
              "--key-pass", "pass:android", "--v4-signing-enabled", "false", "--out", signed, built), env, timeout=180, label="disposable re-sign")
    key.unlink()  # No key retained or included in report.
    after = cert(signed)
    need(before != after, "Expected a distinct throwaway signing certificate")
    count = compare(built, signed)
    badging = cmd([tools / "aapt2.exe", "dump", "badging", signed], env, timeout=120, label="exact neutral APK package")[1]
    need(re.search(r"(?m)^package: name='org\.lilchihba\.hundredgram\.web'(?:\s|$)", badging) and
         re.search(r"(?m)^application-debuggable\s*$", badging) and re.search(r"(?m)^application-label:'100Gram'\s*$", badging) and
         re.search(r"(?m)^native-code: 'x86_64'\s*$", badging), "Not exact debuggable x86_64 100Gram lab")
    resources = cmd([tools / "aapt2.exe", "dump", "resources", signed], env, timeout=180, label="neutral resource check")[1]
    need(not re.search(r"(?m)\bstring/(?:google_app_id|gcm_defaultSenderId|google_api_key|project_id)\b", resources), "Unexpected Firebase client resources; stop")
    with zipfile.ZipFile(signed) as z:
        need(any(n.startswith("lib/x86_64/") and n.endswith("/libtmessages.49.so") for n in z.namelist()) and
             not any(n.lower().endswith((".jks", ".keystore", "google-services.json")) for n in z.namelist()), "Unexpected APK content")
    rc, locale = cmd([sys.executable, "-X", "utf8", HERE / "verify-localization.py", signed], env, timeout=240, label="actual APK localization")
    need("PASS APK resource-ID mappings" in locale and "PASS production LocaleController" in locale, "Missing actual localization pass")
    print(f"PASS neutral APK/package/locale; {count} non-signature entries unchanged", flush=True)
    return signed, {"built_sha256":sha(built), "neutral_sha256":sha(signed), "unchanged_entries":count}


def firewall(lab, *, insert=False, uid=False):
    # Additional all-guest external egress block, before app install. ADB is the
    # emulator transport, not an account/session. Keep existing per-UID rules too.
    for table in ("iptables", "ip6tables"):
        rule = ("OUTPUT", "!", "-o", "lo", "-j", "REJECT")
        if insert:
            lab.shell(table, "-I", *rule)
        lab.shell(table, "-C", *rule)
        if uid:
            need(re.fullmatch(r"[1-9]\d{3,}", lab.uid), "Invalid neutral UID")
            need(lab.shell("pm", "list", "packages", "-U", smoke.PKG) == "package:"+smoke.PKG+" uid:"+lab.uid,
                 "Neutral app UID changed")
            lab.shell(table, "-C", "OUTPUT", "-m", "owner", "--uid-owner", lab.uid, "-j", "REJECT")
    for key, value in (("airplane_mode_on", "1"), ("wifi_on", "0"), ("mobile_data", "0")):
        need(lab.shell("settings", "get", "global", key) == value, "Guest radios/airplane state not isolated")


def zero_accounts(output):
    counts = re.findall(r"(?mi)^\s*Accounts:\s*(\d+)\s*$", output)
    return bool(counts) and all(v == "0" for v in counts)


class LocalLab(smoke.Lab):
    def __init__(self, a, adb, server_port, transport_guard):
        super().__init__(a)
        need(callable(transport_guard), "An owned transport guard is required")
        self.transport_guard = transport_guard
        self.adb = [str(adb), "-H", "127.0.0.1", "-P", str(server_port), "-s", a.serial]

    def identity(self):
        name = self.run("emu", "avd", "name", timeout=15).decode().splitlines()[0].strip()
        need(name == self.a.avd and re.fullmatch(r"hg-ui-local-[0-9a-f]{12}-(light|accent)", name), "Not our exact fresh AVD")
        need("1" in (self.shell("getprop", "ro.kernel.qemu"), self.shell("getprop", "ro.boot.qemu")) and
             self.shell("getprop", "ro.product.cpu.abi") == "x86_64" and self.shell("getprop", "ro.build.type") in ("userdebug", "eng"), "Not rootable AOSP x86_64")

    def local_prepare(self):
        self.transport_guard()
        self.identity()
        need(not self.shell("pm", "list", "packages", smoke.PKG), "Refusing an existing 100Gram installation")
        self.run("root", timeout=30)
        self.run("wait-for-device", timeout=45)
        self.transport_guard()
        self.identity()
        need(self.shell("id", "-u") == "0", "AOSP root required")
        need(len(re.findall(r"UserInfo\{", self.shell("pm", "list", "users"))) == 1 and
             zero_accounts(self.shell("dumpsys", "account")), "Expected no accounts and exactly one fresh AOSP Android user")
        self.shell("cmd", "connectivity", "airplane-mode", "enable")
        self.shell("svc", "wifi", "disable")
        self.shell("svc", "data", "disable")
        firewall(self, insert=True)
        print("PASS exact disposable AOSP identity/no accounts/radios/IPv4+IPv6 external egress", flush=True)

    def prepare(self):
        self.local_prepare()
        self.transport_guard()
        super().prepare()  # unchanged #77 identity/install/UID-firewall logic
        firewall(self, uid=True)

    def fresh(self, **kw):
        self.transport_guard()
        firewall(self, uid=True)
        super().fresh(**kw)
        firewall(self, uid=True)


class Owned:
    """Launch suspended, assign to private Windows Job, THEN resume.

    This prevents an emulator launcher from spawning QEMU before ownership is
    established. Job close kills only its members/descendants. Nothing is killed
    by executable name or by a PID guessed from unrelated host processes.
    """
    def __init__(self, name, args, env, log):
        import msvcrt
        from ctypes import wintypes as w
        class Basic(ct.Structure):
            _fields_ = [("pt",ct.c_longlong),("jt",ct.c_longlong),("flags",w.DWORD),
                        ("minws",ct.c_size_t),("maxws",ct.c_size_t),("processes",w.DWORD),
                        ("affinity",ct.c_size_t),("priority",w.DWORD),("schedule",w.DWORD)]
        class Extended(ct.Structure):
            _fields_ = [("basic",Basic),("io",ct.c_ulonglong*6),("limits",ct.c_size_t*4)]
        class Startup(ct.Structure):
            _fields_ = [("cb",w.DWORD),("reserved",w.LPWSTR),("desktop",w.LPWSTR),("title",w.LPWSTR),
                        ("x",w.DWORD),("y",w.DWORD),("xsize",w.DWORD),("ysize",w.DWORD),
                        ("xchars",w.DWORD),("ychars",w.DWORD),("fill",w.DWORD),("flags",w.DWORD),
                        ("show",w.WORD),("reserved2cb",w.WORD),("reserved2",ct.c_void_p),
                        ("stdin",w.HANDLE),("stdout",w.HANDLE),("stderr",w.HANDLE)]
        class ProcessInfo(ct.Structure):
            _fields_ = [("process",w.HANDLE),("thread",w.HANDLE),("pid",w.DWORD),("tid",w.DWORD)]
        k=self.k=ct.WinDLL("kernel32",use_last_error=True)
        k.CreateJobObjectW.restype=w.HANDLE; k.CreateJobObjectW.argtypes=[ct.c_void_p,w.LPCWSTR]
        k.SetInformationJobObject.argtypes=[w.HANDLE,ct.c_int,ct.c_void_p,w.DWORD]
        k.AssignProcessToJobObject.argtypes=[w.HANDLE,w.HANDLE]
        k.CloseHandle.argtypes=[w.HANDLE]
        k.OpenProcess.argtypes=[w.DWORD,w.BOOL,w.DWORD]; k.OpenProcess.restype=w.HANDLE
        k.IsProcessInJob.argtypes=[w.HANDLE,w.HANDLE,ct.POINTER(w.BOOL)]
        k.CreateProcessW.argtypes=[w.LPCWSTR,w.LPWSTR,ct.c_void_p,ct.c_void_p,w.BOOL,w.DWORD,
                                   ct.c_void_p,w.LPCWSTR,ct.POINTER(Startup),ct.POINTER(ProcessInfo)]
        k.ResumeThread.argtypes=[w.HANDLE]; k.ResumeThread.restype=w.DWORD
        k.TerminateProcess.argtypes=[w.HANDLE,w.UINT]
        k.WaitForSingleObject.argtypes=[w.HANDLE,w.DWORD]; k.WaitForSingleObject.restype=w.DWORD
        k.GetExitCodeProcess.argtypes=[w.HANDLE,ct.POINTER(w.DWORD)]
        self.job=k.CreateJobObjectW(None,None)
        need(self.job,"Cannot create a disposable process job")
        self.process=None
        info=ProcessInfo()
        try:
            limits=Extended(); limits.basic.flags=0x2000  # JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
            need(k.SetInformationJobObject(self.job,9,ct.byref(limits),ct.sizeof(limits)),"Cannot set test-owned process cleanup")
            with log.open("wb") as out, open(os.devnull,"rb") as inp:
                si=Startup(); si.cb=ct.sizeof(si); si.flags=0x101  # STARTF_USESTDHANDLES | STARTF_USESHOWWINDOW
                si.show=0; si.stdin=msvcrt.get_osfhandle(inp.fileno()); si.stdout=si.stderr=msvcrt.get_osfhandle(out.fileno())
                os.set_handle_inheritable(si.stdin,True); os.set_handle_inheritable(si.stdout,True)
                exe=str(args.exe) if isinstance(args,Batch) else str(args[0])
                raw=args.line if isinstance(args,Batch) else sp.list2cmdline([str(a) for a in args])
                line=ct.create_unicode_buffer(raw)
                block=ct.create_unicode_buffer("\0".join(k+"="+v for k,v in sorted(env.items(),key=lambda kv:kv[0].upper()))+"\0\0")
                flags=0x4|0x400|0x08000000  # SUSPENDED | UNICODE_ENVIRONMENT | NO_WINDOW
                need(k.CreateProcessW(exe,line,None,None,True,flags,ct.cast(block,ct.c_void_p),str(ROOT),ct.byref(si),ct.byref(info)),
                     "Cannot create suspended test process")
            self.process=info.process
            need(k.AssignProcessToJobObject(self.job,self.process),"Cannot isolate suspended process job")
            need(k.ResumeThread(info.thread)!=0xffffffff,"Cannot resume test-owned process")
        except BaseException:
            if info.process:
                k.TerminateProcess(info.process,90)
                self.process=info.process
            self.close()
            raise
        finally:
            if info.thread:
                k.CloseHandle(info.thread)

    def poll(self):
        from ctypes import wintypes as w
        need(self.process,"Missing test-owned process handle")
        state=self.k.WaitForSingleObject(self.process,0)
        if state==0x102:  # WAIT_TIMEOUT
            return None
        code=w.DWORD()
        need(state==0 and self.k.GetExitCodeProcess(self.process,ct.byref(code)),"Cannot read test process status")
        return code.value

    def owns(self,pid):
        from ctypes import wintypes as w
        h=self.k.OpenProcess(0x1000,False,pid)  # PROCESS_QUERY_LIMITED_INFORMATION
        if not h:
            return False
        try:
            inside=w.BOOL()
            return bool(self.k.IsProcessInJob(h,self.job,ct.byref(inside)) and inside.value)
        finally:
            self.k.CloseHandle(h)

    def close(self):
        if self.job:
            self.k.CloseHandle(self.job); self.job=None
        if self.process:
            state=self.k.WaitForSingleObject(self.process,30000)
            self.k.CloseHandle(self.process); self.process=None
            need(state==0,"Test-owned process did not stop; do not touch unrelated processes")


def check_listeners(owner, ports, env):
    expect = ",".join(map(str, ports))
    # Structured rows keep IPv6 ::1 unambiguous. A process owning a wildcard
    # socket is not sufficient: every listener on these ports must be loopback.
    result = powershell(env, "$r=@(Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -in @(" + expect + ") } | Select-Object LocalAddress,LocalPort,OwningProcess); ConvertTo-Json -Compress -InputObject $r")
    try:
        rows = json.loads(result)
    except (ValueError,TypeError) as err:
        raise Stop("Malformed loopback listener evidence") from err
    need(isinstance(rows,list), "Malformed loopback listener evidence")
    need(all(isinstance(v,dict) and v.get("LocalAddress") in ("127.0.0.1","::1") and
             type(v.get("LocalPort")) is int and v["LocalPort"] in ports and
             type(v.get("OwningProcess")) is int and v["OwningProcess"]>0 and
             owner.owns(v["OwningProcess"]) for v in rows),
         "A transport listener is not strictly loopback and owned by this wrapper")
    return {v["LocalPort"] for v in rows} == set(ports)


def require_owned(owner, ports, env):
    need(owner.poll() is None and check_listeners(owner,ports,env),
         "Test-owned loopback transport lost or replaced; stop before device action")


def private_server_args(adb,port,token):
    # ADB's server listen parser supports the literal 'localhost' here, but
    # not numeric IPv4. Clients deliberately remain -H 127.0.0.1 and the
    # numeric ADB_SERVER_SOCKET, which do not autostart an unowned local server.
    return [adb,"-L",f"tcp:localhost:{port}","--one-device","hg-no-usb-"+token,"server","nodaemon"]

def wait_owned(owner, ports, env, seconds=100):
    until = time.monotonic() + seconds
    while time.monotonic() < until:
        if owner.poll() is not None:
            raise HostFailure("Test-owned process exited before transport became ready")
        if check_listeners(owner, ports, env):
            return
        time.sleep(2)
    raise HostFailure("Test-owned loopback transport was not established")


def wait_ports_closed(ports,env):
    expect=",".join(map(str,ports))
    until=time.monotonic()+25
    while time.monotonic()<until:
        count=powershell(env,"@(Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -in @("+expect+") }).Count")
        if count=="0":
            return
        time.sleep(2)
    raise Stop("Test-owned listener has not disappeared; no further device operations")


def other_transport(adb, env, server_port, serial=None):
    # Private host-only inventory (never default 5037). Do not log any serials.
    _, output = cmd([adb,"-H","127.0.0.1","-P",str(server_port),"devices"], env, timeout=15, label="private transport check")
    rows = [v for v in output.splitlines() if v and not v.startswith("List of devices attached")]
    return (bool(rows) if serial is None else any(v.split()[0] != serial for v in rows))


class Tee:
    def __init__(self, *sinks): self.sinks=sinks
    def write(self, data):
        for sink in self.sinks: sink.write(data)
        return len(data)
    def flush(self):
        for sink in self.sinks: sink.flush()


def one_stage(stage, token, sdk, apk, digest, env, work, evidence, gpu):
    need(stage in STAGES and sha(apk) == digest, "Neutral APK changed between scenarios")
    no_other_devices(env)
    # Dedicated ADB host server and emulator port: never the owner's default server.
    server_port = free_port(0)
    port = 5560 if stage == "light" else 5562
    free_port(port); free_port(port+1)
    serial = f"emulator-{port}"
    name = f"hg-ui-local-{token}-{stage}"
    adb = sdk / "platform-tools/adb.exe"
    child = dict(env, ANDROID_ADB_SERVER_PORT=str(server_port), ADB_SERVER_SOCKET=f"tcp:127.0.0.1:{server_port}",ADB_LOCAL_TRANSPORT_MAX_PORT=str(port+1))
    avd_root = work / (stage+"-avd")
    avd_root.mkdir(); child["ANDROID_AVD_HOME"] = str(avd_root)
    cmd(batch(sdk / "cmdline-tools/latest/bin/avdmanager.bat", "create", "avd", "--name", name,
              "--package", IMAGE, "--device", "pixel_2"), child, stdin=b"no\n", timeout=180, label="fresh local AOSP AVD")
    need((avd_root / (name+".avd") / "config.ini").is_file(), "Disposable AVD outside isolated home")
    private = emulator = None
    result = {"stage":stage, "status":"NOT_RUN"}
    try:
        # Nonexistent USB sentinel: the new ADB server cannot claim real hardware.
        private = Owned("adb", private_server_args(adb,server_port,token), child, work/(stage+"-adb.log"))
        try:
            wait_owned(private, (server_port,), child, seconds=30)
        except HostFailure as err:
            raise Stop("Could not establish dedicated ADB host server") from err
        require_owned(private,(server_port,),child)
        need(not other_transport(adb, child, server_port), "Other transport on dedicated ADB host before fresh boot")
        emulator = Owned("emulator", [sdk/"emulator/emulator.exe","-avd",name,"-port",str(port),"-accel","on","-no-window",
                    "-no-snapshot","-no-boot-anim","-no-audio","-wipe-data","-gpu",gpu,"-memory","3072","-cores","2"], child, work/(stage+"-emulator.log"))
        wait_owned(emulator, (port,port+1), child, seconds=90)
        def transport_guard():
            require_owned(private,(server_port,),child)
            require_owned(emulator,(port,port+1),child)
        transport_guard()
        lab = LocalLab(SimpleNamespace(serial=serial,avd=name,apk=apk,out=evidence/stage,stage=stage), adb, server_port, transport_guard)
        # smoke's ADB subprocesses inherit only this restricted environment.
        saved = dict(os.environ)
        os.environ.clear(); os.environ.update(child)
        try:
            lab.run("wait-for-device",timeout=180)
            until = time.monotonic()+180
            while lab.shell("getprop", "sys.boot_completed") != "1":
                if time.monotonic()>=until or emulator.poll() is not None:
                    raise HostFailure("AOSP boot did not complete")
                time.sleep(2)
            transport_guard()
            need(not other_transport(adb,child,server_port,serial), "Unexpected device on private ADB server")
            transport_guard()
            lab.identity()
            out=evidence/stage; out.mkdir(exist_ok=True)
            # Exact smoke assertion messages and pixel metrics, all synthetic.
            with (out/"harness.log").open("w",encoding="utf-8") as log:
                with contextlib.redirect_stdout(Tee(sys.stdout,log)):
                    lab.run_tests()  # actual #77 UI assertions, including real Back/pixel measurements
                    transport_guard()
                    firewall(lab, uid=True)
            result["status"] = "PASS"
        except HostFailure:
            raise
        except smoke.IsolationError as err:
            raise Stop("Fatal synthetic fixture/isolation setup failure") from err
        except (smoke.TransportError,smoke.HierarchyTimeout,sp.TimeoutExpired) as err:
            # Keep genuine UIA stall distinct from direct transport/host death.
            time.sleep(2)
            result["status"] = "EMULATOR_OR_TRANSPORT_FAILURE" if (emulator.poll() is not None or not lab.device_reachable()) else "UIA_OR_COMMAND_TIMEOUT"
            result["error_type"] = type(err).__name__
        except RuntimeError as err:
            if isinstance(err, Stop):
                raise
            result["status"] = "ASSERTION_FAILED"
            result["error_type"] = type(err).__name__
        finally:
            os.environ.clear(); os.environ.update(saved)
    except HostFailure as err:
        result["status"]="EMULATOR_BOOT_FAILURE"
        result["error_type"]=type(err).__name__
    finally:
        try:
            if emulator is not None:
                result["emulator_launcher_exit_before_cleanup"] = emulator.poll()
                emulator.close()  # terminates only this job's processes, including QEMU
        finally:
            if private is not None:
                private.close()  # never adb kill-server on the user's server
        # Only sanitized host crash classification, never raw QEMU log export.
        elog=work/(stage+"-emulator.log")
        result["host_crash_marker"] = bool(elog.is_file() and re.search(r"(?i)segmentation fault|access violation|0xc0000005|fatal signal|qemu.*crash", elog.read_text(encoding="utf-8",errors="replace")))
        wait_ports_closed((port,port+1,server_port),child)
        shutil.rmtree(avd_root)  # exclusively created test-owned disk, no broad AVD removal
    print(json.dumps(result), flush=True)
    return result


def build_once(argv,env,log):
    build=Owned("neutral-gradle",argv,env,log)
    try:
        until=time.monotonic()+7200
        while build.poll() is None:
            need(time.monotonic()<until,"Neutral native build timed out (owned job stopped)")
            time.sleep(3)
        need(build.poll()==0,"Neutral native build failed; see local neutral-build.log")
    finally:
        build.close()


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk",required=True,type=Path)
    parser.add_argument("--java",required=True,type=Path)
    parser.add_argument("--lab-root",required=True,type=Path,help="new absent scratch directory outside checkout/SDK")
    parser.add_argument("--execute-local-neutral",action="store_true",help="one fresh lab build and exactly two headless offline AVDs")
    a=parser.parse_args()
    need(os.name=="nt" and sys.flags.utf8_mode, "Windows only; invoke Python -X utf8")
    need(not os.environ.get("GITHUB_ACTIONS"), "This local runner is not a hosted CI entrypoint")
    sdk,java,lab=(p.resolve() for p in (a.sdk,a.java,a.lab_root))
    need(lab.parent.is_dir() and not lab.exists() and all(not lab.is_relative_to(p) and not p.is_relative_to(lab) for p in (ROOT,sdk,java)), "Use new dedicated scratch outside checkout/SDK/JDK")
    need(all(not re.search(r'[&|<>^%!"\r\n]', str(p)) for p in (ROOT,sdk,java,lab)), "Unsafe path for Windows command invocation")
    git_exe=shutil.which("git.exe"); need(git_exe is not None,"Git for Windows missing")
    git=Path(git_exe).resolve()
    env=env_for(sdk,java,git,lab)
    # No filesystem/device writes in preflight mode. Git optional locks disabled.
    preflight_env=dict(env,TEMP=str(lab.parent),TMP=str(lab.parent))
    head=check_source(git,preflight_env)
    absent_lab(lab)
    gpu=tools_preflight(sdk,java,git,preflight_env,lab)
    absent_lab(lab)
    print("PASS read-only preflight; no adb/device writes or SDK installations; app",APP,"qa",head,"renderer",gpu,flush=True)
    if not a.execute_local_neutral:
        return 0
    no_other_devices(preflight_env)
    absent_lab(lab)
    lab.mkdir()  # exclusive creation; no reuse or deletion of pre-existing paths
    for p in ("home/.android","home/roaming","home/local","tmp","gradle","avd","evidence"):
        (lab/p).mkdir(parents=True,exist_ok=False)
    report={"product_sha":APP,"harness_sha":HARNESS,"qa_head":head,"gpu":gpu,"stages":[]}
    work=lab/"tmp"
    try:
        # Same exact native debug build as hosted QA. Missing SDK is a blocker,
        # not permission to install one. Gradle can fetch public build dependencies.
        argv=batch(ROOT/"gradlew.bat","--no-daemon","--max-workers=3",":TMessagesProj_AppStandalone:assembleAfatDebug",
                   "-PhundredgramAbi=x86_64","-Pandroid.builder.sdkDownload=false","--no-build-cache","--no-scan")
        build_once(argv,env,lab/"evidence/neutral-build.log")
        files=list((ROOT/"TMessagesProj_AppStandalone/build/outputs/apk/afat/debug").rglob("*.apk"))
        need(len(files)==1,"Expected exactly one fresh neutral native build output")
        apk,proof=check_apk(sdk,java,env,files[0],work); report.update(proof)
        token=uuid.uuid4().hex[:12]
        for stage in STAGES:
            report["stage_in_progress"]=stage
            report["stages"].append(one_stage(stage,token,sdk,apk,proof["neutral_sha256"],env,work,lab/"evidence",gpu))
            report.pop("stage_in_progress",None)
        return 0 if all(r["status"]=="PASS" for r in report["stages"]) else 1
    except (RuntimeError,sp.SubprocessError,OSError,zipfile.BadZipFile) as err:
        report["fatal"] = str(err) if isinstance(err,Stop) else type(err).__name__
        print("STOP:",report["fatal"],flush=True)
        return 90
    finally:
        (lab/"evidence/report.json").write_text(json.dumps(report,indent=2),encoding="utf-8")
        # Delete only scratch we exclusively created. Neutral Gradle output is
        # left in the dedicated checkout; never upload or use it on the phone.
        shutil.rmtree(work)
        for p in ("home", "avd", "gradle"):
            shutil.rmtree(lab/p)
        print("Local synthetic evidence/report only:",lab/"evidence",flush=True)


if __name__=="__main__":
    try:
        raise SystemExit(main())
    except (Stop,sp.SubprocessError,OSError) as err:
        print("STOP:", str(err) if isinstance(err,Stop) else type(err).__name__, file=sys.stderr)
        raise SystemExit(90)
