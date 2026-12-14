package com.trove.core.net.cloud

/**
 * Pre-configured OAuth 2.0 PKCE provider configs for supported cloud services.
 *
 * PEDAGOGICAL NOTES:
 *
 * Client IDs for PKCE (public) clients:
 * - Google: Create in Google Cloud Console → APIs & Services → Credentials
 *   → OAuth 2.0 Client IDs → "Android" type. No secret needed for PKCE.
 * - Dropbox: Create in Dropbox App Console. Enable PKCE. No secret needed.
 * - OneDrive: Register in Microsoft Azure AD → App Registrations.
 *   Enable "Mobile and desktop applications" platform. No secret for PKCE.
 * - Nextcloud: Register in the Nextcloud instance's OAuth admin panel.
 *
 * Trove bundles NO client IDs. The user registers their own app with the
 * provider and pastes its client ID into the "Add network place" dialog
 * (the ID is also the key under which the sealed tokens are stored). There
 * is no Gradle property for client IDs, so builds contain no provider
 * credentials and are identical for everyone (F-Droid reproducibility).
 *
 * Consequences for users: Google Drive needs a Google Cloud project, and a
 * project left in "Testing" status gets refresh tokens that expire after 7
 * days, so the user must sign in again weekly. Dropbox and Microsoft apps
 * have their own registration steps and limits.
 */
object CloudProviders {

    /**
     * Google Drive via OAuth 2.0 PKCE.
     *
     * Scope: full Drive access (`auth/drive`). A file manager must browse and
     * modify files it did not create; the narrower `drive.file` scope would
     * only show files this app created or opened, which defeats browsing.
     * Google treats `drive` as a restricted scope, so the user's own project
     * will show an "unverified app" warning at sign-in.
     */
    fun googleDrive(clientId: String): OAuthProviderConfig = OAuthProviderConfig(
        name = "Google Drive",
        authorizeUrl = "https://accounts.google.com/o/oauth2/v2/auth",
        tokenUrl = "https://oauth2.googleapis.com/token",
        clientId = clientId,
        scopes = "https://www.googleapis.com/auth/drive",
        redirectScheme = "com.trove.app",
        redirectPath = "/oauth/google"
    )

    /**
     * Dropbox via OAuth 2.0 PKCE.
     *
     * Dropbox natively supports PKCE since 2020.
     * Token endpoint returns short-lived access + long-lived refresh.
     */
    fun dropbox(clientId: String): OAuthProviderConfig = OAuthProviderConfig(
        name = "Dropbox",
        authorizeUrl = "https://www.dropbox.com/oauth2/authorize",
        tokenUrl = "https://api.dropboxapi.com/oauth2/token",
        clientId = clientId,
        scopes = "",  // Dropbox uses app-level scopes, not per-request
        redirectScheme = "com.trove.app",
        redirectPath = "/oauth/dropbox"
    )

    /**
     * OneDrive / Microsoft Graph via OAuth 2.0 PKCE.
     *
     * Uses the common (multi-tenant) Azure AD endpoint.
     * `Files.ReadWrite.All` gives read/write access to all of the user's files;
     * `offline_access` is what returns a refresh token.
     */
    fun oneDrive(clientId: String): OAuthProviderConfig = OAuthProviderConfig(
        name = "OneDrive",
        authorizeUrl = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize",
        tokenUrl = "https://login.microsoftonline.com/common/oauth2/v2.0/token",
        clientId = clientId,
        scopes = "Files.ReadWrite.All offline_access",
        redirectScheme = "com.trove.app",
        redirectPath = "/oauth/onedrive"
    )

    /**
     * Nextcloud via OAuth 2.0.
     *
     * Nextcloud's OAuth endpoint is at the instance URL.
     * The user provides their Nextcloud server URL at connection time.
     */
    fun nextcloud(instanceUrl: String, clientId: String): OAuthProviderConfig {
        val base = instanceUrl.trimEnd('/')
        return OAuthProviderConfig(
            name = "Nextcloud",
            authorizeUrl = "$base/index.php/apps/oauth2/authorize",
            tokenUrl = "$base/index.php/apps/oauth2/api/v1/token",
            clientId = clientId,
            scopes = "",  // Nextcloud uses app-level permissions
            redirectScheme = "com.trove.app",
            redirectPath = "/oauth/nextcloud"
        )
    }
}
