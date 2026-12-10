package com.trove.core.net.cloud

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * RFC 6749 section 10.12 `state`: a per-flow random value that must come back unchanged on the
 * redirect. Without it any app (or web page) that can fire the redirect URI can feed our
 * token exchange a code of its choosing. PKCE limits the damage; state closes the door.
 */
internal object OAuthState {
    private val random = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return PkceUtils.base64UrlEncode(bytes)
    }

    /** Constant-time; a missing value on either side never matches. */
    fun matches(expected: String?, received: String?): Boolean =
        expected != null && received != null &&
            MessageDigest.isEqual(expected.toByteArray(), received.toByteArray())
}
