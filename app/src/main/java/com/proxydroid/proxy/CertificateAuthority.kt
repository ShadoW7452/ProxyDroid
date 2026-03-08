package com.proxydroid.proxy

import android.content.Context
import android.util.Log
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.Date
import java.util.LinkedHashMap
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

// ─────────────────────────────────────────────────────────────────────────────
//  CertificateAuthority
//
//  AUDIT FIXES v2:
//  [MEDIUM-08] Dead RSA-2048 keygen in loadCA() removed — no wasted CPU on start.
//  [MEDIUM-09] ConcurrentHashMap replaced with bounded LRU cache (max 512 entries).
//              Each evicted entry frees ~4 KB of cert + key memory automatically.
//              SSLContext also cached per-host to avoid repeated KeyStore init.
// ─────────────────────────────────────────────────────────────────────────────

class CertificateAuthority(private val context: Context) {

    companion object {
        private const val TAG           = "CertificateAuthority"
        private const val CA_ALIAS      = "proxydroid_ca"
        private const val CA_PASSWORD   = "proxydroid_ca_pass"
        private const val CA_FILE       = "proxydroid_ca.p12"
        private const val CA_CERT_EXPORT = "proxydroid_ca.crt"
        private const val MAX_CERT_CACHE = 512   // bounded LRU
    }

    private lateinit var caKeyPair: KeyPair
    private lateinit var caCert: X509Certificate

    // [FIX MEDIUM-09] LRU-bounded cache for domain certs — auto-evicts oldest entries
    private val domainCertCache: MutableMap<String, Pair<X509Certificate, PrivateKey>> =
        Collections.synchronizedMap(object : LinkedHashMap<String, Pair<X509Certificate, PrivateKey>>(
            16, 0.75f, true   // accessOrder = true → LRU behaviour
        ) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Pair<X509Certificate, PrivateKey>>
            ): Boolean = size > MAX_CERT_CACHE
        })

    // [FIX MEDIUM-09] Cache SSLContexts to avoid rebuilding KeyStore on every CONNECT
    private val sslContextCache: MutableMap<String, SSLContext> =
        Collections.synchronizedMap(object : LinkedHashMap<String, SSLContext>(16, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, SSLContext>
            ): Boolean = size > MAX_CERT_CACHE
        })

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    // ── Initialization ────────────────────────────────────────────────────────

    fun initialize() {
        val caFile = File(context.filesDir, CA_FILE)
        if (caFile.exists()) {
            Log.i(TAG, "Loading existing CA from disk")
            loadCA(caFile)
        } else {
            Log.i(TAG, "Generating new CA key pair")
            generateAndSaveCA(caFile)
        }
        exportCACert()
    }

    private fun loadCA(file: File) {
        val ks = KeyStore.getInstance("PKCS12", BouncyCastleProvider.PROVIDER_NAME)
        FileInputStream(file).use { ks.load(it, CA_PASSWORD.toCharArray()) }
        val privateKey = ks.getKey(CA_ALIAS, CA_PASSWORD.toCharArray()) as PrivateKey
        caCert = ks.getCertificate(CA_ALIAS) as X509Certificate

        // [FIX MEDIUM-08] Removed dead KeyPairGenerator block that generated a throwaway
        // RSA-2048 keypair whose result was never used. Was wasting ~100ms on every start.
        // Correct reconstruction: use cert's public key + loaded private key.
        caKeyPair = KeyPair(caCert.publicKey, privateKey)
        Log.i(TAG, "CA loaded. Subject: ${caCert.subjectDN}")
    }

    private fun generateAndSaveCA(file: File) {
        val keyGen = KeyPairGenerator.getInstance("RSA", BouncyCastleProvider.PROVIDER_NAME)
        keyGen.initialize(2048, SecureRandom())
        caKeyPair = keyGen.generateKeyPair()

        val now    = Date()
        val expiry = Date(now.time + 10L * 365 * 24 * 60 * 60 * 1000)
        val subject = X500Name("CN=ProxyDroid CA, O=ProxyDroid Security, C=MY")

        val signer = JcaContentSignerBuilder("SHA256withRSA")
            .setProvider(BouncyCastleProvider.PROVIDER_NAME)
            .build(caKeyPair.private)

        val builder = JcaX509v3CertificateBuilder(
            subject, BigInteger.ONE, now, expiry, subject, caKeyPair.public
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
        builder.addExtension(
            Extension.keyUsage, true,
            KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign or KeyUsage.digitalSignature)
        )

        caCert = JcaX509CertificateConverter()
            .setProvider(BouncyCastleProvider.PROVIDER_NAME)
            .getCertificate(builder.build(signer))

        val ks = KeyStore.getInstance("PKCS12", BouncyCastleProvider.PROVIDER_NAME)
        ks.load(null, null)
        ks.setKeyEntry(CA_ALIAS, caKeyPair.private, CA_PASSWORD.toCharArray(), arrayOf(caCert))
        FileOutputStream(file).use { ks.store(it, CA_PASSWORD.toCharArray()) }
        Log.i(TAG, "New CA generated and saved: ${file.absolutePath}")
    }

    private fun exportCACert() {
        val target = runCatching {
            File(context.getExternalFilesDir(null), CA_CERT_EXPORT).also { f ->
                f.writeBytes(caCert.encoded)
                Log.i(TAG, "CA cert exported to ${f.absolutePath}")
            }
        }.getOrElse {
            // Fallback to internal storage if external not available
            File(context.filesDir, CA_CERT_EXPORT).also { f ->
                f.writeBytes(caCert.encoded)
                Log.w(TAG, "CA cert fallback export to ${f.absolutePath}")
            }
        }
        Log.d(TAG, "CA cert size: ${target.length()} bytes")
    }

    // ── Domain Certificate ────────────────────────────────────────────────────

    fun getOrCreateDomainCert(host: String): Pair<X509Certificate, PrivateKey> =
        domainCertCache.getOrPut(host) { generateDomainCert(host) }

    private fun generateDomainCert(host: String): Pair<X509Certificate, PrivateKey> {
        val keyGen = KeyPairGenerator.getInstance("RSA", BouncyCastleProvider.PROVIDER_NAME)
        keyGen.initialize(2048, SecureRandom())
        val domainKp = keyGen.generateKeyPair()

        val now    = Date()
        val expiry = Date(now.time + 365L * 24 * 60 * 60 * 1000)
        val issuer = JcaX509CertificateHolder(caCert).subject
        val serial = BigInteger.valueOf(System.currentTimeMillis())

        val signer = JcaContentSignerBuilder("SHA256withRSA")
            .setProvider(BouncyCastleProvider.PROVIDER_NAME)
            .build(caKeyPair.private)

        val builder = JcaX509v3CertificateBuilder(
            issuer, serial, now, expiry,
            X500Name("CN=$host"), domainKp.public
        )

        // SAN covers bare domain + wildcard (handles www.example.com and example.com)
        val sanNames = mutableListOf(GeneralName(GeneralName.dNSName, host))
        val stripped = host.removePrefix("www.")
        if (stripped != host) sanNames.add(GeneralName(GeneralName.dNSName, "*.$stripped"))

        builder.addExtension(
            Extension.subjectAlternativeName, false,
            GeneralNames(sanNames.toTypedArray())
        )
        builder.addExtension(Extension.basicConstraints, false, BasicConstraints(false))
        builder.addExtension(
            Extension.keyUsage, true,
            KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyEncipherment)
        )

        val cert = JcaX509CertificateConverter()
            .setProvider(BouncyCastleProvider.PROVIDER_NAME)
            .getCertificate(builder.build(signer))

        Log.d(TAG, "Domain cert generated: $host")
        return Pair(cert, domainKp.private)
    }

    // ── SSLContext for client-facing (MITM) side ──────────────────────────────

    fun buildSslContextForHost(host: String): SSLContext {
        // [FIX MEDIUM-09] Cache SSLContext — avoid KeyStore init on every CONNECT
        return sslContextCache.getOrPut(host) {
            val (cert, key) = getOrCreateDomainCert(host)
            val ks = KeyStore.getInstance("PKCS12", BouncyCastleProvider.PROVIDER_NAME)
            ks.load(null, null)
            ks.setKeyEntry(host, key, "".toCharArray(), arrayOf(cert, caCert))

            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            kmf.init(ks, "".toCharArray())

            SSLContext.getInstance("TLS").also { ctx ->
                ctx.init(kmf.keyManagers, null, SecureRandom())
            }
        }
    }

    // ── Trust-all SSLContext for upstream connections ──────────────────────────

    fun buildTrustAllSslContext(): SSLContext {
        val tm = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        return SSLContext.getInstance("TLS").also { it.init(null, tm, SecureRandom()) }
    }

    fun getCaCert(): X509Certificate = caCert
}
