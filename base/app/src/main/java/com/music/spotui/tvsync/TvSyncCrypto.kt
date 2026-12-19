package com.music.spotui.tvsync

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Clean-room AES-256-GCM + HKDF-SHA256 transport crypto for encrypted LAN Phone <-> TV sync.
 */
object TvSyncCrypto {
    private const val AES_KEY_BYTES = 32
    private const val GCM_NONCE_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val random = SecureRandom()

    fun generatePairingSecret(bytes: Int = 32): ByteArray =
        ByteArray(bytes).also { random.nextBytes(it) }

    /**
     * Derives a 256-bit session key from a shared pairing secret and salt via HKDF-SHA256.
     */
    fun deriveSessionKey(secret: ByteArray, salt: ByteArray, info: ByteArray = "revera-tvsync-v1".toByteArray()): ByteArray {
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(effectiveSalt, secret)
        val t1 = hmacSha256(prk, info + byteArrayOf(1))
        return t1.copyOf(AES_KEY_BYTES)
    }

    /**
     * Encrypts [plaintext] with AES-256-GCM and prepends the random 12-byte nonce.
     */
    fun encrypt(key: ByteArray, plaintext: ByteArray, aad: ByteArray? = null): ByteArray {
        require(key.size == AES_KEY_BYTES) { "AES-256 key must be 32 bytes" }
        val nonce = ByteArray(GCM_NONCE_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        if (aad != null) cipher.updateAAD(aad)
        val ct = cipher.doFinal(plaintext)
        return nonce + ct
    }

    /**
     * Decrypts a payload produced by [encrypt] (12-byte nonce || ciphertext || 16-byte tag).
     */
    fun decrypt(key: ByteArray, payload: ByteArray, aad: ByteArray? = null): ByteArray {
        require(key.size == AES_KEY_BYTES) { "AES-256 key must be 32 bytes" }
        require(payload.size > GCM_NONCE_BYTES + 16) { "Encrypted payload too short" }
        val nonce = payload.copyOfRange(0, GCM_NONCE_BYTES)
        val ct = payload.copyOfRange(GCM_NONCE_BYTES, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }
}
