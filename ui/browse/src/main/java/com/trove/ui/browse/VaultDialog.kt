package com.trove.ui.browse

import android.content.Context
import android.text.InputType
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import com.trove.core.crypto.VaultManager
import com.trove.core.fs.FileItem
import com.trove.core.fs.Result
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Unlocks the vault in [directory], or creates one in an empty folder. */
object VaultDialog {
    private const val MIN_LENGTH = 8

    fun show(activity: FragmentActivity, scope: CoroutineScope, directory: FileItem, onUnlocked: (FileItem) -> Unit) {
        val context: Context = activity
        scope.launch {
            val files = withContext(Dispatchers.IO) { directory.listFiles() }.getOrNull() ?: return@launch
            val exists = files.any { it.name == VaultManager.VAULT_META_FILE }
            // Existing files would stay plaintext while looking protected.
            if (!exists && files.isNotEmpty()) {
                toast(context, "Create a vault inside a new, empty folder, then copy files into it")
                return@launch
            }
            // Null when the vault does not exist yet; biometrics are offered after it is created.
            val id = if (exists) withContext(Dispatchers.IO) { VaultManager.vaultId(directory) }.getOrNull() else null
            prompt(activity, scope, directory, exists, id, onUnlocked)
        }
    }

    private fun prompt(
        activity: FragmentActivity, scope: CoroutineScope, directory: FileItem,
        exists: Boolean, knownId: String?, onUnlocked: (FileItem) -> Unit
    ) {
        val context: Context = activity
        fun field(label: String) = EditText(context).apply {
            hint = label
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val first = field("Passphrase")
        val second = field("Repeat passphrase")
        val biometricReady = knownId != null && VaultBiometrics.available(context) &&
            VaultBiometrics.isEnrolled(context, knownId)
        // The off-switch. Turning biometrics off takes effect with a correct passphrase, so a
        // stray tap cannot silently lock the owner out of the quick path, and a borrowed unlocked
        // phone cannot be used to remove it without the passphrase.
        val biometricToggle = if (biometricReady) CheckBox(context).apply {
            text = "Allow biometric unlock"
            isChecked = true
        } else null
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            addView(first)
            if (!exists) addView(second)
            biometricToggle?.let { addView(it) }
        }
        val builder = AlertDialog.Builder(context)
            .setTitle(if (exists) "Unlock vault" else "Create vault")
            .setMessage(
                if (exists) null
                else "There is no recovery: a forgotten passphrase means the files are lost. " +
                    "File names are not encrypted."
            )
            .setView(box)
            .setPositiveButton(if (exists) "Unlock" else "Create") { _, _ ->
                val passphrase = first.text.toString()
                if (!exists && (passphrase.length < MIN_LENGTH || passphrase != second.text.toString())) {
                    toast(context, "Passphrases must match and have at least $MIN_LENGTH characters")
                    return@setPositiveButton
                }
                scope.launch {
                    // Argon2id is deliberately slow, so keep it off the main thread.
                    val result = withContext(Dispatchers.Default) {
                        if (exists) VaultManager.unlockVault(directory, passphrase)
                        else VaultManager.createVault(directory, passphrase)
                    }
                    when (result) {
                        is Result.Success -> {
                            onUnlocked(result.value)
                            if (biometricToggle != null && !biometricToggle.isChecked && knownId != null) {
                                VaultBiometrics.forget(context, knownId)
                                toast(context, "Biometric unlock turned off for this vault")
                                return@launch
                            }
                            offerBiometrics(activity, scope, directory, passphrase, knownId)
                        }
                        is Result.Failure -> toast(context, "Vault: ${result.exception.message}")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
        if (biometricReady) {
            builder.setNeutralButton("Biometrics") { _, _ ->
                scope.launch {
                    when (val r = VaultBiometrics.unlock(activity, directory, knownId)) {
                        is Result.Success -> onUnlocked(r.value)
                        is Result.Failure -> toast(context, "Vault: ${r.exception.message}")
                    }
                }
            }
        }
        builder.show()
    }

    /** After a passphrase unlock or create: once, offer to skip the passphrase next time. */
    private fun offerBiometrics(
        activity: FragmentActivity, scope: CoroutineScope, directory: FileItem,
        passphrase: String, knownId: String?
    ) {
        if (!VaultBiometrics.available(activity)) return
        scope.launch {
            val id = knownId ?: withContext(Dispatchers.IO) { VaultManager.vaultId(directory) }.getOrNull() ?: return@launch
            if (VaultBiometrics.isEnrolled(activity, id)) return@launch
            AlertDialog.Builder(activity)
                .setTitle("Unlock with biometrics?")
                .setMessage("Next time you can open this vault with your fingerprint or face. The passphrase keeps working.")
                .setPositiveButton("Enable") { _, _ ->
                    scope.launch {
                        val key = withContext(Dispatchers.Default) { VaultManager.deriveKey(directory, passphrase) }
                        when (key) {
                            is Result.Failure -> toast(activity, "Biometrics: ${key.exception.message}")
                            is Result.Success -> when (val r = VaultBiometrics.enroll(activity, id, key.value)) {
                                is Result.Success -> toast(activity, "Biometric unlock enabled")
                                is Result.Failure -> toast(activity, "Biometrics not enabled: ${r.exception.message}")
                            }
                        }
                    }
                }
                .setNegativeButton("Not now", null)
                .show()
        }
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}
