package dev.usbharu.tolo_staff.auth

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

class DpopProofTest {
    private val jwk = DpopJwk(
        x = "MKBCTNIcKUSDii11ySs3526iDZ8AiTo7Tu6KPAqv7D4",
        y = "4Etl6SRW2YiLUrN5vfvVHuhp7x8PxltmWWlbbM4IFyM",
    )

    @Test
    fun `builds a dpop proof with the expected header and payload`() {
        val keyStore = FakeDpopKeyStore(jwk)
        val factory = DpopProofFactory(
            keyStore = keyStore,
            nowEpochSeconds = { 1_700_000_000L },
            jtiFactory = { "test-jti" },
        )

        val proof = factory.proof(
            method = "post",
            url = "https://issuer.example/oauth2/token?foo=bar#fragment",
            accessToken = "access-token",
        )

        val segments = proof.split(".")
        assertEquals(3, segments.size)
        segments.forEach { segment ->
            assertEquals(false, segment.contains('='), "base64url segment must not be padded")
            assertEquals(false, segment.contains('+'), "base64url segment must not contain +")
            assertEquals(false, segment.contains('/'), "base64url segment must not contain /")
        }

        val headerJson = decodeSegment(segments[0])
        assertEquals(
            """{"typ":"dpop+jwt","alg":"ES256","jwk":{"kty":"EC","crv":"P-256","x":"${jwk.x}","y":"${jwk.y}"}}""",
            headerJson,
        )
        val payloadJson = decodeSegment(segments[1])
        assertEquals(
            """{"jti":"test-jti","htm":"POST","htu":"https://issuer.example/oauth2/token","iat":1700000000,"ath":"Pxa-1wifRlPl7yG_0oJNfzqq7MelmOfonFgOFgapzFI"}""",
            payloadJson,
        )

        val payload = Json.parseToJsonElement(payloadJson).jsonObject
        assertEquals("POST", payload["htm"]?.jsonPrimitive?.content)
        assertEquals("https://issuer.example/oauth2/token", payload["htu"]?.jsonPrimitive?.content)
        assertEquals(1_700_000_000L, payload["iat"]?.jsonPrimitive?.long)
        assertEquals(true, payload["iat"]?.jsonPrimitive?.let { !it.isString })
        assertEquals(
            "Pxa-1wifRlPl7yG_0oJNfzqq7MelmOfonFgOFgapzFI",
            payload["ath"]?.jsonPrimitive?.content,
        )

        assertContentEquals(
            "${segments[0]}.${segments[1]}".encodeToByteArray(),
            assertNotNull(keyStore.lastSigningInput),
        )
        assertContentEquals(
            keyStore.signature,
            Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(segments[2]),
        )
    }

    @Test
    fun `omits ath when no access token is supplied`() {
        val keyStore = FakeDpopKeyStore(jwk)
        val factory = DpopProofFactory(
            keyStore = keyStore,
            nowEpochSeconds = { 42L },
            jtiFactory = { "jti-2" },
        )

        val proof = factory.proof(
            method = "POST",
            url = "https://issuer.example/oauth2/token",
        )

        val payload = Json.parseToJsonElement(decodeSegment(proof.split(".")[1])).jsonObject
        assertNull(payload["ath"])
        assertEquals("jti-2", payload["jti"]?.jsonPrimitive?.content)
        assertEquals("https://issuer.example/oauth2/token", payload["htu"]?.jsonPrimitive?.content)
    }

    @Test
    fun `emits nonce claim when supplied`() {
        val keyStore = FakeDpopKeyStore(jwk)
        val factory = DpopProofFactory(
            keyStore = keyStore,
            nowEpochSeconds = { 1_700_000_000L },
            jtiFactory = { "test-jti" },
        )

        val proof = factory.proof(
            method = "POST",
            url = "https://issuer.example/oauth2/token",
            nonce = "server-nonce",
        )

        val payload = Json.parseToJsonElement(decodeSegment(proof.split(".")[1])).jsonObject
        assertEquals("server-nonce", payload["nonce"]?.jsonPrimitive?.content)
    }

    @Test
    fun `omits nonce claim when null or blank and forwards through key store default`() {
        val keyStore = FakeDpopKeyStore(jwk)
        val factory = DpopProofFactory(keyStore)

        val nullNonceProof = factory.proof(
            method = "POST",
            url = "https://issuer.example/oauth2/token",
            nonce = null,
        )
        val blankNonceProof = keyStore.proof(
            method = "POST",
            url = "https://issuer.example/oauth2/token",
            nonce = "   ",
        )
        val storeNonceProof = keyStore.proof(
            method = "POST",
            url = "https://issuer.example/oauth2/token",
            nonce = "store-nonce",
        )

        assertNull(
            Json.parseToJsonElement(decodeSegment(nullNonceProof.split(".")[1]))
                .jsonObject["nonce"],
        )
        assertNull(
            Json.parseToJsonElement(decodeSegment(blankNonceProof.split(".")[1]))
                .jsonObject["nonce"],
        )
        assertEquals(
            "store-nonce",
            Json.parseToJsonElement(decodeSegment(storeNonceProof.split(".")[1]))
                .jsonObject["nonce"]?.jsonPrimitive?.content,
        )
    }

    @Test
    fun `normalizes htu by removing query and fragment`() {
        val factory = DpopProofFactory(FakeDpopKeyStore(jwk))

        assertEquals(
            "https://gateway.example/tolo.operation.v1.Service/Method",
            factory.normalizeHtu("https://gateway.example/tolo.operation.v1.Service/Method?x=1#frag"),
        )
        assertEquals(
            "https://issuer.example/oauth2/token",
            factory.normalizeHtu("https://issuer.example/oauth2/token#only-fragment"),
        )
        assertFailsWith<IllegalArgumentException> {
            factory.normalizeHtu("/oauth2/token")
        }
    }

    @Test
    fun `jwk thumbprint is stable and uses canonical json`() {
        val canonical = """{"crv":"P-256","kty":"EC","x":"${jwk.x}","y":"${jwk.y}"}"""
        assertEquals(
            base64UrlNoPadding(sha256(canonical.encodeToByteArray())),
            jwk.thumbprint,
        )
        assertEquals(jwk.thumbprint, jwk.copy().thumbprint)
    }

    @Test
    fun `sha256 matches standard test vectors`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256(ByteArray(0)).toHex(),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256("abc".encodeToByteArray()).toHex(),
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            sha256("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()).toHex(),
        )
    }

    @Test
    fun `base64url encodes without padding`() {
        assertEquals("", base64UrlNoPadding(ByteArray(0)))
        assertEquals("Zg", base64UrlNoPadding("f".encodeToByteArray()))
        assertEquals("Zm8", base64UrlNoPadding("fo".encodeToByteArray()))
        assertEquals("Zm9v", base64UrlNoPadding("foo".encodeToByteArray()))
        assertEquals("-_8", base64UrlNoPadding(byteArrayOf(0xFB.toByte(), 0xFF.toByte())))
    }

    @Test
    fun `converts der ecdsa signature to jose raw format`() {
        val r = ByteArray(32) { 0x11 }
        val s = ByteArray(32) { 0x22 }
        val der = derSequence(
            byteArrayOf(0x02, 0x21, 0x00) + r +
                byteArrayOf(0x02, 0x21, 0x00) + s,
        )
        assertContentEquals(r + s, ecdsaDerToJose(der))

        val smallR = byteArrayOf(0x01, 0x02, 0x03)
        val smallS = byteArrayOf(0x7F.toByte())
        val smallDer = derSequence(
            byteArrayOf(0x02, smallR.size.toByte()) + smallR +
                byteArrayOf(0x02, smallS.size.toByte()) + smallS,
        )
        val converted = ecdsaDerToJose(smallDer)
        assertEquals(64, converted.size)
        assertContentEquals(ByteArray(29) + smallR, converted.copyOfRange(0, 32))
        assertContentEquals(ByteArray(31) + smallS, converted.copyOfRange(32, 64))

        assertFailsWith<IllegalArgumentException> {
            ecdsaDerToJose(byteArrayOf(0x30, 0x00))
        }
    }

    private fun derSequence(body: ByteArray): ByteArray {
        require(body.size < 0x80)
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun decodeSegment(segment: String): String =
        Base64.UrlSafe
            .withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .decode(segment)
            .decodeToString()

    private fun ByteArray.toHex(): String =
        joinToString("") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private class FakeDpopKeyStore(
        private val jwk: DpopJwk,
    ) : DpopKeyStore {
        val signature: ByteArray = ByteArray(64) { index -> (index + 1).toByte() }
        var lastSigningInput: ByteArray? = null
            private set

        override fun publicJwk(): DpopJwk = jwk

        override fun signJose(signingInput: ByteArray): ByteArray {
            lastSigningInput = signingInput
            return signature
        }

        override fun reset() = Unit
    }
}
