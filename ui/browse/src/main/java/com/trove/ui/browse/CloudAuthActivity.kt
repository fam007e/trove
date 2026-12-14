package com.trove.ui.browse

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** Receives the OAuth redirect, stores the tokens and gets out of the way. */
class CloudAuthActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val redirect = intent?.data
        if (redirect == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            val message = CloudSignIn.complete(redirect).fold(
                onSuccess = { "Signed in. Tap Connect again to open it." },
                onFailure = { "Sign-in failed: ${it.message}" }
            )
            Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
