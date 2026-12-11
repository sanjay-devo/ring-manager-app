package com.ring.icc.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Design tokens from design.md (ChatGPT-Mobile-App-Design). */
object Tokens {
    val Primary = Color(0xFF0D0D0D)
    val OnPrimary = Color(0xFFFFFFFF)
    val Canvas = Color(0xFFFCFCFC)
    val Surface = Color(0xFFFFFFFF)
    val Secondary = Color(0xFFF3F3F3)
    val Ink = Color(0xFF0D0D0D)
    val InkSecondary = Color(0xFF5D5D5D)
    val Border = Color(0xFFE8E8E8)
    val Info = Color(0xFF0285FF)
    val Success = Color(0xFF00A240)
    val Danger = Color(0xFFE02E2A)
    val Warning = Color(0xFFE25507)
    val DarkCanvas = Color(0xFF000000)
    val DarkSurface = Color(0xFF212121)
    val DarkInk = Color(0xFFFFFFFF)
    val DarkInkSecondary = Color(0xFFCDCDCD)
    val DarkControl = Color(0xFF414141)

    val RadiusLg = 10.dp
    val RadiusXl = 12.dp
    val Radius2xl = 16.dp
    val SpaceXs = 4.dp
    val SpaceSm = 8.dp
    val SpaceMd = 12.dp
    val SpaceLg = 16.dp
    val SpaceXl = 20.dp
    val Space2xl = 24.dp
    val Space3xl = 32.dp
    val ButtonHeight = 48.dp
    val TouchTarget = 48.dp
}

/** Colors not covered by Material's scheme (border, semantic status). */
@Immutable
data class ExtraColors(
    val border: Color,
    val inkSecondary: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color,
)

val LocalExtraColors = staticCompositionLocalOf {
    ExtraColors(Tokens.Border, Tokens.InkSecondary, Tokens.Success, Tokens.Warning, Tokens.Danger, Tokens.Info)
}

private val LightColors = lightColorScheme(
    primary = Tokens.Primary,
    onPrimary = Tokens.OnPrimary,
    primaryContainer = Tokens.Secondary,
    onPrimaryContainer = Tokens.Ink,
    secondary = Tokens.Primary,
    onSecondary = Tokens.OnPrimary,
    secondaryContainer = Tokens.Secondary,
    onSecondaryContainer = Tokens.Ink,
    tertiary = Tokens.Primary,
    background = Tokens.Canvas,
    onBackground = Tokens.Ink,
    surface = Tokens.Surface,
    onSurface = Tokens.Ink,
    surfaceVariant = Tokens.Secondary,
    onSurfaceVariant = Tokens.InkSecondary,
    surfaceContainerHigh = Tokens.Surface,
    surfaceContainerHighest = Tokens.Secondary,
    surfaceContainer = Tokens.Surface,
    surfaceContainerLow = Tokens.Surface,
    outline = Tokens.Border,
    outlineVariant = Tokens.Border,
    error = Tokens.Danger,
    onError = Tokens.OnPrimary,
    inverseSurface = Tokens.DarkSurface,
    inverseOnSurface = Tokens.DarkInk,
    inversePrimary = Tokens.DarkInk,
)

private val DarkColors = darkColorScheme(
    primary = Tokens.DarkInk,
    onPrimary = Tokens.Primary,
    primaryContainer = Tokens.DarkControl,
    onPrimaryContainer = Tokens.DarkInk,
    secondary = Tokens.DarkInk,
    onSecondary = Tokens.Primary,
    secondaryContainer = Tokens.DarkControl,
    onSecondaryContainer = Tokens.DarkInk,
    tertiary = Tokens.DarkInk,
    background = Tokens.DarkCanvas,
    onBackground = Tokens.DarkInk,
    surface = Tokens.DarkSurface,
    onSurface = Tokens.DarkInk,
    surfaceVariant = Tokens.DarkControl,
    onSurfaceVariant = Tokens.DarkInkSecondary,
    surfaceContainerHigh = Tokens.DarkSurface,
    surfaceContainerHighest = Tokens.DarkControl,
    surfaceContainer = Tokens.DarkSurface,
    surfaceContainerLow = Tokens.DarkSurface,
    outline = Tokens.DarkControl,
    outlineVariant = Tokens.DarkControl,
    error = Tokens.Danger,
    onError = Tokens.OnPrimary,
    inverseSurface = Tokens.Surface,
    inverseOnSurface = Tokens.Ink,
    inversePrimary = Tokens.Primary,
)

private val System = FontFamily.SansSerif

private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = System, fontSize = 32.sp, fontWeight = FontWeight.Medium, lineHeight = 40.sp, letterSpacing = (-0.8).sp),
    headlineSmall = TextStyle(fontFamily = System, fontSize = 24.sp, fontWeight = FontWeight.Normal, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = System, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = System, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = System, fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = System, fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = System, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = System, fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = System, fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 16.sp),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(Tokens.RadiusLg),
    medium = RoundedCornerShape(Tokens.RadiusXl),
    large = RoundedCornerShape(Tokens.Radius2xl),
    extraLarge = RoundedCornerShape(Tokens.Radius2xl),
)

@Composable
fun RingManagerTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val extra = if (dark) {
        ExtraColors(Tokens.DarkControl, Tokens.DarkInkSecondary, Tokens.Success, Tokens.Warning, Tokens.Danger, Tokens.Info)
    } else {
        ExtraColors(Tokens.Border, Tokens.InkSecondary, Tokens.Success, Tokens.Warning, Tokens.Danger, Tokens.Info)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalExtraColors provides extra) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
