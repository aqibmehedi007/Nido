package com.droidhost.babymonitor.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.droidhost.babymonitor.crypto.NidoQrCrypto
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class ScannedPairingData(
  val baseUrl: String,
  val localUrl: String,
  val deviceName: String,
  val claimCode: String = "",
  val pairKeyB64Url: String = "",
  val authKeyB64: String = "",
  val encKeyB64: String = "",
  val isInstantEncrypted: Boolean = false,
)

@Composable
fun QrScannerModal(
  onDismiss: () -> Unit,
  onDecoded: (ScannedPairingData) -> Unit,
) {
  val ctx = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var hasCamPerm by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
    )
  }
  var scanError by remember { mutableStateOf("") }
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    hasCamPerm = granted
    if (!granted) scanError = "Camera permission is required to scan the pairing QR code."
  }

  LaunchedEffect(Unit) {
    if (!hasCamPerm) launcher.launch(Manifest.permission.CAMERA)
  }

  val handled = remember { AtomicBoolean(false) }
  val executor = remember { Executors.newSingleThreadExecutor() }
  DisposableEffect(Unit) {
    onDispose { executor.shutdown() }
  }

  Surface(
    modifier = Modifier.fillMaxSize(),
    color = Color(0xFF060910),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      if (hasCamPerm) {
        AndroidView(
          modifier = Modifier.fillMaxSize(),
          factory = { viewCtx ->
            val pv = PreviewView(viewCtx)
            val providerFuture = ProcessCameraProvider.getInstance(viewCtx)
            providerFuture.addListener(
              {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                  it.surfaceProvider = pv.surfaceProvider
                }
                val reader = MultiFormatReader()
                val analysis = ImageAnalysis.Builder()
                  .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                  .build()
                analysis.setAnalyzer(executor) { imageProxy ->
                  try {
                    if (handled.get()) return@setAnalyzer
                    val plane = imageProxy.planes.firstOrNull() ?: return@setAnalyzer
                    val buf = plane.buffer
                    val data = ByteArray(buf.remaining())
                    buf.get(data)
                    val w = imageProxy.width
                    val h = imageProxy.height
                    val src = PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)
                    val bmp = BinaryBitmap(HybridBinarizer(src))
                    val rawText = runCatching { reader.decodeWithState(bmp).text }.getOrNull()
                    if (!rawText.isNullOrBlank()) {
                      try {
                        val parsed = parsePairingPayload(rawText)
                        if (parsed != null && handled.compareAndSet(false, true)) {
                          ContextCompat.getMainExecutor(viewCtx).execute { onDecoded(parsed) }
                        }
                      } catch (err: IllegalArgumentException) {
                        val msg = err.message ?: "Invalid pairing QR"
                        ContextCompat.getMainExecutor(viewCtx).execute { scanError = msg }
                      }
                    }
                  } finally {
                    reader.reset()
                    imageProxy.close()
                  }
                }
                runCatching {
                  provider.unbindAll()
                  provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }.onFailure { err ->
                  scanError = err.message ?: "Unable to start camera scanner"
                }
              },
              ContextCompat.getMainExecutor(viewCtx),
            )
            pv
          },
        )
      }

      // Viewfinder Reticle Overlay
      Canvas(modifier = Modifier.fillMaxSize()) {
        val boxSize = size.minDimension * 0.64f
        val left = (size.width - boxSize) / 2f
        val top = (size.height - boxSize) / 2f
        val right = left + boxSize
        val bottom = top + boxSize
        val corner = 34.dp.toPx()
        val stroke = 4.dp.toPx()
        val accent = Color(0xFF2DD4BF)

        // Top-left
        drawLine(accent, Offset(left, top), Offset(left + corner, top), stroke)
        drawLine(accent, Offset(left, top), Offset(left, top + corner), stroke)
        // Top-right
        drawLine(accent, Offset(right - corner, top), Offset(right, top), stroke)
        drawLine(accent, Offset(right, top), Offset(right, top + corner), stroke)
        // Bottom-left
        drawLine(accent, Offset(left, bottom), Offset(left + corner, bottom), stroke)
        drawLine(accent, Offset(left, bottom - corner), Offset(left, bottom), stroke)
        // Bottom-right
        drawLine(accent, Offset(right - corner, bottom), Offset(right, bottom), stroke)
        drawLine(accent, Offset(right, bottom - corner), Offset(right, bottom), stroke)
      }

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .statusBarsPadding()
          .padding(top = 12.dp, start = 16.dp, end = 16.dp)
          .align(Alignment.TopCenter),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xCC0B1220))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
          Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = Color(0xFF2DD4BF), modifier = Modifier.size(18.dp))
          Text("Scan DroidHost Pairing QR", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xCC0B1220)),
        ) {
          Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
        }
      }

      Column(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(24.dp)
          .clip(RoundedCornerShape(18.dp))
          .background(Color(0xDD0B1220))
          .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(
          "Point at the QR inside DroidHost → Setup or Web Panel → Live Monitor.",
          color = Color(0xFFE2E8F0),
          fontSize = 12.sp,
        )
        if (!hasCamPerm) {
          Spacer(modifier = Modifier.height(10.dp))
          Button(
            onClick = { launcher.launch(Manifest.permission.CAMERA) },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14B8A6), contentColor = Color(0xFF061014)),
          ) {
            Text("Grant Camera Permission", fontWeight = FontWeight.Bold)
          }
        }
        if (scanError.isNotEmpty()) {
          Spacer(modifier = Modifier.height(8.dp))
          Text(scanError, color = Color(0xFFF87171), fontSize = 11.sp)
        }
      }
    }
  }
}

private fun parsePairingPayload(raw: String): ScannedPairingData? {
  val trimmed = raw.trim()
  if (NidoQrCrypto.isEncryptedPrefix(trimmed)) {
    val dec = NidoQrCrypto.decryptQrPayload(trimmed)
    return ScannedPairingData(
      baseUrl = dec.baseUrl,
      localUrl = dec.localUrl,
      deviceName = dec.deviceName,
      claimCode = dec.claimCode,
      pairKeyB64Url = dec.pairKeyB64Url,
      authKeyB64 = dec.authKeyB64,
      encKeyB64 = dec.encKeyB64,
      isInstantEncrypted = true,
    )
  }
  if (trimmed.startsWith("{")) {
    val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
    val base = obj.optString("baseUrl").trim()
    val local = obj.optString("localUrl").trim()
    val name = obj.optString("deviceName", "DroidHost Nursery").trim()
    if (base.isEmpty() && local.isEmpty()) return null
    return ScannedPairingData(baseUrl = base.ifEmpty { local }, localUrl = local, deviceName = name)
  }
  if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
    return ScannedPairingData(baseUrl = trimmed, localUrl = "", deviceName = "DroidHost Nursery")
  }
  return null
}
