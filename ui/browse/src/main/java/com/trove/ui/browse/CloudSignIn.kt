package com.trove.ui.browse

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.trove.core.crypto.keystore.RawKeystoreVault
import com.trove.core.net.NetworkConnectionFactory.Protocol
import com.trove.core.net.cloud.CloudProviders
import com.trove.core.net.cloud.OAuthTokenEngine
import com.trove.core.net.cloud.OAuthTokens

/**
 * The browser half of OAuth 2.0 + PKCE: open the consent page, receive the
 * redirect (CloudAuthActivity), and keep the tokens sealed by the Keystore.
 */
object CloudSignIn {
    /** The sign-in waiting for its redirect. Lost if the process dies: retry. */
    private var pending: Pair<String, OAuthTokenEngine>? = null

    fun isOAuth(protocol: Protocol) =
        protocol == Protocol.GOOGLE_DRIVE || protocol == Protocol.DROPBOX || protocol == Protocol.ONEDRIVE

    /** An engine with restored tokens, or null after sending the user to sign in. */
    fun engineOrSignIn(context: Context, protocol: Protocol, clientId: String): OAuthTokenEngine? {
        val config = when (protocol) {
            Protocol.GOOGLE_DRIVE -> CloudProviders.googleDrive(clientId)
            Protocol.DROPBOX -> CloudProviders.dropbox(clientId)
            else -> CloudProviders.oneDrive(clientId)
        }
        val key = "oauth_${protocol.name}_$clientId"
        val app = context.applicationContext
        val engine = OAuthTokenEngine(config)
        // Providers may rotate the refresh token, so persist every change.
        engine.onTokens = { save(app, key, it) }

        val stored = RawKeystoreVault.decryptFromPrefs(app, key)?.toString(Charsets.UTF_8)?.split("\n")
        if (stored != null && stored.size == 3) {
            engine.restoreTokens(stored[0], stored[1].ifEmpty { null }, stored[2].toLong())
            return engine
        }
        pending = key to engine
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(engine.buildAuthorizeUrl())))
        return null
    }

    suspend fun complete(redirect: Uri): Result<Unit> {
        val (_, engine) = pending
            ?: return Result.failure(IllegalStateException("Sign-in expired, connect again"))
        // The redirect is "com.trove.app:/oauth/x?code=…", parsed as a plain string.
        val params = Uri.parse("https://x/?" + redirect.toString().substringAfter('?', ""))
        val code = params.getQueryParameter("code")
            ?: return Result.failure(IllegalStateException("Sign-in was cancelled"))
        return engine.exchangeCode(code, params.getQueryParameter("state")).map { pending = null }
    }

    fun signOut(context: Context, protocol: Protocol, clientId: String) {
        context.getSharedPreferences(com.trove.core.crypto.VaultConstants.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove("oauth_${protocol.name}_$clientId").apply()
    }

    private fun save(context: Context, key: String, tokens: OAuthTokens) {
        val line = "${tokens.accessToken}\n${tokens.refreshToken.orEmpty()}\n${tokens.expiresAtMillis}"
        RawKeystoreVault.encryptToPrefs(context, key, line.toByteArray(Charsets.UTF_8))
    }
}
