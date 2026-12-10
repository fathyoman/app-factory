package com.builder.htmlapp.access

import android.content.Context
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/**
 * The ADB identity Nova presents to the phone's own adb daemon: one RSA key and one self-signed
 * certificate, generated on the phone, kept in app-private storage, never sent anywhere.
 *
 * The daemon remembers this key after the first pairing, which is what makes every later connection
 * automatic. Deleting the two files is the same as revoking the bridge from the phone's side.
 */
internal object AccessKey {
    private const val DIR = "adb"
    private const val KEY = "nova_adb_key.der"
    private const val CERT = "nova_adb_cert.der"

    fun dir(ctx: Context): File = File(ctx.filesDir, DIR).also { it.mkdirs() }

    fun keyFile(ctx: Context): File = File(dir(ctx), KEY)

    fun certFile(ctx: Context): File = File(dir(ctx), CERT)

    /** Creates the key pair on first use. True when both files exist afterwards. */
    @Synchronized
    fun ensure(ctx: Context): Boolean {
        val key = keyFile(ctx)
        val cert = certFile(ctx)
        if (key.isFile && cert.isFile && key.length() > 0 && cert.length() > 0) return true
        return try {
            val gen = KeyPairGenerator.getInstance("RSA")
            gen.initialize(2048, SecureRandom())
            val pair = gen.generateKeyPair()
            val name = X500Name("CN=Nova, O=Nova, C=EG")
            val now = System.currentTimeMillis()
            val builder = JcaX509v3CertificateBuilder(
                name,
                BigInteger.valueOf(now),
                Date(now - 24L * 3600_000L),
                Date(now + 3650L * 24L * 3600_000L),
                name,
                pair.public
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA").build(pair.private)
            val certificate = builder.build(signer)
            key.writeBytes(pair.private.encoded)
            cert.writeBytes(certificate.encoded)
            key.isFile && cert.isFile
        } catch (t: Throwable) {
            false
        }
    }

    fun privateKey(ctx: Context): PrivateKey? = try {
        if (!ensure(ctx)) null
        else KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile(ctx).readBytes()))
    } catch (t: Throwable) {
        null
    }

    fun certificate(ctx: Context): Certificate? = try {
        if (!ensure(ctx)) null
        else CertificateFactory.getInstance("X.509").generateCertificate(certFile(ctx).inputStream())
    } catch (t: Throwable) {
        null
    }

    /** Forgets the identity: the phone will treat the next connection as a new device. */
    fun forget(ctx: Context) {
        try { keyFile(ctx).delete() } catch (_: Throwable) {}
        try { certFile(ctx).delete() } catch (_: Throwable) {}
    }
}
