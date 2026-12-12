package com.trove.app

import android.app.Application

/**
 * No custom security provider: since Android 10 (our minSdk) the platform's own Conscrypt
 * provides TLS 1.3, and it is patched through system updates, which a bundled copy is not.
 */
class AppImpl : Application()
