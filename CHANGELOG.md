# Changelog

All notable changes to Trove are documented in this file.

## [v2026.12.11] - 2026-12-11 (`versionCode: 20261211`)

### Security & Data Safety
- Prevented copy/move from deleting or corrupting sources on failure and added collision-safe file replacement across local and remote backends (FTP, SFTP, SMB, WebDAV).
- Hardened vault stream/header validation, pre-unlock passphrase verification, and plaintext/ciphertext boundaries.
- Encrypted saved connection passwords via Android Keystore, added SFTP host-key pinning, enforced SMB2+, and blocked WebDAV Basic-auth over plain HTTP to non-local hosts.
- Replaced hardcoded embedded server credentials with per-install generated passwords, jailed server paths, and added HTTPS with self-signed cert fingerprint display for WebDAV.
- Verified OAuth `state` and serialized token refreshes; fixed failed cloud downloads deleting remote originals.
- Hardened cleaner (`su` timeouts, private cache paths, destructive filters off by default, dedupe re-verification) and tagger (atomic saves, bounded book metadata reads).

### Features & Improvements
- Added biometric vault unlock (with off-switch), menu-driven vault creation/unlock, and in-vault image/PDF viewing.
- Added Google Drive, Dropbox, and OneDrive uploads and OAuth sign-in wiring.
- Added transfer progress, cancellation, and rotation survival; added PDF/image viewer zoom, jump, resume, and slideshow.
- Raised `minSdk` to 30, restricted release ABIs to `arm64-v8a` and `armeabi-v7a`, and configured reproducible F-Droid metadata (`metadata/com.trove.app.yml`).
- Added PR rules/lint workflow, issue/PR templates, and Dependabot configuration.
