"""Exercise real bridge/runtime imports with temporary snapshots, then restore.

Only the active published snapshot and region config are temporarily changed;
module state, APKs, signing keys and the user's saved enable switches stay intact.
The backup is kept on disk under build/device-verification/lifecycle-backups.
"""
import argparse
import copy
import hashlib
import json
import os
from pathlib import Path
import shlex
import subprocess
import sys
import tempfile
import time
from zipfile import ZipFile

parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
args = parser.parse_args()
source = Path(__file__).resolve().parent
repo = source.parent.parent
adb = [str(Path(os.environ["ANDROID_HOME"]) / "platform-tools/adb"), "-s", args.serial]
snapshot_path = "files/tmoduled/snapshots/active.txt"
config_path = "files/tmoduled/modules/dev.moduled.region/config.txt"
backup_root = repo / "build/device-verification/lifecycle-backups"
backup_root.mkdir(parents=True, exist_ok=True)


def read(path):
    return subprocess.check_output(adb + ["exec-out", "run-as", "dev.moduled.manager", "cat", path])


def write(path, data):
    command = shlex.join(["run-as", "dev.moduled.manager", "sh", "-c",
                          'cat > "$1.device-test.tmp" && mv "$1.device-test.tmp" "$1"', "sh", path])
    subprocess.run(adb + ["shell", command], input=data, check=True)


def verify(name, *options):
    subprocess.run([sys.executable, str(source / "run.py"), "--serial", args.serial,
                    "--report-name", name + ".txt", *options], check=True)


original = {path: read(path) for path in (snapshot_path, config_path)}
snapshot = json.loads(original[snapshot_path])
if not any(entry["id"] == "dev.moduled.region" and entry["enabled"] for entry in snapshot["modules"]):
    raise SystemExit("Lifecycle test requires an installed, enabled region module")
with ZipFile(repo / "region-module/build/outputs/module-package/region-module.zip") as package:
    expected_dex = hashlib.sha256(package.read("classes.dex")).hexdigest()
    expected_version = json.loads(package.read("module.json"))["versionCode"]
region = next(entry for entry in snapshot["modules"] if entry["id"] == "dev.moduled.region")
if region["dexSha256"] != expected_dex or region["versionCode"] != expected_version:
    raise SystemExit("Installed region DEX/version differs from the current package; update the module through the manager first")
backup = Path(tempfile.mkdtemp(prefix=f"generation-{snapshot['generation']}-", dir=backup_root))
print("Original snapshot/config backup:", backup, flush=True)
for path, data in original.items():
    destination = backup / Path(path).name
    if destination.exists() and destination.read_bytes() != data:
        raise SystemExit(f"Previous backup differs; preserve and inspect {destination} before another run")
    destination.write_bytes(data)
last_written = original.copy()


def publish(country, generation, disabled=False):
    next_snapshot = copy.deepcopy(snapshot)
    config = f"enabled=true\nregion={country}\nsimCountry={country}\nfakeSim=true\n".encode()
    next_snapshot["generation"] = generation
    next_snapshot["createdWallMs"] = int(time.time() * 1000)
    for entry in next_snapshot["modules"]:
        if entry["id"] == "dev.moduled.region":
            entry["configSha256"] = hashlib.sha256(config).hexdigest()
        if disabled:
            entry["enabled"] = False
    for path, data in ((config_path, config), (snapshot_path, json.dumps(next_snapshot).encode())):
        if read(path) != last_written[path]:
            raise RuntimeError(f"Storage changed concurrently: {path}")
        write(path, data)
        last_written[path] = data


try:
    verify("modules-current", "--diagnostics-only")
    generation = snapshot["generation"] + 1
    publish("JP", generation)
    verify("config-jp", "--diagnostics-only", "--expected-country", "jp",
           "--expected-generation", str(generation))
    publish("GB", generation + 1)
    verify("config-gb", "--diagnostics-only", "--expected-country", "gb",
           "--expected-generation", str(generation + 1))
    verify("offline-gb", "--diagnostics-only", "--offline", "--expected-country", "gb",
           "--expected-generation", str(generation + 1))
    publish("GB", generation + 2, disabled=True)
    verify("disabled", "--diagnostics-only", "--expected-generation", str(generation + 2))
finally:
    for path in (config_path, snapshot_path):
        if read(path) != last_written[path]:
            raise RuntimeError(f"Storage changed concurrently; original preserved at {backup}: {path}")
        write(path, original[path])
    verify("restored", "--diagnostics-only", "--expected-generation", str(snapshot["generation"]))
print("PASS: config updates, offline startup, disabled modules, and original settings restored", flush=True)
