package com.droidhost.babymonitor.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.droidhost.babymonitor.R
import kotlinx.coroutines.launch

private data class WelcomeSlide(
  @DrawableRes val imageRes: Int,
  val badge: String,
  val title: String,
  val subtitle: String,
)

@Composable
fun WelcomeOnboardingScreen(
  onFinished: () -> Unit,
) {
  val slides = remember {
    listOf(
      WelcomeSlide(
        imageRes = R.drawable.onboard_1_welcome,
        badge = "WELCOME TO NIDO",
        title = "Peace of Mind in Every Room",
        subtitle = "Check on your little one with crystal-clear live video and soothing sound right from your pocket.",
      ),
      WelcomeSlide(
        imageRes = R.drawable.onboard_2_controls,
        badge = "SMART NURSERY CONTROLS",
        title = "Night Vision, Talk & Light",
        subtitle = "Switch on gentle Night Vision in the dark, glow the nursery flashlight, or hold Speak to calm your baby.",
      ),
      WelcomeSlide(
        imageRes = R.drawable.onboard_3_security,
        badge = "BATTERY & PRIVACY GUARD",
        title = "Private & Auto-Sleeps",
        subtitle = "Unlock with one fingerprint touch. As soon as you close Nido, the nursery camera powers down to save battery.",
      ),
      WelcomeSlide(
        imageRes = R.drawable.onboard_4_pair,
        badge = "INSTANT SETUP",
        title = "Scan Once to Connect",
        subtitle = "Point at the QR code inside DroidHost, enter your password once, and you're ready to watch anytime.",
      ),
    )
  }

  val pagerState = rememberPagerState(pageCount = { slides.size })
  val scope = rememberCoroutineScope()
  val isLast = pagerState.currentPage == slides.lastIndex

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(NidoBg)
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(horizontal = 20.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    // Clean Brand Top Bar
    Row(
      modifier = Modifier.fillMaxWidth().height(48.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
          modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0A0A0A))
            .border(1.dp, Color(0xFF23304A), RoundedCornerShape(10.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = "Nido",
            modifier = Modifier.size(32.dp),
          )
        }
        Text("Nido", color = NidoInkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
      }
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val themeCtx = LocalContext.current
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = NidoSurface,
          border = BorderStroke(1.dp, NidoBorder),
          onClick = { NidoTheme.toggle(themeCtx) },
        ) {
          Text(
            if (NidoTheme.isDark) "White" else "Dark",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            color = NidoInkSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
          )
        }
        if (!isLast) {
          TextButton(onClick = onFinished) {
            Text("Skip", color = NidoInkSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(8.dp))

    // Carousel Content
    HorizontalPager(
      state = pagerState,
      modifier = Modifier.weight(1f).fillMaxWidth(),
    ) { idx ->
      val item = slides[idx]
      Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 7f)
            .clip(RoundedCornerShape(28.dp))
            .border(1.dp, NidoBorderSoft, RoundedCornerShape(28.dp)),
        ) {
          Image(
            painter = painterResource(item.imageRes),
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
        }

        Spacer(modifier = Modifier.height(28.dp))

        Surface(
          shape = RoundedCornerShape(20.dp),
          color = NidoTealTint,
          border = BorderStroke(1.dp, NidoTealBorder),
        ) {
          Text(
            item.badge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            color = NidoTealText,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
          )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
          item.title,
          color = NidoInkPrimary,
          fontSize = 24.sp,
          fontWeight = FontWeight.Bold,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
          item.subtitle,
          color = NidoInkSecondary,
          fontSize = 14.sp,
          lineHeight = 21.sp,
          textAlign = TextAlign.Center,
          modifier = Modifier.padding(horizontal = 8.dp),
        )
      }
    }

    // Animated Dots Indicator
    Row(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(vertical = 18.dp),
    ) {
      repeat(slides.size) { idx ->
        val selected = pagerState.currentPage == idx
        val dotColor by animateColorAsState(
          targetValue = if (selected) NidoTeal else NidoDotInactive,
          label = "dotColor",
        )
        Box(
          modifier = Modifier
            .height(8.dp)
            .width(if (selected) 26.dp else 8.dp)
            .clip(CircleShape)
            .background(dotColor),
        )
      }
    }

    Button(
      onClick = {
        if (!isLast) {
          scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
        } else {
          onFinished()
        }
      },
      modifier = Modifier.fillMaxWidth().height(54.dp),
      shape = RoundedCornerShape(18.dp),
      colors = ButtonDefaults.buttonColors(containerColor = NidoTeal, contentColor = NidoOnTeal),
    ) {
      Text(
        if (isLast) "Get Started" else "Continue",
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
      )
    }

    Spacer(modifier = Modifier.height(8.dp))
  }
}

@Composable
fun PermissionsSetupScreen(
  onContinue: () -> Unit,
) {
  val ctx = LocalContext.current
  var camGranted by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
    )
  }
  var micGranted by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
    )
  }

  val permLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions(),
  ) { res ->
    camGranted = res[Manifest.permission.CAMERA] == true ||
      ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    micGranted = res[Manifest.permission.RECORD_AUDIO] == true ||
      ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    if (camGranted || micGranted) {
      onContinue()
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(NidoBg)
      .statusBarsPadding()
      .navigationBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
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
      Text("Nido Setup", color = NidoInkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }

    Spacer(modifier = Modifier.height(6.dp))

    Text(
      "Quick Permissions Check",
      color = NidoInkPrimary,
      fontSize = 24.sp,
      fontWeight = FontWeight.Bold,
    )
    Text(
      "Nido stays private and only asks for what helps you connect and comfort your baby.",
      color = NidoInkSecondary,
      fontSize = 14.sp,
      lineHeight = 20.sp,
    )

    PermissionExplainCard(
      icon = Icons.Rounded.CameraAlt,
      accentColor = NidoSky,
      title = "Camera — QR Code Pairing",
      reason = "Used only when scanning your DroidHost setup QR code. Your camera stays off while watching the nursery feed.",
      granted = camGranted,
    )

    PermissionExplainCard(
      icon = Icons.Rounded.Mic,
      accentColor = NidoTeal,
      title = "Microphone — Two-Way Talk",
      reason = "Lets you press and hold the Talk button so your baby can hear your voice through the nursery unit speaker.",
      granted = micGranted,
    )

    Spacer(modifier = Modifier.weight(1f))

    val allGranted = camGranted && micGranted
    Button(
      onClick = {
        if (allGranted) {
          onContinue()
        } else {
          permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
      },
      modifier = Modifier.fillMaxWidth().height(54.dp),
      shape = RoundedCornerShape(18.dp),
      colors = ButtonDefaults.buttonColors(containerColor = NidoTeal, contentColor = NidoOnTeal),
    ) {
      Text(
        if (allGranted) "Continue to Nido" else "Allow & Continue",
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
      )
    }

    if (!allGranted) {
      TextButton(
        onClick = onContinue,
        modifier = Modifier.align(Alignment.CenterHorizontally),
      ) {
        Text("Skip for now (grant later)", color = NidoInkSecondary, fontSize = 13.sp)
      }
    }
  }
}

@Composable
private fun PermissionExplainCard(
  icon: ImageVector,
  accentColor: Color,
  title: String,
  reason: String,
  granted: Boolean,
) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(22.dp),
    color = NidoSurface,
    border = BorderStroke(1.dp, if (granted) NidoTeal else NidoBorder),
  ) {
    Row(
      modifier = Modifier.padding(18.dp),
      horizontalArrangement = Arrangement.spacedBy(14.dp),
      verticalAlignment = Alignment.Top,
    ) {
      Box(
        modifier = Modifier
          .size(46.dp)
          .clip(RoundedCornerShape(14.dp))
          .background(accentColor.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(24.dp))
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(title, color = NidoInkPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
          if (granted) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = "Allowed", tint = NidoTeal, modifier = Modifier.size(18.dp))
          }
        }
        Text(reason, color = NidoInkSecondary, fontSize = 13.sp, lineHeight = 19.sp)
      }
    }
  }
}
