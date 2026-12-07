package com.droidhost.babymonitor.ui

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.droidhost.babymonitor.crypto.PairedProfileConfig
import com.droidhost.babymonitor.net.ActivityLogEntry
import com.droidhost.babymonitor.net.LiveMonitorState
import com.droidhost.babymonitor.net.NurseryVideoRecorder
import com.droidhost.babymonitor.net.RecordingItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActivityTab(
  entries: List<ActivityLogEntry>,
  snapshotsCount: Int,
  recordingsRefreshNonce: Int = 0,
) {
  val ctx = LocalContext.current
  var recordings by remember { mutableStateOf<List<RecordingItem>>(emptyList()) }
  var localRefresh by remember { mutableIntStateOf(0) }
  var playingItem by remember { mutableStateOf<RecordingItem?>(null) }

  LaunchedEffect(recordingsRefreshNonce, localRefresh) {
    recordings = NurseryVideoRecorder.listSavedRecordings(ctx)
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column {
        Text("Nursery Timeline", color = NidoInkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Recordings, sound events & camera checks", color = NidoInkSecondary, fontSize = 12.sp)
      }
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = NidoSurface,
        border = BorderStroke(1.dp, NidoBorder),
      ) {
        Text(
          "${recordings.size} videos • $snapshotsCount photos",
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
          color = NidoTealText,
          fontSize = 11.sp,
          fontWeight = FontWeight.Medium,
        )
      }
    }

    // Saved Nursery Video Recordings (Gallery)
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(20.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = NidoTeal, modifier = Modifier.size(18.dp))
            Text("Saved Recordings (Gallery)", color = NidoInkPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
          }
          IconButton(onClick = { localRefresh++ }, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = NidoInkSecondary, modifier = Modifier.size(16.dp))
          }
        }
        if (recordings.isEmpty()) {
          Text(
            "No video recordings yet. Tap Record in the Nursery tab to save MP4 clips to your Gallery.",
            color = NidoInkSecondary,
            fontSize = 12.sp,
          )
        } else {
          recordings.take(6).forEach { rec ->
            val secs = (rec.durationMs / 1000L).coerceAtLeast(1L)
            val kb = (rec.sizeBytes / 1024L).coerceAtLeast(1L)
            val dateText = remember(rec.dateAddedSec) {
              SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date(rec.dateAddedSec * 1000L))
            }
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(NidoSurfaceAlt)
                .clickable { playingItem = rec }
                .padding(horizontal = 12.dp, vertical = 9.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(34.dp)
                  .clip(CircleShape)
                  .background(NidoTealTint),
                contentAlignment = Alignment.Center,
              ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = NidoTeal, modifier = Modifier.size(20.dp))
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(rec.displayName, color = NidoInkPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("${secs}s • ${kb} KB • $dateText", color = NidoInkSecondary, fontSize = 11.sp)
              }
              IconButton(
                onClick = {
                  NurseryVideoRecorder.deleteRecording(ctx, rec.uri)
                  localRefresh++
                },
                modifier = Modifier.size(28.dp),
              ) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = NidoErrorText, modifier = Modifier.size(16.dp))
              }
            }
          }
        }
      }
    }

    playingItem?.let { rec ->
      AlertDialog(
        onDismissRequest = { playingItem = null },
        containerColor = NidoSurface,
        title = { Text(rec.displayName, color = NidoInkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(340.dp)
              .clip(RoundedCornerShape(14.dp))
              .background(Color.Black),
          ) {
            AndroidView(
              modifier = Modifier.fillMaxSize(),
              factory = { vCtx ->
                VideoView(vCtx).apply {
                  val mc = MediaController(vCtx)
                  mc.setAnchorView(this)
                  setMediaController(mc)
                  setVideoURI(rec.uri)
                  setOnPreparedListener { mp ->
                    mp.isLooping = false
                    start()
                  }
                }
              },
            )
          }
        },
        confirmButton = {
          TextButton(onClick = { playingItem = null }) {
            Text("Close", color = NidoTeal, fontWeight = FontWeight.Bold)
          }
        },
      )
    }

    if (entries.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(22.dp))
          .background(NidoSurface)
          .border(1.dp, NidoBorder, RoundedCornerShape(22.dp))
          .padding(28.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text("All quiet right now. Sound events appear here automatically.", color = NidoInkSecondary, fontSize = 13.sp)
      }
    } else {
      LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(entries, key = { it.id }) { ev ->
          val badgeColor = when (ev.kind) {
            "sound" -> NidoAmber
            "security" -> NidoRed
            "control" -> NidoSky
            else -> NidoTeal
          }
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = NidoSurface,
            border = BorderStroke(1.dp, NidoBorder),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(36.dp)
                  .clip(CircleShape)
                  .background(badgeColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  if (ev.kind == "sound") Icons.Rounded.GraphicEq else Icons.Rounded.Shield,
                  contentDescription = null,
                  tint = badgeColor,
                  modifier = Modifier.size(18.dp),
                )
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(ev.title, color = NidoInkPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(ev.detail, color = NidoInkSecondary, fontSize = 12.sp)
              }
              Text(ev.timestamp, color = NidoInkMuted, fontSize = 11.sp)
            }
          }
        }
      }
    }
  }
}

@Composable
fun ProfileTab(
  profile: PairedProfileConfig,
  state: LiveMonitorState,
  onSaveParentName: (String) -> Unit,
  onRescanQr: () -> Unit,
  onLockNow: () -> Unit,
  onResetAndUnpair: () -> Unit,
) {
  var nameDraft by remember(profile.parentName) { mutableStateOf(profile.parentName) }
  var savedMsg by remember { mutableStateOf("") }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(22.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Box(
            modifier = Modifier
              .size(54.dp)
              .clip(CircleShape)
              .background(NidoTealTint)
              .border(1.5.dp, NidoTeal, CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = NidoTeal, modifier = Modifier.size(26.dp))
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(profile.parentName, color = NidoInkPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(if (state.authenticated) NidoTeal else NidoAmber))
              Text(
                if (state.authenticated) "Signed In • Nursery Connected" else "Locked • Sleeping",
                color = NidoTealText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
              )
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          OutlinedTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it; savedMsg = "" },
            label = { Text("Your Name / Phone Label", fontSize = 11.sp) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = NidoTeal,
              unfocusedBorderColor = NidoBorderStrong,
              focusedTextColor = NidoInkPrimary,
              unfocusedTextColor = NidoInkPrimary,
              focusedLabelColor = NidoTeal,
              unfocusedLabelColor = NidoInkSecondary,
            ),
            modifier = Modifier.weight(1f),
          )
          Button(
            onClick = {
              onSaveParentName(nameDraft)
              savedMsg = "Saved."
            },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NidoTeal, contentColor = NidoOnTeal),
          ) {
            Text("Save", fontWeight = FontWeight.Bold)
          }
        }
        if (savedMsg.isNotEmpty()) Text(savedMsg, color = NidoTealText, fontSize = 12.sp)
      }
    }

    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(22.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Nursery Details", color = NidoInkPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        ProfileRow("Room Name", profile.deviceName)
        ProfileRow("Connection", state.routeLabel.ifEmpty { "Standby" })
        ProfileRow("Nursery Battery", if (state.hostBatteryPct >= 0) "${state.hostBatteryPct}% (${state.hostCharging})" else "Waiting")
        ProfileRow("Fingerprint Lock", if (profile.biometricEnabled) "Enabled" else "Password Only")
      }
    }

    Button(
      onClick = onLockNow,
      modifier = Modifier.fillMaxWidth().height(48.dp),
      shape = RoundedCornerShape(16.dp),
      colors = ButtonDefaults.buttonColors(containerColor = NidoSurfaceBtnAlt, contentColor = NidoInkPrimary),
    ) {
      Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(modifier = Modifier.size(8.dp))
      Text("Lock & Turn Off Nursery Camera")
    }

    OutlinedButton(
      onClick = onRescanQr,
      modifier = Modifier.fillMaxWidth().height(48.dp),
      shape = RoundedCornerShape(16.dp),
      border = BorderStroke(1.dp, NidoTeal),
    ) {
      Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = NidoTeal, modifier = Modifier.size(16.dp))
      Spacer(modifier = Modifier.size(8.dp))
      Text("Pair Another Nursery QR", color = NidoTeal)
    }

    OutlinedButton(
      onClick = onResetAndUnpair,
      modifier = Modifier.fillMaxWidth().height(48.dp),
      shape = RoundedCornerShape(16.dp),
      border = BorderStroke(1.dp, NidoErrorBorder),
    ) {
      Icon(Icons.Rounded.LinkOff, contentDescription = null, tint = NidoErrorText, modifier = Modifier.size(16.dp))
      Spacer(modifier = Modifier.size(8.dp))
      Text("Forget Nursery & Sign Out", color = NidoErrorText)
    }
  }
}

@Composable
private fun ProfileRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, color = NidoInkSecondary, fontSize = 13.sp)
    Text(value, color = NidoInkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
  }
}

@Composable
fun SettingsTab(
  profile: PairedProfileConfig,
  onUpdateConfig: (PairedProfileConfig) -> Unit,
  onClearBiometric: () -> Unit,
) {
  var threshSlider by remember(profile.soundAlertPct) { mutableFloatStateOf(profile.soundAlertPct.toFloat()) }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text("Preferences", color = NidoInkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)

    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(22.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      val themeCtx = LocalContext.current
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Appearance", color = NidoTealText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("dark" to "Dark Mode", "light" to "White Mode").forEach { (key, label) ->
            val sel = (key == "dark") == NidoTheme.isDark
            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              color = if (sel) NidoTealTint else NidoSurfaceAlt,
              border = BorderStroke(1.dp, if (sel) NidoTeal else NidoBorder),
              onClick = { NidoTheme.setDark(themeCtx, key == "dark") },
            ) {
              Box(modifier = Modifier.padding(vertical = 10.dp, horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(
                  label,
                  color = if (sel) NidoTealText else NidoInkSecondary,
                  fontSize = 12.sp,
                  fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                )
              }
            }
          }
        }
      }
    }

    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(22.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Battery & Privacy", color = NidoTealText, fontSize = 13.sp, fontWeight = FontWeight.Bold)

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Auto-Sleep When Leaving App", color = NidoInkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
              "Turns off the nursery phone camera right away whenever you minimize or close Nido.",
              color = NidoInkSecondary,
              fontSize = 12.sp,
            )
          }
          Switch(
            checked = profile.autoLockOnBackground,
            onCheckedChange = { onUpdateConfig(profile.copy(autoLockOnBackground = it)) },
            colors = SwitchDefaults.colors(checkedThumbColor = NidoOnTeal, checkedTrackColor = NidoTeal),
          )
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = NidoSky, modifier = Modifier.size(22.dp))
          Spacer(modifier = Modifier.size(10.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text("Fingerprint Quick Unlock", color = NidoInkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
              if (profile.biometricEnabled) "Enabled — open instantly with biometrics."
              else "Off — asks for password every time.",
              color = NidoInkSecondary,
              fontSize = 12.sp,
            )
          }
          if (profile.biometricEnabled) {
            OutlinedButton(
              onClick = onClearBiometric,
              border = BorderStroke(1.dp, NidoErrorBorder),
            ) {
              Text("Disable", color = NidoErrorText, fontSize = 11.sp)
            }
          }
        }
      }
    }

    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(22.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Video & Sound", color = NidoTealText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("auto" to "Auto Connect", "lan_only" to "Home Wi-Fi", "public_only" to "Remote").forEach { (id, label) ->
            val sel = profile.routePreference == id
            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              color = if (sel) NidoTealTint else NidoSurfaceAlt,
              border = BorderStroke(1.dp, if (sel) NidoTeal else NidoBorder),
              onClick = { onUpdateConfig(profile.copy(routePreference = id)) },
            ) {
              Text(
                label,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                color = if (sel) NidoTealText else NidoInkSecondary,
                fontSize = 11.sp,
                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
              )
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf("ir_green" to "Night Green View", "soft_bright" to "Bright Low-Light").forEach { (id, label) ->
            val sel = profile.nightVisionStyle == id
            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              color = if (sel) NidoTealTint else NidoSurfaceAlt,
              border = BorderStroke(1.dp, if (sel) NidoTeal else NidoBorder),
              onClick = { onUpdateConfig(profile.copy(nightVisionStyle = id)) },
            ) {
              Text(
                label,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                color = if (sel) NidoTealText else NidoInkSecondary,
                fontSize = 12.sp,
                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
              )
            }
          }
        }

        Text("Cry Alert Sensitivity (${threshSlider.toInt()}%)", color = NidoInkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Slider(
          value = threshSlider,
          onValueChange = { threshSlider = it },
          onValueChangeFinished = { onUpdateConfig(profile.copy(soundAlertPct = threshSlider.toInt())) },
          valueRange = 15f..85f,
          colors = SliderDefaults.colors(
            thumbColor = NidoTeal,
            activeTrackColor = NidoTeal,
            inactiveTrackColor = NidoBorderSoft,
          ),
        )
      }
    }
  }
}
