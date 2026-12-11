package com.trove.server.webdav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

class ServerCertificateTest {
    private fun dir() = Files.createTempDirectory("trove-tls").toFile()
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun generatedCertificateIsValidSelfSignedAndUsableForTls() {
        val c = ServerCertificate.loadOrCreate(dir())
        c.certificate.verify(c.certificate.publicKey)
        c.certificate.checkValidity()
        assertEquals("CN=Trove WebDAV", c.certificate.subjectX500Principal.name)
        assertTrue(c.fingerprintSha256.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
        // The keystore must work with a real JSSE server context.
        val pw = "x".toCharArray()
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(c.toKeyStore(pw), pw) }
        SSLContext.getInstance("TLS").init(kmf.keyManagers, null, null)
    }

    @Test
    fun fingerprintIsStableAcrossRestarts() {
        val d = dir()
        val first = ServerCertificate.loadOrCreate(d).fingerprintSha256
        val second = ServerCertificate.loadOrCreate(d).fingerprintSha256
        assertEquals(first, second)
    }

    @Test
    fun corruptFilesAreReplaced() {
        val d = dir()
        val first = ServerCertificate.loadOrCreate(d).fingerprintSha256
        File(d, "webdav-tls.key").writeBytes(byteArrayOf(1, 2, 3))
        val second = ServerCertificate.loadOrCreate(d)
        assertFalse(first == second.fingerprintSha256)
        second.certificate.verify(second.certificate.publicKey)
    }

    @Test
    fun aKeyThatDoesNotMatchTheCertificateIsReplaced() {
        val a = dir(); val b = dir()
        val fa = ServerCertificate.loadOrCreate(a).fingerprintSha256
        ServerCertificate.loadOrCreate(b)
        File(b, "webdav-tls.key").copyTo(File(a, "webdav-tls.key"), overwrite = true)
        assertFalse(fa == ServerCertificate.loadOrCreate(a).fingerprintSha256)
    }

    @Test
    fun anExpiringCertificateIsRenewed() {
        val d = dir()
        val old = ServerCertificate.loadOrCreate(d, now = System.currentTimeMillis() - 380 * day)
        val renewed = ServerCertificate.loadOrCreate(d)
        assertFalse(old.fingerprintSha256 == renewed.fingerprintSha256)
        renewed.certificate.checkValidity()
    }
}
