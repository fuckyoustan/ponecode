package dev.ponecode.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object PonecodeColors {
    val Paper = Color(0xFFF3EEE4)
    val Surface = Color(0xFFFBF8F1)
    val Ink = Color(0xFF1D1C19)
    val Muted = Color(0xFF5C564B)
    val Border = Color(0xFFD6CEBF)
    val Accent = Color(0xFFA63A17)
    val Error = Color(0xFF8C1D18)
}

private val PonecodeScheme = lightColorScheme(
    primary = PonecodeColors.Accent,
    onPrimary = Color.White,
    background = PonecodeColors.Paper,
    onBackground = PonecodeColors.Ink,
    surface = PonecodeColors.Surface,
    onSurface = PonecodeColors.Ink,
    surfaceVariant = PonecodeColors.Surface,
    onSurfaceVariant = PonecodeColors.Muted,
    outline = PonecodeColors.Border,
    error = PonecodeColors.Error,
    onError = Color.White,
)

private val PonecodeTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 28.sp,
        color = PonecodeColors.Ink,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 17.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 15.sp,
        lineHeight = 23.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun PonecodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PonecodeScheme,
        typography = PonecodeTypography,
        content = content,
    )
}
