package dev.usbharu.tolo_staff.auth

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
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

    override fun publicJwk(): DpopJwk = synchronized(LOCK) {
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

    override fun signJose(signingInput: ByteArray): ByteArray = synchronized(LOCK) {
        val (privateKey, _) = loadOrCreateKey()
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(privateKey)
        signature.update(signingInput)
        return ecdsaDerToJose(signature.sign())
    }

    override fun reset() {
        synchronized(LOCK) {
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
    }

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun loadOrCreateKey(): Pair<PrivateKey, Certificate> {
        val store = keyStore()
        var generationFailure: Throwable? = null
        if (!store.containsAlias(KEY_ALIAS) || store.getKey(KEY_ALIAS, null) == null) {
            try {
                generateKey()
            } catch (error: Throwable) {
                // A concurrent generator may have created the entry; re-read below.
                generationFailure = error
            }
        }
        val privateKey = store.getKey(KEY_ALIAS, null) as? PrivateKey
            ?: throw IllegalStateException(
                "AndroidKeyStore DPoP private key is unavailable",
                generationFailure,
            )
        val certificate = store.getCertificate(KEY_ALIAS)
            ?: throw IllegalStateException(
                "AndroidKeyStore DPoP certificate is unavailable",
                generationFailure,
            )
        return privateKey to certificate
    }

    private fun generateKey() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                generateKey(useStrongBox = true)
                return
            } catch (_: StrongBoxUnavailableException) {
                // Fall back to the standard TEE-backed key store below.
            } catch (_: Throwable) {
                // StrongBox is best effort; fall back to the standard TEE-backed key store.
            }
        }
        generateKey(useStrongBox = false)
    }

    private fun generateKey(useStrongBox: Boolean) {
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN,
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(false)
        if (useStrongBox) {
            builder.setIsStrongBoxBacked(true)
        }
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE,
        )
        generator.initialize(builder.build())
        generator.generateKeyPair()
        cachedJwk = null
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
        val LOCK = Any()
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "tolo_staff_dpop_key"
        const val COORDINATE_SIZE = 32
    }
}
