package io.github.mateof.couto.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF00696B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDF0EF),
    onPrimaryContainer = Color(0xFF00696B),
    background = Color(0xFFF7FAF9),
    onBackground = Color(0xFF161D1D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF161D1D),
    onSurfaceVariant = Color(0xFF4F5B5B),
    secondaryContainer = Color(0xFFDDF0EF),
    onSecondaryContainer = Color(0xFF00494B),
    surfaceVariant = Color(0xFFE6EDEC),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE6EDEC),
    outline = Color(0xFF6B7978),
    outlineVariant = Color(0xFFD3DDDC),
    error = Color(0xFFC50220),
    onError = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7AD4D1),
    onPrimary = Color(0xFF003738),
    primaryContainer = Color(0xFF15393A),
    onPrimaryContainer = Color(0xFF7AD4D1),
    background = Color(0xFF0F1515),
    onBackground = Color(0xFFE6EDEC),
    surface = Color(0xFF1A2121),
    onSurface = Color(0xFFE6EDEC),
    onSurfaceVariant = Color(0xFFA9B6B5),
    secondaryContainer = Color(0xFF15393A),
    onSecondaryContainer = Color(0xFFBFE8E6),
    surfaceVariant = Color(0xFF2A3333),
    surfaceContainerHigh = Color(0xFF1A2121),
    surfaceContainerHighest = Color(0xFF2A3333),
    outline = Color(0xFF879594),
    outlineVariant = Color(0xFF364140),
    error = Color(0xFFFD736D),
    onError = Color(0xFF410006),
)

private val CoutoTypography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
)

private val CoutoShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
)

@Composable
fun CoutoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = CoutoTypography,
        shapes = CoutoShapes,
        content = content,
    )
}
