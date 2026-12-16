package dev.usbharu.tolo_staff.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

actual fun createDpopKeyStore(): DpopKeyStore = AndroidDpopKeyStore()

internal class AndroidDpopKeyStore : DpopKeyStore {
    @Volatile
    private var cachedJwk: DpopJwk? = null

    @Synchronized
    override fun publicJwk(): DpopJwk {
        cachedJwk?.let { return it }
        val (_, certificate) = loadOrCreateKey()
        val publicKey = certificate.publicKey as ECPublicKey
        val jwk = DpopJwk(
            x = base64UrlNoPadding(publicKey.w.affineX.toFixedLengthBytes(COORDINATE_SIZE)),
            y = base64UrlNoPadding(publicKey.w.affineY.toFixedLengthBytes(COORDINATE_SIZE)),
        )
        cachedJwk = jwk
        return jwk
    }

    @Synchronized
    override fun signJose(signingInput: ByteArray): ByteArray {
        val (privateKey, _) = loadOrCreateKey()
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(privateKey)
        signature.update(signingInput)
        return ecdsaDerToJose(signature.sign())
    }

    @Synchronized
    override fun reset() {
        try {
            val store = keyStore()
            if (store.containsAlias(KEY_ALIAS)) {
                store.deleteEntry(KEY_ALIAS)
            }
        } catch (_: Throwable) {
            // The keystore may be unavailable in host tests; clearing the cache is best effort.
        }
        cachedJwk = null
    }

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun loadOrCreateKey(): Pair<PrivateKey, Certificate> {
        val store = keyStore()
        if (!store.containsAlias(KEY_ALIAS) || store.getKey(KEY_ALIAS, null) == null) {
            try {
                generateKey()
            } catch (_: Throwable) {
                // A concurrent generator may have created the entry; re-read below.
            }
        }
        val privateKey = store.getKey(KEY_ALIAS, null) as? PrivateKey
            ?: error("AndroidKeyStore DPoP private key is unavailable")
        val certificate = store.getCertificate(KEY_ALIAS)
            ?: error("AndroidKeyStore DPoP certificate is unavailable")
        return privateKey to certificate
    }

    private fun generateKey() {
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE,
        )
        generator.initialize(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN,
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .build()
        )
        generator.generateKeyPair()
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

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "tolo_staff_dpop_key"
        const val COORDINATE_SIZE = 32
    }
}
