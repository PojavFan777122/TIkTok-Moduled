"""Exercise the installed debug manager's module installer or host restart."""
import argparse
import os
from pathlib import Path
import subprocess
from zipfile import ZipFile

parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
parser.add_argument("--action", choices=("update-region", "restart-host"), default="update-region")
args = parser.parse_args()
source = Path(__file__).resolve().parent
repo = source.parent.parent
sdk = Path(os.environ["ANDROID_HOME"])
jdk = Path(os.environ["JAVA_HOME"])
build_tools = sdk / "build-tools/35.0.0"
android = sdk / "platforms/android-35/android.jar"
output = repo / "build/device-verification/manager-tests"
classes = output / "classes"
dex = output / "dex"
classes.mkdir(parents=True, exist_ok=True)
dex.mkdir(exist_ok=True)
adb = [str(sdk / "platform-tools/adb"), "-s", args.serial]
java = [str(jdk / "bin/java"), "-Xmx256m", "-XX:MaxMetaspaceSize=128m", "-XX:ActiveProcessorCount=2",
        "-XX:+PerfDisableSharedMem", f"-Djava.io.tmpdir={os.environ['TMPDIR']}"]


def run(command):
    subprocess.run([str(part) for part in command], check=True, timeout=90)


manifest = output / "AndroidManifest.xml"
manifest.write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="dev.moduled.managertests">
    <uses-sdk android:minSdkVersion="28" android:targetSdkVersion="35" />
    <application android:label="TModules manager verification" />
    <instrumentation android:name="dev.moduled.devicetests.ManagerModuleInstrumentation"
        android:targetPackage="dev.moduled.manager" android:functionalTest="true" />
</manifest>''')
classpath = os.pathsep.join(str(path) for path in (
    android, repo / "module-api/build/libs/module-api.jar", repo / "core/build/libs/core.jar",
    repo / "manager/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes"))
run([jdk / "bin/javac", "-J-Xmx256m", "-source", "8", "-target", "8", "-classpath", classpath,
     "-d", classes, source / "ManagerModuleInstrumentation.java"])
jar = output / "tests.jar"
run([jdk / "bin/jar", "cf", jar, "-C", classes, "."])
run(java + ["-cp", build_tools / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "28",
            "--lib", android, "--output", dex, jar])
unsigned = output / "tests-unsigned.apk"
run([build_tools / "aapt2", "link", "-I", android, "--manifest", manifest, "-o", unsigned])
with ZipFile(unsigned, "a") as apk:
    apk.write(dex / "classes.dex", "classes.dex")
aligned = output / "tests-aligned.apk"
signed = output / "manager-module-tests.apk"
run([build_tools / "zipalign", "-f", "4", unsigned, aligned])
run(java + ["-jar", build_tools / "lib/apksigner.jar", "sign", "--ks", Path.home() / ".android/debug.keystore",
            "--ks-key-alias", "androiddebugkey", "--ks-pass", "pass:android", "--out", signed, aligned])
run(adb + ["install", "-r", signed])
result = subprocess.run(adb + ["shell", "am", "instrument", "-w", "-r",
                              "-e", "action", args.action,
                              "dev.moduled.managertests/dev.moduled.devicetests.ManagerModuleInstrumentation"],
                        text=True, capture_output=True, timeout=90)
text = result.stdout + result.stderr
(output / (args.action + ".txt")).write_text(text)
print(text, flush=True)
if result.returncode or "INSTRUMENTATION_CODE: -1" not in text or "FAIL:" in text:
    raise SystemExit(1)
