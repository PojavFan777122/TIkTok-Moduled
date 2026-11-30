"""Build and run a signed instrumentation against an already patched TikTok.

Requires a debug manager with its existing patch signing key. The key is read
into a private temporary directory only for signing, then removed. The installed
TikTok APK and the manager's saved configs are not replaced. Run module Gradle
package tasks first. Use --diagnostics-only to skip isolated module checks.
"""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import threading
from zipfile import ZipFile

parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
parser.add_argument("--diagnostics-only", action="store_true")
parser.add_argument("--offline", action="store_true")
parser.add_argument("--expected-country", default="")
parser.add_argument("--expected-generation", type=int)
parser.add_argument("--verify-restart-since", type=int,
                    help="Require manager restart and a completed fresh bootstrap after this epoch millisecond")
parser.add_argument("--report-name", default="")
args = parser.parse_args()
source = Path(__file__).resolve().parent
repo = source.parent.parent
sdk = Path(os.environ["ANDROID_HOME"])
jdk = Path(os.environ["JAVA_HOME"])
build_tools = sdk / "build-tools/35.0.0"
android = sdk / "platforms/android-35/android.jar"
output = repo / "build/device-verification"
output.mkdir(parents=True, exist_ok=True)
assets = output / "assets"
assets.mkdir(exist_ok=True)
classes = output / "classes"
classes.mkdir(exist_ok=True)
dex = output / "dex"
dex.mkdir(exist_ok=True)
adb = [str(sdk / "platform-tools/adb"), "-s", args.serial]
java = [str(jdk / "bin/java"), "-Xmx256m", "-XX:MaxMetaspaceSize=128m", "-XX:ActiveProcessorCount=2",
        "-XX:+PerfDisableSharedMem", f"-Djava.io.tmpdir={os.environ['TMPDIR']}"]


def run(command):
    subprocess.run([str(part) for part in command], check=True)


for name in ("sample-module", "inapp-manager", "region-module", "clipboard-module"):
    shutil.copy2(repo / name / "build/outputs/module-package" / (name + ".zip"), assets)
(assets / "device-options.properties").write_text(
    f"diagnosticsOnly={str(args.diagnostics_only).lower()}\n"
    f"offline={str(args.offline).lower()}\ncountry={args.expected_country}\n"
    f"generation={args.expected_generation if args.expected_generation is not None else ''}\n"
    f"restartSince={args.verify_restart_since if args.verify_restart_since is not None else ''}\n")
classpath = os.pathsep.join(str(path) for path in (
    android, repo / "module-api/build/libs/module-api.jar", repo / "core/build/libs/core.jar",
    repo / "runtime/build/intermediates/aar_main_jar/release/syncReleaseLibJars/classes.jar"))
run([jdk / "bin/javac", "-J-Xmx256m", "-source", "8", "-target", "8", "-classpath", classpath,
     "-d", classes, source / "HostModuleInstrumentation.java"])
jar = output / "tests.jar"
run([jdk / "bin/jar", "cf", jar, "-C", classes, "."])
run(java + ["-cp", build_tools / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "28",
            "--lib", android, "--classpath", repo / "module-api/build/libs/module-api.jar",
            "--classpath", repo / "core/build/libs/core.jar", "--classpath",
            repo / "runtime/build/intermediates/aar_main_jar/release/syncReleaseLibJars/classes.jar",
            "--output", dex, jar])
unsigned = output / "tests-unsigned.apk"
run([build_tools / "aapt2", "link", "-I", android, "--manifest", source / "AndroidManifest.xml",
     "-A", assets, "-o", unsigned])
with ZipFile(unsigned, "a") as apk:
    for entry in dex.glob("classes*.dex"):
        apk.write(entry, entry.name)
aligned = output / "tests-aligned.apk"
run([build_tools / "zipalign", "-f", "4", unsigned, aligned])
signed = output / "host-module-tests.apk"
signer = java + ["-jar", build_tools / "lib/apksigner.jar"]
with tempfile.TemporaryDirectory(prefix="device-test-signing-", dir=os.environ["TMPDIR"]) as private:
    private = Path(private)
    for name in ("tmoduled-signing.p12", "tmoduled-signing.pass"):
        secret = subprocess.check_output(adb + ["exec-out", "run-as", "dev.moduled.manager", "cat",
                                               "files/tmoduled/keys/" + name])
        path = private / name
        path.touch(mode=0o600)
        path.write_bytes(secret)
    run(signer + ["sign", "--ks", private / "tmoduled-signing.p12", "--ks-type", "PKCS12",
                  "--ks-key-alias", "tmoduled", "--ks-pass", "file:" + str(private / "tmoduled-signing.pass"),
                  "--out", signed, aligned])
run(signer + ["verify", "--verbose", signed])
run(adb + ["install", "-r", str(signed)])
command = adb + ["shell", "am", "instrument", "-w", "-r"]
if args.diagnostics_only:
    command += ["-e", "diagnosticsOnly", "true"]
command += ["dev.moduled.devicetests/dev.moduled.devicetests.HostModuleInstrumentation"]
report = output / (Path(args.report_name).name if args.report_name else
                   ("diagnostics.txt" if args.diagnostics_only else "module-tests.txt"))
provider = "dev.moduled.manager/dev.moduled.manager.bridge.BridgeProvider"
try:
    if args.offline:
        run(adb + ["shell", "pm", "disable", "--user", "0", provider])
    with report.open("w") as log:
        result = subprocess.Popen(command, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        deadline = threading.Timer(90, result.terminate)
        deadline.start()
        try:
            for line in result.stdout:
                print(line, end="", flush=True)
                log.write(line)
                log.flush()
            code = result.wait()
        finally:
            deadline.cancel()
finally:
    if args.offline:
        run(adb + ["shell", "pm", "default-state", "--user", "0", provider])
text = report.read_text()
print("Report:", report, flush=True)
if code or "INSTRUMENTATION_CODE: -1" not in text or "FAIL:" in text:
    raise SystemExit(1)
