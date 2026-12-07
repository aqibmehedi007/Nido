package com.droidhost.babymonitor.crypto

import android.util.Base64
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class DerivedMonitorKeys(
  val authKey: ByteArray,
  val encKey: ByteArray,
) {
  fun wipe() {
    authKey.fill(0)
    encKey.fill(0)
  }
}

data class DecryptedFrame(
  val type: Byte,
  val seq: Long,
  val tsMs: Long,
  val payload: ByteArray,
)

object MonitorE2EE {
  private val MAGIC = byteArrayOf('D'.code.toByte(), 'H'.code.toByte(), 'M'.code.toByte(), '1'.code.toByte())
  const val FRAME_VIDEO: Byte = 'V'.code.toByte()
  const val FRAME_AUDIO: Byte = 'A'.code.toByte()
  const val FRAME_PTT: Byte = 'T'.code.toByte()
  private const val AAD_LEN = 21 // 4B magic + 1B type + 8B seq + 8B tsMs
  private const val HEADER_LEN = 33 // + 12B IV

  fun deriveKeys(masterKey: String, saltB64: String, iterations: Int): DerivedMonitorKeys {
    val clean = masterKey.trim()
    require(clean.length >= 8) { "Master Key must be at least 8 characters" }
    val salt = Base64.decode(saltB64, Base64.DEFAULT)
    val rounds = if (iterations >= 10_000) iterations else 100_000

    val spec = PBEKeySpec(clean.toCharArray(), salt, rounds, 256)
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val root = factory.generateSecret(spec).encoded
    spec.clearPassword()

    return try {
      val authKey = hmacSha256(root, "droidhost-monitor-auth-v1".toByteArray(Charsets.UTF_8))
      val encKey = hmacSha256(root, "droidhost-monitor-e2ee-v1".toByteArray(Charsets.UTF_8))
      DerivedMonitorKeys(authKey = authKey, encKey = encKey)
    } finally {
      root.fill(0)
    }
  }

  fun fromBase64Keys(authKeyB64: String, encKeyB64: String): DerivedMonitorKeys {
    val authBytes = Base64.decode(authKeyB64.trim(), Base64.DEFAULT)
    val encBytes = Base64.decode(encKeyB64.trim(), Base64.DEFAULT)
    require(authBytes.size == 32 && encBytes.size == 32) { "Invalid bundled Monitor E2EE keys" }
    return DerivedMonitorKeys(authKey = authBytes, encKey = encBytes)
  }

  fun signChallenge(authKey: ByteArray, nonce: String): String {
    val mac = hmacSha256(authKey, nonce.toByteArray(Charsets.UTF_8))
    return mac.joinToString("") { "%02x".format(it) }
  }

  fun decryptFrame(encKey: ByteArray, packet: ByteArray): DecryptedFrame? {
    if (packet.size <= HEADER_LEN + 16) return null
    for (i in 0 until 4) {
      if (packet[i] != MAGIC[i]) return null
    }
    val aad = packet.copyOfRange(0, AAD_LEN)
    val iv = packet.copyOfRange(AAD_LEN, HEADER_LEN)
    val ct = packet.copyOfRange(HEADER_LEN, packet.size)

    val bb = ByteBuffer.wrap(aad).order(ByteOrder.BIG_ENDIAN)
    bb.position(4)
    val fType = bb.get()
    val seq = bb.long
    val tsMs = bb.long

    return runCatching {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(
        Cipher.DECRYPT_MODE,
        SecretKeySpec(encKey, "AES"),
        GCMParameterSpec(128, iv),
      )
      cipher.updateAAD(aad)
      val plain = cipher.doFinal(ct)
      DecryptedFrame(type = fType, seq = seq, tsMs = tsMs, payload = plain)
    }.getOrNull()
  }

  fun encryptPttFrame(encKey: ByteArray, seq: Long, pcmPayload: ByteArray): ByteArray {
    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val aad = ByteBuffer.allocate(AAD_LEN).order(ByteOrder.BIG_ENDIAN)
      .put(MAGIC)
      .put(FRAME_PTT)
      .putLong(seq)
      .putLong(System.currentTimeMillis())
      .array()

    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(
      Cipher.ENCRYPT_MODE,
      SecretKeySpec(encKey, "AES"),
      GCMParameterSpec(128, iv),
    )
    cipher.updateAAD(aad)
    val ct = cipher.doFinal(pcmPayload)

    return ByteArray(HEADER_LEN + ct.size).also { out ->
      System.arraycopy(aad, 0, out, 0, AAD_LEN)
      System.arraycopy(iv, 0, out, AAD_LEN, 12)
      System.arraycopy(ct, 0, out, HEADER_LEN, ct.size)
    }
  }

  private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(data)
  }
}
