package dev.usbharu.tolo_staff

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.usbharu.tolo_staff.feature.auth.AuthTokens
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal sealed interface LoadResult {
    data class Found(val tokens: AuthTokens) : LoadResult
    data object NotFound : LoadResult
    data object Mismatch : LoadResult
    data class Error(val cause: Throwable) : LoadResult
}

internal fun encodeAuthVaultPayload(
    tokens: AuthTokens,
    issuerUrl: String,
    tenantId: String?,
): String = buildJsonObject {
    put("tenantAccessToken", tokens.tenantAccessToken)
    put("tenantExpiresAt", tokens.tenantExpiresAtEpochSeconds)
    put("refreshToken", tokens.refreshToken)
    put("idToken", tokens.idToken)
    put("subject", tokens.subject)
    put("issuerUrl", issuerUrl.trimEnd('/'))
    put("tenantId", tenantId.orEmpty())
}.toString()

internal fun decodeAuthVaultPayload(
    payload: String,
    expectedIssuerUrl: String,
    expectedTenantId: String? = null,
): LoadResult {
    val json = try {
        Json.parseToJsonElement(payload).jsonObject
    } catch (error: Exception) {
        return LoadResult.Error(error)
    }
    val storedIssuerUrl = try {
        json.requiredString("issuerUrl")
    } catch (error: Exception) {
        return LoadResult.Error(error)
    }
    if (storedIssuerUrl.trimEnd('/') != expectedIssuerUrl.trimEnd('/')) {
        return LoadResult.Mismatch
    }
    val storedTenantId = json.optionalString("tenantId")
    if (expectedTenantId != null && storedTenantId != expectedTenantId) {
        return LoadResult.Mismatch
    }
    return try {
        LoadResult.Found(
            AuthTokens(
                tenantAccessToken = json.requiredString("tenantAccessToken"),
                tenantExpiresAtEpochSeconds = json.requiredLong("tenantExpiresAt"),
                refreshToken = json.optionalString("refreshToken"),
                idToken = json.optionalString("idToken"),
                subject = json.requiredString("subject"),
            )
        )
    } catch (error: Exception) {
        LoadResult.Error(error)
    }
}

private fun JsonObject.requiredString(key: String): String =
    optionalString(key) ?: throw IllegalArgumentException("Vault payload is missing $key")

private fun JsonObject.optionalString(key: String): String? =
    this[key]
        ?.takeUnless { it is JsonNull }
        ?.jsonPrimitive
        ?.contentOrNull
        ?.takeIf { it.isNotBlank() }

private fun JsonObject.requiredLong(key: String): Long =
    this[key]
        ?.takeUnless { it is JsonNull }
        ?.jsonPrimitive
        ?.longOrNull
        ?: throw IllegalArgumentException("Vault payload is missing $key")

internal class AndroidAuthVault(context: Context) {
    private val preferences = context.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun save(tokens: AuthTokens, issuerUrl: String, tenantId: String? = null) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plaintext = encodeAuthVaultPayload(tokens, issuerUrl, tenantId).toByteArray(Charsets.UTF_8)
        val ciphertext = Base64.encodeToString(cipher.doFinal(plaintext), Base64.NO_WRAP)
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val saved = preferences.edit()
            .putString(KEY_CIPHERTEXT, ciphertext)
            .putString(KEY_IV, iv)
            .commit()
        check(saved) { "Failed to persist OIDC tokens" }
    }

    fun load(expectedIssuerUrl: String, expectedTenantId: String? = null): LoadResult {
        val ciphertext = preferences.getString(KEY_CIPHERTEXT, null)
        val iv = preferences.getString(KEY_IV, null)
        if (ciphertext.isNullOrBlank() || iv.isNullOrBlank()) {
            return LoadResult.NotFound
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(
                    GCM_TAG_LENGTH_BITS,
                    Base64.decode(iv, Base64.NO_WRAP),
                ),
            )
            val plaintext = String(
                cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)),
                Charsets.UTF_8,
            )
            decodeAuthVaultPayload(plaintext, expectedIssuerUrl, expectedTenantId)
        } catch (error: Exception) {
            LoadResult.Error(error)
        }
    }

    fun clear() {
        preferences.edit().clear().commit()
    }

    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(AES_KEY_SIZE_BITS)
                    .build()
            )
            generateKey()
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "tolo_staff_oidc_tokens"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_LENGTH_BITS = 128
        const val AES_KEY_SIZE_BITS = 256
        const val PREFERENCES_NAME = "oidc_secure_state"
        const val KEY_CIPHERTEXT = "ciphertext"
        const val KEY_IV = "iv"
    }
}
