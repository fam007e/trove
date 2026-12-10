package com.trove.core.net

import com.trove.core.fs.FileItem
import com.trove.core.fs.Result
import com.trove.core.net.cloud.DropboxFileItem
import com.trove.core.net.cloud.GoogleDriveFileItem
import com.trove.core.net.cloud.MediaFireFileItem
import com.trove.core.net.cloud.OAuthTokenEngine
import com.trove.core.net.cloud.OneDriveFileItem
import com.trove.core.net.cloud.TeraBoxFileItem
import io.ktor.client.plugins.auth.providers.BasicAuthCredentials
import io.ktor.client.plugins.auth.providers.basic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Connection factories turning host/port/credentials into a browsable root
 * [FileItem] for each protocol. Clean-room composition of the existing
 * session/FileItem classes; sessions stay open for the tab's lifetime.
 */
object NetworkConnectionFactory {

    enum class Protocol(val defaultPort: Int, val label: String) {
        FTP(21, "FTP"),
        SFTP(22, "SFTP"),
        SMB(445, "SMB"),
        WEBDAV(80, "WebDAV"),
        MEDIAFIRE(443, "MediaFire"),
        TERABOX(443, "TeraBox (ndus)"),
        GOOGLE_DRIVE(443, "Google Drive"),
        DROPBOX(443, "Dropbox"),
        ONEDRIVE(443, "OneDrive")
    }

    data class ConnectionSpec(
        val protocol: Protocol,
        val host: String,
        val port: Int,
        val user: String,
        val password: String,
        /** Path component: remote path (FTP/SFTP), share (SMB: "share"), base path (WebDAV). */
        val path: String
    )

    /** Set by the UI before connecting. SFTP refuses to run without it. */
    @Volatile var hostKeyPins: HostKeyPins? = null

    suspend fun connect(spec: ConnectionSpec, oauth: OAuthTokenEngine? = null): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            when (spec.protocol) {
                Protocol.FTP -> connectFtp(spec)
                Protocol.SFTP -> connectSftp(spec)
                Protocol.SMB -> connectSmb(spec)
                Protocol.WEBDAV -> connectWebDav(spec)
                Protocol.MEDIAFIRE -> MediaFireFileItem.authenticate(spec.user, spec.password)
                Protocol.TERABOX -> Result.Success(TeraBoxFileItem.root(spec.password.ifEmpty { spec.user }))
                Protocol.GOOGLE_DRIVE, Protocol.DROPBOX, Protocol.ONEDRIVE -> {
                    // Without tokens every request would fail later with a vaguer error.
                    if (oauth?.tokens == null) {
                        Result.Failure(IllegalStateException("Sign in to ${spec.protocol.label} first"))
                    } else {
                        Result.Success(
                            when (spec.protocol) {
                                Protocol.GOOGLE_DRIVE -> GoogleDriveFileItem.root(oauth)
                                Protocol.DROPBOX -> DropboxFileItem.root(oauth)
                                else -> OneDriveFileItem.root(oauth)
                            }
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    private fun connectFtp(spec: ConnectionSpec): Result<FileItem> {
        val client = FTPClient()
        client.connectTimeout = TimeUnit.SECONDS.toMillis(10).toInt()
        client.connect(spec.host, spec.port)
        client.login(spec.user, spec.password)
        client.enterLocalPassiveMode()
        client.setControlEncoding("UTF-8")

        val session = SessionManager(client)
        val rootPath = spec.path.ifBlank { "/" }
        val rootFile = FTPFile().apply {
            name = ""
            type = FTPFile.DIRECTORY_TYPE
        }
        return Result.Success(FTPFileItem(session, rootFile, rootPath))
    }

    private fun connectSftp(spec: ConnectionSpec): Result<FileItem> {
        val ssh = net.schmizz.sshj.SSHClient()
        val pins = hostKeyPins
            ?: return Result.Failure(IllegalStateException("Host key store not configured"))
        var changedTo: String? = null
        ssh.addHostKeyVerifier(object : net.schmizz.sshj.transport.verification.HostKeyVerifier {
            override fun verify(hostname: String, port: Int, key: java.security.PublicKey): Boolean {
                val fingerprint = net.schmizz.sshj.common.SecurityUtils.getFingerprint(key)
                val ok = pins.accept(spec.host, spec.port, fingerprint)
                if (!ok) changedTo = fingerprint
                return ok
            }

            override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
        })
        ssh.connectTimeout = TimeUnit.SECONDS.toMillis(10).toInt()
        try {
            ssh.connect(spec.host, spec.port)
        } catch (e: java.io.IOException) {
            // Checked before the password is sent.
            changedTo?.let { return Result.Failure(HostKeyChangedException(spec.host, spec.port, it)) }
            throw e
        }
        ssh.authPassword(spec.user, spec.password)
        val sftp = ssh.newSFTPClient()

        val session = SessionManager(sftp)
        val rootPath = spec.path.ifBlank { "." }
        val attrs = sftp.stat(rootPath)
        if (attrs.type != net.schmizz.sshj.sftp.FileMode.Type.DIRECTORY) {
            sftp.close()
            ssh.disconnect()
            return Result.Failure(IllegalArgumentException("Remote path is not a directory"))
        }
        val name = rootPath.substringAfterLast('/').ifEmpty { rootPath }
        val parent = rootPath.trimEnd('/').substringBeforeLast('/').ifEmpty { "/" }
        val components = net.schmizz.sshj.sftp.PathComponents(parent, name, rootPath)
        val rootInfo = net.schmizz.sshj.sftp.RemoteResourceInfo(components, attrs)
        return Result.Success(SFTPFileItem(session, rootInfo, attrs))
    }

    private fun connectSmb(spec: ConnectionSpec): Result<FileItem> {
        // SMB1 has no secure negotiation, so a man in the middle can force a client down to it.
        // Refuse it; SMB 2.0.2 is the floor every maintained NAS and Windows since Vista speaks.
        val props = java.util.Properties().apply {
            setProperty("jcifs.smb.client.minVersion", "SMB202")
            setProperty("jcifs.smb.client.maxVersion", "SMB311")
        }
        val base = jcifs.context.BaseContext(jcifs.config.PropertyConfiguration(props))
        val ctx = base.withCredentials(
            jcifs.smb.NtlmPasswordAuthenticator(null, spec.user, spec.password)
        )
        val session = SessionManager(ctx)
        val share = spec.path.trim('/')
        val url = "smb://${spec.host}:${spec.port}/" + if (share.isEmpty()) "" else "$share/"
        val root = jcifs.smb.SmbFile(url, ctx)
        if (!root.exists()) {
            return Result.Failure(java.io.IOException("SMB path not found: $url"))
        }
        return Result.Success(SMBFileItem(session, root))
    }

    private fun connectWebDav(spec: ConnectionSpec): Result<FileItem> {
        WebDavEndpoint.refusal(spec.host, spec.port)?.let {
            return Result.Failure(java.io.IOException(it))
        }
        val client = io.ktor.client.HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
            install(io.ktor.client.plugins.auth.Auth) {
                basic {
                    credentials {
                        BasicAuthCredentials(username = spec.user, password = spec.password)
                    }
                    // Send the password up front, but only to the server that was configured:
                    // a redirect to another host must not receive it.
                    sendWithoutRequest { it.url.host.equals(spec.host, ignoreCase = true) }
                }
            }
        }
        val base = WebDavEndpoint.baseUrl(spec.host, spec.port)
        val path = "/" + spec.path.trim('/')
        val rootName = path.trim('/').substringAfterLast('/').ifEmpty { spec.host }
        return Result.Success(WebDavFileItem(client, base, path, rootName, _isDirectory = true))
    }
}
