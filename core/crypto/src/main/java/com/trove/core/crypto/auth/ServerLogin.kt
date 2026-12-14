package com.trove.core.crypto.auth

import android.content.Context
import com.trove.core.crypto.keystore.RawKeystoreVault
import org.mindrot.jbcrypt.BCrypt

/**
 * The login shared by the embedded servers. A password that ships inside the
 * source is public, so each install generates its own on first use.
 */
object ServerLogin {
    const val USER = "admin"
    private const val PLAIN_KEY = "server_password"

    data class Login(val user: String, val password: String)

    @Synchronized
    fun getOrCreate(context: Context): Login {
        val credentials = CredentialManager(context)
        val saved = RawKeystoreVault.decryptFromPrefs(context, PLAIN_KEY)?.toString(Charsets.UTF_8)
        if (saved != null && credentials.getHash(USER) != null) return Login(USER, saved)

        // Also replaces the old admin/admin hash left by earlier versions.
        val password = PasswordGenerator.generate()
        credentials.storeHash(USER, BCrypt.hashpw(password, BCrypt.gensalt()))
        RawKeystoreVault.encryptToPrefs(context, PLAIN_KEY, password.toByteArray(Charsets.UTF_8))
        return Login(USER, password)
    }
}
