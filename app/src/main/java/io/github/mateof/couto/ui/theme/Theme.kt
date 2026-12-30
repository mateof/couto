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
)

private val CoutoTypography = Typography(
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
