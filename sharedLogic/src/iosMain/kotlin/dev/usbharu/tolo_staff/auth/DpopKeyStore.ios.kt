package dev.usbharu.tolo_staff.auth

import cnames.structs.__SecKey
import kotlin.concurrent.Volatile
import kotlinx.cinterop.*
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.NSLock
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecKeyCopyExternalRepresentation
import platform.Security.SecKeyCopyPublicKey
import platform.Security.SecKeyCreateRandomKey
import platform.Security.SecKeyCreateSignature
import platform.Security.SecKeyRef
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleWhenUnlockedThisDeviceOnly
import platform.Security.kSecAttrApplicationTag
import platform.Security.kSecAttrIsPermanent
import platform.Security.kSecAttrKeyClass
import platform.Security.kSecAttrKeyClassPrivate
import platform.Security.kSecAttrKeySizeInBits
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeECSECPrimeRandom
import platform.Security.kSecClass
import platform.Security.kSecClassKey
import platform.Security.kSecKeyAlgorithmECDSASignatureMessageX962SHA256
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecPrivateKeyAttrs
import platform.Security.kSecReturnRef

@OptIn(ExperimentalForeignApi::class)
actual fun createDpopKeyStore(): DpopKeyStore = IosDpopKeyStore()

@OptIn(ExperimentalForeignApi::class)
internal class IosDpopKeyStore : DpopKeyStore {
    @Volatile
    private var cachedJwk: DpopJwk? = null

    override fun publicJwk(): DpopJwk = withLock {
        cachedJwk?.let { return@withLock it }
        val privateKey = ensurePrivateKey()
        try {
            val publicKey = SecKeyCopyPublicKey(privateKey)
                ?: error("Failed to read DPoP public key")
            try {
                val external = SecKeyCopyExternalRepresentation(publicKey, null)
                    ?: error("Failed to export DPoP public key")
                try {
                    val raw = external.toByteArray()
                    val jwk = parsePublicKey(raw)
                    cachedJwk = jwk
                    jwk
                } finally {
                    CFRelease(external)
                }
            } finally {
                CFRelease(publicKey)
            }
        } finally {
            CFRelease(privateKey)
        }
    }

    override fun signJose(signingInput: ByteArray): ByteArray = withLock {
        val privateKey = ensurePrivateKey()
        val data = signingInput.toCFData() ?: error("Failed to allocate DPoP signing input")
        try {
            val signature = SecKeyCreateSignature(
                privateKey,
                kSecKeyAlgorithmECDSASignatureMessageX962SHA256,
                data,
                null,
            ) ?: error("Failed to sign DPoP proof")
            try {
                ecdsaDerToJose(signature.toByteArray())
            } finally {
                CFRelease(signature)
            }
        } finally {
            CFRelease(data)
            CFRelease(privateKey)
        }
    }

    override fun reset() {
        withLock {
            cachedJwk = null
            val tagData = applicationTag.encodeToByteArray().toCFData() ?: return@withLock
            try {
                val query = newDictionary()
                try {
                    CFDictionarySetValue(query, kSecClass, kSecClassKey)
                    CFDictionarySetValue(query, kSecAttrApplicationTag, tagData)
                    SecItemDelete(query)
                } finally {
                    CFRelease(query)
                }
            } finally {
                CFRelease(tagData)
            }
        }
    }

    private inline fun <T> withLock(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }

    private fun ensurePrivateKey(): SecKeyRef {
        loadPrivateKey()?.let { return it }
        createPrivateKey()?.let { return it }
        return loadPrivateKey() ?: error("Failed to create or load DPoP private key")
    }

    private fun loadPrivateKey(): SecKeyRef? {
        val tagData = applicationTag.encodeToByteArray().toCFData() ?: return null
        try {
            val query = newDictionary()
            try {
                CFDictionarySetValue(query, kSecClass, kSecClassKey)
                CFDictionarySetValue(query, kSecAttrKeyType, kSecAttrKeyTypeECSECPrimeRandom)
                CFDictionarySetValue(query, kSecAttrKeyClass, kSecAttrKeyClassPrivate)
                CFDictionarySetValue(query, kSecAttrApplicationTag, tagData)
                CFDictionarySetValue(query, kSecReturnRef, kCFBooleanTrue)
                CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
                return memScoped {
                    val result = alloc<CFTypeRefVar>()
                    val status = SecItemCopyMatching(query, result.ptr)
                    if (status == 0 && result.value != null) {
                        result.value?.reinterpret<__SecKey>()
                    } else {
                        null
                    }
                }
            } finally {
                CFRelease(query)
            }
        } finally {
            CFRelease(tagData)
        }
    }

    private fun createPrivateKey(): SecKeyRef? {
        val tagData = applicationTag.encodeToByteArray().toCFData() ?: return null
        val privateAttrs = newDictionary()
        val attrs = newDictionary()
        try {
            CFDictionarySetValue(privateAttrs, kSecAttrIsPermanent, kCFBooleanTrue)
            CFDictionarySetValue(privateAttrs, kSecAttrApplicationTag, tagData)
            CFDictionarySetValue(
                privateAttrs,
                kSecAttrAccessible,
                kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
            )
            CFDictionarySetValue(attrs, kSecAttrKeyType, kSecAttrKeyTypeECSECPrimeRandom)
            memScoped {
                val keySize = alloc<IntVar>()
                keySize.value = KEY_SIZE_BITS
                val keySizeNumber = CFNumberCreate(null, kCFNumberIntType, keySize.ptr)
                if (keySizeNumber != null) {
                    CFDictionarySetValue(attrs, kSecAttrKeySizeInBits, keySizeNumber)
                    CFRelease(keySizeNumber)
                }
            }
            CFDictionarySetValue(attrs, kSecPrivateKeyAttrs, privateAttrs)
            val created = SecKeyCreateRandomKey(attrs, null)
            if (created != null) {
                cachedJwk = null
            }
            return created
        } finally {
            CFRelease(attrs)
            CFRelease(privateAttrs)
            CFRelease(tagData)
        }
    }

    private fun newDictionary(): CFMutableDictionaryRef {
        val dictionary = CFDictionaryCreateMutable(
            null,
            0,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        )
        return dictionary ?: error("Failed to allocate CFDictionary")
    }

    private fun parsePublicKey(raw: ByteArray): DpopJwk {
        val x: ByteArray
        val y: ByteArray
        when {
            raw.size == 65 && raw[0] == 0x04.toByte() -> {
                x = raw.copyOfRange(1, 33)
                y = raw.copyOfRange(33, 65)
            }
            raw.size == 64 -> {
                x = raw.copyOfRange(0, 32)
                y = raw.copyOfRange(32, 64)
            }
            raw.size == 65 -> error(
                "Unexpected uncompressed DPoP public key prefix: ${raw[0].toInt() and 0xFF}"
            )
            else -> error("Unexpected DPoP public key length: ${raw.size}")
        }
        return DpopJwk(
            x = base64UrlNoPadding(x),
            y = base64UrlNoPadding(y),
        )
    }

    private companion object {
        val lock = NSLock()
        const val applicationTag = "dev.usbharu.tolostaff.dpop.key"
        const val KEY_SIZE_BITS = 256
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toCFData(): CFDataRef? {
    if (isEmpty()) return CFDataCreate(null, null, 0)
    return usePinned { pinned ->
        CFDataCreate(null, pinned.addressOf(0).reinterpret(), size.toLong())
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun CFDataRef.toByteArray(): ByteArray {
    val length = CFDataGetLength(this).toInt()
    if (length <= 0) return ByteArray(0)
    val bytes = CFDataGetBytePtr(this) ?: return ByteArray(0)
    return ByteArray(length) { index -> bytes[index].toInt().toByte() }
}
