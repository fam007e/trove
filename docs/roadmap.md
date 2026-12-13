---
title: Roadmap
---

# Roadmap

An honest list of what is **not** done yet — kept public on purpose.

## Functionality

- **Undo** for destructive operations (currently: recycle bin + permanent-delete confirmations, no undo stack).
- **App lock** (biometric/PIN gate for the whole app; biometrics exist only for vault keys today).
- **APK uninstall from the browser** (install works via the system installer; uninstall is available only through the Cleaner's AppControl, via the system dialog).
- **Live filter** (as-you-type filtering; current filter applies on submit) and **send log** (diagnostics export).
- **MediaStoreFileItem depth**: breadcrumb navigation and back behavior inside MediaStore categories are limited (flat category lists, no path jail).
- **Settings depth**: theme/skins, per-storage view settings, server configuration pages.
- **Dual-pane polish**: pane swap, per-pane sort/view overrides.
- **Cloud OAuth client IDs**: none are bundled. Users enter their own, registered with redirect URI `com.trove.app:/oauth/<google|dropbox|onedrive>`. Verify each provider end to end before advertising it.
- **Root tools**: chmod/chown/ownership UI, su-terminal wrapper, root bookmark of `/` (the Cleaner already runs a hardened direct-`su` path; the browse side remains Shizuku-based).
- **Cross-backend move performance**: falls back to copy+delete for backends without native rename.
- **Cleaner follow-ups**: the Deduplicator compares content + file name only — deep metadata diffs (EXIF/ID3 between byte-identical copies) are future work; the Scheduler only checks and notifies (it never cleans unattended, by design); recycle-bin routing does not apply to Cleaner deletions outside user storage; Squeezer has no video/audio support and no batch undo. (The accessibility automation is implemented and device-verified.)
- **Device verification owed** for the newer tools: Swiper deletion, Squeezer replace mode, System Cleaner empty-folder removal, AppControl root actions, the Scheduler job and its notifications, the uninstall-watcher broadcast, cloud upload/move, WebDAV over HTTPS, and API 36 behavior (back gesture, edge-to-edge) on Android 16. They have unit tests for their decision logic and pass `lint`, but have not been run on a handset.
- **RAR**: `.rar` files are recognized by name only; there is no decoder.

## Distribution

- First tagged release + GitHub Release with signed APK (see [Releases](releases.md) checklist).
- F-Droid: first `Builds:` entry once the first tag exists; metadata file is ready.
- GitHub Pages docs site: works after enabling Pages (Source: GitHub Actions).

## Engineering

- Instrumented (on-device) test suite for SAF/privilege flows — currently covered by unit tests + manual device verification.
- Baseline profiles for cold-start.
- Target API 37 (Android 17) once its behavior changes have been audited; Google Play only requires API 36 for now.
- Per-module kdoc pass; public APIs of `:core:fs` and `:feature:*` deserve doc comments.
