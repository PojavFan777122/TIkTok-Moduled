# TikTok acceptance

## Local APK profile

The supplied `tiktok-original.apk` is TikTok 48.0.4,
`com.zhiliaoapp.musically`, versionCode `2024800040`, minSdk 23,
targetSdk 36, with 60 root DEX files. It already contains an older TModules
patch. The static acceptance therefore covers migration from that patch and a
second patch with the current runtime. The runtime payload requires Android
API 28 or later; Pine 0.3.0 rejects device API levels above 35. The APK's
targetSdk does not indicate the device's Android version.

`RealApkPatchTest` checks both passes, the unchanged source hash, the original
Application and component factory, launcher components and provider authorities,
one runtime definition and a stable number of bootstrap calls. It also checks
the manager query and the separate restart process/task. This test does not
execute TikTok or ART.

The Application DEX contains shared PC-based debug information. Rewriting every
shared debug stream in full expanded the DEX from 9.6 MB to 122.8 MB. The editor
now retains events through each method's end-of-code address and omits the
unused tail. Reachable line mappings survive; the rewritten DEX is about
11.8 MB. A regression test covers line preservation and branch targets around
the inserted bootstrap.

## Reproduce static acceptance

First build `:manager:assembleDebug` with JDK 17 and Android SDK 35. Then set:

- `TMODULED_VERIFY_APK`: absolute path to the supplied APK.
- `TMODULED_VERIFY_PAYLOAD`: absolute path to `manager/build/generated/runtime-assets/tmoduled`.
- `TMODULED_VERIFY_OUTPUT`: absolute path to a dedicated output directory on disk.
- `TMPDIR`: an existing temporary directory on disk.
- `JAVA_TOOL_OPTIONS`: `-Djava.io.tmpdir=<the same on-disk directory> -XX:+PerfDisableSharedMem`.

Run one Gradle command at a time. On Linux with a user systemd instance, the
local verification uses a limit covering Gradle and all its child processes:

```sh
systemd-run --user --scope --quiet --collect \
  -p MemoryHigh=2560M -p MemoryMax=3G -p MemorySwapMax=0 \
  ./gradlew ciTest :manager:assembleDebug --console=plain
```

The optional real-APK test runs when all three `TMODULED_VERIFY_*` variables
are set. Inspect the JUnit XML to ensure it was executed rather than skipped.
SDK/JDK files, APKs and temporary files must reside on a disk filesystem when
`/tmp` is tmpfs. A per-JVM heap limit is not a total build memory limit.

Local outputs are under `build/verified-tiktok/`, excluded from Git:
`tiktok-fixed.apk`, `tiktok-repatched.apk`, per-pass patch reports, decoded
manifests, signature/alignment reports and `acceptance-evidence.json` with
hashes and test totals. Android build-tools independently verify signatures,
ZIP alignment and manifest attributes. These files contain no device run.

## Device acceptance (2026-11-30)

An IV2201 running Android API 33, arm64-v8a, with 4096-byte memory pages was
tested against the installed TikTok 48.0.4. Its APK is 490409984 bytes and differs
from the local static-test input; the installed `classes60.dex` matches the
current runtime payload byte for byte. Only the manager was updated during this
verification; the installed TikTok APK was not replaced.

The manager bridge originally opened `files/tmoduled/modules/snapshots`, while
the UI published to `files/tmoduled/snapshots`. The bridge now uses the UI's root
and serializes the actual selected snapshot, including a previous-generation
fallback. Three tests exercise the real provider against the UI storage layout.
The full local suite has 473 passing test executions (including Android debug
and release variants), with no failures, errors or skips in the retained reports.

Checks run inside the installed TikTok process with a separate instrumentation
APK signed with the manager's existing patch certificate:

| Module | Observed result |
| --- | --- |
| clipboard | Installed module reaches `STARTED`; packaged DEX writes `hello world` on a real Activity resume, read after the window gains focus. |
| region | Installed v3 reaches `STARTED`; temporary JP and GB configs each install 19 Pine ART hooks and return the expected SIM/network country. Isolated packaged DEX also applies `ja_JP`. |
| sample | Packaged DEX completes `onLoad`, reads its config and reports `isLoaded=true`. |
| in-app manager | Packaged DEX reads the real manager bridge, reports its generation and leaves read-only mode. |

The user's saved region config is empty, so its installed module intentionally
applies no overrides. The JP profile used for the isolated test is temporary.
These checks establish local Android API interception; they do not establish
changes to TikTok's server-side region or recommendation feed.

The original region v2 DEX differed from the current package despite having the
same version number. A configuration-change test exposed this: the old DEX
loaded but did not provide the new telephony overrides. The current package is
therefore version 1.1.1, versionCode 3. On resuming acceptance, the manager was
updated with this bundled package. `ManagerModuleInstrumentation` then called
the production `BundledModules.install` inside the installed manager process.
It verified the v2-to-v3 update, preserved enabled state and byte-identical empty
config (SHA-256 `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855`),
and published generation 26. The report is
`build/device-verification/manager-tests/update-region.txt`.

After reconnecting at `192.168.1.65:5555`, the original empty config and v3
snapshot generation 26 were restored byte for byte from
`build/device-verification/lifecycle-backups/generation-26-zaseh8cd/`.
`reconnected-restoration.json` records that recovery. The resumed lifecycle
then confirmed installed-v3 interception in `config-jp.txt` (generation 27,
SIM/network `jp`, 19 hooks) and `config-gb.txt` (generation 28, SIM/network `gb`,
19 hooks), both with instrumentation result `-1` (success).

The offline phase stopped before host execution: this device rejects shell
changes to the bridge provider's enabled state with `SecurityException: Shell
cannot change component state`. Offline and disabled-module device checks remain
unverified. The lifecycle's `finally` restored the original config and generation
26 successfully; `restored.txt` confirms both installed modules `STARTED` and
zero region hooks with the original empty config.

The user reported repeated app closures during this run. Android's exit history
identifies the closures as `USER REQUESTED / FORCE STOP`, with descriptions
`due to start instr` and `due to finished inst`: starting and finishing the
instrumentation forcibly stops TikTok. These tests disrupt interactive use even
when they pass. Further device tests were stopped. A normal launcher start then
remained alive with PID 5523 through a later observation, with an empty crash
buffer and a resumed TikTok Activity. Evidence is retained under
`build/device-verification/crash-investigation/`. This observation does not
establish long-term stability; no further automatic restart checks were run.

Build module packages and the manager/runtime first. With `JAVA_HOME`,
`ANDROID_HOME` and on-disk `TMPDIR` configured, reproduce the device checks with:

```sh
python3 scripts/device-tests/run.py --serial DEVICE_SERIAL
python3 scripts/device-tests/lifecycle.py --serial DEVICE_SERIAL
```

To update an existing region installation using the installed debug manager's
bundled package and publish it, run `scripts/device-tests/manager.py --serial
DEVICE_SERIAL`. This separate test APK uses the local Android debug signing key
to run inside the manager and calls the same installer used by its UI. The
installer requires the existing author identity to match; the test does not
approve a changed author key. The host APK is untouched.

`lifecycle.py` temporarily publishes JP and GB configurations, disables modules,
and checks cached startup with the bridge provider disabled. It backs up the
specific config/snapshot files under `build/device-verification/lifecycle-backups/`
and attempts restoration in `finally`, then verifies the original generation. A
device disconnect can prevent restoration; retain the backup and reconnect
before restoring the temporary settings. It does
not change the manager's saved module enable switches. Avoid editing module
settings during this test. The offline test restores the provider's default
enabled state in `finally`.
It refuses to modify storage if the installed region DEX differs from the
current module package.

The test APK runs inside the host and is separate from production payloads.
Android force-stops the host on instrumentation start and completion; each
phase interrupts any current TikTok session. Avoid running lifecycle acceptance
while the user is using TikTok.
TikTok can replace the framework instrumentation callbacks during startup;
the test observer checks the initialized runtime when `onCreate` is not called.
Reports under `build/device-verification/` distinguish current installed modules
from isolated packaged DEX checks. The signing key is copied only into a private
temporary directory on disk for signing and is removed afterward.

Manager-requested restart, foreground/background request handling, loop
protection and safe-mode recovery require their own device acceptance results.

The bundled Pine ELF segments use 4 KiB alignment. ZIP alignment checks do not
establish compatibility with a device using 16 KiB memory pages; native loading
on such a device remains unverified.
