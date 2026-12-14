package com.trove.server.webdav

import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Encoding
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.Certificate
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

/**
 * The WebDAV server's TLS identity: a self-signed P-256 certificate created on first start and
 * kept in the app's private storage, so its fingerprint stays the same between runs and the
 * user trusts it once.
 *
 * Nothing in this class is secret except [privateKey], which never leaves app-private files.
 * Compare [fingerprintSha256] against what a client shows before accepting the certificate;
 * that comparison is what stops a man in the middle on the local network.
 *
 * Built from bcprov only (already a dependency), so no new artifact needs vetting.
 */
class ServerCertificate private constructor(
    val certificate: X509Certificate,
    private val privateKey: PrivateKey,
) {
    /** SHA-256 over the DER certificate, as AA:BB:... (what browsers and clients display). */
    val fingerprintSha256: String
        get() = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString(":") { "%02X".format(it) }

    /** An in-memory keystore for the TLS connector, protected by a one-off random password. */
    fun toKeyStore(password: CharArray): KeyStore = KeyStore.getInstance("PKCS12").apply {
        load(null, null)
        setKeyEntry(ALIAS, privateKey, password, arrayOf(certificate))
    }

    companion object {
        const val ALIAS = "trove-webdav"
        private const val KEY_FILE = "webdav-tls.key"
        private const val CERT_FILE = "webdav-tls.crt"
        // Apple platforms refuse server certificates valid for more than 398 days.
        private const val VALID_DAYS = 397L
        private const val RENEW_BEFORE_DAYS = 30L
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Loads the stored identity, creating or renewing it when missing, unreadable or near expiry. */
        fun loadOrCreate(dir: File, now: Long = System.currentTimeMillis()): ServerCertificate {
            load(dir, now)?.let { return it }
            val fresh = generate(now)
            dir.mkdirs()
            File(dir, KEY_FILE).writeBytes(fresh.privateKey.encoded)
            File(dir, CERT_FILE).writeBytes(fresh.certificate.encoded)
            return fresh
        }

        private fun load(dir: File, now: Long): ServerCertificate? = try {
            val keyFile = File(dir, KEY_FILE)
            val certFile = File(dir, CERT_FILE)
            if (!keyFile.isFile || !certFile.isFile) null else {
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
                val key = KeyFactory.getInstance("EC")
                    .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val notExpiring = cert.notAfter.time - now > RENEW_BEFORE_DAYS * DAY_MS
                if (notExpiring && sameKey(cert, key)) ServerCertificate(cert, key) else null
            }
        } catch (e: Exception) {
            null // corrupt or foreign files: start over with a fresh identity
        }

        /** The stored key must be the one the certificate certifies, or TLS would fail at handshake. */
        private fun sameKey(cert: X509Certificate, key: PrivateKey): Boolean {
            val probe = "trove".toByteArray()
            val sig = Signature.getInstance("SHA256withECDSA").run { initSign(key); update(probe); sign() }
            return Signature.getInstance("SHA256withECDSA").run {
                initVerify(cert.publicKey); update(probe); verify(sig)
            }
        }

        internal fun generate(now: Long): ServerCertificate {
            val pair = KeyPairGenerator.getInstance("EC").apply {
                initialize(java.security.spec.ECGenParameterSpec("secp256r1"), SecureRandom())
            }.generateKeyPair()

            val name = X500Name("CN=Trove WebDAV")
            val sigAlg = AlgorithmIdentifier(X9ObjectIdentifiers.ecdsa_with_SHA256)
            val tbs = V3TBSCertificateGenerator().apply {
                setSerialNumber(ASN1Integer(BigInteger(63, SecureRandom()).add(BigInteger.ONE)))
                setIssuer(name)
                setSubject(name)
                setStartDate(Time(Date(now - DAY_MS)))
                setEndDate(Time(Date(now + VALID_DAYS * DAY_MS)))
                setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.public.encoded))
                setSignature(sigAlg)
            }.generateTBSCertificate()

            val signature = Signature.getInstance("SHA256withECDSA").run {
                initSign(pair.private)
                update(tbs.getEncoded(ASN1Encoding.DER))
                sign()
            }
            val der = Certificate.getInstance(
                DERSequence(ASN1EncodableVector().apply {
                    add(tbs); add(sigAlg); add(DERBitString(signature))
                })
            ).getEncoded(ASN1Encoding.DER)

            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            // A certificate we cannot verify ourselves would only fail later, at a client.
            cert.verify(cert.publicKey)
            return ServerCertificate(cert, pair.private)
        }
    }
}
