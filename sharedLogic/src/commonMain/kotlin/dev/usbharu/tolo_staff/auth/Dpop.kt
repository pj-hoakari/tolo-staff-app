package dev.usbharu.tolo_staff.auth

import dev.usbharu.tolo_staff.streaming.randomUuidString
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Clock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Public part of the persistent DPoP key as a P-256 JWK.
 *
 * Coordinates [x] and [y] are base64url encoded without padding.
 */
data class DpopJwk(
    val x: String,
    val y: String,
) {
    fun toJsonObject(): JsonObject = buildJsonObject {
        put("kty", "EC")
        put("crv", "P-256")
        put("x", x)
        put("y", y)
    }

    /**
     * RFC 7638 JWK thumbprint (`jkt`) of this public key.
     */
    val thumbprint: String
        get() {
            val canonical = """{"crv":"P-256","kty":"EC","x":"$x","y":"$y"}"""
            return base64UrlNoPadding(sha256(canonical.encodeToByteArray()))
        }
}

/**
 * Platform-backed store for the DPoP signing key.
 *
 * Implementations must never export or log the private key. [signJose] returns
 * the ECDSA P-256 signature in JOSE raw `R || S` format (64 bytes).
 */
interface DpopKeyStore {
    fun publicJwk(): DpopJwk

    fun signJose(signingInput: ByteArray): ByteArray

    /**
     * Deletes the persisted key and clears any cached material (used by tests
     * and account reset flows).
     */
    fun reset()

    fun proof(
        method: String,
        url: String,
        accessToken: String? = null,
        nonce: String? = null,
    ): String =
        DpopProofFactory(this).proof(method, url, accessToken, nonce)
}

expect fun createDpopKeyStore(): DpopKeyStore

class DpopProofFactory(
    private val keyStore: DpopKeyStore,
    private val nowEpochSeconds: () -> Long = { Clock.System.now().epochSeconds },
    private val jtiFactory: () -> String = { randomUuidString() },
) {
    fun proof(
        method: String,
        url: String,
        accessToken: String? = null,
        nonce: String? = null,
    ): String {
        val htm = method.trim().uppercase()
        require(htm.isNotEmpty()) { "DPoP htm must not be blank" }
        val htu = normalizeHtu(url)
        val header = buildJsonObject {
            put("typ", "dpop+jwt")
            put("alg", "ES256")
            put("jwk", keyStore.publicJwk().toJsonObject())
        }
        val payload = buildJsonObject {
            put("jti", jtiFactory())
            put("htm", htm)
            put("htu", htu)
            put("iat", nowEpochSeconds())
            if (!nonce.isNullOrBlank()) {
                put("nonce", nonce)
            }
            if (accessToken != null) {
                put("ath", base64UrlNoPadding(sha256(accessToken.encodeToByteArray())))
            }
        }
        val headerSegment = base64UrlNoPadding(encodeJson(header))
        val payloadSegment = base64UrlNoPadding(encodeJson(payload))
        val signingInput = "$headerSegment.$payloadSegment"
        val signature = keyStore.signJose(signingInput.encodeToByteArray())
        require(signature.size == JOSE_ECDSA_SIGNATURE_SIZE) {
            "DPoP signature must be $JOSE_ECDSA_SIGNATURE_SIZE bytes but was ${signature.size}"
        }
        return "$signingInput.${base64UrlNoPadding(signature)}"
    }

    internal fun normalizeHtu(url: String): String {
        val withoutFragment = url.substringBefore('#')
        val withoutQuery = withoutFragment.substringBefore('?')
        require(
            withoutQuery.startsWith("http://", ignoreCase = true) ||
                withoutQuery.startsWith("https://", ignoreCase = true)
        ) {
            "DPoP htu must be an absolute http(s) URL"
        }
        return withoutQuery
    }

    private fun encodeJson(element: JsonObject): ByteArray =
        JSON.encodeToString(JsonObject.serializer(), element).encodeToByteArray()

    private companion object {
        const val JOSE_ECDSA_SIGNATURE_SIZE = 64
        val JSON = Json
    }
}

@OptIn(ExperimentalEncodingApi::class)
fun base64UrlNoPadding(bytes: ByteArray): String =
    Base64.UrlSafe
        .withPadding(Base64.PaddingOption.ABSENT)
        .encode(bytes)

/**
 * Converts an ASN.1 DER encoded ECDSA signature into the JOSE raw `R || S`
 * representation (32-byte big-endian components for P-256).
 */
internal fun ecdsaDerToJose(der: ByteArray, componentSize: Int = 32): ByteArray {
    var index = 0

    fun readLength(): Int {
        require(index < der.size) { "Truncated DER signature" }
        val first = der[index++].toInt() and 0xFF
        if (first < 0x80) return first
        val byteCount = first and 0x7F
        require(byteCount in 1..2) { "Unsupported DER length" }
        var length = 0
        repeat(byteCount) {
            require(index < der.size) { "Truncated DER signature" }
            length = (length shl 8) or (der[index++].toInt() and 0xFF)
        }
        return length
    }

    fun readInteger(): ByteArray {
        require(index < der.size && der[index] == 0x02.toByte()) { "Invalid DER integer" }
        index++
        val length = readLength()
        require(length > 0 && index + length <= der.size) { "Invalid DER integer length" }
        val value = der.copyOfRange(index, index + length)
        index += length
        return value
    }

    require(der.isNotEmpty() && der[0] == 0x30.toByte()) { "Invalid DER signature" }
    index = 1
    val sequenceLength = readLength()
    require(index + sequenceLength == der.size) { "Invalid DER sequence length" }
    val r = readInteger()
    val s = readInteger()
    require(index == der.size) { "Trailing bytes in DER signature" }

    val output = ByteArray(componentSize * 2)
    fun placeComponent(value: ByteArray, offset: Int) {
        var start = 0
        while (start < value.size - 1 && value[start] == 0.toByte()) start++
        val unsigned = value.copyOfRange(start, value.size)
        require(unsigned.size <= componentSize) {
            "ECDSA component is larger than $componentSize bytes"
        }
        unsigned.copyInto(output, offset + componentSize - unsigned.size)
    }
    placeComponent(r, 0)
    placeComponent(s, componentSize)
    return output
}

/**
 * SHA-256 implemented in common Kotlin so DPoP `ath` can be computed on every
 * platform without additional dependencies.
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
internal fun sha256(message: ByteArray): ByteArray {
    val k = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(),
        0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3,
        0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc,
        0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(),
        0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
        0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(),
        0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5,
        0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(),
        0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )

    var h0 = 0x6a09e667
    var h1 = 0xbb67ae85.toInt()
    var h2 = 0x3c6ef372
    var h3 = 0xa54ff53a.toInt()
    var h4 = 0x510e527f
    var h5 = 0x9b05688c.toInt()
    var h6 = 0x1f83d9ab
    var h7 = 0x5be0cd19

    val paddedLength = ((message.size + 9 + 63) / 64) * 64
    val padded = ByteArray(paddedLength)
    message.copyInto(padded)
    padded[message.size] = 0x80.toByte()
    var bitLength = message.size.toLong() * 8L
    for (i in 0 until 8) {
        padded[paddedLength - 1 - i] = (bitLength and 0xFFL).toByte()
        bitLength = bitLength ushr 8
    }

    val w = IntArray(64)
    var offset = 0
    while (offset < paddedLength) {
        for (i in 0 until 16) {
            val j = offset + i * 4
            w[i] = ((padded[j].toInt() and 0xFF) shl 24) or
                ((padded[j + 1].toInt() and 0xFF) shl 16) or
                ((padded[j + 2].toInt() and 0xFF) shl 8) or
                (padded[j + 3].toInt() and 0xFF)
        }
        for (i in 16 until 64) {
            val x = w[i - 15]
            val s0 = x.rotateRight(7) xor x.rotateRight(18) xor (x ushr 3)
            val y = w[i - 2]
            val s1 = y.rotateRight(17) xor y.rotateRight(19) xor (y ushr 10)
            w[i] = w[i - 16] + s0 + w[i - 7] + s1
        }
        var a = h0
        var b = h1
        var c = h2
        var d = h3
        var e = h4
        var f = h5
        var g = h6
        var h = h7
        for (i in 0 until 64) {
            val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
            val ch = (e and f) xor (e.inv() and g)
            val temp1 = h + s1 + ch + k[i] + w[i]
            val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
            val maj = (a and b) xor (a and c) xor (b and c)
            val temp2 = s0 + maj
            h = g
            g = f
            f = e
            e = d + temp1
            d = c
            c = b
            b = a
            a = temp1 + temp2
        }
        h0 += a
        h1 += b
        h2 += c
        h3 += d
        h4 += e
        h5 += f
        h6 += g
        h7 += h
        offset += 64
    }

    val output = ByteArray(32)
    intArrayOf(h0, h1, h2, h3, h4, h5, h6, h7).forEachIndexed { index, value ->
        output[index * 4] = (value ushr 24).toByte()
        output[index * 4 + 1] = (value ushr 16).toByte()
        output[index * 4 + 2] = (value ushr 8).toByte()
        output[index * 4 + 3] = value.toByte()
    }
    return output
}

private fun Int.rotateRight(bits: Int): Int = (this ushr bits) or (this shl (32 - bits))
