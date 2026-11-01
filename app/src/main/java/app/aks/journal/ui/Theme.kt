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

/** "Ink and Bone": paper, ink, one oxblood accent. Every text pair is >= 4.5:1. */
private val Light = lightColorScheme(
    background = Color(0xFFF4F1EA), onBackground = Color(0xFF1C1B19),
    surface = Color(0xFFF4F1EA), onSurface = Color(0xFF1C1B19),
    surfaceVariant = Color(0xFFFAF8F3), onSurfaceVariant = Color(0xFF5E5A53),
    surfaceContainer = Color(0xFFFAF8F3), surfaceContainerHigh = Color(0xFFEFEBE3),
    surfaceContainerHighest = Color(0xFFE9E4DA), surfaceContainerLow = Color(0xFFF7F4EE),
    primary = Color(0xFF1C1B19), onPrimary = Color(0xFFFAF8F3),
    secondaryContainer = Color(0xFFE9E4DA), onSecondaryContainer = Color(0xFF1C1B19),
    tertiary = Color(0xFF6E2B25), onTertiary = Color(0xFFFAF8F3),
    outline = Color(0xFF8C867C), outlineVariant = Color(0xFFE2DDD3),
    error = Color(0xFF8E2A20), onError = Color(0xFFFAF8F3),
)
private val Dark = darkColorScheme(
    background = Color(0xFF121211), onBackground = Color(0xFFECE8DF),
    surface = Color(0xFF121211), onSurface = Color(0xFFECE8DF),
    surfaceVariant = Color(0xFF1B1A18), onSurfaceVariant = Color(0xFFA39E94),
    surfaceContainer = Color(0xFF1B1A18), surfaceContainerHigh = Color(0xFF242320),
    surfaceContainerHighest = Color(0xFF2C2A27), surfaceContainerLow = Color(0xFF171615),
    primary = Color(0xFFECE8DF), onPrimary = Color(0xFF121211),
    secondaryContainer = Color(0xFF2C2A27), onSecondaryContainer = Color(0xFFECE8DF),
    tertiary = Color(0xFFC4786C), onTertiary = Color(0xFF121211),
    outline = Color(0xFF6F6A61), outlineVariant = Color(0xFF2E2C29),
    error = Color(0xFFE39A8E), onError = Color(0xFF121211),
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
fun AksTheme(content: @Composable () -> Unit) {
    val scheme: ColorScheme = if (isSystemInDarkTheme()) Dark else Light
    MaterialTheme(
        colorScheme = scheme,
        typography = AksType,
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(8.dp), large = RoundedCornerShape(12.dp)),
        content = content,
    )
}
