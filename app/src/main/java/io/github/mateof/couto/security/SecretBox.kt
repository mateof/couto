package io.github.mateof.couto.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretBox {
    @Throws(GeneralSecurityException::class)
    fun seal(alias: String, secret: String): String

    fun open(alias: String, sealed: String): String?

    fun keepOnly(alias: String?)
}

class KeystoreBox(private val onFailure: (Exception) -> Unit) : SecretBox {
    override fun seal(alias: String, secret: String): String = try {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key(alias) ?: createKey(alias)) }
        Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(secret.encodeToByteArray()))
    } catch (error: ProviderException) {
        throw GeneralSecurityException(error)
    }

    override fun open(alias: String, sealed: String): String? = attempt {
        key(alias)?.let { key ->
            val content = Base64.getDecoder().decode(sealed)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, content, 0, IV_BYTES))
            cipher.doFinal(content, IV_BYTES, content.size - IV_BYTES).decodeToString()
        }
    }

    override fun keepOnly(alias: String?) {
        attempt { keystore().run { aliases().toList().filter { it != alias }.forEach(::deleteEntry) } }
    }

    private fun <T> attempt(action: () -> T): T? = try {
        action()
    } catch (error: GeneralSecurityException) {
        onFailure(error)
        null
    } catch (error: ProviderException) {
        onFailure(error)
        null
    } catch (error: IllegalArgumentException) {
        onFailure(error)
        null
    }

    private fun keystore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun key(alias: String) = keystore().getKey(alias, null) as SecretKey?

    private fun createKey(alias: String): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val TAG_BITS = 128
        const val IV_BYTES = 12
    }
}
