package com.oracle.wear.disposablegateway

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

data class EphemeralCert(
    val certificate: X509Certificate,
    val keyPair: KeyPair,
    val leafSha256Base64: String,
    val spkiSha256Base64: String
) {
    val leafPin: String get() = "sha256/$leafSha256Base64"
    val spkiPin: String get() = "sha256/$spkiSha256Base64"
}

object GatewayCerts {
    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    fun generate(
        commonName: String = "oracle-disposable-gateway",
        notBefore: Instant = Instant.now().minus(1, ChronoUnit.HOURS),
        notAfter: Instant = Instant.now().plus(2, ChronoUnit.DAYS)
    ): EphemeralCert {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val keyPair = generator.generateKeyPair()
        val now = Date.from(notBefore)
        val until = Date.from(notAfter)
        val name = X500Name("CN=$commonName")
        val builder = JcaX509v3CertificateBuilder(
            name,
            BigInteger(160, SecureRandom()),
            now,
            until,
            name,
            keyPair.public
        )
        val sans = GeneralNames(
            arrayOf(
                GeneralName(GeneralName.iPAddress, "127.0.0.1"),
                GeneralName(GeneralName.iPAddress, "10.0.2.2"),
                GeneralName(GeneralName.dNSName, "localhost")
            )
        )
        builder.addExtension(Extension.subjectAlternativeName, false, sans)
        val signer = JcaContentSignerBuilder("SHA256withECDSA").build(keyPair.private)
        val holder = builder.build(signer)
        val cert = JcaX509CertificateConverter().getCertificate(holder)
        return EphemeralCert(
            certificate = cert,
            keyPair = keyPair,
            leafSha256Base64 = sha256Base64(cert.encoded),
            spkiSha256Base64 = sha256Base64(cert.publicKey.encoded)
        )
    }

    fun expired(): EphemeralCert = generate(
        commonName = "oracle-disposable-expired",
        notBefore = Instant.now().minus(10, ChronoUnit.DAYS),
        notAfter = Instant.now().minus(1, ChronoUnit.DAYS)
    )

    fun sslContext(cert: EphemeralCert, protocols: Array<String> = arrayOf("TLSv1.2", "TLSv1.3")): SSLContext {
        val password = "ephemeral".toCharArray()
        val store = KeyStore.getInstance(KeyStore.getDefaultType())
        store.load(null)
        store.setKeyEntry("gw", cert.keyPair.private, password, arrayOf(cert.certificate))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(store, password)
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(kmf.keyManagers, null, SecureRandom())
        ctx.defaultSSLParameters.protocols = protocols
        return ctx
    }

    fun sha256Base64(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
}
