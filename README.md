# ◈ TikTok-Moduled

### A Material 3 toolkit for patching TikTok and running isolated modules

<p align="center">
  <strong>Patch · Sign · Install · Extend</strong><br>
  A transparent APK patcher, runtime bootstrap and module manager for Android.
</p>

<p align="center">
  <a href="https://github.com/RubCut/TIkTok-Moduled/actions/workflows/ci.yml"><img src="https://github.com/RubCut/TIkTok-Moduled/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-AGPL--3.0-6750A4.svg" alt="AGPL-3.0"></a>
  <img src="https://img.shields.io/badge/platform-Android-3DDC84.svg" alt="Android">
  <img src="https://img.shields.io/badge/UI-Material%203-6750A4.svg" alt="Material 3">
</p>

> [!WARNING]
> This is an early development build. Make a backup of the original APK and your
> data before experimenting. A patched APK is a separate application build and
> may require uninstalling the original package when its signing certificate differs.

## ✦ What is it?

TikTok-Moduled adds a small, inspectable module layer to an Android host. The
manager analyzes an APK without modifying the input, shows a patch plan, adds
the runtime payload, signs the result, and verifies the output before publishing it.

The project is designed around three principles:

| Principle | What it means in practice |
| --- | --- |
| **Visible changes** | The manager shows the manifest diff, selected ABI and runtime entry while keeping signing identifiers out of routine UI and reports. |
| **Safe failure** | The original APK is never overwritten; failed verification never publishes an output. |
| **Replaceable modules** | Modules are packaged separately, installed disabled, and enabled only after trust confirmation. |

## ◈ Features

- **Material 3 manager** with patcher, module storage, catalog, diagnostics and settings screens.
- **APK analysis and planning** before any write operation.
- **Runtime DEX injection** as the next `classesN.dex` entry, with duplicate/repatch checks.
- **Pine ART hook backend** bundled for `arm64-v8a` and `armeabi-v7a` payloads.
- **Automatic first-run signing key** stored in the manager's private storage and reused for updates.
- **Custom signing** through an imported JKS or PKCS#12 keystore, alias selection and in-memory passwords.
- **APK Signature Scheme v1/v2/v3** signing followed by verification.
- **Safe mode, crash reports, module snapshots and a manager ↔ runtime bridge**.
- **Bundled sample and region modules** for demonstrating the module lifecycle.

## ▲ Quick start

### 1. Build the manager

Install JDK 17 and Android SDK Platform 35. Then run:

```bash
./gradlew :manager:assembleDebug
```

The APK is written to:

```text
manager/build/outputs/apk/debug/manager-debug.apk
```

No APKs are committed to this repository.

### 2. Patch a host APK

1. Install and open **TModules**.
2. Open **Patcher** and choose the original APK.
3. Select the ABI(s) required by the target device.
4. Review the generated plan and manifest diff.
5. Keep the generated signing key, or choose **Use custom keystore**.
6. Confirm **Patch and sign**.
7. Find the verified result in `/storage/emulated/0/tmoduled`.

The default development key is generated once on the first patcher start and is
reused. This allows later builds to update without changing the certificate.
For a release identity, import your own keystore; passwords are not written to
logs or reports.

> [!TIP]
> Keep the keystore and its backup safe. Android does not allow an update when
> the new APK is signed by a different certificate.

## ⌘ Build and test

```bash
# JVM tests
./gradlew ciTest

# Manager and demo APKs
./gradlew ciAssembleDebug

# Bundled module packages
./gradlew :sample-module:packageModule \
  :region-module:packageModule \
  :inapp-manager:packageModule
```

The runtime payload is assembled automatically by `:manager:bundleRuntimeDex`.
It contains the runtime, `core`, `module-api`, Pine classes and the native
libraries needed by the selected ARM ABIs.

## ◇ Project map

| Module | Responsibility |
| --- | --- |
| `manager` | TModules Android application, patcher UI, module storage and catalog |
| `patcher` | APK analysis, binary XML editing, repacking, signing and verification |
| `runtime` | Host bootstrap, DEX loading, module lifecycle, diagnostics and hooks |
| `core` | Limits, hashes, manifests, snapshots, bridge and validation rules |
| `module-api` | Stable author-facing module API (`apiVersion: 1`) |
| `standalone-ui` | Shared Material 3 components |
| `sample-module` | Minimal authoring example |
| `region-module` | Bundled region demonstration module |
| `inapp-manager` | Optional manager module running inside the host |
| `site` | Static module catalog |

## ⚙ Compatibility

- **Minimum Android API:** 28 for the manager; runtime payload follows the
  project minimum API configuration.
- **Native hook payloads:** `arm64-v8a`, `armeabi-v7a`.
- **Input:** base APKs are supported; split APK workflows are intentionally
  reported rather than silently guessed.
- **Target versions:** compatibility is analyzed from the selected APK. The
  project does not pretend that every TikTok release has the same internals.

An x86 emulator can build and inspect the manager, but it cannot validate the
ARM native hook payload. End-to-end ART-hook validation still requires a
compatible ARM device or ARM emulator.

## ▣ Trust and privacy

Modules execute inside the host process and therefore have the host's Android
permissions. Installations from files or catalogs start **disabled**. Review a
module's descriptor, capabilities and archive hash before enabling it.

The manager keeps signing material in private app storage. Fingerprints, aliases,
private keys and passwords are not shown; technical reports are collapsed by
default. The input APK is copied to a working directory; it is not edited in
place.

## Documentation

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — components and data flows
- [`docs/MODULE_AUTHORING.md`](docs/MODULE_AUTHORING.md) — module author guide
- [`docs/DELIVERY.md`](docs/DELIVERY.md) — delivery and artifact checklist
- [`docs/NFR_METHOD.md`](docs/NFR_METHOD.md) — performance test method
- [`docs/adr/`](docs/adr/) — recorded architecture decisions
- [`site/descriptors/README.md`](site/descriptors/README.md) — catalog descriptors

## Status

The source build, runtime DEX packaging, APK signing and static patch
verification are working. Device validation of the Pine ART hook is still
pending on a compatible ARM environment. This status is deliberately kept
explicit so that a successful build is not confused with complete device
coverage.

## License

TikTok-Moduled is distributed under the [GNU AGPL v3.0](LICENSE).
