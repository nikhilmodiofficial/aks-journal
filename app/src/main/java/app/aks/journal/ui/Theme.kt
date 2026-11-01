package app.aks.journal.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aks.journal.R

/**
 * "Bidri": named after the Bidar craft of silver inlaid in blackened metal. Aks means
 * reflection, so the palette is metal and mirror: green-tinted black, zinc paper, and
 * silver (dark) or deep patina (light) as the single accent. No cream, no red record button.
 * Every text pair is checked to be >= 4.5:1 by scripts/check.py.
 */
private val Light = lightColorScheme(
    background = Color(0xFFEEF0ED), onBackground = Color(0xFF161A18),
    surface = Color(0xFFEEF0ED), onSurface = Color(0xFF161A18),
    surfaceVariant = Color(0xFFF6F7F5), onSurfaceVariant = Color(0xFF565E59),
    surfaceContainer = Color(0xFFF6F7F5), surfaceContainerHigh = Color(0xFFE6E9E5),
    surfaceContainerHighest = Color(0xFFDEE2DD), surfaceContainerLow = Color(0xFFF2F4F1),
    primary = Color(0xFF161A18), onPrimary = Color(0xFFF6F7F5),
    secondaryContainer = Color(0xFFDEE2DD), onSecondaryContainer = Color(0xFF161A18),
    tertiary = Color(0xFF34443D), onTertiary = Color(0xFFF6F7F5),
    outline = Color(0xFF858C87), outlineVariant = Color(0xFFD6DBD6),
    error = Color(0xFF8C2F27), onError = Color(0xFFF6F7F5),
)
private val Dark = darkColorScheme(
    background = Color(0xFF121514), onBackground = Color(0xFFE6E8E4),
    surface = Color(0xFF121514), onSurface = Color(0xFFE6E8E4),
    surfaceVariant = Color(0xFF1A1E1C), onSurfaceVariant = Color(0xFF9CA39E),
    surfaceContainer = Color(0xFF1A1E1C), surfaceContainerHigh = Color(0xFF222725),
    surfaceContainerHighest = Color(0xFF2A302D), surfaceContainerLow = Color(0xFF161917),
    primary = Color(0xFFE6E8E4), onPrimary = Color(0xFF121514),
    secondaryContainer = Color(0xFF2A302D), onSecondaryContainer = Color(0xFFE6E8E4),
    tertiary = Color(0xFFC5CCC7), onTertiary = Color(0xFF121514),
    outline = Color(0xFF59605C), outlineVariant = Color(0xFF2C322F),
    error = Color(0xFFE59A8F), onError = Color(0xFF121514),
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun news(weight: Int, opsz: Float) = Font(
    R.font.newsreader, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", opsz)),
)
private val Display = FontFamily(news(400, 48f))
private val Heading = FontFamily(news(500, 24f))
private val Reading = FontFamily(news(400, 16f), news(600, 16f))

/** IBM Plex Sans (OFL) for every interface label, so nothing falls back to stock Roboto. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun plex(weight: Int) = Font(R.font.plex_sans, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
private val Sans = FontFamily(plex(400), plex(500), plex(600))

private val AksType = Typography().run {
    fun TextStyle.ui(track: Float = 0f) = copy(fontFamily = Sans, letterSpacing = track.sp)
    copy(
        titleSmall = titleSmall.ui(), bodySmall = bodySmall.ui(0.1f),
        labelLarge = labelLarge.copy(fontFamily = Sans, fontWeight = FontWeight(500), letterSpacing = 0.1.sp),
        labelMedium = labelMedium.copy(fontFamily = Sans, fontWeight = FontWeight(400), letterSpacing = 0.2.sp),
        labelSmall = labelSmall.copy(fontFamily = Sans, fontWeight = FontWeight(500), letterSpacing = 0.6.sp),
        displaySmall = TextStyle(fontFamily = Display, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp),
        headlineMedium = TextStyle(fontFamily = Display, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.3).sp),
        headlineSmall = TextStyle(fontFamily = Heading, fontSize = 24.sp, lineHeight = 30.sp),
        titleLarge = TextStyle(fontFamily = Heading, fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = TextStyle(fontFamily = Heading, fontSize = 18.sp, lineHeight = 24.sp),
        bodyLarge = TextStyle(fontFamily = Reading, fontSize = 18.sp, lineHeight = 29.sp),
        bodyMedium = bodyMedium.copy(fontFamily = Sans, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
    )
}

@Composable
fun AksTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme: ColorScheme = if (dark) Dark else Light
    MaterialTheme(
        colorScheme = scheme,
        typography = AksType,
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(8.dp), large = RoundedCornerShape(12.dp)),
        content = content,
    )
}
