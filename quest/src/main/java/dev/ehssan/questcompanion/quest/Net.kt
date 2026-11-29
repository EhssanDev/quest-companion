package dev.ehssan.questcompanion.quest

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Pairing/handshake helpers, shared in spirit with the phone module (kept duplicated so each app builds standalone). */
object Net {
    const val PORT = 8914
    const val TYPE = "_questcompanion._tcp."

    fun hmac(key: ByteArray, msg: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        return m.doFinal(msg)
    }

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun unhex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    fun rnd(n: Int): ByteArray = ByteArray(n).also { SecureRandom().nextBytes(it) }
    fun eq(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

    /** Key stream that hides the new shared secret while it travels during pairing. */
    fun mask(code: String, nonce: ByteArray): ByteArray = hmac(code.toByteArray(), "key".toByteArray() + nonce)
    fun clean(s: String) = s.replace(Regex("[\\t\\r\\n]"), " ").trim().take(40)
}
