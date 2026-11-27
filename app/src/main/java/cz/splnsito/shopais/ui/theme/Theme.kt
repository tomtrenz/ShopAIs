package cz.splnsito.shopais.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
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

object Brand {
    val DarkGreen = Color(0xFF1E5B3A)
    val Green = Color(0xFF5DBB63)
    val LightGreen = Color(0xFF7ED47F)
    val Cream = Color(0xFFFBF6EA)
    val CreamDeep = Color(0xFFF2EAD6)
    val Ink = Color(0xFF1C2A22)
}

private val Light = lightColorScheme(
    primary = Brand.DarkGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBCF),
    onPrimaryContainer = Color(0xFF0B3520),
    secondary = Brand.Green,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3F3DF),
    onSecondaryContainer = Color(0xFF173B22),
    tertiary = Color(0xFFB7791F),
    background = Brand.Cream,
    onBackground = Brand.Ink,
    surface = Brand.Cream,
    onSurface = Brand.Ink,
    surfaceVariant = Brand.CreamDeep,
    onSurfaceVariant = Color(0xFF4F5B53),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFCF5),
    surfaceContainer = Color(0xFFF7F1E3),
    surfaceContainerHigh = Color(0xFFF2EBDB),
    surfaceContainerHighest = Color(0xFFECE4D2),
    outline = Color(0xFF8A938C),
    outlineVariant = Color(0xFFDCD5C4),
)

private val Dark = darkColorScheme(
    primary = Brand.LightGreen,
    onPrimary = Color(0xFF00391C),
    primaryContainer = Color(0xFF1E5B3A),
    onPrimaryContainer = Color(0xFFCDEBCF),
    secondary = Brand.Green,
    background = Color(0xFF121713),
    surface = Color(0xFF121713),
    surfaceContainer = Color(0xFF1B221D),
    surfaceContainerHigh = Color(0xFF232B25),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    )
}

private val AppShapes = Shapes(
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
)

@Composable
fun ShopAIsTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
