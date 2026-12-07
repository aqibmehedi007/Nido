package com.droidhost.babymonitor.net

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.droidhost.babymonitor.crypto.DerivedMonitorKeys
import com.droidhost.babymonitor.crypto.MonitorE2EE
import com.droidhost.babymonitor.crypto.NidoQrCrypto
import com.droidhost.babymonitor.crypto.PairedProfileConfig
import com.droidhost.babymonitor.crypto.SecureVault
import com.droidhost.babymonitor.crypto.UnsealedCredentials
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.math.sqrt

data class ActivityLogEntry(
  val id: Long,
  val kind: String, // "info" | "sound" | "control" | "security"
  val title: String,
  val detail: String,
  val timestamp: String,
)

data class LiveMonitorState(
  val phase: String = "locked", // "pairing" | "locked" | "connecting" | "live" | "error"
  val errorMessage: String = "",
  val connectingDetail: String = "Checking room availability securely",
  val activeUrl: String = "",
  val routeLabel: String = "",
  val authenticated: Boolean = false,
  val cameraFacing: String = "back",
  val torchOn: Boolean = false,
  val hasTorch: Boolean = false,
  val hasFront: Boolean = false,
  val hasBack: Boolean = true,
  val quality: String = "480p",
  val pttActive: Boolean = false,
  val pttSupported: Boolean = true,
  val audioMuted: Boolean = false,
  val audioVolume: Float = 0.95f,
  val audioLevelPct: Int = 0,
  val fps: Int = 0,
  val kbps: Int = 0,
  val latencyMs: Int = 0,
  val hostBatteryPct: Int = -1,
  val hostBatteryTempC: Float = 0f,
  val hostCharging: String = "",
  val hostWifiName: String = "",
  val connectedSince: String = "",
  val isRecording: Boolean = false,
  val recordingSec: Int = 0,
  val lockoutUntilMs: Long = 0L,
  val cameraClosedBanner: String = "",
  val latestFrame: Bitmap? = null,
  val activityLog: List<ActivityLogEntry> = emptyList(),
)

private class RateLimitLockoutException(message: String, val remainingSec: Int) : RuntimeException(message)
private class AuthFatalException(message: String) : IllegalStateException(message)

class MonitorSessionClient(private val ctx: Context) {
  companion object {
    private const val SAMPLE_RATE = 16_000
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val http = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .pingInterval(25, TimeUnit.SECONDS)
    .retryOnConnectionFailure(true)
    .build()

  private val unlockHttp = http.newBuilder()
    .readTimeout(55, TimeUnit.SECONDS)
    .build()

  private val quickProbeHttp = OkHttpClient.Builder()
    .connectTimeout(1200, TimeUnit.MILLISECONDS)
    .readTimeout(1200, TimeUnit.MILLISECONDS)
    .build()

  private val _state = MutableStateFlow(LiveMonitorState())
  val state: StateFlow<LiveMonitorState> = _state.asStateFlow()

  private var connectJob: Job? = null
  private var statsJob: Job? = null
  private var healthJob: Job? = null
  private var reconnectJob: Job? = null

  private val lockObj = Any()
  @Volatile private var activeBaseUrl: String = ""
  @Volatile private var appBearerToken: String = ""
  @Volatile private var monitorToken: String = ""
  @Volatile private var derivedKeys: DerivedMonitorKeys? = null
  @Volatile private var webSocket: WebSocket? = null
  @Volatile private var manualLockRequested: Boolean = false
  @Volatile private var reconnectAttempt: Int = 0
  private val framesArrivedOnWs = AtomicBoolean(false)
  private var reconnectAction: (() -> Unit)? = null

  private val lastVideoSeq = AtomicLong(-1L)
  private val lastAudioSeq = AtomicLong(-1L)
  private val pttSeq = AtomicLong(0L)
  private val frameCounter = AtomicInteger(0)
  private val bytesCounter = AtomicLong(0)

  private var audioTrack: AudioTrack? = null
  private var audioRecord: AudioRecord? = null
  private var aec: AcousticEchoCanceler? = null
  private var ns: NoiseSuppressor? = null
  private val pttRecording = AtomicBoolean(false)
  private var pttJob: Job? = null
  private val videoRecorder = NurseryVideoRecorder(ctx, SAMPLE_RATE)

  private val eventSeq = AtomicLong(1L)
  @Volatile private var lastSoundAlertAtMs: Long = 0L

  fun appendActivity(kind: String, title: String, detail: String) {
    val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    val item = ActivityLogEntry(
      id = eventSeq.getAndIncrement(),
      kind = kind,
      title = title,
      detail = detail,
      timestamp = ts,
    )
    _state.value = _state.value.copy(
      activityLog = (listOf(item) + _state.value.activityLog).take(80),
    )
  }

  fun setInitialPhase(hasProfile: Boolean) {
    _state.value = _state.value.copy(
      phase = if (hasProfile) "locked" else "pairing",
      authenticated = false,
      errorMessage = "",
    )
  }

  private class CredentialRevokedException(message: String) : IllegalStateException(message)

  fun connectAndStream(
    profile: PairedProfileConfig,
    password: String,
    masterKey: String,
    preferredQuality: String,
    soundAlertPct: Int,
  ) {
    manualLockRequested = false
    reconnectAttempt = 0
    reconnectAction = { connectAndStream(profile, password, masterKey, preferredQuality, soundAlertPct) }
    launchSessionFlow {
      executeWithRouteFallback(profile) { resolvedBase, routeTag ->
        activeBaseUrl = resolvedBase
        _state.value = _state.value.copy(activeUrl = resolvedBase, routeLabel = routeTag)
        appendActivity("info", "Connecting to Nursery", "Route: $routeTag ($resolvedBase)")

        val loginBody = JSONObject()
          .put("password", password)
          .put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
          .toString()
        val loginJson = postJson("${resolvedBase}api/monitor-app/login", loginBody, null)
        val bearer = loginJson.optString("token")
        require(bearer.isNotEmpty()) { loginJson.optString("error", "Missing monitor token") }
        appBearerToken = bearer

        performUnlockAndOpenStream(
          resolvedBase = resolvedBase,
          bearer = bearer,
          preferredQuality = preferredQuality,
          soundAlertPct = soundAlertPct,
        ) { saltB64, iterations ->
          MonitorE2EE.deriveKeys(masterKey, saltB64, iterations)
        }
      }
    }
  }

  fun connectWithCredentialAndStream(
    profile: PairedProfileConfig,
    creds: UnsealedCredentials,
    preferredQuality: String,
    soundAlertPct: Int,
    onCredentialRevoked: () -> Unit = {},
  ) {
    if (!creds.isCredentialMode) {
      connectAndStream(profile, creds.password, creds.masterKey, preferredQuality, soundAlertPct)
      return
    }
    if ((creds.authKeyB64.isEmpty() || creds.encKeyB64.isEmpty()) && creds.masterKey.isEmpty()) {
      onCredentialRevoked()
      _state.value = _state.value.copy(
        phase = "error",
        errorMessage = "Previous QR did not bundle your Private Nursery Key. Scan the QR from your DroidHost phone (or unlocked Web Panel).",
        authenticated = false,
      )
      return
    }
    manualLockRequested = false
    reconnectAttempt = 0
    reconnectAction = { connectWithCredentialAndStream(profile, creds, preferredQuality, soundAlertPct, onCredentialRevoked) }
    launchSessionFlow(onRevoked = onCredentialRevoked) {
      executeWithRouteFallback(profile) { resolvedBase, routeTag ->
        activeBaseUrl = resolvedBase
        _state.value = _state.value.copy(activeUrl = resolvedBase, routeLabel = routeTag)
        appendActivity("info", "Unlocking paired nursery", "Route: $routeTag ($resolvedBase)")

        val loginBody = JSONObject()
          .put("credential", creds.credential)
          .put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
          .toString()
        val loginJson = postJson("${resolvedBase}api/monitor-app/login", loginBody, null)
        val bearer = loginJson.optString("token")
        require(bearer.isNotEmpty()) { loginJson.optString("error", "Missing monitor token") }
        appBearerToken = bearer

        performUnlockAndOpenStream(
          resolvedBase = resolvedBase,
          bearer = bearer,
          preferredQuality = preferredQuality,
          soundAlertPct = soundAlertPct,
        ) { saltB64, iterations ->
          if (creds.authKeyB64.isNotEmpty() && creds.encKeyB64.isNotEmpty()) {
            MonitorE2EE.fromBase64Keys(creds.authKeyB64, creds.encKeyB64)
          } else {
            MonitorE2EE.deriveKeys(creds.masterKey, saltB64, iterations)
          }
        }
      }
    }
  }

  fun claimQrAndStream(
    profile: PairedProfileConfig,
    claimCode: String,
    pairKeyB64Url: String,
    authKeyB64: String,
    encKeyB64: String,
    preferredQuality: String,
    soundAlertPct: Int,
    onCredentialClaimed: (
      credential: String,
      deviceName: String,
      baseUrl: String,
      localUrl: String,
      resolvedAuthKeyB64: String,
      resolvedEncKeyB64: String,
    ) -> Unit,
  ) {
    manualLockRequested = false
    reconnectAttempt = 0
    reconnectAction = null
    launchSessionFlow {
      executeWithRouteFallback(profile) { resolvedBase, routeTag ->
        activeBaseUrl = resolvedBase
        _state.value = _state.value.copy(
          activeUrl = resolvedBase,
          routeLabel = routeTag,
          connectingDetail = "Decrypting nursery credentials cleanly...",
        )
        appendActivity("info", "Claiming encrypted QR link", "Route: $routeTag ($resolvedBase)")

        val claimBody = JSONObject()
          .put("claimCode", claimCode)
          .put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
          .toString()
        val claimJson = postJson("${resolvedBase}api/monitor-app/claim", claimBody, null)
        val bearer = claimJson.optString("token")
        val cred = claimJson.optString("credential")
        require(bearer.isNotEmpty() && cred.isNotEmpty()) {
          claimJson.optString("error", "Failed claiming encrypted QR ticket")
        }
        appBearerToken = bearer

        var finalAuthB64 = authKeyB64
        var finalEncB64 = encKeyB64
        var finalName = profile.deviceName
        var finalBaseUrl = profile.baseUrl
        var finalLocalUrl = profile.localUrl

        val encBundle = claimJson.optString("encryptedBundle", "").trim()
        if (encBundle.isNotEmpty() && pairKeyB64Url.isNotEmpty()) {
          val dec = NidoQrCrypto.decryptClaimBundle(encBundle, pairKeyB64Url)
          finalAuthB64 = dec.authKeyB64
          finalEncB64 = dec.encKeyB64
          if (dec.deviceName.isNotEmpty()) finalName = dec.deviceName
          if (dec.baseUrl.isNotEmpty()) finalBaseUrl = dec.baseUrl
          if (dec.localUrl.isNotEmpty()) finalLocalUrl = dec.localUrl
        }

        withContext(Dispatchers.Main) {
          onCredentialClaimed(cred, finalName, finalBaseUrl, finalLocalUrl, finalAuthB64, finalEncB64)
        }

        if (finalAuthB64.isEmpty() || finalEncB64.isEmpty()) {
          throw AuthFatalException("Pairing ticket claimed without E2EE keys. Generate the QR from DroidHost phone or unlocked Web Panel.")
        }

        val freshProfile = profile.copy(
          deviceName = finalName.ifEmpty { profile.deviceName },
          baseUrl = finalBaseUrl.ifEmpty { profile.baseUrl },
          localUrl = finalLocalUrl.ifEmpty { profile.localUrl },
        )
        reconnectAction = {
          connectWithCredentialAndStream(
            profile = freshProfile,
            creds = UnsealedCredentials(
              credential = cred,
              authKeyB64 = finalAuthB64,
              encKeyB64 = finalEncB64,
            ),
            preferredQuality = preferredQuality,
            soundAlertPct = soundAlertPct,
          )
        }

        performUnlockAndOpenStream(
          resolvedBase = resolvedBase,
          bearer = bearer,
          preferredQuality = preferredQuality,
          soundAlertPct = soundAlertPct,
        ) { _, _ ->
          MonitorE2EE.fromBase64Keys(finalAuthB64, finalEncB64)
        }
      }
    }
  }

  private fun launchSessionFlow(
    onRevoked: (() -> Unit)? = null,
    block: suspend () -> Unit,
  ) {
    connectJob?.cancel()
    disconnectInternal(notifyServer = true, resetPhase = "connecting")
    _state.value = _state.value.copy(
      phase = "connecting",
      errorMessage = "",
      lockoutUntilMs = 0L,
      cameraClosedBanner = "",
      authenticated = false,
    )
    connectJob = scope.launch {
      try {
        block()
      } catch (rl: RateLimitLockoutException) {
        disconnectInternal(notifyServer = false, resetPhase = "error")
        val sec = rl.remainingSec.coerceAtLeast(1)
        val msg = rl.message ?: "Too many failed attempts. Wait ${sec}s."
        _state.value = _state.value.copy(
          phase = "error",
          errorMessage = msg,
          lockoutUntilMs = System.currentTimeMillis() + sec * 1000L,
          authenticated = false,
        )
        appendActivity("security", "Security Pause (${sec}s)", msg)
      } catch (rev: CredentialRevokedException) {
        disconnectInternal(notifyServer = false, resetPhase = "error")
        if (onRevoked != null) {
          withContext(Dispatchers.Main) { onRevoked() }
        }
        val msg = rev.message ?: "Host password was rotated. Scan a fresh QR code."
        _state.value = _state.value.copy(phase = "error", errorMessage = msg, lockoutUntilMs = 0L, authenticated = false)
        appendActivity("security", "Pairing Revoked", msg)
      } catch (t: Throwable) {
        disconnectInternal(notifyServer = true, resetPhase = "error")
        val msg = t.message ?: "Connection failed"
        _state.value = _state.value.copy(phase = "error", errorMessage = msg, lockoutUntilMs = 0L, authenticated = false)
        appendActivity("security", "Connection Rejected", msg)
      }
    }
  }

  fun clearErrorAndLockout() {
    _state.value = _state.value.copy(errorMessage = "", lockoutUntilMs = 0L)
  }

  private suspend fun performUnlockAndOpenStream(
    resolvedBase: String,
    bearer: String,
    preferredQuality: String,
    soundAlertPct: Int,
    keysProvider: (saltB64: String, iterations: Int) -> DerivedMonitorKeys,
  ) {
    val statusJson = getJson("${resolvedBase}api/monitor/status", bearer)
    val deviceConnected = statusJson.optBoolean("deviceConnected", false)
    val configured = statusJson.optBoolean("configured", false)
    val enabled = statusJson.optBoolean("enabled", false)
    val saltB64 = statusJson.optString("saltB64")
    val iterations = statusJson.optInt("iterations", 100_000)
    val nonce = statusJson.optString("challengeNonce")
    val lockRem = statusJson.optInt("lockoutRemainingSec", 0)

    if (!deviceConnected) error("DroidHost host bridge is offline on the nursery phone.")
    if (!enabled) error("Remote Baby Monitor kill switch is OFF on the DroidHost phone.")
    if (!configured || saltB64.isEmpty()) error("Monitor Master Key is not set on the DroidHost phone.")
    if (lockRem > 0) throw RateLimitLockoutException("Monitor security lockout active for ${lockRem}s.", lockRem)
    if (nonce.isEmpty()) error("No fresh device challenge issued; retry in a moment.")

    val requireApproval = statusJson.optBoolean("requireApproval", false)
    _state.value = _state.value.copy(
      connectingDetail = if (requireApproval) {
        "Tap \"Allow\" on your Realme DroidHost phone (up to 45s)..."
      } else {
        "Starting encrypted nursery video & audio..."
      },
    )

    val keys = keysProvider(saltB64, iterations)
    derivedKeys = keys
    val proof = MonitorE2EE.signChallenge(keys.authKey, nonce)

    val unlockPayload = JSONObject()
      .put("challengeNonce", nonce)
      .put("proof", proof)
      .toString()
    val unlockJson = postJson("${resolvedBase}api/monitor/unlock", unlockPayload, bearer, client = unlockHttp)
    val monTok = unlockJson.optString("monitorToken")
    require(monTok.isNotEmpty()) { unlockJson.optString("error", "Monitor unlock failed") }
    monitorToken = monTok

    _state.value = _state.value.copy(
      hasTorch = statusJson.optBoolean("hasTorch", false),
      hasFront = statusJson.optBoolean("hasFront", false),
      hasBack = statusJson.optBoolean("hasBack", true),
      cameraFacing = statusJson.optString("cameraFacing", "back"),
      torchOn = statusJson.optBoolean("torchOn", false),
      quality = statusJson.optString("quality", preferredQuality),
    )

    initAudioTrack()
    openMonitorWebSocket(resolvedBase, bearer, monTok, keys, soundAlertPct, preferredQuality)
  }

  private fun isWifiOrEthernetActive(): Boolean {
    return runCatching {
      val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
      val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(false)
  }

  private suspend fun resolveCandidateRoutes(profile: PairedProfileConfig): List<Pair<String, String>> {
    val pub = SecureVault.normalizeBaseUrl(profile.baseUrl)
    val lan = SecureVault.normalizeBaseUrl(profile.localUrl)

    fun probeHealth(base: String): Boolean {
      if (base.isEmpty()) return false
      return runCatching {
        val req = Request.Builder().url("${base}api/health").get().build()
        quickProbeHttp.newCall(req).execute().use { it.isSuccessful }
      }.getOrDefault(false)
    }

    return when (profile.routePreference) {
      "lan_only" -> {
        require(lan.isNotEmpty() || pub.isNotEmpty()) { "No LAN or server URL paired yet." }
        listOf((lan.ifEmpty { pub }) to "Direct LAN")
      }
      "public_only" -> {
        require(pub.isNotEmpty()) { "No public portal URL configured." }
        listOf(pub to "Encrypted Tunnel")
      }
      else -> {
        val onWifi = isWifiOrEthernetActive()
        if (!onWifi) {
          // On Mobile Data, go straight to Cloudflare HTTPS without wasting timeout on private LAN IPs.
          if (pub.isNotEmpty()) listOf(pub to "Cloudflare HTTPS")
          else if (lan.isNotEmpty()) listOf(lan to "Direct Home Wi-Fi")
          else error("No paired DroidHost URL found. Scan Pairing QR first.")
        } else {
          coroutineScope {
            val lanProbe = if (lan.isNotEmpty()) async { probeHealth(lan) } else null
            val pubProbe = if (pub.isNotEmpty()) async { probeHealth(pub) } else null
            val lanOk = lanProbe?.await() ?: false
            val pubOk = pubProbe?.await() ?: false

            val out = ArrayList<Pair<String, String>>(2)
            if (lanOk) {
              out += (lan to "Direct Home Wi-Fi")
              if (pub.isNotEmpty() && pub != lan) out += (pub to "Cloudflare HTTPS")
            } else if (pubOk) {
              out += (pub to "Cloudflare HTTPS")
              if (lan.isNotEmpty() && lan != pub) out += (lan to "Direct Home Wi-Fi")
            } else {
              // Both fast probes missed (e.g. cold tunnel handshake); still attempt full login timeouts on both!
              if (lan.isNotEmpty()) out += (lan to "Direct Home Wi-Fi")
              if (pub.isNotEmpty() && pub != lan) out += (pub to "Cloudflare HTTPS")
            }
            if (out.isEmpty()) error("No paired DroidHost URL found. Scan Pairing QR first.")
            out
          }
        }
      }
    }
  }

  private suspend fun executeWithRouteFallback(
    profile: PairedProfileConfig,
    attempt: suspend (resolvedBase: String, routeTag: String) -> Unit,
  ) {
    val routes = resolveCandidateRoutes(profile)
    var lastErr: Throwable? = null
    for ((idx, pair) in routes.withIndex()) {
      try {
        attempt(pair.first, pair.second)
        return
      } catch (e: RateLimitLockoutException) {
        throw e
      } catch (e: CredentialRevokedException) {
        throw e
      } catch (e: AuthFatalException) {
        throw e
      } catch (t: Throwable) {
        lastErr = t
        if (idx < routes.lastIndex) {
          appendActivity("info", "Route Fallback", "${pair.second} failed (${t.message ?: "timeout"}); trying ${routes[idx + 1].second}")
          _state.value = _state.value.copy(connectingDetail = "Switching to ${routes[idx + 1].second}...")
        }
      }
    }
    throw (lastErr ?: IllegalStateException("Unable to reach DroidHost over Wi-Fi or Internet."))
  }

  private fun openMonitorWebSocket(
    baseUrl: String,
    bearer: String,
    monTok: String,
    keys: DerivedMonitorKeys,
    soundAlertPct: Int,
    preferredQuality: String,
  ) {
    val wsBase = when {
      baseUrl.startsWith("https://") -> "wss://" + baseUrl.removePrefix("https://")
      baseUrl.startsWith("http://") -> "ws://" + baseUrl.removePrefix("http://")
      else -> "wss://$baseUrl"
    }
    val req = Request.Builder()
      .url("${wsBase}api/monitor/ws")
      .header("Authorization", "Bearer $bearer")
      .build()

    lastVideoSeq.set(-1L)
    lastAudioSeq.set(-1L)
    pttSeq.set(0L)
    framesArrivedOnWs.set(false)

    val ws = http.newWebSocket(
      req,
      object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
          webSocket.send(JSONObject().put("type", "auth").put("token", monTok).toString())
          if (preferredQuality in setOf("360p", "480p", "720p")) {
            webSocket.send(JSONObject().put("type", "set_quality").put("quality", preferredQuality).toString())
          }
          val since = SimpleDateFormat("HH:mm", Locale.US).format(Date())
          _state.value = _state.value.copy(
            phase = "live",
            authenticated = true,
            errorMessage = "",
            connectingDetail = "Waking up nursery camera...",
            connectedSince = since,
          )
          appendActivity("info", "Live Stream Unlocked", "E2EE AES-256-GCM active")
          startMetersAndHealthLoops(baseUrl, bearer)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
          val obj = runCatching { JSONObject(text) }.getOrNull() ?: return
          when (obj.optString("type")) {
            "ready", "status" -> {
              val st = obj.optJSONObject("status") ?: return
              _state.value = _state.value.copy(
                cameraFacing = st.optString("cameraFacing", _state.value.cameraFacing),
                torchOn = st.optBoolean("torchOn", false),
                hasTorch = st.optBoolean("hasTorch", _state.value.hasTorch),
                hasFront = st.optBoolean("hasFront", _state.value.hasFront),
                hasBack = st.optBoolean("hasBack", _state.value.hasBack),
                quality = st.optString("quality", _state.value.quality),
              )
            }
            "camera_error" -> {
              val err = obj.optString("error", "Camera sensor failed to wake on host")
              _state.value = _state.value.copy(connectingDetail = err)
              appendActivity("security", "Camera Wake Issue", err)
            }
            "device_offline" -> {
              _state.value = _state.value.copy(
                phase = "error",
                errorMessage = "DroidHost phone bridge went offline.",
                authenticated = false,
              )
              appendActivity("security", "Nursery Offline", "Phone camera bridge disconnected")
            }
          }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
          bytesCounter.addAndGet(bytes.size.toLong())
          val dec = MonitorE2EE.decryptFrame(keys.encKey, bytes.toByteArray()) ?: return
          val lat = (System.currentTimeMillis() - dec.tsMs).coerceIn(0L, 9999L).toInt()
          if (dec.type == MonitorE2EE.FRAME_VIDEO) {
            if (dec.seq <= lastVideoSeq.get()) return
            lastVideoSeq.set(dec.seq)
            val bmp = BitmapFactory.decodeByteArray(dec.payload, 0, dec.payload.size) ?: return
            framesArrivedOnWs.set(true)
            reconnectAttempt = 0
            frameCounter.incrementAndGet()
            if (videoRecorder.isRecording()) {
              videoRecorder.onVideoFrame(bmp)
            }
            _state.value = _state.value.copy(
              latestFrame = bmp,
              latencyMs = lat,
              phase = "live",
              connectingDetail = "",
            )
          } else if (dec.type == MonitorE2EE.FRAME_AUDIO) {
            if (dec.seq <= lastAudioSeq.get()) return
            lastAudioSeq.set(dec.seq)
            if (videoRecorder.isRecording()) {
              videoRecorder.onAudioPcm(dec.payload)
            }
            playPcmAudio(dec.payload, soundAlertPct)
          }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
          webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
          if (_state.value.phase == "live" && !manualLockRequested) {
            _state.value = _state.value.copy(
              phase = "locked",
              authenticated = false,
              latestFrame = null,
            )
            appendActivity("info", "Stream Ended", reason.ifEmpty { "Camera hardware closed" })
          }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          val msg = t.message ?: "WebSocket connection closed"
          if (this@MonitorSessionClient.webSocket !== webSocket) return
          if (!manualLockRequested && _state.value.phase == "live" && reconnectAction != null && reconnectAttempt < 3) {
            reconnectAttempt++
            val attemptNo = reconnectAttempt
            appendActivity("info", "Auto-Reconnecting ($attemptNo/3)", msg)
            disconnectInternal(notifyServer = false, resetPhase = "connecting")
            _state.value = _state.value.copy(
              phase = "connecting",
              connectingDetail = "Reconnecting stream ($attemptNo/3)...",
              errorMessage = "",
            )
            reconnectJob?.cancel()
            reconnectJob = scope.launch {
              delay(1_500L)
              if (!manualLockRequested) {
                withContext(Dispatchers.Main) { reconnectAction?.invoke() }
              }
            }
            return
          }
          if (_state.value.phase != "locked" && !manualLockRequested) {
            _state.value = _state.value.copy(
              phase = "error",
              errorMessage = msg,
              authenticated = false,
              latestFrame = null,
            )
            appendActivity("security", "Stream Interrupted", msg)
          }
        }
      },
    )
    synchronized(lockObj) {
      webSocket = ws
    }
  }

  private fun startMetersAndHealthLoops(baseUrl: String, bearer: String) {
    statsJob?.cancel()
    statsJob = scope.launch {
      var noFrameSec = 0
      var secTick = 0
      while (isActive && _state.value.phase == "live") {
        delay(1000)
        secTick++
        val f = frameCounter.getAndSet(0)
        val b = bytesCounter.getAndSet(0L)
        _state.value = _state.value.copy(
          fps = f,
          kbps = ((b * 8L) / 1000L).toInt(),
          recordingSec = if (videoRecorder.isRecording()) _state.value.recordingSec + 1 else 0,
        )
        if (secTick % 3 == 0) {
          runCatching {
            webSocket?.send("""{"type":"heartbeat"}""")
          }
        }
        if (!framesArrivedOnWs.get()) {
          noFrameSec++
          when (noFrameSec) {
            3 -> {
              runCatching { webSocket?.send("""{"type":"wake_camera"}""") }
              _state.value = _state.value.copy(connectingDetail = "Waking nursery camera...")
            }
            7 -> {
              runCatching { webSocket?.send("""{"type":"wake_camera"}""") }
              _state.value = _state.value.copy(connectingDetail = "Retrying camera sensor wake...")
              appendActivity("info", "Camera Wake Retry", "Sent second wake trigger to DroidHost")
            }
            13 -> {
              if (!manualLockRequested && reconnectAction != null && reconnectAttempt < 3) {
                reconnectAttempt++
                appendActivity("info", "Reconnecting Video ($reconnectAttempt/3)", "No video frames after 13s")
                disconnectInternal(notifyServer = false, resetPhase = "connecting")
                _state.value = _state.value.copy(connectingDetail = "Refreshing nursery link ($reconnectAttempt/3)...")
                delay(1000L)
                if (!manualLockRequested) {
                  withContext(Dispatchers.Main) { reconnectAction?.invoke() }
                }
                return@launch
              }
            }
          }
        } else {
          noFrameSec = 0
        }
      }
    }

    healthJob?.cancel()
    healthJob = scope.launch {
      while (isActive && _state.value.phase == "live") {
        runCatching {
          val h = getJson("${baseUrl}api/monitor-app/health", bearer)
          val bat = h.optJSONObject("battery")
          val net = h.optJSONObject("network")
          if (bat != null) {
            _state.value = _state.value.copy(
              hostBatteryPct = bat.optInt("percentage", -1),
              hostBatteryTempC = bat.optDouble("temperature", 0.0).toFloat(),
              hostCharging = bat.optString("plugged", ""),
              hostWifiName = net?.optString("networkName", "") ?: "",
            )
          }
        }
        delay(8_000)
      }
    }
  }

  fun sendControl(action: String, value: Any) {
    val ws = webSocket ?: return
    val payload = JSONObject().apply {
      put("type", action)
      when (action) {
        "switch_camera" -> put("facing", value)
        "set_torch" -> put("torch", value)
        "set_quality" -> put("quality", value)
      }
    }
    ws.send(payload.toString())
    appendActivity("control", "Remote Control", "$action → $value")
  }

  fun setMuted(muted: Boolean) {
    _state.value = _state.value.copy(audioMuted = muted)
  }

  fun setVolume(vol: Float) {
    val clamped = vol.coerceIn(0f, 1f)
    _state.value = _state.value.copy(audioVolume = clamped)
    runCatching { audioTrack?.setVolume(clamped) }
  }

  @SuppressLint("MissingPermission")
  fun startPushToTalk(): Boolean {
    if (_state.value.phase != "live") return false
    val keys = derivedKeys ?: return false
    val ws = webSocket ?: return false
    if (!pttRecording.compareAndSet(false, true)) return true

    val minBuf = AudioRecord.getMinBufferSize(
      SAMPLE_RATE,
      AudioFormat.CHANNEL_IN_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(3840)

    val rec = runCatching {
      AudioRecord(
        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
        SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
        minBuf,
      )
    }.getOrNull() ?: run {
      pttRecording.set(false)
      return false
    }
    if (rec.state != AudioRecord.STATE_INITIALIZED) {
      rec.release()
      pttRecording.set(false)
      return false
    }

    audioRecord = rec
    runCatching {
      if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
      if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
    }

    rec.startRecording()
    ws.send("""{"type":"ptt_start"}""")
    _state.value = _state.value.copy(pttActive = true)
    appendActivity("control", "Push-to-Talk ON", "Voice streaming to Nursery loudspeaker")

    pttJob = scope.launch {
      val chunk = ByteArray(1920) // 60ms 16kHz 16-bit mono
      while (isActive && pttRecording.get()) {
        var read = 0
        while (read < chunk.size && pttRecording.get()) {
          val n = rec.read(chunk, read, chunk.size - read)
          if (n <= 0) break
          read += n
        }
        if (read == chunk.size) {
          val enc = MonitorE2EE.encryptPttFrame(keys.encKey, pttSeq.incrementAndGet(), chunk)
          ws.send(enc.toByteString(0, enc.size))
        }
      }
    }
    return true
  }

  fun stopPushToTalk() {
    if (!pttRecording.getAndSet(false)) return
    pttJob?.cancel()
    pttJob = null
    runCatching { aec?.release() }; aec = null
    runCatching { ns?.release() }; ns = null
    runCatching {
      audioRecord?.stop()
      audioRecord?.release()
    }
    audioRecord = null
    webSocket?.send("""{"type":"ptt_stop"}""")
    _state.value = _state.value.copy(pttActive = false)
  }

  /**
   * Immediately stops audio/video, locks monitor endpoint, logs out companion bearer token,
   * and wipes all encryption keys from RAM so DroidHost camera shuts down immediately.
   */
  fun lockAndDisconnect(reason: String = "locked_by_parent") {
    manualLockRequested = true
    reconnectAction = null
    reconnectAttempt = 0
    reconnectJob?.cancel()
    connectJob?.cancel()
    disconnectInternal(notifyServer = true, resetPhase = "locked")
    _state.value = _state.value.copy(
      errorMessage = "",
      lockoutUntilMs = 0L,
      cameraClosedBanner = "Nursery camera & mic turned OFF (0% battery usage)",
    )
    appendActivity("info", "Camera Locked", "Session ended cleanly ($reason) — host camera OFF")
  }

  fun startVideoRecording(rotationDeg: Int, mirrored: Boolean): Boolean {
    val frame = _state.value.latestFrame ?: return false
    val ok = videoRecorder.start(frame, rotationDeg, mirrored)
    if (ok) {
      _state.value = _state.value.copy(isRecording = true, recordingSec = 0)
      appendActivity("control", "Recording Started", "Capturing Nursery MP4 + audio")
    }
    return ok
  }

  fun updateRecordingTransform(rotationDeg: Int, mirrored: Boolean) {
    if (videoRecorder.isRecording()) {
      videoRecorder.updateDisplayTransform(rotationDeg, mirrored)
    }
  }

  fun stopVideoRecording(onSaved: (RecordingItem?) -> Unit = {}) {
    if (!videoRecorder.isRecording()) {
      _state.value = _state.value.copy(isRecording = false, recordingSec = 0)
      onSaved(null)
      return
    }
    _state.value = _state.value.copy(isRecording = false, recordingSec = 0)
    scope.launch {
      val item = videoRecorder.stopAndSaveToGallery()
      if (item != null) {
        appendActivity("control", "Video Saved to Gallery", item.displayName)
      }
      withContext(Dispatchers.Main) { onSaved(item) }
    }
  }

  private fun disconnectInternal(notifyServer: Boolean, resetPhase: String) {
    if (videoRecorder.isRecording()) {
      scope.launch(NonCancellable) {
        videoRecorder.stopAndSaveToGallery()?.let { item ->
          appendActivity("control", "Video Saved to Gallery", item.displayName)
        }
      }
    }
    stopPushToTalk()
    statsJob?.cancel(); statsJob = null
    healthJob?.cancel(); healthJob = null

    val prevWs: WebSocket?
    val prevBase = activeBaseUrl
    val prevBearer = appBearerToken
    val prevMonTok = monitorToken
    val prevKeys = derivedKeys

    synchronized(lockObj) {
      prevWs = webSocket
      webSocket = null
      monitorToken = ""
      appBearerToken = ""
      derivedKeys = null
    }

    runCatching { prevWs?.close(1000, "parent_closed") }
    releaseAudioTrack()

    _state.value = _state.value.copy(
      phase = resetPhase,
      authenticated = false,
      pttActive = false,
      isRecording = false,
      recordingSec = 0,
      fps = 0,
      kbps = 0,
      audioLevelPct = 0,
      latestFrame = null,
    )

    if (notifyServer && prevBase.isNotEmpty() && prevBearer.isNotEmpty()) {
      scope.launch(NonCancellable) {
        if (prevMonTok.isNotEmpty()) {
          runCatching {
            val req = Request.Builder()
              .url("${prevBase}api/monitor/lock")
              .header("Authorization", "Bearer $prevBearer")
              .header("X-Monitor-Token", prevMonTok)
              .post("{}".toRequestBody(JSON_MEDIA))
              .build()
            http.newCall(req).execute().close()
          }
        }
        runCatching {
          val req = Request.Builder()
            .url("${prevBase}api/monitor-app/logout")
            .header("Authorization", "Bearer $prevBearer")
            .post("{}".toRequestBody(JSON_MEDIA))
            .build()
          http.newCall(req).execute().close()
        }
      }
    }
    prevKeys?.wipe()
  }

  private fun initAudioTrack() {
    releaseAudioTrack()
    val minBuf = AudioTrack.getMinBufferSize(
      SAMPLE_RATE,
      AudioFormat.CHANNEL_OUT_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(3840)

    audioTrack = AudioTrack.Builder()
      .setAudioAttributes(
        AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_MEDIA)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
          .build(),
      )
      .setAudioFormat(
        AudioFormat.Builder()
          .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
          .setSampleRate(SAMPLE_RATE)
          .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
          .build(),
      )
      .setTransferMode(AudioTrack.MODE_STREAM)
      .setBufferSizeInBytes(minBuf)
      .build()
      .apply {
        setVolume(_state.value.audioVolume)
        play()
      }
  }

  private fun releaseAudioTrack() {
    runCatching {
      audioTrack?.pause()
      audioTrack?.flush()
      audioTrack?.release()
    }
    audioTrack = null
  }

  private fun playPcmAudio(pcm: ByteArray, soundAlertPct: Int) {
    val count = pcm.size / 2
    if (count <= 0) return
    var sumSq = 0.0
    var i = 0
    while (i + 1 < pcm.size) {
      val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
      val norm = s / 32768.0
      sumSq += norm * norm
      i += 2
    }
    val rms = sqrt(sumSq / count)
    val levelPct = min(100, (rms * 280.0).toInt())
    _state.value = _state.value.copy(audioLevelPct = levelPct)

    val now = System.currentTimeMillis()
    if (levelPct >= soundAlertPct && now - lastSoundAlertAtMs > 10_000L) {
      lastSoundAlertAtMs = now
      appendActivity("sound", "Cry / Sound Detected ($levelPct%)", "Nursery audio exceeded ${soundAlertPct}% threshold")
    }

    if (!_state.value.audioMuted && !pttRecording.get()) {
      runCatching { audioTrack?.write(pcm, 0, pcm.size) }
    }
  }

  private fun throwApiError(obj: JSONObject, code: Int): Nothing {
    val errMsg = obj.optString("error", "HTTP $code")
    if (obj.optBoolean("credentialRevoked", false)) {
      throw CredentialRevokedException(errMsg)
    }
    var lockRem = obj.optInt("lockoutRemainingSec", 0)
    if (lockRem <= 0) {
      Regex("""Wait\s+(\d+)\s*s""", RegexOption.IGNORE_CASE)
        .find(errMsg)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { lockRem = it }
    }
    if (lockRem > 0 || code == 429) {
      throw RateLimitLockoutException(errMsg, if (lockRem > 0) lockRem else 5)
    }
    if (code == 401 || code == 403) {
      throw AuthFatalException(errMsg)
    }
    error(errMsg)
  }

  private fun getJson(url: String, bearer: String?): JSONObject {
    val b = Request.Builder().url(url).get()
    if (!bearer.isNullOrEmpty()) b.header("Authorization", "Bearer $bearer")
    http.newCall(b.build()).execute().use { resp ->
      val bodyStr = resp.body?.string().orEmpty()
      val obj = runCatching { JSONObject(bodyStr) }.getOrElse { JSONObject() }
      if (!resp.isSuccessful) {
        throwApiError(obj, resp.code)
      }
      return obj
    }
  }

  private fun postJson(url: String, bodyJson: String, bearer: String?, client: OkHttpClient = http): JSONObject {
    val b = Request.Builder().url(url).post(bodyJson.toRequestBody(JSON_MEDIA))
    if (!bearer.isNullOrEmpty()) b.header("Authorization", "Bearer $bearer")
    client.newCall(b.build()).execute().use { resp ->
      val bodyStr = resp.body?.string().orEmpty()
      val obj = runCatching { JSONObject(bodyStr) }.getOrElse { JSONObject() }
      if (!resp.isSuccessful) {
        throwApiError(obj, resp.code)
      }
      return obj
    }
  }

  fun shutdown() {
    manualLockRequested = true
    reconnectAction = null
    reconnectJob?.cancel()
    disconnectInternal(notifyServer = true, resetPhase = "locked")
    videoRecorder.release()
  }
}
