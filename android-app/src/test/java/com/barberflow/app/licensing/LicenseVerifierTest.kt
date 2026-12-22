package com.barberflow.app.licensing

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LicenseVerifierTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val verifier = LicenseVerifier(mapOf("fixture" to pair.public))
    private val business = UUID.fromString("10000000-0000-4000-8000-000000000001")
    private val device = UUID.fromString("20000000-0000-4000-8000-000000000001")
    private val now = Instant.parse("2026-09-16T03:00:00Z")
    private fun claims() = JSONObject().put("version", 1).put("licenseId", "30000000-0000-4000-8000-000000000001")
        .put("businessId", business.toString()).put("deviceId", device.toString()).put("plan", "trial")
        .put("status", "trialing").put("issuedAt", now.minusSeconds(10).toString()).put("expiresAt", now.plusSeconds(60).toString())
    private fun header() = JSONObject().put("alg", "ES256").put("typ", "JWT").put("kid", "fixture")
    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun token(body: JSONObject = claims(), header: JSONObject = header()): String {
        val input = "${encode(header.toString().toByteArray())}.${encode(body.toString().toByteArray())}"
        // JVM P1363 provider supplies the JOSE format independently of production DER conversion.
        val signature = Signature.getInstance("SHA256withECDSAinP1363Format").apply {
            initSign(pair.private); update(input.toByteArray(Charsets.US_ASCII))
        }.sign()
        assertEquals(64, signature.size)
        return "$input.${encode(signature)}"
    }
    @Test fun `valid signed trial and monthly cache use pinned key and bindings`() {
        for ((plan, status) in listOf("trial" to "trialing", "monthly" to "active", "monthly" to "past_due")) {
            val result = verifier.verify(token(claims().put("plan", plan).put("status", status)), business, device, now)
            assertNotNull(result)
            assertEquals(plan, result!!.plan)
            assertEquals(now.plusSeconds(60), result.expiresAt)
        }
    }
    @Test fun `lifetime only permits active signed claims with null expiry`() {
        val lifetime = claims().put("plan", "lifetime").put("status", "active").put("expiresAt", JSONObject.NULL)
        assertNotNull(verifier.verify(token(lifetime), business, device, now.plusSeconds(86400)))
        for (status in listOf("past_due", "trialing", "revoked", "blocked", "expired")) {
            assertNull(verifier.verify(token(lifetime.put("status", status)), business, device, now))
        }
        assertNull(verifier.verify(token(lifetime.put("status", "active").put("expiresAt", now.plusSeconds(60).toString())), business, device, now))
    }
    @Test fun `expiry and issued times fail closed at boundaries`() {
        assertNull(verifier.verify(token(claims().put("expiresAt", now.toString())), business, device, now))
        assertNull(verifier.verify(token(claims().put("expiresAt", JSONObject.NULL)), business, device, now))
        assertNull(verifier.verify(token(claims().put("issuedAt", now.plusSeconds(301).toString()).put("expiresAt", now.plusSeconds(900).toString())), business, device, now))
        assertNull(verifier.verify(token(claims().put("issuedAt", now.plusSeconds(100).toString()).put("expiresAt", now.plusSeconds(50).toString())), business, device, now))
        assertNull(verifier.verify(token(claims().put("issuedAt", "bad")), business, device, now))
    }
    @Test fun `other business device wrong key or modified content cannot authorize`() {
        val original = token()
        assertNull(verifier.verify(original, UUID.randomUUID(), device, now))
        assertNull(verifier.verify(original, business, UUID.randomUUID(), now))
        val otherKey = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair().public
        assertNull(LicenseVerifier(mapOf("fixture" to otherKey)).verify(original, business, device, now))
        val parts = original.split('.')
        val edited = "${parts[0]}.${encode(claims().put("plan", "lifetime").toString().toByteArray())}.${parts[2]}"
        assertNull(verifier.verify(edited, business, device, now))
        assertNull(verifier.verify("${parts[0]}.${parts[1]}.${encode(ByteArray(64))}", business, device, now))
    }
    @Test fun `unsupported headers malformed encodings and claims are rejected`() {
        for (value in listOf(header().put("alg", "none"), header().put("alg", "RS256"), header().put("kid", "remote"),
            header().put("typ", "other"), header().put("jku", "https://untrusted.invalid/keys"), header().put("crit", "b64"))) {
            assertNull(verifier.verify(token(header = value), business, device, now))
        }
        for (value in listOf(claims().put("version", 2), claims().put("version", "1"), claims().put("licenseId", "1-1-1-1-1"),
            claims().put("plan", "other"), claims().put("status", "blocked"), claims().put("status", "revoked"),
            claims().put("status", "expired"), claims().put("status", "unknown"), claims().put("extra", true))) {
            assertNull(verifier.verify(token(value), business, device, now))
        }
        val parts = token().split('.')
        for (value in listOf("", "abc", "..", "${parts[0]}.${parts[1]}", "${parts[0]}=.${parts[1]}.${parts[2]}",
            "${parts[0]}.${parts[1]}.${encode(ByteArray(63))}", "a".repeat(16385))) {
            assertNull(verifier.verify(value, business, device, now))
        }
    }
}
