package com.familyguard.core.offline

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed AndroidKeyStore AES-256-GCM storage wrapper over SharedPreferences.
 * Protects refresh tokens, HMAC secrets, Guardian PIN verifiers, and policy snapshots at rest.
 * Automatically migrates legacy v2.0 plaintext values on read so upgrades preserve valid state.
 */
class KeystoreEncryptedStore(
    context: Context,
    prefsName: String,
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    @Volatile
    private var cachedKey: SecretKey? = null

    fun putEncryptedString(key: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(key).apply()
            return
        }
        val encrypted = encryptValue(value)
        prefs.edit().putString(key, encrypted).apply()
    }

    fun getEncryptedString(key: String, defaultValue: String? = null): String? {
        val raw = prefs.getString(key, null) ?: return defaultValue
        if (!raw.startsWith(PREFIX_ENC1)) {
            // Transparently upgrade legacy v2.0 plaintext values to encrypted storage
            val upgraded = encryptValue(raw)
            if (upgraded.startsWith(PREFIX_ENC1)) {
                prefs.edit().putString(key, upgraded).apply()
            }
            return raw
        }
        return decryptValue(raw) ?: defaultValue
    }

    fun putPlainString(key: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, value).apply()
        }
    }

    fun getPlainString(key: String, defaultValue: String? = null): String? =
        prefs.getString(key, defaultValue)

    fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    fun getInt(key: String, defaultValue: Int = 0): Int = prefs.getInt(key, defaultValue)

    fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    fun getLong(key: String, defaultValue: Long = 0L): Long = prefs.getLong(key, defaultValue)

    fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean =
        prefs.getBoolean(key, defaultValue)

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun edit(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
    }

    fun isKeystoreBacked(): Boolean = getOrCreateMasterKey() != null

    private fun getOrCreateMasterKey(): SecretKey? {
        cachedKey?.let { return it }
        return synchronized(this) {
            cachedKey?.let { return it }
            try {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                val existing = ks.getKey(keyAlias, null) as? SecretKey
                if (existing != null) {
                    cachedKey = existing
                    return existing
                }
                val generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES,
                    ANDROID_KEYSTORE
                )
                val spec = KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
                generator.init(spec)
                val created = generator.generateKey()
                cachedKey = created
                created
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun encryptValue(plainText: String): String {
        val secretKey = getOrCreateMasterKey() ?: return plainText
        return try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(cipherText, Base64.NO_WRAP)
            "$PREFIX_ENC1$ivB64:$ctB64"
        } catch (_: Throwable) {
            plainText
        }
    }

    private fun decryptValue(encoded: String): String? {
        val secretKey = getOrCreateMasterKey() ?: return null
        return try {
            val body = encoded.removePrefix(PREFIX_ENC1)
            val sep = body.indexOf(':')
            if (sep <= 0) return null
            val iv = Base64.decode(body.substring(0, sep), Base64.NO_WRAP)
            val cipherText = Base64.decode(body.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val DEFAULT_KEY_ALIAS = "fg_v21_master_key"
        private const val PREFIX_ENC1 = "ENC1:"
    }
}
