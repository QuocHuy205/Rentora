package vn.rentora.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

private val LightScheme = lightColorScheme(
    primary = Color(0xFF285DAB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDF3FC),
    onPrimaryContainer = Color(0xFF214A88),
    inversePrimary = Color(0xFF8CB4F4),
    secondary = Color(0xFF485D79),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEF1F5),
    onSecondaryContainer = Color(0xFF354760),
    tertiary = Color(0xFF28734B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE8F4ED),
    onTertiaryContainer = Color(0xFF245D40),
    background = Color(0xFFF7F7F8),
    onBackground = Color(0xFF222222),
    surface = Color.White,
    onSurface = Color(0xFF222222),
    surfaceVariant = Color(0xFFF1F1F3),
    onSurfaceVariant = Color(0xFF717171),
    surfaceTint = Color(0xFF285DAB),
    inverseSurface = Color(0xFF29292D),
    inverseOnSurface = Color(0xFFF2F2F2),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFE9E9EB),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7F8),
    surfaceContainer = Color(0xFFF1F1F3),
    surfaceContainerHigh = Color(0xFFECECEF),
    surfaceContainerHighest = Color(0xFFE5E5E7),
    outline = Color(0xFFE5E5E7),
    outlineVariant = Color(0xFFCECED3),
    error = Color(0xFFAD4141),
    onError = Color.White,
    errorContainer = Color(0xFFFFEFEF),
    onErrorContainer = Color(0xFF8C3232),
    scrim = Color.Black,
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF8CB4F4),
    onPrimary = Color(0xFF152B4B),
    primaryContainer = Color(0xFF253C5A),
    onPrimaryContainer = Color(0xFFCEE0FD),
    inversePrimary = Color(0xFF285DAB),
    secondary = Color(0xFFB6C6DD),
    onSecondary = Color(0xFF25374F),
    secondaryContainer = Color(0xFF2A3545),
    onSecondaryContainer = Color(0xFFD2DCF1),
    tertiary = Color(0xFF8BCBA4),
    onTertiary = Color(0xFF183B28),
    tertiaryContainer = Color(0xFF24392E),
    onTertiaryContainer = Color(0xFFB5E2C6),
    background = Color(0xFF121212),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF1C1C1E),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF262628),
    onSurfaceVariant = Color(0xFFB3B3B3),
    surfaceTint = Color(0xFF8CB4F4),
    inverseSurface = Color(0xFFF2F2F2),
    inverseOnSurface = Color(0xFF29292D),
    surfaceBright = Color(0xFF313134),
    surfaceDim = Color(0xFF121212),
    surfaceContainerLowest = Color(0xFF121212),
    surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF222224),
    surfaceContainerHigh = Color(0xFF262628),
    surfaceContainerHighest = Color(0xFF303033),
    outline = Color(0xFF3C3C40),
    outlineVariant = Color(0xFF515156),
    error = Color(0xFFF29B9B),
    onError = Color(0xFF4D1F1F),
    errorContainer = Color(0xFF442A2D),
    onErrorContainer = Color(0xFFFFBDBD),
    scrim = Color.Black,
)

@Immutable
class RentoraColors internal constructor(
    val primaryPressed: Color,
    val inputOutline: Color,
    val inactive: Color,
    val disabledContainer: Color,
    val disabledContent: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
)

private val LightColors = RentoraColors(
    primaryPressed = Color(0xFF214A88),
    inputOutline = Color(0xFF858A92),
    inactive = Color(0xFFA3A3A3),
    disabledContainer = Color(0xFFF1F1F3),
    disabledContent = Color(0xFF717171),
    success = Color(0xFF28734B),
    successContainer = Color(0xFFE8F4ED),
    warning = Color(0xFF98651B),
    warningContainer = Color(0xFFFFF2DF),
)

private val DarkColors = RentoraColors(
    primaryPressed = Color(0xFFABC8F8),
    inputOutline = Color(0xFF90949B),
    inactive = Color(0xFF808083),
    disabledContainer = Color(0xFF303033),
    disabledContent = Color(0xFFB3B3B3),
    success = Color(0xFF8BCBA4),
    successContainer = Color(0xFF24392E),
    warning = Color(0xFFE7BC77),
    warningContainer = Color(0xFF3D3224),
)

private val LocalRentoraColors = staticCompositionLocalOf { LightColors }

object RentoraTheme {
    val colors: RentoraColors
        @Composable
        @ReadOnlyComposable
        get() = LocalRentoraColors.current
}

object RentoraSpacing {
    val tiny = 4.dp
    val small = 8.dp
    val medium = 12.dp
    val content = 16.dp
    val screen = 24.dp
    val page = 16.dp
    val auth = 24.dp
    val section = 24.dp
    val large = 32.dp
}

object RentoraSizes {
    val touchTarget = 48.dp
    val button = 52.dp
    val authControl = 56.dp
    val icon = 24.dp
}

object RentoraShapes {
    val control = RoundedCornerShape(12.dp)
    val card = RoundedCornerShape(12.dp)
    val image = RoundedCornerShape(16.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

    internal val material = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = control,
        medium = card,
        large = image,
        extraLarge = RoundedCornerShape(24.dp),
    )
}

object RentoraMotion {
    const val shortMillis = 120
    const val mediumMillis = 220
    const val longMillis = 320
    val easing = FastOutSlowInEasing
}

@Composable
fun RentoraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val scheme = if (darkTheme) DarkScheme else LightScheme
    val colors = if (darkTheme) DarkColors else LightColors
    val selection = TextSelectionColors(
        handleColor = scheme.primary,
        backgroundColor = scheme.primary.copy(alpha = 0.27f),
    )
    MaterialTheme(colorScheme = scheme, typography = RentoraTypography, shapes = RentoraShapes.material) {
        CompositionLocalProvider(
            LocalRentoraColors provides colors,
            LocalTextSelectionColors provides selection,
            content = content,
        )
    }
}

@OptIn(ExperimentalTextApi::class)
private fun interFont(weight: FontWeight) = Font(
    resId = R.font.inter_variable,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private val Inter = FontFamily(
    interFont(FontWeight.Normal),
    interFont(FontWeight.Medium),
    interFont(FontWeight.SemiBold),
    interFont(FontWeight.Bold),
)

private fun type(size: Int, lineHeight: Int, weight: FontWeight, tracking: Float = 0f) = TextStyle(
    fontFamily = Inter,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = weight,
    letterSpacing = tracking.em,
)

private val RentoraTypography = Typography(
    displayLarge = type(32, 40, FontWeight.Bold, -0.025f),
    displayMedium = type(30, 38, FontWeight.Bold, -0.022f),
    displaySmall = type(28, 36, FontWeight.SemiBold, -0.02f),
    headlineLarge = type(28, 36, FontWeight.SemiBold, -0.02f),
    headlineMedium = type(24, 32, FontWeight.SemiBold, -0.018f),
    headlineSmall = type(22, 30, FontWeight.SemiBold, -0.014f),
    titleLarge = type(20, 28, FontWeight.SemiBold, -0.012f),
    titleMedium = type(16, 24, FontWeight.SemiBold),
    titleSmall = type(14, 20, FontWeight.SemiBold),
    bodyLarge = type(16, 24, FontWeight.Normal),
    bodyMedium = type(14, 22, FontWeight.Normal),
    bodySmall = type(12, 18, FontWeight.Normal),
    labelLarge = type(14, 20, FontWeight.SemiBold),
    labelMedium = type(12, 16, FontWeight.Medium),
    labelSmall = type(11, 16, FontWeight.Medium),
)
