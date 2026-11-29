# Implementation status

This file distinguishes source code from tested product behavior. A feature is not marked complete merely because its screen or API exists.

## Baseline

- [x] Repository scaffold and project boundaries documented.
- [ ] Reproducible Android build verified in a configured SDK environment.
- [ ] TModules launch verified on a device.
- [ ] B-001 diagnosed from a real stack trace and fixed; ten-run device acceptance completed.
- [ ] Demo host DEX loading and method hook verified on a device.
- [ ] Module archive negative tests and atomic installation verified.
- [ ] Offline repository cache / descriptor and archive validation verified.
- [ ] TikTok patcher: not implemented/verified until a supported user-provided APK profile exists.
- [ ] Region module and in-app manager: not implemented/verified until a version adapter and measurable behavior exist.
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
