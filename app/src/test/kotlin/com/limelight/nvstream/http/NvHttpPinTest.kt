package com.limelight.nvstream.http

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.SSLSession
import javax.net.ssl.X509TrustManager

/** A paired host (a pinned certificate) passes only with exactly that certificate, whatever the system's roots say. */
class NvHttpPinTest {
    private fun cert(name: String): X509Certificate {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val now = System.currentTimeMillis()
        val x500 = X500Name("CN=$name")
        val builder = X509v3CertificateBuilder(x500, BigInteger.valueOf(now), Date(now - 60_000), Date(now + 86_400_000),
            x500, SubjectPublicKeyInfo.getInstance(keys.public.encoded))
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keys.private)
        return JcaX509CertificateConverter().getCertificate(builder.build(signer))
    }

    private val pinned = cert("Apollo")
    private val other = cert("Someone else")

    /** The system's roots, here trusting everything: a pinned host must not get through by them. */
    private class TrustsAll : X509TrustManager {
        var asked = false
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) { asked = true }
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    private fun session(vararg peer: X509Certificate): SSLSession =
        java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SSLSession::class.java)) { _, m, _ ->
            if (m.name == "getPeerCertificates") arrayOf<java.security.cert.Certificate>(*peer) else null
        } as SSLSession

    @Test fun pinnedCertificatePasses() {
        val system = TrustsAll()
        NvHTTP.checkServer(arrayOf(pinned), "RSA", pinned, system)
        assertFalse(system.asked)
    }

    @Test fun anotherCertificateFailsEvenIfTheSystemTrustsIt() {
        val system = TrustsAll()
        try {
            NvHTTP.checkServer(arrayOf(other), "RSA", pinned, system)
            fail("another certificate was accepted for a paired host")
        } catch (_: CertificateException) {
        }
        assertFalse(system.asked)
    }

    @Test fun aChainFailsForAPairedHost() {
        try {
            NvHTTP.checkServer(arrayOf(pinned, other), "RSA", pinned, TrustsAll())
            fail("a chain was accepted for a paired host")
        } catch (_: CertificateException) {
        }
    }

    @Test fun nothingPinnedLeavesItToTheSystem() {
        val system = TrustsAll()
        NvHTTP.checkServer(arrayOf(other), "RSA", null, system)
        assertTrue(system.asked)
    }

    @Test fun hostNameCheckTakesOnlyThePinnedCertificate() {
        assertTrue(NvHTTP.verifyHost("192.168.1.20", session(pinned), pinned))
        assertFalse(NvHTTP.verifyHost("192.168.1.20", session(other), pinned))
        assertFalse(NvHTTP.verifyHost("192.168.1.20", session(pinned, other), pinned))
    }
}
