---
title: Cloud storage setup
---

# Cloud storage setup

Trove can browse and upload to **Google Drive**, **Dropbox** and **OneDrive**, but it ships **no OAuth client IDs**. You register your own app with the provider (free, a few minutes) and paste its client ID into Trove. This keeps provider credentials out of the build, so every build is identical, and Trove talks only to the provider you set up. A client ID is public and is not a secret. No cloud service is contacted unless you add one.

> **Status:** these steps were written from the providers' documentation and Trove's code. Cloud sign-in has not yet been verified end to end on a device ([UI parity](ui-parity.md)). Provider consoles change their layout, so menu names may differ slightly. Treat a rejected redirect URI as the first thing to check.

MediaFire and TeraBox need no client ID: see [the last section](#mediafire-and-terabox).

## What you will paste into Trove

| Provider | Redirect URI (exact) | Permissions Trove asks for |
| --- | --- | --- |
| Google Drive | `com.trove.app:/oauth/google` | Full Drive access (`auth/drive`) |
| Dropbox | `com.trove.app:/oauth/dropbox` | Files and folders (see below) |
| OneDrive | `com.trove.app:/oauth/onedrive` | `Files.ReadWrite.All`, `offline_access` |

Trove's package name is `com.trove.app`.

## Google Drive

1. In the [Google Cloud Console](https://console.cloud.google.com/), create a project and enable the **Google Drive API**.
2. Set up the **OAuth consent screen** (Google Auth Platform) as **External** and add your own Google account as a **test user**.
3. Create credentials: **OAuth client ID**, type **Android**.
   - Package name: `com.trove.app`
   - SHA-1 certificate fingerprint: the fingerprint of the key that signed the Trove you installed. Get it from the APK with `apksigner verify --print-certs trove.apk` (use the "SHA-1 digest" line). An APK from F-Droid and one from the project's GitHub releases are signed with different keys, so use the one you actually installed.
   - Open **Advanced settings** and enable the **custom URI scheme** option. Google disables it by default for new Android clients, and Trove's redirect depends on it.
4. Copy the client ID (it ends in `.apps.googleusercontent.com`).

Things to know:

- Trove requests the full `drive` scope, because a file manager must see files it did not create. Google treats this as a restricted scope, so you will see an **"unverified app"** warning when you sign in. For your own account this is expected: choose **Advanced**, then continue.
- While the consent screen's publishing status is **Testing**, Google expires refresh tokens after **7 days**, so you would have to sign in again every week. Setting the status to **In production** removes the expiry, with the same warning screen. Unverified apps are limited to 100 users, which is not a problem for personal use.

## Dropbox

1. In the [Dropbox App Console](https://www.dropbox.com/developers/apps), choose **Create app**, then **Scoped access**, then **Full Dropbox**. (Choose **App folder** if you only want Trove to see one folder; Trove will then see only that folder.)
2. On the **Permissions** tab, enable `files.metadata.read`, `files.metadata.write`, `files.content.read` and `files.content.write` (and `account_info.read` if the console asks for it), then click **Submit**.
3. On the **Settings** tab, under **OAuth 2**, add the redirect URI `com.trove.app:/oauth/dropbox`. Dropbox may reject a non-HTTPS redirect URI; if it does, tell us in an [issue](https://github.com/fam007e/trove/issues), since this is the least verified step.
4. Copy the **App key**. Trove needs only the key, never the app secret.

## OneDrive

1. In the [Microsoft Entra admin center](https://entra.microsoft.com/), go to **App registrations** and choose **New registration**.
2. Under **Supported account types**, choose **Accounts in any organizational directory and personal Microsoft accounts**. Trove uses Microsoft's common endpoint, so a single-tenant registration will fail to sign in.
3. Under **Authentication**, add a platform: **Mobile and desktop applications**, then enter the custom redirect URI `com.trove.app:/oauth/onedrive`.
4. Still under **Authentication**, open **Advanced settings** and set **Allow public client flows** to **Yes**.
5. Under **API permissions**, add the Microsoft Graph **delegated** permissions `Files.ReadWrite.All` and `offline_access`.
6. Copy the **Application (client) ID** from the Overview page.

## Connect in Trove

1. Open the overflow menu, choose **Add network place…**, and pick **Google Drive**, **Dropbox** or **OneDrive**.
2. Paste the client ID into the **OAuth client ID** field and tap **Connect**. An empty field shows "A client ID is required".
3. Your browser opens the provider's consent page. Approve it. The browser returns to Trove with the message "Signed in. Tap Connect again to open it."
4. Tap **Connect** again. Your cloud storage opens as a normal folder.

Tokens are sealed with the Android Keystore and stored per client ID. To disconnect, remove the saved connection in Trove and revoke Trove's access in your provider's account security settings.

## If something goes wrong

| Symptom | Likely cause |
| --- | --- |
| Provider says "redirect URI mismatch" | The URI in the console is not exactly the one in the table above, or (Google) the custom URI scheme option is off. |
| Browser opens but never returns to Trove | Same as above, or no browser handled the `com.trove.app` redirect. Try again with a different default browser. |
| "Sign-in expired, connect again" | Android stopped Trove while you were in the browser. Start the sign-in again. |
| Google asks you to sign in every week | The consent screen is in **Testing** status (see above). |
| Google: "access blocked" | Your account is not listed as a test user on the consent screen. |

## MediaFire and TeraBox

- **MediaFire**: enter your account email and password. No client ID is needed.
- **TeraBox**: Trove uses the `ndus` session cookie from a signed-in browser session. Paste its value into the password field. This cookie gives full access to your account: treat it like a password and never share it. Signing out of TeraBox in the browser invalidates it.
