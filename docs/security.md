---
title: Security model
---

# Security model

## Permissions

| Permission | Why |
| --- | --- |
| `MANAGE_EXTERNAL_STORAGE` | Full shared-storage access; the app routes the user through the system "All files access" panel on first run and degrades to SAF-only if declined |
| `moe.shizuku.manager.permission.API_V23` | Privilege service over Shizuku |
| `QUERY_ALL_PACKAGES` | The Cleaner enumerates installed packages (App Cleaner caches, Corpse Finder's installed-set diff). Without it, API 30+ package visibility filters the list to nothing |
| `com.termux.permission.RUN_COMMAND` | **Runtime (dangerous)** — requested on first "Open in terminal"; opens a bash session at the browsed folder via Termux's official API |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `WAKE_LOCK` | Media playback service and the embedded servers' foreground service |
| `REQUEST_DELETE_PACKAGES` | AppControl hands an app to the **system** uninstaller; the system shows its own confirmation, Trove never uninstalls silently |
| `RECEIVE_BOOT_COMPLETED` | Re-arms the Scheduler's periodic job after a reboot (only if the Scheduler is switched on) |
| `POST_NOTIFICATIONS` | Runtime permission (Android 13+) for the Scheduler and uninstall-watcher notifications |
| `INTERNET` / `ACCESS_NETWORK_STATE` / `CHANGE_WIFI_STATE` | Network/cloud backends and embedded servers |
| `ACCESS_SUPERUSER` | Declared for the privilege layer on rooted devices (legacy superuser managers). Note: the Cleaner's direct `su` path needs no app permission — access is granted by Magisk/another su manager at runtime |

No telemetry, no analytics, no tracking SDKs.

## Privilege service

`:privilege` exposes a Shizuku user service (`daemon = false`) with a minimal AIDL surface (`stat`, `listFiles`, `openFile`, `rename`, `delete`, `mkdir`). Every binder call validates the **caller UID** and rejects anything other than Trove's own UID. Privilege scope equals the Shizuku instance: shell-UID (ADB) for most of the system, UID 0 when Shizuku is started with root. The service dies with Shizuku; no root daemon is left behind.

## Encrypted vault

`:core:crypto` implements a chunked **AES-256-GCM** streaming AEAD format with **Argon2id** key derivation. A stream is accepted only if it ends in an authenticated final chunk, and unlocking verifies the passphrase. Create or unlock a vault from the overflow menu.

Limits: file and folder names and sizes are not encrypted; there is no passphrase recovery; sharing is disabled inside a vault. The built-in image and PDF viewers open a vault file by decrypting a short-lived **plaintext copy** into the app's private cache (`VaultTempFiles`), which is purged when you return to the browser and again on the next start. That copy is private to the app but is plaintext on disk while a file is open; a rooted device or a crash can leave it until the next purge, so use the viewers only where that is acceptable. Biometric unlock is optional per vault: enrolled from the unlock dialog and removable there with the "Allow biometric unlock" box plus the passphrase.

## Network trust

Servers use a per-install random password. FTP is unencrypted (use SFTP when you need encryption). WebDAV serves HTTPS only, with a self-signed P-256 certificate created on first start (valid 397 days, renewed automatically, private key kept in app-private storage); the server dialog shows its SHA-256 fingerprint, which a client must display before you accept the certificate. The SFTP client pins host keys on first use. Saved passwords and OAuth tokens are sealed with the Android Keystore.

## Cleaner & root shell

The Cleaner (`:feature:cleaner`) can reach private app data through a direct `su` shell. Its hardening:

- **Two paths, clearly split.** Public storage is handled with ordinary file APIs under the all-files grant. Private areas (`/data/data`, `/data/app-lib`) and FUSE-blocked backing stores (`/data/media/0`) are only touched through `RootShell`, which exists only when the user grants Trove superuser via Magisk (or another su manager).
- **Global namespace.** `su` is spawned with Magisk's `-M` flag so commands run in the device's global mount namespace; a plain-`su` fallback covers su implementations without the flag. Without `-M`, su silently inherits the app's isolated namespace and scans would see only Trove's own data dir.
- **Framed protocol.** One persistent `su` process; each command is wrapped in echo sentinels (`ShellProtocol`) so output and exit codes are matched per command and cross-talk between commands is impossible. A deadline tears the session down — this is also what re-arms a pending Magisk grant prompt instead of hanging.
- **Name validation before the shell.** Everything interpolated into a root command comes from directory listings or PackageManager and must pass `PackageNameValidator` (strict package-name grammar) and shell quoting. Fixed system paths (`/data/system/dropbox`, `/data/tombstones`, `/data/anr`) are compile-time constants, and their contents must match a conservative filename grammar before deletion is offered.
- **Preview-first.** Nothing is deleted from a scan directly: results are listed, the user selects, and an explicit confirmation dialog with a path preview is required. Corpse deletion **does not** go through the recycle bin — `/data` has no trash semantics, so the dialog states it is permanent. A re-check of the installed-package set immediately before deletion prevents racing an app that was installed after the scan. The Deduplicator refuses to delete every copy in a group.
- **No symlink following.** Every deletion in the app and the privilege service goes through `SafeDelete` (java.nio, `NOFOLLOW_LINKS`). Kotlin's `File.deleteRecursively()` follows symlinks, so a folder holding a link to another folder used to wipe the target; links are now removed as links.
- **Corpse Finder is conservative.** A candidate name must look like an application id (it contains a `.`), so ordinary user folders such as `Backup` are never offered. `Android/media`, which holds the user's own photos and documents, is scanned only when the user enables it, and apps removed with their data kept count as installed.
- **System Cleaner.** Standard folders (DCIM, Download, Pictures, ...) are never reported as empty; empty folders are removed with a plain non-recursive `rmdir`, deepest first, so a file that arrived after the scan is never deleted; a folder holding a symlink counts as non-empty. User-written filters match files only, run inside the user's storage, and their regexes run under a time budget so a pathological pattern cannot hang a scan.
- **Accessibility automation scope.** The automation service (`TroveAutomationService`) exists for root-less cache clearing. It only reacts to windows of `com.android.settings`, only performs clicks the planner identified (the "Storage & cache" row and the "Clear cache" button), and only while a clean is actively running; it never reads or acts on any other app's UI and stops when the queue is done.

## Storage tools

- **Scheduler** (`JobScheduler`, off by default): periodically measures free space and, optionally, scans for junk, then posts a notification. It never deletes anything; cleaning always needs the user in the app.
- **Uninstall watcher** (off by default): a non-exported receiver for `PACKAGE_FULLY_REMOVED` that notifies you that the removed app may have left data behind.
- **AppControl**: protected packages cannot be disabled, force-stopped or uninstalled from the app: core system packages, Google Play services and the Play Store, and per device Trove itself, the current launcher and keyboard, and the default dialer and SMS app. Disable and force-stop need root; uninstall is always the system dialog.
- **Storage Analyzer / Swiper**: deletion is confined to user storage, never targets the storage root or the top-level `Android` folder itself, resolves the canonical parent (a `..` or a symlinked parent cannot escape), and requires an explicit confirmation showing count and size. Swiper deletes nothing while you swipe.
- **Squeezer**: saves smaller copies by default. *Replace originals* is a separate, confirmed mode: the new image is written to a temporary sibling, must be at least 5% smaller, and is swapped in atomically with the original modification time; any failure leaves the original untouched. Re-encoding removes metadata (EXIF, location); the orientation is applied to the pixels first.
- **Settings backup**: exports an allow-listed set of preferences only (view options, bookmarks, cleaner options, custom filters). Vault data, saved connections and cloud tokens are never read, written or restored, and a restore file is size-bounded and validated key by key.

## Recycle bin

Deletes default to a recycle bin (`.TroveTrash` + a restore index `.trove_trash_index.txt`) instead of unlinking. Permanent deletion always requires an explicit second confirmation ("This cannot be undone"). Inside the bin, delete means delete permanently and ⇄ restores to the original path.

## Embedded servers

FTP (2121), WebDAV (HTTPS, 8443) and SFTP (2222) servers run **only** when explicitly toggled from the ⋮ menu, show state as checkable menu entries, and are stopped the same way. They bind for the duration of the session and are never started on boot.

## SAF & Android/data

SAF (`ScopedFileItem`) covers other apps' folders, `Android/data`, removable media and permissionless persisted grants — needed even with all-files access. The system tree picker is launched at the current folder where possible; note the storage root itself is excluded by Android 11+ policy (the picker's disabled button there is system behavior, not an app bug).

## CI security audits

`.github/workflows/ci.yml` runs on every push/PR:

- **Dependency Review** (PRs): fails on newly added dependencies with severity ≥ high.
- **Trivy filesystem scan**: CRITICAL/HIGH CVEs, `--ignore-unfixed`.
- Unit + security + fuzz test suites, and the dual-pass reproducibility audit.

## Clean-room

No decompiled or proprietary code anywhere in the repository. Functionality is reimplemented from observed behavior and public documentation (file management behavior after MiXplorer; cleaning behavior after the public docs of established maintenance tools such as SD Maid SE); internal analyses of other apps are kept outside the repo and never versioned. See [UI parity & clean-room policy](ui-parity.md).

## Reporting

Security issues: open a restricted GitHub Security Advisory (Security tab → Report a vulnerability) rather than a public issue.
