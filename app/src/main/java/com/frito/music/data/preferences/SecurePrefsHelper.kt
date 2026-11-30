package com.frito.music.data.preferences

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Helper ligero basado en Android Keystore (AES-256-GCM) para cifrar secretos
 * guardados en SharedPreferences (cookies de sesión, tokens API) sin depender
 * de librerías externas ni perder sesiones ya existentes (migración transparente).
 */
object SecurePrefsHelper {
    private const val TAG = "SecurePrefsHelper"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "frito_music_secrets_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ENC_PREFIX = "enc:v1:"
    private const val IV_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BITS = 128

    private val lock = Any()
    private val secureRandom = SecureRandom()

    private fun getOrCreateSecretKey(): SecretKey? = synchronized(lock) {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        }.onFailure {
            Log.w(TAG, "No se pudo inicializar AndroidKeyStore: ${it.message}")
        }.getOrNull()
    }

    fun encrypt(plainText: String): String? {
        if (plainText.isEmpty()) return plainText
        val key = getOrCreateSecretKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            ENC_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        }.onFailure {
            Log.w(TAG, "Fallo cifrando valor en Keystore: ${it.message}")
        }.getOrNull()
    }

    fun decrypt(storedValue: String): String? {
        if (!storedValue.startsWith(ENC_PREFIX)) return storedValue
        val key = getOrCreateSecretKey() ?: return null
        return runCatching {
            val combined = Base64.decode(storedValue.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH_BYTES) return null
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val cipherText = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }.onFailure {
            Log.w(TAG, "Fallo descifrando valor en Keystore: ${it.message}")
        }.getOrNull()
    }

    fun putSecret(prefs: SharedPreferences, key: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(key).apply()
            return
        }
        val toStore = encrypt(value) ?: value
        prefs.edit().putString(key, toStore).apply()
    }

    /**
     * Lee un secreto. Si aún estaba guardado en texto plano (versión anterior),
     * lo devuelve y lo re-cifra transparentemente en disco.
     */
    fun getSecret(prefs: SharedPreferences, key: String): String? {
        val raw = prefs.getString(key, null) ?: return null
        if (raw.isEmpty()) return raw
        if (!raw.startsWith(ENC_PREFIX)) {
            encrypt(raw)?.let { encrypted ->
                prefs.edit().putString(key, encrypted).apply()
            }
            return raw
        }
        return decrypt(raw)
    }
}
