package com.trove.ui.browse

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.util.Base64
import androidx.fragment.app.FragmentActivity
import com.trove.core.crypto.VaultConstants
import com.trove.core.crypto.VaultFileItem
import com.trove.core.crypto.VaultManager
import com.trove.core.crypto.biometric.BiometricVaultGate
import com.trove.core.fs.FileItem
import com.trove.core.fs.Result
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Lets a vault be opened with a fingerprint or face instead of retyping the
 * passphrase. The vault's key is sealed with a hardware-backed Keystore key that
 * only releases after a strong biometric prompt. The passphrase always still works.
 *
 * Adding a fingerprint to the phone invalidates that Keystore key by design; the
 * stored entry is then dropped and the passphrase is asked for again.
 */
object VaultBiometrics {
    private fun prefs(context: Context) =
        context.getSharedPreferences(VaultConstants.PREFS_NAME, Context.MODE_PRIVATE)

    private fun ivKey(id: String) = "bio.$id.iv"
    private fun blobKey(id: String) = "bio.$id.key"

    fun available(context: Context): Boolean = BiometricVaultGate.canAuthenticate(context)

    fun isEnrolled(context: Context, id: String): Boolean = prefs(context).contains(blobKey(id))

    fun forget(context: Context, id: String) {
        prefs(context).edit().remove(ivKey(id)).remove(blobKey(id)).apply()
    }

    /** Seals [key] behind a biometric prompt and remembers it for vault [id]. */
    suspend fun enroll(activity: FragmentActivity, id: String, key: SecretKey): Result<Unit> {
        val raw = key.encoded
        return try {
            when (val sealed = BiometricVaultGate.encryptMasterKey(activity, raw)) {
                is Result.Failure -> Result.Failure(sealed.exception)
                is Result.Success -> {
                    val (iv, blob) = sealed.value
                    prefs(activity).edit()
                        .putString(ivKey(id), Base64.encodeToString(iv, Base64.NO_WRAP))
                        .putString(blobKey(id), Base64.encodeToString(blob, Base64.NO_WRAP))
                        .apply()
                    Result.Success(Unit)
                }
            }
        } finally {
            raw.fill(0)
        }
    }

    /** Asks for the biometric and opens [directory] with the key it releases. */
    suspend fun unlock(activity: FragmentActivity, directory: FileItem, id: String): Result<VaultFileItem> {
        val p = prefs(activity)
        val iv = p.getString(ivKey(id), null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        val blob = p.getString(blobKey(id), null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        if (iv == null || blob == null) return Result.Failure(IllegalStateException("Biometrics not set up for this vault"))

        return when (val released = BiometricVaultGate.decryptMasterKey(activity, iv, blob)) {
            is Result.Success -> {
                val raw = released.value
                try {
                    VaultManager.unlockWithKey(directory, SecretKeySpec(raw, "AES"))
                } finally {
                    raw.fill(0)
                }
            }
            is Result.Failure -> {
                val invalidated = generateSequence(released.exception) { it.cause }
                    .any { it is KeyPermanentlyInvalidatedException }
                if (invalidated) {
                    forget(activity, id)
                    BiometricVaultGate.deleteBiometricKey()
                    Result.Failure(SecurityException("Your biometrics changed. Unlock with the passphrase."))
                } else {
                    released
                }
            }
        }
    }
}
