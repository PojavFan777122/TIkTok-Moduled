# Implementation status

This file distinguishes source code from tested product behavior. A feature is not marked complete merely because its screen or API exists.

## Baseline

- [x] Repository scaffold and project boundaries documented.
- [x] Manager debug APK built with JDK 17 / Android SDK 35; `ciTest` and runtime bridge/restart regression tests pass.
- [ ] TModules launch verified on a device.
- [ ] B-001 diagnosed from a real stack trace and fixed; ten-run device acceptance completed.
- [ ] Demo host DEX loading and method hook verified on a device.
- [ ] Module archive negative tests and atomic installation verified.
- [ ] Offline repository cache / descriptor and archive validation verified.
- [x] Supplied TikTok 48.0.4 APK patched twice in a bounded build; source hash, Application/factory, launcher, providers, runtime DEX count and bootstrap call count checked. See [TikTok acceptance](TIKTOK_VERIFICATION.md).
- [ ] TikTok runtime, modules, restart and ART hooks verified on a supported ARM device. A local TikTok 48.0.4 APK is available for static patch/repatch checks; those do not establish device compatibility.
- [x] Region module source implements config-driven Android telephony overrides and a packaged DEX; JVM tests verify the mapping.
- [ ] Region hooks and configuration delivery verified end-to-end in TikTok on a supported ARM device; source implementation is not device acceptance.
- [ ] Compatibility matrix populated from actual device runs.
- [x] GitHub Pages store source, descriptor validation and scheduled catalog build implemented.
- [ ] GitHub Pages deployment run and populated with a real author repository.

## Acceptance rules

1. Keep unavailable or unverified functions visibly unavailable; never show a fake success state.
2. Record the Android/API level, device/build, ABI, input hashes and app/runtime versions for every integration result.
3. A demo-host result does not count as a TikTok result.
4. Do not place proprietary/user-provided APKs, signing secrets, local SDK state or private crash reports in Git.
5. Production signing and module publisher signatures require an explicit, reviewed format and key-management design.

## Device-dependent blockers

To close B-001, collect the failing device model, Android version, installed app version and unfiltered startup `logcat`/stack trace. For TikTok integration, choose a specific user-provided APK and target device/ABI. No target device is currently attached to the development environment.
