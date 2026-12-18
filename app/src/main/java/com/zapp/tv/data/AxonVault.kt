package com.zapp.tv.data

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The account's key vault, the same one the Axon website and Mac app use: add-ons and API keys are kept in the
 * account as `secret` rows, scrambled with AES-256-GCM under a key made from the account password
 * (PBKDF2-SHA256, 120 000 rounds, a salt the account keeps). Nothing here can read a row without that key.
 */
object AxonVault {
    const val ITERATIONS = 120_000
    private const val TAG_BITS = 128

    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    fun unb64(s: String): ByteArray = Base64.decode(s, Base64.DEFAULT)

    /** PBKDF2-HMAC-SHA256 to 32 bytes (written out, as older Android versions only offer the SHA-1 kind). */
    fun deriveKey(password: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        mac.update(salt)
        mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val out = u.copyOf()
        repeat(iterations - 1) {
            u = mac.doFinal(u)
            for (i in out.indices) out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
        }
        return out
    }

    /** Scrambles [plain]; returns the new random iv and the cipher text (with its tag), both in base 64. */
    fun seal(key: ByteArray, plain: String): Pair<String, String> {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        return b64(iv) to b64(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** The text [seal] (or the website) scrambled, or null when this key doesn't open it. */
    fun open(key: ByteArray, iv: String, cipherText: String): String? = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, unb64(iv)))
        String(cipher.doFinal(unb64(cipherText)), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }
}
