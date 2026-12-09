package com.trove.ui.browse

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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

    fun show(context: Context, scope: CoroutineScope, directory: FileItem, onUnlocked: (FileItem) -> Unit) {
        scope.launch {
            val files = withContext(Dispatchers.IO) { directory.listFiles() }.getOrNull() ?: return@launch
            val exists = files.any { it.name == VaultManager.VAULT_META_FILE }
            // Existing files would stay plaintext while looking protected.
            if (!exists && files.isNotEmpty()) {
                toast(context, "Create a vault inside a new, empty folder, then copy files into it")
                return@launch
            }
            prompt(context, scope, directory, exists, onUnlocked)
        }
    }

    private fun prompt(
        context: Context, scope: CoroutineScope, directory: FileItem,
        exists: Boolean, onUnlocked: (FileItem) -> Unit
    ) {
        fun field(label: String) = EditText(context).apply {
            hint = label
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val first = field("Passphrase")
        val second = field("Repeat passphrase")
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            addView(first)
            if (!exists) addView(second)
        }
        AlertDialog.Builder(context)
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
                        is Result.Success -> onUnlocked(result.value)
                        is Result.Failure -> toast(context, "Vault: ${result.exception.message}")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}
