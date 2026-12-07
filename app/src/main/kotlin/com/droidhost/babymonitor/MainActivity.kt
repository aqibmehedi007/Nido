package com.droidhost.babymonitor

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.delay
import com.droidhost.babymonitor.crypto.PairedProfileConfig
import com.droidhost.babymonitor.crypto.SecureVault
import com.droidhost.babymonitor.net.MonitorSessionClient
import com.droidhost.babymonitor.ui.ActivityTab
import com.droidhost.babymonitor.ui.LiveFeedTab
import com.droidhost.babymonitor.ui.PermissionsSetupScreen
import com.droidhost.babymonitor.ui.NidoAmber
import com.droidhost.babymonitor.ui.NidoBg
import com.droidhost.babymonitor.ui.NidoBorder
import com.droidhost.babymonitor.ui.NidoBorderStrong
import com.droidhost.babymonitor.ui.NidoErrorBg
import com.droidhost.babymonitor.ui.NidoErrorBorder
import com.droidhost.babymonitor.ui.NidoErrorText
import com.droidhost.babymonitor.ui.NidoInkMuted
import com.droidhost.babymonitor.ui.NidoInkPrimary
import com.droidhost.babymonitor.ui.NidoInkSecondary
import com.droidhost.babymonitor.ui.NidoNavBg
import com.droidhost.babymonitor.ui.NidoOnTeal
import com.droidhost.babymonitor.ui.NidoSky
import com.droidhost.babymonitor.ui.NidoSurface
import com.droidhost.babymonitor.ui.NidoSurfaceElevated
import com.droidhost.babymonitor.ui.NidoTeal
import com.droidhost.babymonitor.ui.NidoTealBorder
import com.droidhost.babymonitor.ui.NidoTealText
import com.droidhost.babymonitor.ui.NidoTealTint
import com.droidhost.babymonitor.ui.NidoTheme
import com.droidhost.babymonitor.ui.ProfileTab
import com.droidhost.babymonitor.ui.QrScannerModal
import com.droidhost.babymonitor.ui.SettingsTab
import com.droidhost.babymonitor.ui.WelcomeOnboardingScreen

class MainActivity : FragmentActivity() {

  private lateinit var monitorClient: MonitorSessionClient
  private var lifecycleObserver: DefaultLifecycleObserver? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    NidoTheme.init(applicationContext)
    enableEdgeToEdge(
      statusBarStyle = if (NidoTheme.isDark) SystemBarStyle.dark(AndroidColor.TRANSPARENT) else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
      navigationBarStyle = if (NidoTheme.isDark) SystemBarStyle.dark(AndroidColor.TRANSPARENT) else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
    )
    super.onCreate(savedInstanceState)
    monitorClient = MonitorSessionClient(applicationContext)

    val initialProfile = SecureVault.loadProfile(applicationContext)
    monitorClient.setInitialPhase(hasProfile = initialProfile.baseUrl.isNotEmpty() || initialProfile.localUrl.isNotEmpty())

    val observer = object : DefaultLifecycleObserver {
      override fun onStop(owner: LifecycleOwner) {
        val cfg = SecureVault.loadProfile(applicationContext)
        val curPhase = monitorClient.state.value.phase
        if (cfg.autoLockOnBackground && (curPhase == "live" || curPhase == "connecting")) {
          monitorClient.lockAndDisconnect("app_closed_or_backgrounded")
        }
      }
    }
    lifecycleObserver = observer
    ProcessLifecycleOwner.get().lifecycle.addObserver(observer)

    setContent {
      val state by monitorClient.state.collectAsState()
      var profile by remember { mutableStateOf(SecureVault.loadProfile(applicationContext)) }
      var selectedTab by remember { mutableIntStateOf(0) }
      var showScanner by remember { mutableStateOf(false) }
      var showManualSetup by remember { mutableStateOf(profile.baseUrl.isEmpty() && profile.localUrl.isEmpty()) }
      var forcePasswordPrompt by remember { mutableStateOf(false) }
      var snapshotsCount by remember { mutableIntStateOf(0) }
      var recordingsRefreshNonce by remember { mutableIntStateOf(0) }
      var isFullscreen by remember { mutableStateOf(false) }
      var biometricNotice by remember { mutableStateOf("") }
      var autoTriggeredThisOpen by remember { mutableStateOf(false) }
      var lockoutLeftSec by remember(state.lockoutUntilMs) { mutableIntStateOf(0) }

      LaunchedEffect(state.lockoutUntilMs) {
        if (state.lockoutUntilMs <= 0L) {
          lockoutLeftSec = 0
        } else {
          while (true) {
            val rem = ((state.lockoutUntilMs - System.currentTimeMillis() + 999L) / 1000L).toInt().coerceAtLeast(0)
            lockoutLeftSec = rem
            if (rem <= 0) {
              monitorClient.clearErrorAndLockout()
              biometricNotice = ""
              break
            }
            delay(500L)
          }
        }
      }

      DisposableEffect(state.phase, isFullscreen, selectedTab, NidoTheme.isDark) {
        if (state.phase == "live") {
          window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
          window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
          isFullscreen = false
        }
        val ctrl = WindowCompat.getInsetsController(window, window.decorView)
        val inFull = state.phase == "live" && isFullscreen && selectedTab == 0
        val useLightBars = !NidoTheme.isDark && !inFull
        ctrl.isAppearanceLightStatusBars = useLightBars
        ctrl.isAppearanceLightNavigationBars = useLightBars
        if (inFull) {
          ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
          ctrl.hide(WindowInsetsCompat.Type.systemBars())
        } else {
          ctrl.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
      }

      LaunchedEffect(state.phase, profile.onboardingCompleted, profile.permissionsStepSeen, lockoutLeftSec) {
        if (
          profile.onboardingCompleted &&
          profile.permissionsStepSeen &&
          state.phase == "locked" &&
          lockoutLeftSec <= 0 &&
          profile.biometricEnabled &&
          !showManualSetup &&
          !forcePasswordPrompt &&
          !autoTriggeredThisOpen
        ) {
          autoTriggeredThisOpen = true
          SecureVault.authenticateAndUnseal(
            activity = this@MainActivity,
            onSuccess = { creds ->
              biometricNotice = ""
              monitorClient.connectWithCredentialAndStream(
                profile = profile,
                creds = creds,
                preferredQuality = profile.preferredQuality,
                soundAlertPct = profile.soundAlertPct,
                onCredentialRevoked = {
                  SecureVault.clearSealedCredentials(applicationContext)
                  profile = SecureVault.loadProfile(applicationContext)
                  forcePasswordPrompt = true
                  biometricNotice = "Host password was rotated. Scan a fresh QR code from DroidHost."
                },
              )
            },
            onError = { err -> biometricNotice = err },
          )
        } else if (state.phase == "live") {
          autoTriggeredThisOpen = false
        }
      }

      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(NidoBg),
      ) {
        when {
          !profile.onboardingCompleted -> {
            WelcomeOnboardingScreen(
              onFinished = {
                SecureVault.setOnboardingCompleted(applicationContext, true)
                profile = SecureVault.loadProfile(applicationContext)
              },
            )
          }

          !profile.permissionsStepSeen -> {
            PermissionsSetupScreen(
              onContinue = {
                SecureVault.setPermissionsStepSeen(applicationContext, true)
                profile = SecureVault.loadProfile(applicationContext)
              },
            )
          }

          showScanner -> {
            QrScannerModal(
              onDismiss = { showScanner = false },
              onDecoded = { scanned ->
                val keepCustomName = profile.deviceName.isNotBlank() &&
                  profile.deviceName != "Baby's Nursery" &&
                  profile.deviceName != "DroidHost Nursery"
                val updated = profile.copy(
                  baseUrl = scanned.baseUrl,
                  localUrl = scanned.localUrl,
                  deviceName = if (keepCustomName) profile.deviceName else scanned.deviceName,
                )
                SecureVault.saveSettings(applicationContext, updated)
                val savedProfile = SecureVault.loadProfile(applicationContext)
                profile = savedProfile
                showScanner = false

                if (scanned.isInstantEncrypted && scanned.claimCode.isNotEmpty()) {
                  showManualSetup = false
                  forcePasswordPrompt = false
                  biometricNotice = ""
                  monitorClient.claimQrAndStream(
                    profile = savedProfile,
                    claimCode = scanned.claimCode,
                    pairKeyB64Url = scanned.pairKeyB64Url,
                    authKeyB64 = scanned.authKeyB64,
                    encKeyB64 = scanned.encKeyB64,
                    preferredQuality = savedProfile.preferredQuality,
                    soundAlertPct = savedProfile.soundAlertPct,
                    onCredentialClaimed = { issuedCred, bundleName, bundleBaseUrl, bundleLocalUrl, finalAuthB64, finalEncB64 ->
                      val keepCustom = savedProfile.deviceName.isNotBlank() &&
                        savedProfile.deviceName != "Baby's Nursery" &&
                        savedProfile.deviceName != "DroidHost Nursery"
                      val updatedWithBundle = savedProfile.copy(
                        deviceName = if (keepCustom) savedProfile.deviceName else bundleName.ifEmpty { savedProfile.deviceName },
                        baseUrl = bundleBaseUrl.ifEmpty { savedProfile.baseUrl },
                        localUrl = bundleLocalUrl.ifEmpty { savedProfile.localUrl },
                      )
                      SecureVault.saveSettings(applicationContext, updatedWithBundle)
                      SecureVault.saveCredentialsWithoutHardwarePrompt(
                        ctx = applicationContext,
                        enableBiometricGate = SecureVault.canUseDeviceAuth(applicationContext),
                        credential = issuedCred,
                        authKeyB64 = finalAuthB64,
                        encKeyB64 = finalEncB64,
                      )
                      profile = SecureVault.loadProfile(applicationContext)
                      if (finalAuthB64.isEmpty() || finalEncB64.isEmpty()) {
                        showManualSetup = true
                        biometricNotice = "QR missing E2EE keys. Scan QR from DroidHost phone or unlocked Web Panel."
                      }
                    },
                  )
                } else {
                  showManualSetup = true
                  biometricNotice = "Nursery QR scanned! Enter your password & privacy key once."
                }
              },
            )
          }

          state.phase == "live" -> {
            val fullMode = isFullscreen && selectedTab == 0
            Scaffold(
              containerColor = if (fullMode) Color.Black else NidoBg,
              topBar = {
                if (!fullMode) {
                  NidoTopAppBar(
                    title = profile.deviceName,
                    subtitle = state.routeLabel.ifEmpty { "Connected" },
                    live = true,
                    onLockClick = {
                      autoTriggeredThisOpen = true
                      isFullscreen = false
                      monitorClient.lockAndDisconnect("header_lock")
                    },
                  )
                }
              },
              bottomBar = {
                if (!fullMode) {
                  NavigationBar(
                    containerColor = NidoNavBg,
                    contentColor = NidoInkPrimary,
                  ) {
                    val navColors = NavigationBarItemDefaults.colors(
                      selectedIconColor = NidoOnTeal,
                      selectedTextColor = NidoTeal,
                      indicatorColor = NidoTeal,
                      unselectedIconColor = NidoInkSecondary,
                      unselectedTextColor = NidoInkSecondary,
                    )
                    NavigationBarItem(
                      selected = selectedTab == 0,
                      onClick = { selectedTab = 0 },
                      icon = { Icon(Icons.Rounded.Videocam, contentDescription = "Nursery") },
                      label = { Text("Nursery", fontSize = 11.sp) },
                      colors = navColors,
                    )
                    NavigationBarItem(
                      selected = selectedTab == 1,
                      onClick = { selectedTab = 1 },
                      icon = { Icon(Icons.Rounded.History, contentDescription = "Activity") },
                      label = { Text("Timeline", fontSize = 11.sp) },
                      colors = navColors,
                    )
                    NavigationBarItem(
                      selected = selectedTab == 2,
                      onClick = { selectedTab = 2 },
                      icon = { Icon(Icons.Rounded.Person, contentDescription = "Family") },
                      label = { Text("Family", fontSize = 11.sp) },
                      colors = navColors,
                    )
                    NavigationBarItem(
                      selected = selectedTab == 3,
                      onClick = { selectedTab = 3 },
                      icon = { Icon(Icons.Rounded.Settings, contentDescription = "Preferences") },
                      label = { Text("Settings", fontSize = 11.sp) },
                      colors = navColors,
                    )
                  }
                }
              },
            ) { innerPad ->
              Box(modifier = if (fullMode) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(innerPad)) {
                when (selectedTab) {
                  0 -> LiveFeedTab(
                    state = state,
                    profile = profile,
                    client = monitorClient,
                    isFullscreen = fullMode,
                    onToggleFullscreen = { isFullscreen = !isFullscreen },
                    onSnapshotSaved = { snapshotsCount++ },
                    onVideoSaved = { recordingsRefreshNonce++ },
                  )
                  1 -> ActivityTab(
                    entries = state.activityLog,
                    snapshotsCount = snapshotsCount,
                    recordingsRefreshNonce = recordingsRefreshNonce,
                  )
                  2 -> ProfileTab(
                    profile = profile,
                    state = state,
                    onSaveParentName = { newName ->
                      val updated = profile.copy(parentName = newName)
                      SecureVault.saveSettings(applicationContext, updated)
                      profile = SecureVault.loadProfile(applicationContext)
                    },
                    onRescanQr = {
                      monitorClient.lockAndDisconnect("re_pair")
                      showScanner = true
                    },
                    onLockNow = {
                      autoTriggeredThisOpen = true
                      monitorClient.lockAndDisconnect("manual_lock")
                    },
                    onResetAndUnpair = {
                      monitorClient.lockAndDisconnect("unpaired")
                      SecureVault.clearAll(applicationContext)
                      SecureVault.setOnboardingCompleted(applicationContext, true)
                      SecureVault.setPermissionsStepSeen(applicationContext, true)
                      profile = SecureVault.loadProfile(applicationContext)
                      showManualSetup = true
                    },
                  )
                  else -> SettingsTab(
                    profile = profile,
                    onUpdateConfig = { next ->
                      SecureVault.saveSettings(applicationContext, next)
                      profile = SecureVault.loadProfile(applicationContext)
                    },
                    onClearBiometric = {
                      SecureVault.clearSealedCredentials(applicationContext)
                      profile = SecureVault.loadProfile(applicationContext)
                    },
                  )
                }
              }
            }
          }

          state.phase == "connecting" -> {
            Column(
              modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            ) {
              NidoTopAppBar(title = "Nido", subtitle = "Connecting", live = false, onLockClick = null)
              Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                  CircularProgressIndicator(color = NidoTeal, modifier = Modifier.size(48.dp))
                  Text("Opening your nursery...", color = NidoInkPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                  Text(
                    state.connectingDetail.ifEmpty { "Checking room availability securely" },
                    color = NidoInkSecondary,
                    fontSize = 13.sp,
                  )
                  TextButton(onClick = { monitorClient.lockAndDisconnect("cancelled") }) {
                    Text("Cancel", color = NidoErrorText)
                  }
                }
              }
            }
          }

          !showManualSetup && !forcePasswordPrompt && profile.biometricEnabled && (profile.baseUrl.isNotEmpty() || profile.localUrl.isNotEmpty()) -> {
            BiometricGateScreen(
              profile = profile,
              errorMsg = state.errorMessage.ifEmpty { biometricNotice },
              lockoutSec = lockoutLeftSec,
              cameraClosedBanner = state.cameraClosedBanner,
              onTriggerBiometric = {
                SecureVault.authenticateAndUnseal(
                  activity = this@MainActivity,
                  onSuccess = { creds ->
                    biometricNotice = ""
                    monitorClient.connectWithCredentialAndStream(
                      profile = profile,
                      creds = creds,
                      preferredQuality = profile.preferredQuality,
                      soundAlertPct = profile.soundAlertPct,
                      onCredentialRevoked = {
                        SecureVault.clearSealedCredentials(applicationContext)
                        profile = SecureVault.loadProfile(applicationContext)
                        forcePasswordPrompt = true
                        biometricNotice = "Host password was rotated. Scan a fresh QR code from DroidHost."
                      },
                    )
                  },
                  onError = { err -> biometricNotice = err },
                )
              },
              onUsePassword = { forcePasswordPrompt = true },
              onScanQr = { showScanner = true },
            )
          }

          else -> {
            PairingAndLoginScreen(
              profile = profile,
              errorMsg = state.errorMessage.ifEmpty { biometricNotice },
              lockoutSec = lockoutLeftSec,
              canUseBiometric = SecureVault.canUseDeviceAuth(applicationContext),
              onOpenScanner = { showScanner = true },
              onReplayIntro = {
                SecureVault.setOnboardingCompleted(applicationContext, false)
                profile = SecureVault.loadProfile(applicationContext)
              },
              onSubmit = { baseUrl, localUrl, deviceName, password, masterKey, enableBiometric ->
                val cleanCfg = profile.copy(
                  baseUrl = baseUrl,
                  localUrl = localUrl,
                  deviceName = deviceName,
                )
                SecureVault.saveSettings(applicationContext, cleanCfg)
                if (enableBiometric && SecureVault.canUseDeviceAuth(applicationContext)) {
                  SecureVault.authenticateAndSealBiometric(
                    activity = this@MainActivity,
                    password = password,
                    masterKey = masterKey,
                    onSuccess = {
                      profile = SecureVault.loadProfile(applicationContext)
                      showManualSetup = false
                      forcePasswordPrompt = false
                      biometricNotice = ""
                      monitorClient.connectAndStream(
                        profile = profile,
                        password = password,
                        masterKey = masterKey,
                        preferredQuality = profile.preferredQuality,
                        soundAlertPct = profile.soundAlertPct,
                      )
                    },
                    onError = { bioErr ->
                      profile = SecureVault.loadProfile(applicationContext)
                      showManualSetup = false
                      forcePasswordPrompt = false
                      biometricNotice = "Biometric skipped: $bioErr"
                      monitorClient.connectAndStream(
                        profile = profile,
                        password = password,
                        masterKey = masterKey,
                        preferredQuality = profile.preferredQuality,
                        soundAlertPct = profile.soundAlertPct,
                      )
                    },
                  )
                } else {
                  profile = SecureVault.loadProfile(applicationContext)
                  showManualSetup = false
                  forcePasswordPrompt = false
                  monitorClient.connectAndStream(
                    profile = profile,
                    password = password,
                    masterKey = masterKey,
                    preferredQuality = profile.preferredQuality,
                    soundAlertPct = profile.soundAlertPct,
                  )
                }
              },
            )
          }
        }
      }
    }
  }

  override fun onDestroy() {
    lifecycleObserver?.let { ProcessLifecycleOwner.get().lifecycle.removeObserver(it) }
    monitorClient.shutdown()
    super.onDestroy()
  }
}

@Composable
private fun NidoTopAppBar(
  title: String,
  subtitle: String,
  live: Boolean,
  onLockClick: (() -> Unit)?,
) {
  Surface(
    color = NidoNavBg,
    tonalElevation = 0.dp,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .padding(horizontal = 16.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
          modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0A0A0A))
            .border(1.dp, Color(0xFF23304A), RoundedCornerShape(10.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = "Nido",
            modifier = Modifier.size(34.dp),
          )
        }
        Column {
          Text(title, color = NidoInkPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
              modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (live) NidoTeal else NidoAmber),
            )
            Text(subtitle, color = NidoInkSecondary, fontSize = 11.sp)
          }
        }
      }
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val themeCtx = androidx.compose.ui.platform.LocalContext.current
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = NidoSurfaceElevated,
          border = BorderStroke(1.dp, NidoBorder),
          onClick = { NidoTheme.toggle(themeCtx) },
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              if (NidoTheme.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
              contentDescription = if (NidoTheme.isDark) "White Mode" else "Dark Mode",
              tint = if (NidoTheme.isDark) NidoAmber else NidoInkSecondary,
              modifier = Modifier.size(15.dp),
            )
          }
        }
        if (onLockClick != null) {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = NidoErrorBg,
            border = BorderStroke(1.dp, NidoErrorBorder),
            onClick = onLockClick,
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(Icons.Rounded.PowerSettingsNew, contentDescription = "End Session", tint = NidoErrorText, modifier = Modifier.size(14.dp))
              Text("End Session", color = NidoErrorText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun BiometricGateScreen(
  profile: PairedProfileConfig,
  errorMsg: String,
  lockoutSec: Int,
  cameraClosedBanner: String,
  onTriggerBiometric: () -> Unit,
  onUsePassword: () -> Unit,
  onScanQr: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .navigationBarsPadding(),
  ) {
    NidoTopAppBar(title = "Nido", subtitle = "Private Nursery", live = false, onLockClick = null)

    Column(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Box(
        modifier = Modifier
          .size(100.dp)
          .clip(RoundedCornerShape(28.dp))
          .background(Color(0xFF0A0A0A))
          .border(1.5.dp, Color(0xFF23304A), RoundedCornerShape(28.dp)),
        contentAlignment = Alignment.Center,
      ) {
        Image(
          painter = painterResource(R.drawable.ic_launcher_foreground),
          contentDescription = "Nido Logo",
          modifier = Modifier.size(92.dp),
        )
      }
      Spacer(modifier = Modifier.height(18.dp))
      Text(profile.deviceName, color = NidoInkPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold)
      Text("Camera stays off until you unlock", color = NidoInkSecondary, fontSize = 13.sp)
      Spacer(modifier = Modifier.height(26.dp))

      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = NidoSurface,
        border = BorderStroke(1.dp, NidoBorder),
      ) {
        Column(
          modifier = Modifier.padding(22.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text("Welcome Back", color = NidoInkPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
          Text(
            "Touch your fingerprint sensor to start watching live. Leaving Nido automatically turns off the nursery camera.",
            color = NidoInkSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
          )
          if (cameraClosedBanner.isNotEmpty() && lockoutSec <= 0 && errorMsg.isEmpty()) {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(12.dp),
              color = NidoTealTint,
              border = BorderStroke(1.dp, NidoTealBorder),
            ) {
              Text(
                cameraClosedBanner,
                color = NidoTealText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
              )
            }
          }
          if (lockoutSec > 0) {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(14.dp),
              color = NidoErrorBg,
              border = BorderStroke(1.dp, NidoErrorBorder),
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                  "Security pause — try again in ${lockoutSec}s",
                  color = NidoErrorText,
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold,
                )
                Box(
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(NidoErrorBorder.copy(alpha = 0.45f)),
                ) {
                  Box(
                    modifier = Modifier
                      .fillMaxWidth((lockoutSec / 5f).coerceIn(0f, 1f))
                      .height(5.dp)
                      .clip(CircleShape)
                      .background(NidoErrorText),
                  )
                }
              }
            }
          } else if (errorMsg.isNotEmpty()) {
            Text(errorMsg, color = NidoErrorText, fontSize = 12.sp)
          }
          Button(
            onClick = onTriggerBiometric,
            enabled = lockoutSec <= 0,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NidoTeal, contentColor = NidoOnTeal),
          ) {
            Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text(
              if (lockoutSec > 0) "Wait ${lockoutSec}s..." else "Unlock with Fingerprint",
              fontWeight = FontWeight.Bold,
              fontSize = 15.sp,
            )
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onUsePassword) {
              Text("Use Password", color = NidoSky, fontSize = 13.sp)
            }
            TextButton(onClick = onScanQr) {
              Text("Scan New QR", color = NidoInkSecondary, fontSize = 13.sp)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PairingAndLoginScreen(
  profile: PairedProfileConfig,
  errorMsg: String,
  lockoutSec: Int,
  canUseBiometric: Boolean,
  onOpenScanner: () -> Unit,
  onReplayIntro: () -> Unit,
  onSubmit: (baseUrl: String, localUrl: String, deviceName: String, password: String, masterKey: String, enableBiometric: Boolean) -> Unit,
) {
  var baseUrl by remember(profile.baseUrl) { mutableStateOf(profile.baseUrl) }
  var localUrl by remember(profile.localUrl) { mutableStateOf(profile.localUrl) }
  var deviceName by remember(profile.deviceName) { mutableStateOf(profile.deviceName) }
  var password by remember { mutableStateOf("") }
  var masterKey by remember { mutableStateOf("") }
  var showPw by remember { mutableStateOf(false) }
  var showMk by remember { mutableStateOf(false) }
  var enableBio by remember { mutableStateOf(canUseBiometric) }
  var showManualFields by remember { mutableStateOf(false) }
  var showAdvancedUrls by remember { mutableStateOf(profile.baseUrl.isEmpty() && profile.localUrl.isEmpty()) }
  var localErr by remember { mutableStateOf("") }

  val fieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NidoTeal,
    unfocusedBorderColor = NidoBorderStrong,
    focusedTextColor = NidoInkPrimary,
    unfocusedTextColor = NidoInkPrimary,
    focusedLabelColor = NidoTeal,
    unfocusedLabelColor = NidoInkSecondary,
  )

  Column(
    modifier = Modifier
      .fillMaxSize()
      .navigationBarsPadding(),
  ) {
    NidoTopAppBar(title = "Nido", subtitle = "Pair Nursery", live = false, onLockClick = null)

    Column(
      modifier = Modifier
        .weight(1f)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      if (!showManualFields) {
        Spacer(modifier = Modifier.height(14.dp))
      }

      // Clean Consumer Hero Pairing Card (QR-First, Zero Technical Clutter)
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = NidoSurface,
        border = BorderStroke(1.dp, NidoTealBorder),
      ) {
        Column(
          modifier = Modifier.padding(22.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Box(
            modifier = Modifier
              .size(72.dp)
              .clip(RoundedCornerShape(20.dp))
              .background(Color(0xFF0A0A0A))
              .border(1.dp, Color(0xFF23304A), RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
          ) {
            Image(
              painter = painterResource(R.drawable.ic_launcher_foreground),
              contentDescription = "Nido Logo",
              modifier = Modifier.size(64.dp),
            )
          }

          Text("Connect in One Scan", color = NidoInkPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
          Text(
            "Open DroidHost -> Setup on your nursery phone and scan its Pairing QR code. URLs, keys, and fingerprint unlock configure automatically.",
            color = NidoInkSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
          )

          val heroErr = if (lockoutSec > 0) "Too many failed attempts — try again in ${lockoutSec}s" else localErr.ifEmpty { errorMsg }
          if (heroErr.isNotEmpty() && !showManualFields) {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(14.dp),
              color = NidoErrorBg,
              border = BorderStroke(1.dp, NidoErrorBorder),
            ) {
              Text(heroErr, color = NidoErrorText, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
          }

          Button(
            onClick = onOpenScanner,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NidoTeal, contentColor = NidoOnTeal),
          ) {
            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text(
              if (baseUrl.isNotEmpty() || localUrl.isNotEmpty()) "Scan Fresh Pairing QR" else "Scan Pairing QR Code",
              fontWeight = FontWeight.Bold,
              fontSize = 15.sp,
            )
          }
        }
      }

      TextButton(onClick = { showManualFields = !showManualFields }) {
        Text(
          if (showManualFields) "Hide Manual Setup" else "Or enter details manually instead",
          color = NidoInkMuted,
          fontSize = 12.sp,
        )
      }

      if (showManualFields) {
        // Collapsible Fallback Form
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(24.dp),
          color = NidoSurface,
          border = BorderStroke(1.dp, NidoBorder),
        ) {
          Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Manual Nursery Sign In", color = NidoInkPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

            OutlinedTextField(
              value = deviceName,
              onValueChange = { deviceName = it },
              label = { Text("Nursery Room Name", fontSize = 12.sp) },
              singleLine = true,
              shape = RoundedCornerShape(14.dp),
              colors = fieldColors,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = password,
              onValueChange = { password = it; localErr = "" },
              label = { Text("DroidHost Password", fontSize = 12.sp) },
              singleLine = true,
              shape = RoundedCornerShape(14.dp),
              visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
              trailingIcon = {
                IconButton(onClick = { showPw = !showPw }) {
                  Icon(if (showPw) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = null, tint = NidoInkSecondary)
                }
              },
              colors = fieldColors,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = masterKey,
              onValueChange = { masterKey = it; localErr = "" },
              label = { Text("Private Nursery Key", fontSize = 12.sp) },
              singleLine = true,
              shape = RoundedCornerShape(14.dp),
              visualTransformation = if (showMk) VisualTransformation.None else PasswordVisualTransformation(),
              trailingIcon = {
                IconButton(onClick = { showMk = !showMk }) {
                  Icon(if (showMk) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = null, tint = NidoInkSecondary)
                }
              },
              colors = fieldColors,
              modifier = Modifier.fillMaxWidth(),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                if (baseUrl.isNotEmpty() || localUrl.isNotEmpty()) "Server address set ✓" else "Server address required",
                color = if (baseUrl.isNotEmpty() || localUrl.isNotEmpty()) NidoTealText else NidoInkSecondary,
                fontSize = 12.sp,
              )
              TextButton(onClick = { showAdvancedUrls = !showAdvancedUrls }) {
                Text(if (showAdvancedUrls) "Hide" else "Edit URL", color = NidoSky, fontSize = 12.sp)
                Icon(
                  if (showAdvancedUrls) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                  contentDescription = null,
                  tint = NidoSky,
                  modifier = Modifier.size(16.dp),
                )
              }
            }

            if (showAdvancedUrls) {
              OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; localErr = "" },
                label = { Text("Remote Address (https://.../panel/)", fontSize = 11.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
              )
              OutlinedTextField(
                value = localUrl,
                onValueChange = { localUrl = it; localErr = "" },
                label = { Text("Home Wi-Fi Address (optional)", fontSize = 11.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
              )
            }

            if (canUseBiometric) {
              Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("Unlock with Fingerprint Next Time", color = NidoInkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                  Text("Enter your password just once today.", color = NidoInkSecondary, fontSize = 12.sp)
                }
                Switch(
                  checked = enableBio,
                  onCheckedChange = { enableBio = it },
                  colors = SwitchDefaults.colors(checkedThumbColor = NidoOnTeal, checkedTrackColor = NidoTeal),
                )
              }
            }

            val errDisplay = if (lockoutSec > 0) "Too many failed attempts — try again in ${lockoutSec}s" else localErr.ifEmpty { errorMsg }
            if (errDisplay.isNotEmpty()) {
              Text(errDisplay, color = NidoErrorText, fontSize = 12.sp)
            }

            Button(
              enabled = lockoutSec <= 0,
              onClick = {
                if (baseUrl.trim().isEmpty() && localUrl.trim().isEmpty()) {
                  localErr = "Please scan the DroidHost QR code or tap Edit URL."
                } else if (password.trim().isEmpty()) {
                  localErr = "Please enter your DroidHost password."
                } else if (masterKey.trim().length < 8) {
                  localErr = "Private Nursery Key must be at least 8 characters."
                } else {
                  onSubmit(baseUrl, localUrl, deviceName, password, masterKey, enableBio)
                }
              },
              modifier = Modifier.fillMaxWidth().height(52.dp),
              shape = RoundedCornerShape(16.dp),
              colors = ButtonDefaults.buttonColors(containerColor = NidoTeal, contentColor = NidoOnTeal),
            ) {
              Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.size(8.dp))
              Text(if (lockoutSec > 0) "Wait ${lockoutSec}s..." else "Start Watching", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
          }
        }
      }

      TextButton(
        onClick = onReplayIntro,
        modifier = Modifier.align(Alignment.CenterHorizontally),
      ) {
        Text("View Welcome Guide Again", color = NidoInkMuted, fontSize = 12.sp)
      }
    }
  }
}
