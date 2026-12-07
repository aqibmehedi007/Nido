package com.droidhost.babymonitor.crypto

import android.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MonitorE2EETest {
  @Test
  fun encryptAndDecryptRoundTripAndTamperReject() {
    val keyBytes = ByteArray(32) { (it + 1).toByte() }
    val pcm = ByteArray(1920) { (it and 0x7F).toByte() }
    val packet = MonitorE2EE.encryptPttFrame(keyBytes, 42L, pcm)

    val dec = MonitorE2EE.decryptFrame(keyBytes, packet)
    assertNotNull(dec)
    assertEquals(MonitorE2EE.FRAME_PTT, dec!!.type)
    assertEquals(42L, dec.seq)
    assertArrayEquals(pcm, dec.payload)

    // Flip 1 byte in ciphertext -> AES-GCM authentication tag MUST fail
    packet[packet.size - 1] = (packet[packet.size - 1].toInt() xor 0xFF).toByte()
    assertNull(MonitorE2EE.decryptFrame(keyBytes, packet))
  }
}
