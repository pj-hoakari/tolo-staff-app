package dev.usbharu.tolo_staff.auth

import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

actual fun createDpopKeyStore(): DpopKeyStore = JvmDpopKeyStore()

internal class JvmDpopKeyStore : DpopKeyStore {
    override fun publicJwk(): DpopJwk = JvmDpopKeyHolder.key().second

    override fun signJose(signingInput: ByteArray): ByteArray {
        val keyPair = JvmDpopKeyHolder.key().first
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(keyPair.private)
        signature.update(signingInput)
        return ecdsaDerToJose(signature.sign())
    }

    override fun reset() {
        JvmDpopKeyHolder.reset()
    }
}

/**
 * Software P-256 key shared inside the JVM process for local and unit-test use.
 */
private object JvmDpopKeyHolder {
    private var keyPair: KeyPair? = null
    private var jwk: DpopJwk? = null

    @Synchronized
    fun key(): Pair<KeyPair, DpopJwk> {
        keyPair?.let { existing ->
            jwk?.let { return existing to it }
        }
        val generated = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val publicKey = generated.public as ECPublicKey
        val publicJwk = DpopJwk(
            x = base64UrlNoPadding(publicKey.w.affineX.toFixedLengthBytes(32)),
            y = base64UrlNoPadding(publicKey.w.affineY.toFixedLengthBytes(32)),
        )
        keyPair = generated
        jwk = publicJwk
        return generated to publicJwk
    }

    @Synchronized
    fun reset() {
        keyPair = null
        jwk = null
    }
}

private fun BigInteger.toFixedLengthBytes(size: Int): ByteArray {
    val bytes = toByteArray()
    var start = 0
    while (start < bytes.size - 1 && bytes[start] == 0.toByte()) start++
    val unsigned = bytes.copyOfRange(start, bytes.size)
    require(unsigned.size <= size) { "Unexpected EC coordinate size: ${unsigned.size}" }
    val output = ByteArray(size)
    unsigned.copyInto(output, size - unsigned.size)
    return output
}
