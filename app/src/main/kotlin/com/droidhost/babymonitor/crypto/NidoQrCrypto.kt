package com.droidhost.babymonitor.crypto

import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class DecryptedNidoQr(
  val baseUrl: String,
  val localUrl: String,
  val deviceName: String,
  val claimCode: String,
  val pairKeyB64Url: String = "",
  val authKeyB64: String = "",
  val encKeyB64: String = "",
  val expMs: Long = 0L,
)

data class DecryptedClaimBundle(
  val deviceName: String,
  val baseUrl: String,
  val localUrl: String,
  val authKeyB64: String,
  val encKeyB64: String,
)

object NidoQrCrypto {
  const val PREFIX_V2 = "NIDOQR2:"
  const val PREFIX_V3 = "NIDOQR3:"
  const val BUNDLE_PREFIX_V3 = "B3:"

  private const val SECRET_SEED_V2 = "Nido::DroidHost::InstantPair::2026::v2"
  private const val SECRET_SEED_V3 = "Nido::DroidHost::InstantPair::2026::v3"

  fun isEncryptedPrefix(trimmed: String): Boolean =
    trimmed.startsWith(PREFIX_V3) || trimmed.startsWith(PREFIX_V2)

  private fun deriveSeedAesKey(seed: String): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))

  fun encryptAesGcmB64Url(rawKeyBytes: ByteArray, plainText: String): String {
    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKeyBytes, "AES"), GCMParameterSpec(128, iv))
    val ct = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
    val packed = ByteArray(iv.size + ct.size)
    System.arraycopy(iv, 0, packed, 0, iv.size)
    System.arraycopy(ct, 0, packed, iv.size, ct.size)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(packed)
  }

  private fun decryptAesGcmB64Url(rawKeyBytes: ByteArray, b64Part: String): String {
    val packed = runCatching { Base64.getUrlDecoder().decode(b64Part.trim()) }
      .getOrElse { throw IllegalArgumentException("Malformed Nido QR encoding") }
    require(packed.size > 12 + 16) { "Corrupted Nido QR payload" }
    val iv = packed.copyOfRange(0, 12)
    val ct = packed.copyOfRange(12, packed.size)
    return try {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(rawKeyBytes, "AES"), GCMParameterSpec(128, iv))
      val plain = cipher.doFinal(ct)
      String(plain, Charsets.UTF_8).also { plain.fill(0) }
    } catch (_: Throwable) {
      throw IllegalArgumentException("Unrecognized or tampered pairing payload")
    }
  }

  /**
   * Encrypts a full bundle with a fresh ephemeral 256-bit key and packs ONLY (u, l, c, k, e)
   * into a clean, compact NIDOQR3 string + B3 encrypted bundle.
   */
  fun createCompactPairPairForTest(
    baseUrl: String,
    localUrl: String,
    deviceName: String,
    claimCode: String,
    authKeyB64: String,
    encKeyB64: String,
    expMs: Long,
  ): Pair<String, String> {
    val pairKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val pairKeyB64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(pairKey)
    val bundleJson = JSONObject()
      .put("v", 3)
      .put("deviceName", deviceName)
      .put("baseUrl", baseUrl)
      .put("localUrl", localUrl)
      .put("authKeyB64", authKeyB64)
      .put("encKeyB64", encKeyB64)
      .toString()
    val encryptedBundle = BUNDLE_PREFIX_V3 + encryptAesGcmB64Url(pairKey, bundleJson)
    pairKey.fill(0)

    val compactJson = JSONObject()
      .put("u", baseUrl)
      .put("c", claimCode)
      .put("k", pairKeyB64Url)
      .put("e", expMs)
    if (localUrl.isNotEmpty() && localUrl != baseUrl) {
      compactJson.put("l", localUrl)
    }
    val envKey = deriveSeedAesKey(SECRET_SEED_V3)
    val qrText = PREFIX_V3 + encryptAesGcmB64Url(envKey, compactJson.toString())
    envKey.fill(0)
    return qrText to encryptedBundle
  }

  fun encryptPayload(plainJson: String): String {
    val keyBytes = deriveSeedAesKey(SECRET_SEED_V2)
    return try {
      PREFIX_V2 + encryptAesGcmB64Url(keyBytes, plainJson)
    } finally {
      keyBytes.fill(0)
    }
  }

  fun decryptQrPayload(rawText: String, nowMs: Long = System.currentTimeMillis()): DecryptedNidoQr {
    val trimmed = rawText.trim()
    if (trimmed.startsWith(PREFIX_V3)) {
      val envKey = deriveSeedAesKey(SECRET_SEED_V3)
      val jsonStr = try {
        decryptAesGcmB64Url(envKey, trimmed.removePrefix(PREFIX_V3))
      } finally {
        envKey.fill(0)
      }
      val obj = JSONObject(jsonStr)
      val expMs = obj.optLong("e", 0L)
      if (expMs > 0L && nowMs > expMs + 30_000L) {
        throw IllegalArgumentException("Pairing QR expired. Tap Refresh QR on DroidHost and scan again.")
      }
      val baseUrl = obj.optString("u", "").trim()
      val localUrl = obj.optString("l", "").trim()
      require(baseUrl.isNotEmpty() || localUrl.isNotEmpty()) { "Missing server URL inside QR" }
      val claimCode = obj.optString("c", "").trim()
      require(claimCode.isNotEmpty()) { "Missing pairing ticket inside QR" }
      val pairKey = obj.optString("k", "").trim()
      require(pairKey.isNotEmpty()) { "Missing ephemeral pairing key inside QR" }
      return DecryptedNidoQr(
        baseUrl = baseUrl.ifEmpty { localUrl },
        localUrl = localUrl.ifEmpty { baseUrl },
        deviceName = obj.optString("d", "DroidHost Nursery").trim().ifEmpty { "DroidHost Nursery" },
        claimCode = claimCode,
        pairKeyB64Url = pairKey,
        expMs = expMs,
      )
    }

    require(trimmed.startsWith(PREFIX_V2)) { "Not a Nido encrypted pairing code" }
    val keyBytes = deriveSeedAesKey(SECRET_SEED_V2)
    val jsonStr = try {
      decryptAesGcmB64Url(keyBytes, trimmed.removePrefix(PREFIX_V2))
    } finally {
      keyBytes.fill(0)
    }
    val obj = JSONObject(jsonStr)
    val type = obj.optString("type", "")
    require(type == "nido-link") { "Unexpected QR payload type" }
    val expMs = obj.optLong("exp", 0L)
    if (expMs > 0L && nowMs > expMs + 30_000L) {
      throw IllegalArgumentException("Pairing QR expired. Tap Refresh QR on DroidHost and scan again.")
    }
    val baseUrl = obj.optString("baseUrl", "").trim()
    val localUrl = obj.optString("localUrl", "").trim()
    require(baseUrl.isNotEmpty() || localUrl.isNotEmpty()) { "Missing server URL inside QR" }
    val claimCode = obj.optString("claimCode", "").trim()
    require(claimCode.isNotEmpty()) { "Missing pairing ticket inside QR" }

    return DecryptedNidoQr(
      baseUrl = baseUrl.ifEmpty { localUrl },
      localUrl = localUrl,
      deviceName = obj.optString("deviceName", "DroidHost Nursery").trim().ifEmpty { "DroidHost Nursery" },
      claimCode = claimCode,
      authKeyB64 = obj.optString("authKeyB64", "").trim(),
      encKeyB64 = obj.optString("encKeyB64", "").trim(),
      expMs = expMs,
    )
  }

  fun decryptClaimBundle(encryptedBundle: String, pairKeyB64Url: String): DecryptedClaimBundle {
    val trimmed = encryptedBundle.trim()
    require(trimmed.startsWith(BUNDLE_PREFIX_V3)) { "Invalid encrypted pairing bundle format" }
    val pairKey = runCatching { Base64.getUrlDecoder().decode(pairKeyB64Url.trim()) }
      .getOrElse { throw IllegalArgumentException("Malformed ephemeral pairing key") }
    require(pairKey.size == 32) { "Invalid ephemeral pairing key length" }
    val jsonStr = try {
      decryptAesGcmB64Url(pairKey, trimmed.removePrefix(BUNDLE_PREFIX_V3))
    } finally {
      pairKey.fill(0)
    }
    val obj = JSONObject(jsonStr)
    val ak = obj.optString("authKeyB64", "").trim()
    val ek = obj.optString("encKeyB64", "").trim()
    require(ak.isNotEmpty() && ek.isNotEmpty()) { "Encrypted bundle missing Nursery E2EE keys" }
    return DecryptedClaimBundle(
      deviceName = obj.optString("deviceName", "DroidHost Nursery").trim().ifEmpty { "DroidHost Nursery" },
      baseUrl = obj.optString("baseUrl", "").trim(),
      localUrl = obj.optString("localUrl", "").trim(),
      authKeyB64 = ak,
      encKeyB64 = ek,
    )
  }
}
