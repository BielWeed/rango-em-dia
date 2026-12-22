package com.barberflow.licensetool

import com.barberflow.licensing.DeviceCode
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.time.Instant
import java.util.Base64
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ActivationIssuerTest {
    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private val keyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    private val privateKey = keyPair.private as ECPrivateKey
    private val publicKey = keyPair.public

    @Test
    fun issue_hasExactContract() {
        val kid = "bf-venda-test"
        val issuedAt = Instant.parse("2026-12-15T15:30:00Z")
        val licenseId = UUID.fromString("30000000-0000-4000-8000-000000000001")
        val deviceId = DeviceCode.deviceIdFor("aparelho-teste", "com.barberflow.app")

        val issuer = ActivationIssuer(
            kid = kid,
            privateKey = privateKey,
            clock = { issuedAt },
            ids = { licenseId },
        )
        val token = issuer.issue(deviceId)
        val parts = token.split('.')
        assertEquals(3, parts.size)

        val headerText = String(Base64.getUrlDecoder().decode(parts[0]), Charsets.UTF_8)
        assertEquals("""{"alg":"ES256","typ":"JWT","kid":"bf-venda-test"}""", headerText)
        // O app ancora a extração do texto colado neste prefixo (base64url de `{"alg":"ES256",`):
        // mudar a ordem dos campos do cabeçalho quebra a ativação de todo código novo.
        assertTrue(token.startsWith("eyJhbGciOiJFUzI1NiIs"))
        val header = parseFlatJsonObject(headerText)
        assertEquals(listOf("alg", "typ", "kid"), header.keys.toList())
        assertEquals("ES256", header["alg"])
        assertEquals("JWT", header["typ"])
        assertEquals(kid, header["kid"])

        val claimsText = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
        val expectedClaimsText = """{"version":1,"licenseId":"$licenseId","businessId":"$deviceId","deviceId":"$deviceId","plan":"lifetime","status":"active","issuedAt":"2026-12-15T15:30:00Z","expiresAt":null}"""
        assertEquals(expectedClaimsText, claimsText)

        val claims = parseFlatJsonObject(claimsText)
        assertEquals(
            listOf("version", "licenseId", "businessId", "deviceId", "plan", "status", "issuedAt", "expiresAt"),
            claims.keys.toList(),
        )
        assertEquals(1, claims["version"])
        assertEquals(licenseId.toString(), claims["licenseId"])
        assertEquals(deviceId.toString(), claims["businessId"])
        assertEquals(deviceId.toString(), claims["deviceId"])
        assertEquals("lifetime", claims["plan"])
        assertEquals("active", claims["status"])
        assertEquals(issuedAt.toString(), claims["issuedAt"])
        assertTrue(claims.containsKey("expiresAt"))
        assertNull(claims["expiresAt"])

        val signatureBytes = Base64.getUrlDecoder().decode(parts[2])
        assertEquals(64, signatureBytes.size)

        assertTrue("Assinatura ES256 (r||s, P1363) deve validar", verifyEs256(publicKey, "${parts[0]}.${parts[1]}", signatureBytes))

        // Alterar o payload deve invalidar a assinatura.
        assertFalse(verifyEs256(publicKey, "${parts[0]}.${parts[1]}A", signatureBytes))
    }

    @Test
    fun issue_isCanonicalBase64Url() {
        val issuer = ActivationIssuer(
            kid = "bf-venda-test",
            privateKey = privateKey,
            clock = { Instant.parse("2026-12-15T18:00:00Z") },
        )
        val deviceId = DeviceCode.deviceIdFor("dispositivo-base64", "com.barberflow.app")
        val urlSafePattern = Regex("^[A-Za-z0-9_-]+$")
        val canonicalEncoder = Base64.getUrlEncoder().withoutPadding()
        val decoder = Base64.getUrlDecoder()

        // Emite múltiplos tokens para exercitar variação aleatória de r e s na conversão DER -> JOSE.
        repeat(20) {
            val token = issuer.issue(deviceId)
            val parts = token.split('.')
            assertEquals(3, parts.size)
            for (segment in parts) {
                assertTrue("Segmento deve usar somente Base64URL sem padding: $segment", urlSafePattern.matches(segment))
                assertFalse("Segmento não pode conter '='", segment.contains('='))
                val decoded = decoder.decode(segment)
                assertEquals(segment, canonicalEncoder.encodeToString(decoded))
            }
            val sig = decoder.decode(parts[2])
            assertEquals(64, sig.size)
            assertTrue(verifyEs256(publicKey, "${parts[0]}.${parts[1]}", sig))
        }
    }

    /**
     * Prova de ida e volta: par criado pelo cofre (como o dono fará), token emitido com a chave
     * que o cofre devolve e conferido SÓ com a pública em SPKI base64 (o que vai para
     * licensing-keys.json). Header e claims são comparados como texto exato. O teste cruzado
     * contra o LicenseVerifier real do app é da Task 3.
     */
    @Test
    fun roundTrip_vaultKeyIssuesTokenVerifiableWithPublicSpki() {
        val dir = File(tempFolder.root, "cofre-ida-e-volta")
        val vault = KeyVault(dir)
        val publicSpki = vault.create("bf-venda-ida-volta")
        val (kid, loadedPrivate) = vault.load()
        assertEquals("bf-venda-ida-volta", kid)

        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", "com.barberflow.app")
        val licenseId = UUID.fromString("5a5a5a5a-1111-4222-8333-444455556666")
        val now = Instant.parse("2026-12-15T21:45:10Z")
        val token = ActivationIssuer(kid, loadedPrivate, clock = { now }, ids = { licenseId }).issue(deviceId)

        val parts = token.split('.')
        assertEquals(3, parts.size)
        val decoder = Base64.getUrlDecoder()
        assertEquals(
            """{"alg":"ES256","typ":"JWT","kid":"bf-venda-ida-volta"}""",
            String(decoder.decode(parts[0]), Charsets.UTF_8),
        )
        assertEquals(
            """{"version":1,"licenseId":"5a5a5a5a-1111-4222-8333-444455556666","businessId":"$deviceId","deviceId":"$deviceId","plan":"lifetime","status":"active","issuedAt":"2026-12-15T21:45:10Z","expiresAt":null}""",
            String(decoder.decode(parts[1]), Charsets.UTF_8),
        )
        val canonical = Base64.getUrlEncoder().withoutPadding()
        for (segment in parts) assertEquals(segment, canonical.encodeToString(decoder.decode(segment)))

        val verifyKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicSpki)))
        assertTrue(verifyEs256(verifyKey, "${parts[0]}.${parts[1]}", decoder.decode(parts[2])))

        // Outra chave (de outro par) NÃO pode validar este token.
        assertFalse(verifyEs256(publicKey, "${parts[0]}.${parts[1]}", decoder.decode(parts[2])))
        // Trocar um caractere do payload invalida.
        val flipped = (if (parts[1][5] == 'A') 'B' else 'A') + ""
        val tamperedClaims = parts[1].substring(0, 5) + flipped + parts[1].substring(6)
        assertFalse(verifyEs256(verifyKey, "${parts[0]}.$tamperedClaims", decoder.decode(parts[2])))
    }

    @Test
    fun issue_rejectsNonP256Key() {
        val p384 = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) {
            ActivationIssuer("bf-venda-test", p384.private as ECPrivateKey)
        }
    }

    /** ES256 do JOSE é ECDSA P-256 + SHA-256 com a assinatura crua r||s (64 bytes): P1363. */
    private fun verifyEs256(publicKey: PublicKey, signingInput: String, signature: ByteArray): Boolean =
        Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initVerify(publicKey)
            update(signingInput.toByteArray(Charsets.US_ASCII))
            verify(signature)
        }

    /** Mini-parser para objeto JSON plano (chaves string e valores string, inteiro ou null). */
    private fun parseFlatJsonObject(json: String): LinkedHashMap<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        var i = 0
        fun skipWs() {
            while (i < json.length && json[i].isWhitespace()) i++
        }
        fun readString(): String {
            assertEquals('"', json[i++])
            val sb = StringBuilder()
            while (i < json.length && json[i] != '"') {
                val ch = json[i++]
                if (ch == '\\') {
                    val escaped = json[i++]
                    when (escaped) {
                        '"', '\\', '/' -> sb.append(escaped)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        else -> throw AssertionError("Escape JSON inesperado: \\$escaped")
                    }
                } else {
                    sb.append(ch)
                }
            }
            assertEquals('"', json[i++])
            return sb.toString()
        }

        skipWs()
        assertEquals('{', json[i++])
        skipWs()
        if (i < json.length && json[i] != '}') {
            while (true) {
                skipWs()
                val key = readString()
                assertFalse("Chave duplicada no JSON: $key", map.containsKey(key))
                skipWs()
                assertEquals(':', json[i++])
                skipWs()
                val value: Any? = when {
                    json[i] == '"' -> readString()
                    json.startsWith("null", i) -> {
                        i += 4
                        null
                    }
                    json[i] == '-' || json[i].isDigit() -> {
                        val start = i
                        if (json[i] == '-') i++
                        while (i < json.length && json[i].isDigit()) i++
                        json.substring(start, i).toInt()
                    }
                    else -> throw AssertionError("Valor JSON inesperado na posição $i: ${json.substring(i)}")
                }
                map[key] = value
                skipWs()
                when (json[i]) {
                    ',' -> i++
                    '}' -> break
                    else -> throw AssertionError("Esperado ',' ou '}' na posição $i")
                }
            }
        }
        assertEquals('}', json[i++])
        skipWs()
        assertEquals(json.length, i)
        return map
    }
}
