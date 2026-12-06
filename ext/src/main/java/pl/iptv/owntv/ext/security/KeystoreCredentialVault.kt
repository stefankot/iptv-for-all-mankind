package pl.iptv.owntv.ext.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Android Keystore AES-256-GCM vault (P12, ottplay-android pattern) + mandatory URL/credential
 * redaction before any diagnostic log or report leaves RAM.
 */
class KeystoreCredentialVault(
    private val keyAlias: String = DEFAULT_ALIAS,
) {
    private val fallbackKey: SecretKey by lazy {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        SecretKeySpec(bytes, "AES")
    }

    fun encrypt(plainText: String): String {
        val key = resolveKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return "$PREFIX:${encode(iv)}:${encode(encrypted)}"
    }

    fun decrypt(payload: String): String {
        if (!payload.startsWith("$PREFIX:")) return payload
        val parts = payload.split(':')
        require(parts.size == 3) { "Malformed encrypted payload" }
        val iv = decode(parts[1])
        val encrypted = decode(parts[2])
        val key = resolveKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(encrypted).toString(Charsets.UTF_8)
    }

    private fun resolveKey(): SecretKey = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(keyAlias, null) as? SecretKey)?.let { return@runCatching it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        gen.generateKey()
    }.getOrElse { fallbackKey }

    private fun encode(bytes: ByteArray): String =
        runCatching { Base64.encodeToString(bytes, Base64.NO_WRAP) }
            .getOrElse { java.util.Base64.getEncoder().encodeToString(bytes) }

    private fun decode(text: String): ByteArray =
        runCatching { Base64.decode(text, Base64.NO_WRAP) }
            .getOrElse { java.util.Base64.getDecoder().decode(text) }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_ALIAS = "pl.iptv.owntv.ext.vault.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX = "v1"

        private val QUERY_SECRET_RX =
            Regex("""(?i)(username|password|user|pass|token|data|auth|signature|sig|key|mac)=([^&\s]+)""")
        private val XTREAM_PATH_RX =
            Regex("""(https?://[^/\s]+/(?:live|movie|series|timeshift)/)([^/\s]+)/([^/\s]+)/""")
        private val USER_PATH_RX =
            Regex("""(https?://[^/\s]+/u/)([^/\s]+)/""")
        private val HLSGD_RX =
            Regex("""(https?://[^/\s]*hls\.gd/[^/\s]+/[^/\s]+/)([^/\s]+)/""")
        private val USERINFO_RX =
            Regex("""(https?://)([^:@\s]+):([^@\s]+)@""")

        fun redactSecrets(input: String): String = input
            .replace(USERINFO_RX, "$1***:***@")
            .replace(QUERY_SECRET_RX, "$1=***")
            .replace(XTREAM_PATH_RX, "$1***/***/")
            .replace(USER_PATH_RX, "$1***/")
            .replace(HLSGD_RX, "$1***/")
    }
}
