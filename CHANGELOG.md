# Changelog

All notable changes to Trove are documented in this file.

## [Unreleased]

### Changed
- **Breaking:** `minSdk` raised to 30 (Android 11). Devices on older Android versions can no longer install the app.
- **Breaking:** WebDAV over plain HTTP is rejected for non-local hosts. Loopback, `localhost`, `.local`, private-network (RFC 1918) and link-local endpoints still work over HTTP.
- Release builds are restricted to the `arm64-v8a` and `armeabi-v7a` ABIs.

### Security & Data Safety
- Prevented copy/move from deleting or corrupting sources on failure and added collision-safe file replacement across local and remote backends (FTP, SFTP, SMB, WebDAV).
- Added `SafeDelete` (`java.nio`, no symlink following). Kotlin's `deleteRecursively()` follows symlinks, so a folder containing a link could wipe the link's target. Java-side recursive deletion paths in local files, the privileged service, Corpse Finder, System Cleaner, Storage Analyzer and `FsWalk` now use it; root-backed cleaner deletion runs through validated shell commands. Single-file and empty-directory removals remain direct and non-recursive.
- Hardened vault stream/header validation, pre-unlock passphrase verification, and plaintext/ciphertext boundaries.
- Encrypted saved connection passwords via Android Keystore, added SFTP host-key pinning, and enforced SMB2+.
- Replaced hardcoded embedded server credentials with per-install generated passwords, jailed server paths, and added HTTPS with self-signed cert fingerprint display for WebDAV.
- Verified OAuth `state` and serialized token refreshes; fixed failed cloud downloads deleting remote originals.
- Hardened the cleaner (`su` timeouts, private cache paths, destructive filters off by default, dedupe re-verification) and tagger (atomic saves, bounded book metadata reads).
- Corpse Finder: package-like names must contain a dot, `Android/media` is skipped unless enabled, and apps that are uninstalled but still have data are treated as installed.
- System Cleaner: standard user folders (DCIM, Download, etc.) are never reported as empty. Emptiness is checked bottom-up, only empty directories are removed (deepest first), and symlinks count as content.
- App Cleaner: zero-size rows are kept when not running as root, and the freed-bytes figure reflects what was actually deleted.
- Fixed a race in the transfer-progress cancel path.

### Features & Improvements
- Added a biometric unlock off-switch, menu-driven vault creation/unlock, and in-vault image/PDF viewing.
- Added uploads to Google Drive, Dropbox and OneDrive, and OAuth sign-in wiring. Trove bundles no OAuth client IDs: you register your own app with the provider and enter its client ID when adding the connection.
- Added transfer progress, cancellation, and rotation survival; added PDF/image viewer zoom, jump, resume, and slideshow.
- Added custom System Cleaner filters (glob, regex, extension, scope, size, age) with a time-budgeted regex and JSON import/export.
- Added Storage Analyzer, free-space history and a Space report.
- Added AppControl (root disable/force-stop with a protected-package set).
- Added a Scheduler (notifies only, never deletes) and an uninstall watcher.
- Added config backup/restore (an allow-list of preferences; never the vault, tokens or connections).
- Added Swiper (keep/delete with undo and a confirmed deletion step).
- Added Squeezer (image compression, copy by default, explicit replace).

### Build & Docs
- Configured reproducible F-Droid metadata (`metadata/com.trove.app.yml`), including the `NonFreeNet` anti-feature for the optional cloud backends.
- Bumped AGP to 9.5.3 and Gradle to 9.9.4 (wrapper jar verified, distribution pinned with `distributionSha256Sum`). Dependency-verification metadata was regenerated with additions only.
- Raised `compileSdk` and `targetSdk` to 36 (Google Play requirement from 2026-08-31).
- Added a PR rules/lint workflow, issue/PR templates and Dependabot configuration. Pinned all third-party GitHub Actions to commit SHAs, set `persist-credentials: false` on checkouts, added job timeouts and a full test-report upload to CI, and added `keystore.properties` to the PR forbidden-file check.
- Aligned the README and docs with the code (archive support, SFTP client, vault viewer behavior, test count, versions) and documented dependency verification and the storage-tool security model.

## [v2026.11.21] - 2026-11-21 (`versionCode: 20261121`)

Initial release.

### File management
- Added a unified virtual filesystem (`FileItem`) covering local storage, SAF, FTP, SFTP, SMB, WebDAV, cloud services, archive contents and the encrypted vault.
- Added dual-pane browsing with per-pane tabs, cross-pane copy/move, tab close by long-press, breadcrumb navigation and a disk-usage bar.
- Added thumbnails for images, video and PDF (page 1), lazy folder sizes, sorting, a hidden-files toggle, new-folder creation, and an open-any-file fallback via `FileProvider`.
- Added selection operations, search, bookmarks, settings and extract-all.
- Added a built-in text editor with atomic saves and an unsaved-changes guard.
- Added archive browsing and extraction for ZIP, 7Z, TAR, GZ, BZ2 and XZ.
- Added an image viewer, PDF viewer, Media3 player and metadata tagger for audio, image, video and ebook files.

### Network & cloud
- Added network places with remote tabs, plus FTP, SFTP and WebDAV servers and Termux integration.
- Added cloud backends for Google Drive, Dropbox and OneDrive (OAuth 2.0 PKCE per RFC 7636), MediaFire (email/password) and TeraBox (`ndus` session cookie).
- Added a TOTP challenge interface for interactive two-factor verification.

### Storage cleaning
- Added App Cleaner (public and private caches), Corpse Finder (leftovers of uninstalled apps), Deduplicator (staged size/head/full SHA-256 hashing and name matching, keeps the oldest copy with per-copy override) and System Cleaner (toggleable filters, including root-only crash, tombstone and ANR files).
- Added a persistent root shell with a sentinel-framed protocol, a Magisk `su -M` fix, and package-name validation before every interpolation.
- Added accessibility-service automation for clearing caches without root.

### Security
- Added an encrypted vault using chunked AES-256-GCM with Argon2id key derivation.
- Added an Android 11+ all-files-access prompt on startup, with a SAF-only fallback (without the grant, Android hides files and shows only folders).
- Added Zip Slip protection (CVE-2018-1002201), null-byte rejection and jail-root escape prevention in path resolution (CWE-626, CWE-22), and XXE-hardened WebDAV XML parsing (CWE-611).
- Added vault fuzz tests (bit flips, header and version tampering, chunk replay, tag truncation).
- Added a privilege layer for root and Shizuku with caller UID validation and path canonicalization.

### Build & release
- Added reproducible builds to F-Droid standards, with `SOURCE_DATE_EPOCH` derived from the latest commit and a CI dual-pass hash comparison.
- Added tag-driven versioning: `vYYYY.MM.DD` tags set `versionName` and `versionCode=YYYYMMDD`.
- Added CI that builds an unsigned APK and fails if the artifact is signed. The release keystore never enters CI; signing is a local step with a certificate-fingerprint guard and GPG signatures.
- Added CI jobs for unit tests, CVE and dependency scanning (Trivy and Dependency Review), and F-Droid metadata and lint checks.
- Removed the unused `junrar` dependency (F-Droid scanner flagged its UnRAR non-free licence clause).
- Added R8 keep rules for `androidx.work`, Room and `androidx.startup`. Without them the release build crashed on launch.
- Fixed release crashes caused by a theme not derived from `Theme.AppCompat`.
- Added the Nordic Dark theme, a custom launcher icon (with adaptive-icon insets) and subtle touch and navigation animations.
- Added the documentation site (Jekyll, GitHub Pages).
