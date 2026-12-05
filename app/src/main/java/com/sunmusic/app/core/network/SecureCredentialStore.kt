package com.sunmusic.app.core.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed AES-256-GCM credential store so server tokens/passwords
 * are never stored in plain text in Room or DataStore (ANDROID_PORT_GUIDE.md §13).
 */
class SecureCredentialStore(context: Context) {

    private val storeDir = File(context.applicationContext.filesDir, "secure_creds").apply { mkdirs() }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "sun_music_server_cred_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }

    suspend fun saveSecret(slot: String, secret: String) = withContext(Dispatchers.IO) {
        val file = File(storeDir, "${slot.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.enc")
        if (secret.isEmpty()) {
            file.delete()
            return@withContext
        }
        val key = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        file.writeText(encoded, Charsets.UTF_8)
    }

    suspend fun readSecret(slot: String): String? = withContext(Dispatchers.IO) {
        val file = File(storeDir, "${slot.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.enc")
        if (!file.exists()) return@withContext null
        runCatching {
            val parts = file.readText(Charsets.UTF_8).split(":")
            if (parts.size != 2) return@runCatching null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun clearSecret(slot: String) = withContext(Dispatchers.IO) {
        File(storeDir, "${slot.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.enc").delete()
    }

    @Synchronized
    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}
