package dev.usbharu.tolo_staff.auth

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@OptIn(ExperimentalEncodingApi::class)
class DpopJvmTest {
    @Test
    fun `signs a verifiable es256 dpop proof with the software key`() {
        val keyStore = createDpopKeyStore().apply { reset() }
        try {
            val factory = DpopProofFactory(
                keyStore = keyStore,
                nowEpochSeconds = { 1_700_000_000L },
                jtiFactory = { "jvm-jti" },
            )
            val accessToken = "tenant-access-token"

            val proof = factory.proof(
                method = "post",
                url = "https://issuer.example/oauth2/token?ignored=1#ignored",
                accessToken = accessToken,
            )

            val segments = proof.split(".")
            assertEquals(3, segments.size)
            val header = Json.parseToJsonElement(decode(segments[0])).jsonObject
            assertEquals("dpop+jwt", header["typ"]?.jsonPrimitive?.content)
            assertEquals("ES256", header["alg"]?.jsonPrimitive?.content)
            val jwk = assertNotNull(header["jwk"] as? JsonObject)
            assertEquals("EC", jwk["kty"]?.jsonPrimitive?.content)
            assertEquals("P-256", jwk["crv"]?.jsonPrimitive?.content)
            val x = jwk["x"]?.jsonPrimitive?.content
            val y = jwk["y"]?.jsonPrimitive?.content
            assertEquals(keyStore.publicJwk().x, x)
            assertEquals(keyStore.publicJwk().y, y)

            val payload = Json.parseToJsonElement(decode(segments[1])).jsonObject
            assertEquals("jvm-jti", payload["jti"]?.jsonPrimitive?.content)
            assertEquals("POST", payload["htm"]?.jsonPrimitive?.content)
            assertEquals("https://issuer.example/oauth2/token", payload["htu"]?.jsonPrimitive?.content)
            assertEquals("1700000000", payload["iat"]?.jsonPrimitive?.content)
            assertEquals(
                "kfgAeoiga5LEG-nlngDrooetgTZUCyt_ejdfFrb4Fgs",
                payload["ath"]?.jsonPrimitive?.content,
            )
            assertEquals(
                payload["ath"]?.jsonPrimitive?.content,
                base64UrlNoPadding(sha256(accessToken.encodeToByteArray())),
            )

            val publicKey = KeyFactory.getInstance("EC").generatePublic(
                ECPublicKeySpec(
                    ECPoint(
                        BigInteger(1, decodeBytes(assertNotNull(x))),
                        BigInteger(1, decodeBytes(assertNotNull(y))),
                    ),
                    secp256r1Params(),
                )
            )
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update("${segments[0]}.${segments[1]}".encodeToByteArray())
            assertTrue(verifier.verify(joseToDer(decodeBytes(segments[2]))))
        } finally {
            keyStore.reset()
        }
    }

    @Test
    fun `includes the nonce claim when supplied to the store proof helper`() {
        val keyStore = createDpopKeyStore().apply { reset() }
        try {
            val proof = keyStore.proof(
                method = "POST",
                url = "https://issuer.example/oauth2/token",
                nonce = "jvm-nonce",
            )
            val payload = Json.parseToJsonElement(decode(proof.split(".")[1])).jsonObject
            assertEquals("jvm-nonce", payload["nonce"]?.jsonPrimitive?.content)
        } finally {
            keyStore.reset()
        }
    }

    @Test
    fun `omits ath and randomizes jti without an access token`() {
        val keyStore = createDpopKeyStore().apply { reset() }
        try {
            val factory = DpopProofFactory(keyStore)
            val first = factory.proof("POST", "https://gateway.example/service/method")
            val second = factory.proof("POST", "https://gateway.example/service/method")

            val firstPayload = Json.parseToJsonElement(decode(first.split(".")[1])).jsonObject
            val secondPayload = Json.parseToJsonElement(decode(second.split(".")[1])).jsonObject
            assertNull(firstPayload["ath"])
            val firstJti = assertNotNull(firstPayload["jti"]?.jsonPrimitive?.content)
            val secondJti = assertNotNull(secondPayload["jti"]?.jsonPrimitive?.content)
            assertNotEquals(firstJti, secondJti)
            assertTrue(
                Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$").matches(firstJti),
                "jti should be a random UUID: $firstJti",
            )
        } finally {
            keyStore.reset()
        }
    }

    @Test
    fun `reuses the same key and jkt across proofs and store instances`() {
        val keyStore = createDpopKeyStore().apply { reset() }
        try {
            val first = keyStore.publicJwk()
            val second = keyStore.publicJwk()
            assertEquals(first, second)
            assertEquals(first.thumbprint, second.thumbprint)

            val otherStore = createDpopKeyStore()
            assertEquals(first, otherStore.publicJwk())
            assertEquals(first.thumbprint, otherStore.publicJwk().thumbprint)

            val proof = DpopProofFactory(keyStore).proof(
                "POST",
                "https://gateway.example/service/method",
            )
            val jwk = Json.parseToJsonElement(decode(proof.split(".")[0]))
                .jsonObject["jwk"] as JsonObject
            assertEquals(first.x, jwk["x"]?.jsonPrimitive?.content)
            assertEquals(first.y, jwk["y"]?.jsonPrimitive?.content)

            val canonical = """{"crv":"P-256","kty":"EC","x":"${first.x}","y":"${first.y}"}"""
            assertEquals(
                base64UrlNoPadding(sha256(canonical.encodeToByteArray())),
                first.thumbprint,
            )

            keyStore.reset()
            val resetStore = createDpopKeyStore()
            val afterResetA = resetStore.publicJwk()
            resetStore.reset()
            val afterResetB = resetStore.publicJwk()
            assertNotNull(afterResetA)
            assertNotEquals(afterResetA.thumbprint, afterResetB.thumbprint)
        } finally {
            keyStore.reset()
        }
    }

    private fun secp256r1Params(): ECParameterSpec {
        val parameters = AlgorithmParameters.getInstance("EC")
        parameters.init(ECGenParameterSpec("secp256r1"))
        return parameters.getParameterSpec(ECParameterSpec::class.java)
    }

    private fun decode(segment: String): String = decodeBytes(segment).decodeToString()

    private fun decodeBytes(segment: String): ByteArray =
        Base64.UrlSafe
            .withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .decode(segment)

    private fun joseToDer(raw: ByteArray): ByteArray {
        require(raw.size == 64)
        fun encodeInteger(component: ByteArray): ByteArray {
            var start = 0
            while (start < component.size - 1 && component[start] == 0.toByte()) start++
            var value = component.copyOfRange(start, component.size)
            if (value[0].toInt() and 0x80 != 0) {
                value = byteArrayOf(0) + value
            }
            return byteArrayOf(0x02, value.size.toByte()) + value
        }
        val body = encodeInteger(raw.copyOfRange(0, 32)) +
            encodeInteger(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }
}
