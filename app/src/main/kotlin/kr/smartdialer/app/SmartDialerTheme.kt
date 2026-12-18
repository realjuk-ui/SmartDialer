package kr.smartdialer.app

import androidx.compose.material3.*
import androidx.compose.runtime.*
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat

@Composable fun SmartDialerTheme(darkBackground: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    var dark by remember(prefs) { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
    SideEffect {
        activity?.let { host ->
            WindowCompat.getInsetsController(host.window, host.window.decorView).apply {
                isAppearanceLightStatusBars = !(dark || darkBackground)
                isAppearanceLightNavigationBars = !(dark || darkBackground)
            }
        }
    }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if(key == "dark_mode") dark = prefs.getBoolean("dark_mode", false) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val textSizes = rememberAppTextSizes()
    val fonts = rememberAppFonts()
    val base = Typography()
    fun face(style: androidx.compose.ui.text.TextStyle) = style.copy(fontFamily = fonts.family(style.fontWeight ?: androidx.compose.ui.text.font.FontWeight.Normal))
    val typography = Typography(displayLarge=face(base.displayLarge),displayMedium=face(base.displayMedium),displaySmall=face(base.displaySmall),headlineLarge=face(base.headlineLarge),headlineMedium=face(base.headlineMedium),headlineSmall=face(base.headlineSmall),titleLarge=face(base.titleLarge),titleMedium=face(base.titleMedium),titleSmall=face(base.titleSmall),bodyLarge=face(base.bodyLarge),bodyMedium=face(base.bodyMedium),bodySmall=face(base.bodySmall),labelLarge=face(base.labelLarge),labelMedium=face(base.labelMedium),labelSmall=face(base.labelSmall))
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFF68C58B), onPrimary = Color(0xFF12361F), primaryContainer = Color(0xFF293F30),
        background = Color(0xFF202823), surface = Color(0xFF202823), surfaceContainerLow = Color(0xFF2A352E),
        surfaceContainerHigh = Color(0xFF2A352E), onSurface = Color(0xFFE6EEE7), onSurfaceVariant = Color(0xFFBAC7BF), outline = Color(0xFF8A9B8E), outlineVariant = Color(0xFF354038)
    ) else lightColorScheme(
        primary = Color(0xFF18864C), onPrimary = Color.White, primaryContainer = Color(0xFFE9F5ED),
        background = Color.White, surface = Color.White, surfaceContainerLow = Color(0xFFF4F6F4),
        surfaceContainerHigh = Color(0xFFF4F6F4), onSurface = Color(0xFF202923), onSurfaceVariant = Color(0xFF56645B), outline = Color(0xFF939E96), outlineVariant = Color(0xFFE7EBE7)
    )
    CompositionLocalProvider(LocalAppTextSizes provides textSizes, LocalAppFonts provides fonts) {
        MaterialTheme(colorScheme = colors, typography = typography, shapes = Shapes(small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(30.dp)), content = content)
    }
}
