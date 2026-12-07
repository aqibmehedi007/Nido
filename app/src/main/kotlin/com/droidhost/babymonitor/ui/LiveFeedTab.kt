package com.droidhost.babymonitor.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.droidhost.babymonitor.crypto.PairedProfileConfig
import com.droidhost.babymonitor.net.LiveMonitorState
import com.droidhost.babymonitor.net.MonitorSessionClient
import java.io.OutputStream

@Composable
fun LiveFeedTab(
  state: LiveMonitorState,
  profile: PairedProfileConfig,
  client: MonitorSessionClient,
  isFullscreen: Boolean,
  onToggleFullscreen: () -> Unit,
  onSnapshotSaved: (String) -> Unit,
  onVideoSaved: (String) -> Unit,
) {
  val ctx = LocalContext.current
  var nightVision by remember { mutableStateOf(false) }
  var rotationDeg by remember { mutableIntStateOf(90) }
  var mirrored by remember { mutableStateOf(false) }
  var notice by remember { mutableStateOf("") }

  var hasMicPerm by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
    )
  }
  val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
    hasMicPerm = ok
    if (!ok) notice = "Allow Microphone in Preferences to soothe baby via voice."
  }

  val nightFilter = remember(nightVision, profile.nightVisionStyle) {
    if (!nightVision) {
      null
    } else if (profile.nightVisionStyle == "soft_bright") {
      ColorFilter.colorMatrix(
        ColorMatrix(
          floatArrayOf(
            1.75f, 0f, 0f, 0f, 22f,
            0f, 1.85f, 0f, 0f, 24f,
            0f, 0f, 1.75f, 0f, 22f,
            0f, 0f, 0f, 1f, 0f,
          ),
        ),
      )
    } else {
      ColorFilter.colorMatrix(
        ColorMatrix(
          floatArrayOf(
            0.35f, 0.55f, 0.15f, 0f, 8f,
            0.40f, 1.55f, 0.40f, 0f, 28f,
            0.25f, 0.70f, 0.45f, 0f, 14f,
            0f, 0f, 0f, 1f, 0f,
          ),
        ),
      )
    }
  }

  val rawFrame = state.latestFrame
  val displayBitmap = remember(rawFrame, rotationDeg, mirrored) {
    rawFrame?.let { transformBitmapForDisplay(it, rotationDeg, mirrored) }
  }
  val naturalRatio = remember(displayBitmap?.width, displayBitmap?.height) {
    if (displayBitmap != null && displayBitmap.height > 0) {
      (displayBitmap.width.toFloat() / displayBitmap.height.toFloat()).coerceIn(0.45f, 2.2f)
    } else {
      3f / 4f
    }
  }

  fun toggleRecord() {
    if (state.isRecording) {
      client.stopVideoRecording { item ->
        if (item != null) {
          notice = "Video saved to Gallery (${item.displayName})"
          onVideoSaved(item.displayName)
        } else {
          notice = "Recording stopped (too short or no frames)."
        }
      }
    } else {
      if (state.latestFrame == null) {
        notice = "Wait for live video frame before recording."
      } else if (!client.startVideoRecording(rotationDeg, mirrored)) {
        notice = "Could not start video recorder."
      } else {
        notice = "Recording MP4 + audio..."
      }
    }
  }

  if (isFullscreen) {
    // True Edge-to-Edge Fullscreen Camera Viewport with Floating 3 Major Controls
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color.Black),
      contentAlignment = Alignment.Center,
    ) {
      if (displayBitmap != null) {
        Image(
          bitmap = displayBitmap.asImageBitmap(),
          contentDescription = "Nursery Live Video Fullscreen",
          contentScale = ContentScale.Fit,
          colorFilter = nightFilter,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        Text("Connecting video...", color = Color(0xFF94A3B8), fontSize = 15.sp)
      }

      // Top Fullscreen Overlay: Live/Rec status + Rotate + Exit Fullscreen
      Row(
        modifier = Modifier
          .align(Alignment.TopCenter)
          .fillMaxWidth()
          .statusBarsPadding()
          .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        LiveOrRecBadge(isRecording = state.isRecording, recSec = state.recordingSec, nightVision = nightVision)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          OverlayIconPill(
            icon = Icons.AutoMirrored.Rounded.RotateRight,
            contentDescription = "Rotate Orientation",
            onClick = {
              rotationDeg = (rotationDeg + 90) % 360
              client.updateRecordingTransform(rotationDeg, mirrored)
            },
          )
          OverlayIconPill(
            icon = Icons.Rounded.FullscreenExit,
            contentDescription = "Exit Fullscreen",
            onClick = onToggleFullscreen,
          )
        }
      }

      // Floating Bottom Dock: 3 Major Control Buttons (Night View • Hold to Talk • Nightlight)
      Row(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .navigationBarsPadding()
          .padding(horizontal = 24.dp, vertical = 22.dp)
          .clip(RoundedCornerShape(32.dp))
          .background(Color(0xB80A0F1A))
          .border(1.dp, Color(0x442DD4BF), RoundedCornerShape(32.dp))
          .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(26.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        SideCircleAction(
          icon = Icons.Rounded.NightsStay,
          label = "Night",
          active = nightVision,
          activeColor = Color(0xFF2DD4BF),
          onOverlay = true,
          onClick = { nightVision = !nightVision },
        )

        PushToTalkHeroButton(
          pttActive = state.pttActive,
          hasMicPerm = hasMicPerm,
          onNeedMicPerm = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
          onStartPtt = { client.startPushToTalk() },
          onStopPtt = { client.stopPushToTalk() },
          sizeDp = 68,
          onOverlay = true,
        )

        SideCircleAction(
          icon = Icons.Rounded.Lightbulb,
          label = "Torch",
          active = state.torchOn,
          activeColor = Color(0xFFFBBF24),
          onOverlay = true,
          onClick = { client.sendControl("set_torch", !state.torchOn) },
        )
      }
    }
    return
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 16.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Adaptive Full-Size Portrait/Landscape Video Card
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(naturalRatio)
        .clip(RoundedCornerShape(26.dp))
        .background(Color(0xFF060911))
        .border(1.dp, Color(0xFF1F2A40), RoundedCornerShape(26.dp)),
      contentAlignment = Alignment.Center,
    ) {
      if (displayBitmap != null) {
        Image(
          bitmap = displayBitmap.asImageBitmap(),
          contentDescription = "Nursery Live Video",
          contentScale = ContentScale.Fit,
          colorFilter = nightFilter,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Connecting video...", color = Color(0xFF94A3B8), fontSize = 14.sp, fontWeight = FontWeight.Medium)
          Text(
            state.connectingDetail.ifEmpty { "Waking up nursery camera gently" },
            color = Color(0xFF5EEAD4),
            fontSize = 12.sp,
          )
        }
      }

      // Top-Left Live / Recording Pill
      Box(modifier = Modifier.align(Alignment.TopStart).padding(12.dp)) {
        LiveOrRecBadge(isRecording = state.isRecording, recSec = state.recordingSec, nightVision = nightVision)
      }

      // Top-Right Nursery Battery Pill
      if (state.hostBatteryPct >= 0) {
        Row(
          modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(12.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xAA0A0F1A))
            .padding(horizontal = 10.dp, vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            Icons.Rounded.BatteryChargingFull,
            contentDescription = null,
            tint = if (state.hostBatteryPct <= 20) Color(0xFFF87171) else Color(0xFF5EEAD4),
            modifier = Modifier.size(14.dp),
          )
          Text("${state.hostBatteryPct}%", color = Color(0xFFF8FAFC), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
      }

      // Bottom-Right Fullscreen Button
      Box(modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
        OverlayIconPill(
          icon = Icons.Rounded.Fullscreen,
          contentDescription = "Fullscreen Mode",
          onClick = onToggleFullscreen,
        )
      }
    }

    // Hero 3-Action Parent Dock (Night Vision • Hold to Talk • Nightlight)
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(26.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        SideCircleAction(
          icon = Icons.Rounded.NightsStay,
          label = "Night View",
          active = nightVision,
          activeColor = NidoTeal,
          onClick = { nightVision = !nightVision },
        )

        PushToTalkHeroButton(
          pttActive = state.pttActive,
          hasMicPerm = hasMicPerm,
          onNeedMicPerm = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
          onStartPtt = { client.startPushToTalk() },
          onStopPtt = { client.stopPushToTalk() },
          sizeDp = 84,
        )

        SideCircleAction(
          icon = Icons.Rounded.Lightbulb,
          label = "Nightlight",
          active = state.torchOn,
          activeColor = NidoAmber,
          onClick = { client.sendControl("set_torch", !state.torchOn) },
        )
      }
    }

    // Room Audio & Speaker Volume Card
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(22.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
              shape = CircleShape,
              color = if (state.audioMuted) NidoErrorTintAlt else NidoTealTint,
              onClick = { client.setMuted(!state.audioMuted) },
            ) {
              Icon(
                if (state.audioMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = "Mute",
                tint = if (state.audioMuted) NidoErrorText else NidoTeal,
                modifier = Modifier.padding(9.dp).size(18.dp),
              )
            }
            Column {
              Text("Nursery Sound", color = NidoInkPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
              Text(
                if (state.audioMuted) "Sound muted" else "Listening live",
                color = NidoInkSecondary,
                fontSize = 11.sp,
              )
            }
          }

          // Smooth Ambient Sound Bars
          Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            listOf(15, 32, 52, 72, 90).forEach { threshold ->
              val lit = !state.audioMuted && state.audioLevelPct >= threshold
              Box(
                modifier = Modifier
                  .width(5.dp)
                  .height((8 + threshold / 7).dp)
                  .clip(RoundedCornerShape(3.dp))
                  .background(
                    if (!lit) NidoBorderStrong
                    else if (threshold >= 72) NidoAmber
                    else NidoTeal,
                  ),
              )
            }
          }
        }

        Slider(
          value = state.audioVolume,
          onValueChange = { client.setVolume(it) },
          valueRange = 0f..1f,
          colors = SliderDefaults.colors(
            thumbColor = NidoTeal,
            activeTrackColor = NidoTeal,
            inactiveTrackColor = NidoBorderStrong,
          ),
        )
      }
    }

    // Quick Camera Tools Row (Rotate, Switch, Photo, Record Video, Lock/Sleep)
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(22.dp),
      color = NidoSurface,
      border = BorderStroke(1.dp, NidoBorder),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          QuickToolItem(
            icon = Icons.AutoMirrored.Rounded.RotateRight,
            label = "Rotate",
            onClick = {
              rotationDeg = (rotationDeg + 90) % 360
              client.updateRecordingTransform(rotationDeg, mirrored)
            },
          )
          QuickToolItem(
            icon = Icons.Rounded.Cameraswitch,
            label = if (state.cameraFacing == "back") "Front Cam" else "Back Cam",
            onClick = {
              val next = if (state.cameraFacing == "back") "front" else "back"
              client.sendControl("switch_camera", next)
            },
          )
          QuickToolItem(
            icon = Icons.Rounded.PhotoCamera,
            label = "Photo",
            onClick = {
              val curFrame = displayBitmap
              if (curFrame != null) {
                val saved = saveBitmapSnapshot(ctx, curFrame)
                if (saved != null) {
                  notice = "Photo saved to Gallery."
                  onSnapshotSaved(saved)
                } else {
                  notice = "Could not save photo."
                }
              }
            },
          )
          QuickToolItem(
            icon = if (state.isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
            label = if (state.isRecording) "Stop Rec" else "Record",
            active = state.isRecording,
            tint = if (state.isRecording) NidoRed else NidoErrorText,
            onClick = ::toggleRecord,
          )
          QuickToolItem(
            icon = Icons.Rounded.Flip,
            label = "Mirror",
            active = mirrored,
            onClick = {
              mirrored = !mirrored
              client.updateRecordingTransform(rotationDeg, mirrored)
            },
          )
          QuickToolItem(
            icon = Icons.Rounded.Lock,
            label = "End",
            tint = NidoErrorText,
            onClick = { client.lockAndDisconnect("end_session_button") },
          )
        }

        // Clean Quality Chips
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Clarity", color = NidoInkSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
          Spacer(modifier = Modifier.weight(1f))
          listOf("360p" to "Saver", "480p" to "Standard", "720p" to "HD").forEach { (q, lbl) ->
            val sel = state.quality == q
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = if (sel) NidoTealTint else NidoSurfaceAlt,
              border = BorderStroke(1.dp, if (sel) NidoTeal else NidoBorder),
              onClick = { client.sendControl("set_quality", q) },
            ) {
              Text(
                lbl,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                color = if (sel) NidoTealText else NidoInkSecondary,
                fontSize = 12.sp,
                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
              )
            }
          }
        }
        if (notice.isNotEmpty()) {
          Text(notice, color = NidoTealText, fontSize = 12.sp)
        }
      }
    }

    Spacer(modifier = Modifier.height(6.dp))
  }
}

@Composable
private fun LiveOrRecBadge(isRecording: Boolean, recSec: Int, nightVision: Boolean) {
  Row(
    modifier = Modifier
      .clip(RoundedCornerShape(20.dp))
      .background(Color(0xAA0A0F1A))
      .padding(horizontal = 10.dp, vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFEF4444)))
    if (isRecording) {
      val mm = recSec / 60
      val ss = recSec % 60
      Text("REC %02d:%02d".format(mm, ss), color = Color(0xFFFCA5A5), fontSize = 11.sp, fontWeight = FontWeight.Bold)
    } else {
      Text("LIVE", color = Color(0xFFF8FAFC), fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
    if (nightVision) {
      Text("• NIGHT", color = Color(0xFF5EEAD4), fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
  }
}

@Composable
private fun OverlayIconPill(
  icon: ImageVector,
  contentDescription: String,
  onClick: () -> Unit,
) {
  IconButton(
    onClick = onClick,
    modifier = Modifier
      .size(38.dp)
      .clip(CircleShape)
      .background(Color(0xB30A0F1A))
      .border(1.dp, Color(0x44FFFFFF), CircleShape),
  ) {
    Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(20.dp))
  }
}

@Composable
private fun PushToTalkHeroButton(
  pttActive: Boolean,
  hasMicPerm: Boolean,
  onNeedMicPerm: () -> Unit,
  onStartPtt: () -> Unit,
  onStopPtt: () -> Unit,
  sizeDp: Int,
  onOverlay: Boolean = false,
) {
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    val activeRed = if (onOverlay) Color(0xFFEF4444) else NidoRed
    val idleTeal = if (onOverlay) Color(0xFF2DD4BF) else NidoTeal
    val pttColor by animateColorAsState(
      targetValue = if (pttActive) activeRed else idleTeal,
      label = "pttColor",
    )
    Box(
      modifier = Modifier
        .size(sizeDp.dp)
        .clip(CircleShape)
        .background(pttColor.copy(alpha = 0.20f))
        .border(2.5.dp, pttColor, CircleShape)
        .pointerInput(hasMicPerm) {
          detectTapGestures(
            onPress = {
              if (!hasMicPerm) {
                onNeedMicPerm()
                return@detectTapGestures
              }
              onStartPtt()
              tryAwaitRelease()
              onStopPtt()
            },
          )
        },
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        Icons.Rounded.Mic,
        contentDescription = "Hold to Talk",
        tint = pttColor,
        modifier = Modifier.size((sizeDp * 0.42f).dp),
      )
    }
    Text(
      if (pttActive) "Talking..." else "Hold to Talk",
      color = if (pttActive) {
        if (onOverlay) Color(0xFFFCA5A5) else NidoErrorText
      } else {
        if (onOverlay) Color(0xFFF8FAFC) else NidoInkPrimary
      },
      fontSize = 11.sp,
      fontWeight = FontWeight.SemiBold,
    )
  }
}

private fun transformBitmapForDisplay(src: Bitmap, rotationDeg: Int, mirrored: Boolean): Bitmap {
  if (rotationDeg == 0 && !mirrored) return src
  val m = Matrix()
  if (rotationDeg != 0) m.postRotate(rotationDeg.toFloat())
  if (mirrored) m.postScale(-1f, 1f)
  return runCatching {
    Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, false)
  }.getOrDefault(src)
}

@Composable
private fun SideCircleAction(
  icon: ImageVector,
  label: String,
  active: Boolean,
  activeColor: Color,
  onOverlay: Boolean = false,
  onClick: () -> Unit,
) {
  val idleBg = if (onOverlay) Color(0xFF1D253B) else NidoSurfaceBtnAlt
  val idleBorder = if (onOverlay) Color(0xFF2B3654) else NidoBorderStrong
  val idleIcon = if (onOverlay) Color(0xFFCBD5E1) else NidoInkSoft
  val idleLabel = if (onOverlay) Color(0xFF94A3B8) else NidoInkSecondary
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
    modifier = Modifier.clickable(onClick = onClick),
  ) {
    Box(
      modifier = Modifier
        .size(54.dp)
        .clip(CircleShape)
        .background(if (active) activeColor.copy(alpha = 0.22f) else idleBg)
        .border(1.5.dp, if (active) activeColor else idleBorder, CircleShape),
      contentAlignment = Alignment.Center,
    ) {
      Icon(icon, contentDescription = label, tint = if (active) activeColor else idleIcon, modifier = Modifier.size(24.dp))
    }
    Text(label, color = if (active) activeColor else idleLabel, fontSize = 11.sp, fontWeight = FontWeight.Medium)
  }
}

@Composable
private fun QuickToolItem(
  icon: ImageVector,
  label: String,
  active: Boolean = false,
  tint: Color? = null,
  onClick: () -> Unit,
) {
  val baseTint = tint ?: NidoInkSoft
  val resolvedTint = if (active && tint == null) NidoTeal else baseTint
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
    modifier = Modifier
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 4.dp, vertical = 4.dp),
  ) {
    Icon(
      icon,
      contentDescription = label,
      tint = resolvedTint,
      modifier = Modifier.size(21.dp),
    )
    Text(
      label,
      color = if (active) resolvedTint else NidoInkSecondary,
      fontSize = 10.sp,
      fontWeight = FontWeight.Medium,
    )
  }
}

private fun saveBitmapSnapshot(ctx: Context, bmp: Bitmap): String? {
  return runCatching {
    val name = "Nido_${System.currentTimeMillis()}.jpg"
    val resolver = ctx.contentResolver
    val values = ContentValues().apply {
      put(MediaStore.Images.Media.DISPLAY_NAME, name)
      put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NidoMonitor")
      }
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    val os: OutputStream = resolver.openOutputStream(uri) ?: return null
    os.use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    name
  }.getOrNull()
}
