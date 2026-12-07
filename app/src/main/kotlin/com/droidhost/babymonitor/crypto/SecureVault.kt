package com.droidhost.babymonitor.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PairedProfileConfig(
  val deviceName: String = "DroidHost Nursery",
  val parentName: String = "Parent Unit",
  val baseUrl: String = "",
  val localUrl: String = "",
  val routePreference: String = "auto", // "auto" | "lan_first" | "public_only"
  val preferredQuality: String = "480p",
  val nightVisionStyle: String = "ir_green", // "ir_green" | "soft_bright"
  val soundAlertPct: Int = 35,
  val autoLockOnBackground: Boolean = true,
  val biometricEnabled: Boolean = false,
  val hasSealedCredentials: Boolean = false,
  val onboardingCompleted: Boolean = false,
  val permissionsStepSeen: Boolean = false,
)

data class UnsealedCredentials(
  val password: String = "",
  val masterKey: String = "",
  val credential: String = "",
  val authKeyB64: String = "",
  val encKeyB64: String = "",
) {
  val isCredentialMode: Boolean get() = credential.isNotEmpty()
}

object SecureVault {
  private const val PREFS = "babymonitor_prefs"
  private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
  private const val KEY_ALIAS_BIO = "babymonitor_bio_vault_v1"
  private const val KEY_ALIAS_PLAIN = "babymonitor_std_vault_v1"

  private const val K_DEVICE_NAME = "device_name"
  private const val K_PARENT_NAME = "parent_name"
  private const val K_BASE_URL = "base_url"
  private const val K_LOCAL_URL = "local_url"
  private const val K_ROUTE_PREF = "route_pref"
  private const val K_QUALITY = "quality"
  private const val K_NV_STYLE = "nv_style"
  private const val K_SOUND_ALERT = "sound_alert_pct"
  private const val K_AUTO_LOCK_BG = "auto_lock_bg"
  private const val K_BIO_ENABLED = "bio_enabled"
  private const val K_SEALED_CT = "sealed_ct_b64"
  private const val K_SEALED_IV = "sealed_iv_b64"
  private const val K_SEALED_MODE = "sealed_mode" // "bio" | "std"
  private const val K_ONBOARD_DONE = "onboard_done"
  private const val K_PERM_SEEN = "perm_step_seen"

  fun loadProfile(ctx: Context): PairedProfileConfig {
    val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val hasSealed = !sp.getString(K_SEALED_CT, "").isNullOrEmpty()
    return PairedProfileConfig(
      deviceName = sp.getString(K_DEVICE_NAME, "Baby's Nursery") ?: "Baby's Nursery",
      parentName = sp.getString(K_PARENT_NAME, "Parent Phone") ?: "Parent Phone",
      baseUrl = sp.getString(K_BASE_URL, "") ?: "",
      localUrl = sp.getString(K_LOCAL_URL, "") ?: "",
      routePreference = sp.getString(K_ROUTE_PREF, "auto") ?: "auto",
      preferredQuality = sp.getString(K_QUALITY, "480p") ?: "480p",
      nightVisionStyle = sp.getString(K_NV_STYLE, "ir_green") ?: "ir_green",
      soundAlertPct = sp.getInt(K_SOUND_ALERT, 35).coerceIn(10, 95),
      autoLockOnBackground = sp.getBoolean(K_AUTO_LOCK_BG, true),
      biometricEnabled = sp.getBoolean(K_BIO_ENABLED, false) && hasSealed,
      hasSealedCredentials = hasSealed,
      onboardingCompleted = sp.getBoolean(K_ONBOARD_DONE, false),
      permissionsStepSeen = sp.getBoolean(K_PERM_SEEN, false),
    )
  }

  fun setOnboardingCompleted(ctx: Context, done: Boolean) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_ONBOARD_DONE, done).apply()
  }

  fun setPermissionsStepSeen(ctx: Context, seen: Boolean) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_PERM_SEEN, seen).apply()
  }

  fun saveSettings(ctx: Context, cfg: PairedProfileConfig) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      .putString(K_DEVICE_NAME, cfg.deviceName.trim().ifEmpty { "DroidHost Nursery" })
      .putString(K_PARENT_NAME, cfg.parentName.trim().ifEmpty { "Parent Unit" })
      .putString(K_BASE_URL, normalizeBaseUrl(cfg.baseUrl))
      .putString(K_LOCAL_URL, normalizeBaseUrl(cfg.localUrl))
      .putString(K_ROUTE_PREF, cfg.routePreference)
      .putString(K_QUALITY, cfg.preferredQuality)
      .putString(K_NV_STYLE, cfg.nightVisionStyle)
      .putInt(K_SOUND_ALERT, cfg.soundAlertPct.coerceIn(10, 95))
      .putBoolean(K_AUTO_LOCK_BG, cfg.autoLockOnBackground)
      .putBoolean(K_BIO_ENABLED, cfg.biometricEnabled)
      .apply()
  }

  fun normalizeBaseUrl(raw: String): String {
    var s = raw.trim()
    if (s.isEmpty()) return ""
    if (!s.startsWith("http://") && !s.startsWith("https://")) {
      s = "https://$s"
    }
    val qIdx = s.indexOf('?')
    if (qIdx >= 0) s = s.substring(0, qIdx)
    if (!s.endsWith("/")) s += "/"
    return s
  }

  fun canUseStrongBiometrics(ctx: Context): Boolean {
    val bm = BiometricManager.from(ctx)
    return bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
  }

  fun canUseDeviceAuth(ctx: Context): Boolean {
    val bm = BiometricManager.from(ctx)
    val strong = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    val cred = if (Build.VERSION.SDK_INT >= 30) {
      bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
    } else false
    return strong || cred
  }

  fun clearAll(ctx: Context) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    runCatching {
      val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
      if (ks.containsAlias(KEY_ALIAS_BIO)) ks.deleteEntry(KEY_ALIAS_BIO)
      if (ks.containsAlias(KEY_ALIAS_PLAIN)) ks.deleteEntry(KEY_ALIAS_PLAIN)
    }
  }

  fun clearSealedCredentials(ctx: Context) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      .remove(K_SEALED_CT)
      .remove(K_SEALED_IV)
      .remove(K_SEALED_MODE)
      .putBoolean(K_BIO_ENABLED, false)
      .apply()
  }

  private fun buildCredentialPayload(
    password: String,
    masterKey: String,
    credential: String = "",
    authKeyB64: String = "",
    encKeyB64: String = "",
  ): ByteArray {
    val obj = JSONObject()
    if (credential.isNotEmpty()) {
      obj.put("cred", credential)
      obj.put("ak", authKeyB64)
      obj.put("ek", encKeyB64)
    }
    if (password.isNotEmpty() || masterKey.isNotEmpty()) {
      obj.put("pw", password)
      obj.put("mk", masterKey)
    }
    return obj.toString().toByteArray(Charsets.UTF_8)
  }

  private fun parseCredentialPayload(plain: ByteArray): UnsealedCredentials {
    val obj = JSONObject(String(plain, Charsets.UTF_8))
    plain.fill(0)
    return UnsealedCredentials(
      password = obj.optString("pw", ""),
      masterKey = obj.optString("mk", ""),
      credential = obj.optString("cred", ""),
      authKeyB64 = obj.optString("ak", ""),
      encKeyB64 = obj.optString("ek", ""),
    )
  }

  /**
   * Saves credentials sealed under AndroidKeyStore.
   * Supports either manual (password + masterKey) or QR-claimed credential + derived keys.
   */
  fun saveCredentialsWithoutHardwarePrompt(
    ctx: Context,
    password: String = "",
    masterKey: String = "",
    enableBiometricGate: Boolean,
    credential: String = "",
    authKeyB64: String = "",
    encKeyB64: String = "",
  ) {
    val payload = buildCredentialPayload(password, masterKey, credential, authKeyB64, encKeyB64)
    val key = getOrCreateKey(alias = KEY_ALIAS_PLAIN, requireBiometric = false)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
      init(Cipher.ENCRYPT_MODE, key)
    }
    val ct = cipher.doFinal(payload)
    payload.fill(0)
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      .putString(K_SEALED_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
      .putString(K_SEALED_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
      .putString(K_SEALED_MODE, "std")
      .putBoolean(K_BIO_ENABLED, enableBiometricGate)
      .apply()
  }

  fun authenticateAndSealBiometric(
    activity: FragmentActivity,
    password: String,
    masterKey: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
  ) {
    if (!canUseStrongBiometrics(activity)) {
      if (canUseDeviceAuth(activity)) {
        saveCredentialsWithoutHardwarePrompt(activity, password, masterKey, enableBiometricGate = true)
        onSuccess()
      } else {
        onError("No fingerprint or device lock enrolled in Android Settings.")
      }
      return
    }
    val cipherResult = runCatching {
      val key = getOrCreateKey(alias = KEY_ALIAS_BIO, requireBiometric = true)
      Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    }
    val encCipher = cipherResult.getOrElse {
      // Regenerate alias if invalidated by new fingerprint enrollment
      runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        ks.deleteEntry(KEY_ALIAS_BIO)
        val fresh = getOrCreateKey(alias = KEY_ALIAS_BIO, requireBiometric = true)
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, fresh) }
      }.getOrElse { err ->
        onError("Keystore init failed: ${err.message}")
        return
      }
    }

    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
      activity,
      executor,
      object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
          val authCipher = result.cryptoObject?.cipher ?: encCipher
          runCatching {
            val payload = JSONObject()
              .put("pw", password)
              .put("mk", masterKey)
              .toString()
              .toByteArray(Charsets.UTF_8)
            val ct = authCipher.doFinal(payload)
            payload.fill(0)
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
              .putString(K_SEALED_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
              .putString(K_SEALED_IV, Base64.encodeToString(authCipher.iv, Base64.NO_WRAP))
              .putString(K_SEALED_MODE, "bio")
              .putBoolean(K_BIO_ENABLED, true)
              .apply()
          }.onSuccess { onSuccess() }.onFailure { onError("Sealing failed: ${it.message}") }
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
          onError(errString.toString())
        }
      },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
      .setTitle("Enable Biometric Quick Unlock")
      .setSubtitle("Verify fingerprint once so future opens unlock the Nursery camera automatically")
      .setNegativeButtonText("Skip")
      .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
      .build()
    prompt.authenticate(info, BiometricPrompt.CryptoObject(encCipher))
  }

  fun authenticateAndUnseal(
    activity: FragmentActivity,
    onSuccess: (UnsealedCredentials) -> Unit,
    onError: (String) -> Unit,
  ) {
    val sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val ctB64 = sp.getString(K_SEALED_CT, "") ?: ""
    val ivB64 = sp.getString(K_SEALED_IV, "") ?: ""
    val mode = sp.getString(K_SEALED_MODE, "std") ?: "std"
    if (ctB64.isEmpty() || ivB64.isEmpty()) {
      onError("No saved credentials. Please sign in once with your password.")
      return
    }
    val ct = Base64.decode(ctB64, Base64.NO_WRAP)
    val iv = Base64.decode(ivB64, Base64.NO_WRAP)

    val executor = ContextCompat.getMainExecutor(activity)
    if (mode == "bio") {
      val decCipher = runCatching {
        val key = getExistingKey(KEY_ALIAS_BIO) ?: error("Biometric key reset")
        Cipher.getInstance("AES/GCM/NoPadding").apply {
          init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
      }.getOrElse { err ->
        clearSealedCredentials(activity)
        onError("Biometric key changed (${err.message}). Re-enter password once.")
        return
      }
      val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
          override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            val c = result.cryptoObject?.cipher ?: decCipher
            runCatching {
              val plain = c.doFinal(ct)
              parseCredentialPayload(plain)
            }.onSuccess(onSuccess).onFailure { onError("Unlock failed: ${it.message}") }
          }

          override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            onError(errString.toString())
          }
        },
      )
      val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock Nursery Monitor")
        .setSubtitle("Touch fingerprint sensor to start encrypted feed")
        .setNegativeButtonText("Use Password")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .build()
      prompt.authenticate(info, BiometricPrompt.CryptoObject(decCipher))
    } else {
      val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
          override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            runCatching {
              val key = getExistingKey(KEY_ALIAS_PLAIN) ?: error("Vault key missing")
              val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
              }
              val plain = c.doFinal(ct)
              parseCredentialPayload(plain)
            }.onSuccess(onSuccess).onFailure { onError("Unlock failed: ${it.message}") }
          }

          override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            onError(errString.toString())
          }
        },
      )
      val allowed = if (Build.VERSION.SDK_INT >= 30) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
      } else {
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
      }
      val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock Nursery Monitor")
        .setSubtitle("Authenticate to connect to DroidHost camera")
        .setAllowedAuthenticators(allowed)
        .build()
      prompt.authenticate(info)
    }
  }

  private fun getExistingKey(alias: String): SecretKey? {
    val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
    return (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
  }

  private fun getOrCreateKey(alias: String, requireBiometric: Boolean): SecretKey {
    getExistingKey(alias)?.let { return it }
    val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
    val b = KeyGenParameterSpec.Builder(
      alias,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
    if (requireBiometric) {
      b.setUserAuthenticationRequired(true)
      if (Build.VERSION.SDK_INT >= 30) {
        b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
      } else {
        @Suppress("DEPRECATION")
        b.setUserAuthenticationValidityDurationSeconds(-1)
      }
      if (Build.VERSION.SDK_INT >= 28) {
        b.setInvalidatedByBiometricEnrollment(true)
      }
    }
    kg.init(b.build())
    return kg.generateKey()
  }
}
