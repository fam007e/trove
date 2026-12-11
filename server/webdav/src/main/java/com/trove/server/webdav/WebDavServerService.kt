package com.trove.server.webdav

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.trove.core.fs.utils.ServerForeground
import android.util.Log
import com.trove.core.crypto.auth.CredentialManager
import com.trove.core.crypto.auth.ServerLogin
import com.trove.core.fs.LocalFileItem
import com.trove.core.fs.utils.NetworkUtils
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import java.io.File
import org.mindrot.jbcrypt.BCrypt

class WebDavServerService : Service() {
    companion object {
        @Volatile var running = false
        const val DEFAULT_PORT = 8443

        /** Where the TLS identity lives; shared with the UI so it can show the fingerprint. */
        fun certificateDir(context: android.content.Context): File = File(context.filesDir, "webdav-tls")
    }
    private var server: NettyApplicationEngine? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServerForeground.enter(this, DEFAULT_PORT, "WebDAV (HTTPS) server running")
        val port = intent?.getIntExtra("port", DEFAULT_PORT) ?: DEFAULT_PORT
        val rootPath = intent?.getStringExtra("rootPath") ?: "/sdcard"
        
        if (server == null) {
            startWebDavServer(port, rootPath)
            running = true
        }
        return START_NOT_STICKY
    }

    private fun startWebDavServer(port: Int, rootPath: String) {
        ServerLogin.getOrCreate(this)
        val credentialManager = CredentialManager(this)
        val rootFile = LocalFileItem(File(rootPath))
        // HTTPS only: the Basic-auth password never crosses the network in the clear.
        val identity = ServerCertificate.loadOrCreate(certificateDir(this))
        val keyPassword = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }.toCharArray()
        val environment = applicationEngineEnvironment {
            sslConnector(
                keyStore = identity.toKeyStore(keyPassword),
                keyAlias = ServerCertificate.ALIAS,
                keyStorePassword = { keyPassword },
                privateKeyPassword = { keyPassword },
            ) {
                this.port = port
                this.host = "0.0.0.0"
            }
            module {
            install(Authentication) {
                basic("webdav") {
                    realm = "Trove WebDAV"
                    validate { credentials ->
                        val expectedHash = credentialManager.getHash(credentials.name)
                        if (expectedHash != null && BCrypt.checkpw(credentials.password, expectedHash)) {
                            UserIdPrincipal(credentials.name)
                        } else {
                            null
                        }
                    }
                }
            }
            
            routing {
                authenticate("webdav") {
                    configureWebDavRoutes(rootFile)
                }
            }
            }
        }
        server = embeddedServer(Netty, environment).start(wait = false)
        Log.i("WebDavServer", "HTTPS server started on port $port, certificate ${identity.fingerprintSha256}")
    }

    override fun onDestroy() {
        running = false
        server?.stop(1000, 5000)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
