package com.droidhost.babymonitor.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

object NidoTheme {
  private const val PREFS = "nido_ui_prefs"
  private const val KEY_DARK = "dark_theme"

  var isDark by mutableStateOf(true)
    private set

  fun init(ctx: Context) {
    val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    isDark = sp.getBoolean(KEY_DARK, true)
  }

  fun setDark(ctx: Context, dark: Boolean) {
    isDark = dark
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DARK, dark).apply()
  }

  fun toggle(ctx: Context) = setDark(ctx, !isDark)
}

internal val NidoBg get() = if (NidoTheme.isDark) Color(0xFF0D111C) else Color(0xFFF8FAFC)
internal val NidoNavBg get() = if (NidoTheme.isDark) Color(0xFF111726) else Color(0xFFFFFFFF)
internal val NidoSurface get() = if (NidoTheme.isDark) Color(0xFF141B2D) else Color(0xFFFFFFFF)
internal val NidoSurfaceAlt get() = if (NidoTheme.isDark) Color(0xFF0E1422) else Color(0xFFF1F5F9)
internal val NidoSurfaceElevated get() = if (NidoTheme.isDark) Color(0xFF1A2236) else Color(0xFFF1F5F9)
internal val NidoSurfaceBtnAlt get() = if (NidoTheme.isDark) Color(0xFF1D253B) else Color(0xFFE2E8F0)
internal val NidoBorder get() = if (NidoTheme.isDark) Color(0xFF212C45) else Color(0xFFE2E8F0)
internal val NidoBorderStrong get() = if (NidoTheme.isDark) Color(0xFF25324C) else Color(0xFFCBD5E1)
internal val NidoBorderSoft get() = if (NidoTheme.isDark) Color(0xFF1E293B) else Color(0xFFE2E8F0)
internal val NidoInkPrimary get() = if (NidoTheme.isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)
internal val NidoInkSoft get() = if (NidoTheme.isDark) Color(0xFFCBD5E1) else Color(0xFF334155)
internal val NidoInkSecondary get() = if (NidoTheme.isDark) Color(0xFF94A3B8) else Color(0xFF475569)
internal val NidoInkMuted get() = Color(0xFF64748B)
internal val NidoTeal get() = if (NidoTheme.isDark) Color(0xFF2DD4BF) else Color(0xFF0D9488)
internal val NidoTealText get() = if (NidoTheme.isDark) Color(0xFF5EEAD4) else Color(0xFF0F766E)
internal val NidoOnTeal get() = if (NidoTheme.isDark) Color(0xFF061316) else Color(0xFFFFFFFF)
internal val NidoTealTint get() = if (NidoTheme.isDark) Color(0xFF122B29) else Color(0xFFCCFBF1)
internal val NidoTealBorder get() = if (NidoTheme.isDark) Color(0xFF1E4E4A) else Color(0xFF5EEAD4)
internal val NidoAmber get() = if (NidoTheme.isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
internal val NidoSky get() = if (NidoTheme.isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
internal val NidoErrorBg get() = if (NidoTheme.isDark) Color(0xFF2B1618) else Color(0xFFFEF2F2)
internal val NidoErrorTintAlt get() = if (NidoTheme.isDark) Color(0xFF3F1D23) else Color(0xFFFEE2E2)
internal val NidoErrorBorder get() = if (NidoTheme.isDark) Color(0xFF7F1D1D) else Color(0xFFFECACA)
internal val NidoErrorText get() = if (NidoTheme.isDark) Color(0xFFFCA5A5) else Color(0xFFDC2626)
internal val NidoRed get() = if (NidoTheme.isDark) Color(0xFFEF4444) else Color(0xFFDC2626)
internal val NidoDotInactive get() = if (NidoTheme.isDark) Color(0xFF28354D) else Color(0xFFCBD5E1)
