package com.v2ray.ang.ui.compose

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ECLIPSE design tokens (canon: ECLIPSE_VPN_Windows/DESIGN_SYSTEM.md, Windows 0.9.34).
 * Every screen in the legacy fork uses these values instead of Material defaults.
 */
object EclipseColors {
    val Bg = Color(0xFF05070D)
    val BgTop = Color(0xFF101521)
    val Surface = Color(0xFF0B111C)
    val SurfaceElevated = Color(0xFF111827)
    val SurfaceHigh = Color(0xFF172033)
    val Border = Color(0xFF252E40)
    val Gold = Color(0xFFD8B45A)
    val GoldLight = Color(0xFFF3DC9A)
    val GoldDeep = Color(0xFF9E7B37)
    val GoldGlow = Color(0x66D8B45A)
    val Ember = Color(0xFFC79A45)
    val OnGold = Color(0xFF05070D)
    val TextPrimary = Color(0xFFF7F5EF)
    val TextSecondary = Color(0xFFA9B3C5)
    val TextMuted = Color(0xFF6F7A8E)
    val Success = Color(0xFF2ED47A)
    val Danger = Color(0xFFE0705A)
    val DangerSoft = Color(0xFFE0786A)

    val BgLight = Color(0xFFF4F5F9)
    val SurfaceLight = Color(0xFFFFFFFF)
    val SurfaceElevatedLight = Color(0xFFFFFFFF)
    val BorderLight = Color(0xFFDDE2EC)
    val GoldLightTheme = Color(0xFFA9740F)
    val TextPrimaryLight = Color(0xFF12151C)
    val TextSecondaryLight = Color(0xFF5C6474)
    val TextMutedLight = Color(0xFF7A8291)
}

val EclipseTypography = Typography(
    displayLarge = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.W800, letterSpacing = (-0.4).sp),
    displayMedium = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.W800, letterSpacing = (-0.3).sp),
    displaySmall = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.W800),
    headlineLarge = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.W700),
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.W700),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.W700),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.W700),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.W700),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.W700),
    bodyLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.W500),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.W500),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.W500),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.W600),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.W600),
    labelSmall = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.W500, letterSpacing = 0.8.sp),
)

val EclipseShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

private fun lightScheme() = lightColorScheme(
    primary = EclipseColors.GoldLightTheme,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF3DC9A),
    onPrimaryContainer = EclipseColors.Bg,
    inversePrimary = Color(0xFFD8B45A),
    secondary = EclipseColors.GoldLightTheme,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3DC9A),
    onSecondaryContainer = EclipseColors.Bg,
    tertiary = Color(0xFF6B5A2E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEFE5C8),
    onTertiaryContainer = Color(0xFF201A0A),
    background = EclipseColors.BgLight,
    onBackground = EclipseColors.TextPrimaryLight,
    surface = EclipseColors.SurfaceLight,
    onSurface = EclipseColors.TextPrimaryLight,
    surfaceVariant = Color(0xFFE9EDF4),
    onSurfaceVariant = EclipseColors.TextSecondaryLight,
    surfaceTint = EclipseColors.GoldLightTheme,
    inverseSurface = Color(0xFF1B2029),
    inverseOnSurface = Color(0xFFF4F5F9),
    error = Color(0xFFB5483A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD4),
    onErrorContainer = Color(0xFF3A0E09),
    outline = Color(0xFFB9C1CF),
    outlineVariant = EclipseColors.BorderLight,
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE8EBF1),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9FAFC),
    surfaceContainer = Color(0xFFF1F3F8),
    surfaceContainerHigh = Color(0xFFEAEDF4),
    surfaceContainerHighest = Color(0xFFE3E7EF),
    primaryFixed = Color(0xFFF3DC9A),
    primaryFixedDim = Color(0xFFD8B45A),
    onPrimaryFixed = EclipseColors.Bg,
    onPrimaryFixedVariant = Color(0xFF5A4A20),
    secondaryFixed = Color(0xFFF3DC9A),
    secondaryFixedDim = Color(0xFFD8B45A),
    onSecondaryFixed = EclipseColors.Bg,
    onSecondaryFixedVariant = Color(0xFF5A4A20),
    tertiaryFixed = Color(0xFFEFE5C8),
    tertiaryFixedDim = Color(0xFFD8C58F),
    onTertiaryFixed = Color(0xFF201A0A),
    onTertiaryFixedVariant = Color(0xFF4A3E20),
)

private fun darkScheme() = darkColorScheme(
    primary = EclipseColors.Gold,
    onPrimary = EclipseColors.OnGold,
    primaryContainer = Color(0xFF2A2414),
    onPrimaryContainer = EclipseColors.GoldLight,
    inversePrimary = EclipseColors.GoldDeep,
    secondary = EclipseColors.Gold,
    onSecondary = EclipseColors.OnGold,
    secondaryContainer = Color(0xFF2A2414),
    onSecondaryContainer = EclipseColors.GoldLight,
    tertiary = EclipseColors.GoldLight,
    onTertiary = EclipseColors.OnGold,
    tertiaryContainer = Color(0xFF2A2414),
    onTertiaryContainer = EclipseColors.GoldLight,
    background = EclipseColors.Bg,
    onBackground = EclipseColors.TextPrimary,
    surface = EclipseColors.Surface,
    onSurface = EclipseColors.TextPrimary,
    surfaceVariant = EclipseColors.SurfaceElevated,
    onSurfaceVariant = EclipseColors.TextSecondary,
    surfaceTint = EclipseColors.Gold,
    inverseSurface = EclipseColors.TextPrimary,
    inverseOnSurface = EclipseColors.Bg,
    error = EclipseColors.Danger,
    onError = EclipseColors.Bg,
    errorContainer = Color(0xFF3A1C17),
    onErrorContainer = Color(0xFFFFDAD2),
    outline = Color(0xFF3A465C),
    outlineVariant = EclipseColors.Border,
    scrim = Color(0xFF000000),
    surfaceBright = EclipseColors.SurfaceHigh,
    surfaceDim = EclipseColors.Bg,
    surfaceContainerLowest = EclipseColors.Bg,
    surfaceContainerLow = EclipseColors.Surface,
    surfaceContainer = EclipseColors.Surface,
    surfaceContainerHigh = EclipseColors.SurfaceElevated,
    surfaceContainerHighest = EclipseColors.SurfaceHigh,
    primaryFixed = EclipseColors.GoldLight,
    primaryFixedDim = EclipseColors.Gold,
    onPrimaryFixed = EclipseColors.Bg,
    onPrimaryFixedVariant = Color(0xFF5A4A20),
    secondaryFixed = EclipseColors.GoldLight,
    secondaryFixedDim = EclipseColors.Gold,
    onSecondaryFixed = EclipseColors.Bg,
    onSecondaryFixedVariant = Color(0xFF5A4A20),
    tertiaryFixed = EclipseColors.GoldLight,
    tertiaryFixedDim = EclipseColors.Gold,
    onTertiaryFixed = EclipseColors.Bg,
    onTertiaryFixedVariant = Color(0xFF5A4A20),
)

private val LightColor = lightScheme()
private val DarkColor = darkScheme()

// Semantic colors used by the list / toast code paths.
val colorPing = EclipseColors.Success
val colorPingRed = EclipseColors.Danger
val colorConfigType = EclipseColors.Gold
val colorFabActive = EclipseColors.Gold
val colorFabInactiveLight = EclipseColors.TextMutedLight
val colorFabInactiveDark = EclipseColors.TextMuted
val dividerColorLight = EclipseColors.BorderLight
val dividerColorDark = EclipseColors.Border

val toastNormalBgLight = Color(0xE6111827)
val toastNormalBgDark = Color(0xE6111827)
val toastSuccessBg = Color(0xE61F8F55)
val toastErrorBg = Color(0xE6B24A3A)
val toastInfoBg = Color(0xE69E7B37)
val toastIconCircleBg = Color(0x33FFFFFF)
val toastTextColor = Color.White

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    // ECLIPSE: настраиваемый масштаб шрифта — не зависит от системных
    // настроек телефона, отдельная настройка внутри приложения.
    private const val PREF_FONT_SCALE = "eclipse_font_scale"
    private val _fontScale = MutableStateFlow(
        MmkvManager.decodeSettingsString(PREF_FONT_SCALE, "1.0")?.toFloatOrNull() ?: 1.0f
    )
    val fontScale: StateFlow<Float> = _fontScale.asStateFlow()

    fun setFontScale(scale: Float) {
        MmkvManager.encodeSettings(PREF_FONT_SCALE, scale.toString())
        _fontScale.value = scale
    }

    fun refresh() {
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
        _fontScale.value =
            MmkvManager.decodeSettingsString(PREF_FONT_SCALE, "1.0")?.toFloatOrNull() ?: 1.0f
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2" -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    content: @Composable () -> Unit
) {
    val fontScale by ThemeManager.fontScale.collectAsState()
    // Brand palette is mandatory: Material You dynamic colors are intentionally not applied.
    val colorScheme = if (darkTheme) DarkColor else LightColor
    val snackbarController = rememberAppSnackbarController()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalAppSnackbar provides snackbarController,
        // ECLIPSE: настраиваемый масштаб шрифта — density (плотность
        // пикселей) не трогаем, переопределяем только fontScale.
        LocalDensity provides androidx.compose.ui.unit.Density(
            density = LocalDensity.current.density,
            fontScale = fontScale,
        ),
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = EclipseTypography,
            shapes = EclipseShapes,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AppSnackbarBridge(controller = snackbarController)
                content()
                AppSnackbarHost(hostState = snackbarController.hostState)
            }
        }
    }
}
