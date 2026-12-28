# Local-only light and custom accent recheck (Windows; exact V10)

**Draft, host mock-tested only. No emulator/Windows run has been claimed.**
This is a manual test-only follow-up for app `b08cd21b178fa85c040fcc9c40da7edbbe61d9b4`,
using the unchanged `smoke.py` assertions from #77
`e937d0430493f6962a0a31048387cd72f8a2e116`.
The focused hosted run [52388526900](https://github.com/LilChihba/100gram/actions/runs/52388526900)
built successfully and passed dark/navigation; empty-search Back passed dark
and custom, but QEMU crashes prevented a complete light/custom palette pass.
This wrapper tests **only** `light` and full `accent`, one fresh process/disk each.
It does not change the app, hosted CI guard, or release decision.

## Before any execution

* Reconnect the Windows PC and obtain the owner's approval for this specific **local
  neutral emulator** QA. No actual phone, real Telegram account, contacts, messages,
  live bot/calendar lookup, credentials, or signed private app will be used.
* Run on an ordinary Windows 11 account with Python 3.11+ (UTF-8 mode), Git for
  Windows and a JDK 17. Use an existing SDK that contains platform 36, Build Tools
  36.0.0, NDK 27.2.12479018, CMake 3.22.1, emulator, platform-tools, cmdline-tools
  `latest`, and `system-images;android-33;default;x86_64` (AOSP, not Google Play).
* The host must already have usable hardware virtualization (WHPX or supported
  equivalent). The preflight uses read-only `emulator.exe -accel-check`, filesystem
  and memory checks (~16 GiB total, 8 GiB free RAM, 40 GiB free disk). **Missing SDK,
  a disabled hypervisor, insufficent resources, or an active adb/emulator/possible
  connected phone is a blocker.** It does not install/update SDK packages, enable
  a hypervisor, change host networking, stop someone else's adb process, unplug
  a device, or ask for debugging authorization. Ask the owner separately if a
  host action is necessary. A possible attached device causes a boolean-only stop;
  the Windows device names/serials are not exported. Leave other AVDs closed and
  the phone disconnected for the test window; do not make those changes until
  the owner agrees. On any uncertainty, stop rather than work around a guard.
* Use a **new short-path clean full checkout**, never the user's private build
  directory, a prior app checkout, an existing signed APK, or the user's signing
  stores. Fetch the exact test branch and its 28+ pinned recursive submodules.
  The wrapper requires app/#77 ancestry/only QA diff; dirty tracked, ignored, or
  untracked files anywhere in the worktree/submodules including `local.properties`,
  previous builds and local secrets cause a hard stop, without reading their content.
  Do not clean/delete the user's checkout to make this pass.
* The separate scratch directory must **not exist** and must be outside the
  checkout, SDK and JDK. The one Gradle build gets new Android, Java, Gradle and
  temporary homes and an allowlisted child environment (no owner API/hash/Firebase,
  no user Gradle properties/init scripts/keys, no inherited proxies). Public build
  dependency downloads may be needed on the fresh home; the runtime app never
  accesses them. No Gradle build cache/build scan or automatic SDK download.
  If a required public dependency cannot be reached, report blocked instead of
  importing private caches/config or adding credentials.

Example **after approval**, from the new short-path checkout in PowerShell
(adapt only the verified public SDK/JDK directories; no tokens in the shell):

```powershell
# Clone/fetch the QA branch separately; no --reference to a private build checkout.
# git -c core.longpaths=true clone --branch qa/local-neutral-themes-b08cd21 --depth 4 <repo> D:\hgq-v10
# cd D:\hgq-v10
# git submodule update --init --recursive --depth 1 --jobs 4
$qa = '.\Tools\hundredgram\ui-shell-qa\local-theme-qa.py'
$sdk = 'D:\path\to\existing\Android\sdk'
$jdk = 'D:\path\to\existing\jdk-17'
$lab = 'D:\hgq-v10-lab-unique'
# Default: read-only preflight; no adb calls, installs, build or AVD startup.
python -X utf8 -B $qa --sdk $sdk --java $jdk --lab-root $lab
# ONLY after a successful preflight + explicit local QA approval:
python -X utf8 -B $qa --sdk $sdk --java $jdk --lab-root $lab --execute-local-neutral
```

The native build command is the hosted neutral `gradlew.bat --no-daemon
--max-workers=3 :TMessagesProj_AppStandalone:assembleAfatDebug
-PhundredgramAbi=x86_64`, with additional SDK-download/cache/scan guards.
The newly generated BuildConfig must prove API ID 0/hash empty; actual APK
package/debug/native ABI, absence of Firebase client resources and packaged
keys/config, locale mapping and production lookup are checked. The exact
neutral APK is re-signed once with a newly generated disposable test key,
its distinct valid certificate verified, and every non-signature ZIP entry
compared byte-for-byte before either case. The signing key is discarded.
The SHA256 of this **same** lab APK must match at each boot. This is not a
production APK. The manifest is build-provenance plus content verification;
it does not claim to identify arbitrary private APK credentials. Arbitrary
APK input is deliberately unsupported.

## Runtime safety and result interpretation

* No default ADB server or general phone command. Each scenario creates its
  own unique AOSP AVD in a new directory, fixed *previously unused* even console
  port (5560, then 5562) with matching adjacent adb port, plus its own loopback
  private adb-server port (ADB server binds `tcp:localhost:<port>` without `-a`;
  clients use numeric `127.0.0.1` and never autostart an unowned server).
  ADB mDNS auto-connect is disabled and the server is
  limited to a deliberately nonexistent USB sentinel. Windows Job Objects are
  established while the processes are suspended before resume, so only test-owned
  processes/descendants are stopped. All listeners must have loopback address
  `127.0.0.1` or `::1` and PIDs belonging to those jobs; wildcard/non-loopback
  listeners stop the run. Liveness and ownership are rechecked before emulator
  identity/root/fixture preparation, after adb root restart and before install;
  unexpected transport/listener identities stop the run. All device commands
  use explicit `-H 127.0.0.1 -P <private> -s emulator-<owned port>`.
* Exact AVD name, guest QEMU/x86_64/userdebug-or-eng, absence of the app, one
  Android user and zero Android accounts are required before installing anything.
  The new AOSP guest is made rootable solely for fixture/firewall setup; before
  app installation it disables Wi-Fi/data, enables airplane mode, and verifies
  IPv4 **and** IPv6 external egress rejection. After the install the existing
  #77 UID rules are independently checked in both stacks before any launch,
  before/after fixture reset and after assertion completion. No credentials or
  auth keys are synthesized. Only the original synthetic local view fixture runs.
  A pristine AOSP OS must boot before guest firewall setup; the wrapper does not
  assert that the host or stock pre-install OS emitted no ordinary connectivity
  traffic. It prevents target-app egress before the app exists. It does not
  change host firewall/Internet connectivity or send a real bot query.
* Both emulators are headless (`-no-window`), use actual native framework rendering
  with supported software GPU backend and **forced accelerated CPU**, have no
  snapshots or reused user state. The original `light`/`accent` exercises traverse
  Chats, search and real Back, Contacts, Profile, Settings, hub and Plugins with
  full existing pixel/palette assertions. No unsupported calendar tap, plugin
  state change on a real account, sign-in or instrumentation probe.
* One run per stage; no retry-to-green, no skip/fake pass, no hosted workflow. A
  confirmed transport/boot failure remains non-PASS; a live hierarchy/command
  timeout remains non-PASS; a product assertion remains non-PASS. Each stage
  has separate evidence; fatal isolation/setup/ownership failure stops the
  remaining work. `report.json` records actual statuses, package proof, exact
  SHAs, launcher exit and a boolean host-crash marker (not a claim that every
  unresolved timeout was QEMU). Assertion diagnostics and PNGs are synthetic;
  the neutral build log is local-only. A stage is PASS only if the **entire**
  unchanged exercise finishes and final egress check passes. Exit 0 requires
  both PASS; exit 1 denotes incomplete/failing scenarios; exit 90 denotes a
  fatal safety/setup blocker. Never report success based solely on preflight or
  mocked unit tests.
* Test-only jobs are stopped; only this run's AVD storage, disposable key, and
  scratch homes are removed. A failure to confirm ownership/cleanup is a blocker,
  not cause to kill arbitrary processes. Evidence remains inside the new lab's
  `evidence` directory. The sole unsigned/original neutral Gradle output may
  remain in the dedicated checkout for local verification; never upload, share,
  install on a real phone or use an owner signing key. Do not copy real data or
  private artifacts into the lab. No workflow triggers changed.

Host-only guard test command (no device commands):

```powershell
python -X utf8 -B -m unittest discover -s Tools/hundredgram/ui-shell-qa -p test_local_theme_qa.py
```

Once an actual Windows run resolves, record both per-stage assertion outcomes
and any precise host/isolation failure; the release gate remains incomplete
until actual valid light and accent succeed or the owner makes an explicitly
informed release decision. This draft is not evidence that Windows acceleration,
SDK layout, private-server routing or guest firewall work on this PC yet.
