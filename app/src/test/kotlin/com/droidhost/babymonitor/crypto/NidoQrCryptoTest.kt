package com.droidhost.babymonitor.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class NidoQrCryptoTest {
  @Test
  fun encryptAndDecryptRoundTripOpaqueCiphertext() {
    val expMs = 2_000_000_000_000L
    val plainJson = """{"v":2,"type":"nido-link","exp":$expMs,"baseUrl":"https://nursery.example.com/panel/","localUrl":"http://192.168.0.105:8080/panel/","deviceName":"DroidHost Nursery","claimCode":"dh_pt_abc123","authKeyB64":"AQID","encKeyB64":"BAUG"}"""
    val encoded = NidoQrCrypto.encryptPayload(plainJson)

    assertTrue(encoded.startsWith("NIDOQR2:"))
    assertFalse("Ciphertext must not expose URLs or claim codes", encoded.contains("example.com"))
    assertFalse("Ciphertext must not expose claim code", encoded.contains("dh_pt_"))

    val decoded = NidoQrCrypto.decryptQrPayload(encoded, nowMs = expMs - 10_000L)
    assertEquals("https://nursery.example.com/panel/", decoded.baseUrl)
    assertEquals("http://192.168.0.105:8080/panel/", decoded.localUrl)
    assertEquals("DroidHost Nursery", decoded.deviceName)
    assertEquals("dh_pt_abc123", decoded.claimCode)
    assertEquals("AQID", decoded.authKeyB64)
    assertEquals("BAUG", decoded.encKeyB64)
  }

  @Test
  fun expiredOrTamperedQrIsRejected() {
    val expMs = 1_700_000_000_000L
    val plainJson = """{"v":2,"type":"nido-link","exp":$expMs,"baseUrl":"https://nursery.example.com/panel/","localUrl":"","deviceName":"DroidHost","claimCode":"dh_pt_expired"}"""
    val encoded = NidoQrCrypto.encryptPayload(plainJson)

    try {
      NidoQrCrypto.decryptQrPayload(encoded, nowMs = expMs + 60_000L)
      fail("Expected expired QR rejection")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message?.contains("expired", ignoreCase = true) == true)
    }

    val tampered = encoded.dropLast(4) + "AAAA"
    try {
      NidoQrCrypto.decryptQrPayload(tampered, nowMs = expMs - 10_000L)
      fail("Expected tampered QR rejection")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message?.isNotBlank() == true)
    }
  }

  @Test
  fun compactV3QrAndEphemeralEncryptedBundleRoundTrip() {
    val expMs = 2_000_000_000_000L
    val (qrText, encryptedBundle) = NidoQrCrypto.createCompactPairPairForTest(
      baseUrl = "https://droidhost.example.com/panel/",
      localUrl = "http://192.168.0.199:8080/panel/",
      deviceName = "My Nursery Room",
      claimCode = "dh_pt_1234567890abcdef1234567890abcdef",
      authKeyB64 = "AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA=",
      encKeyB64 = "ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8=",
      expMs = expMs,
    )

    assertTrue(qrText.startsWith("NIDOQR3:"))
    assertTrue("Compact QR should stay short & scannable (<340 chars), got ${qrText.length}", qrText.length < 340)
    assertTrue(encryptedBundle.startsWith("B3:"))
    assertFalse(qrText.contains("droidhost.example.com"))
    assertFalse(encryptedBundle.contains("My Nursery Room"))

    val env = NidoQrCrypto.decryptQrPayload(qrText, nowMs = expMs - 10_000L)
    assertEquals("https://droidhost.example.com/panel/", env.baseUrl)
    assertEquals("http://192.168.0.199:8080/panel/", env.localUrl)
    assertEquals("dh_pt_1234567890abcdef1234567890abcdef", env.claimCode)
    assertTrue(env.pairKeyB64Url.isNotEmpty())

    val bundle = NidoQrCrypto.decryptClaimBundle(encryptedBundle, env.pairKeyB64Url)
    assertEquals("My Nursery Room", bundle.deviceName)
    assertEquals("AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA=", bundle.authKeyB64)
    assertEquals("ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8=", bundle.encKeyB64)
  }
}
