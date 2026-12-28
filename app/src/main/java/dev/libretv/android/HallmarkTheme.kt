package dev.libretv.android

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val HallmarkControlShape = RoundedCornerShape(9.dp)
internal val HallmarkPanelShape = RoundedCornerShape(16.dp)
internal val HallmarkTheatre = Color(0xFF12150C)
internal val HallmarkTheatreText = Color(0xFFFBF8F2)
internal val HallmarkTheatreScrim = Color(0xE00A0C07)

private val lightPaper = Color(0xFFFBF8F2)
private val lightWell = Color(0xFFF4F0E4)
private val lightPanel = Color(0xFFF6F4E4)
private val lightHighlight = Color(0xFFE4E7CE)
private val lightInk = Color(0xFF1D2417)
private val lightMuted = Color(0xFF4A5041)
private val lightLine = Color(0xFFCECBB9)
private val lightOutline = Color(0xFF848975)
private val lightMoss = Color(0xFF3F5925)
private val lightMossInk = Color(0xFFFEFCF6)
private val lightError = Color(0xFF9A2B19)

private val darkPaper = Color(0xFF1A1C12)
private val darkWell = Color(0xFF27281A)
private val darkPanel = Color(0xFF202716)
private val darkHighlight = Color(0xFF303D23)
private val darkInk = Color(0xFFF0EFE3)
private val darkMuted = Color(0xFFC0BFAD)
private val darkLine = Color(0xFF474A3A)
private val darkOutline = Color(0xFF858972)
private val darkMoss = Color(0xFFAFC989)
private val darkMossInk = Color(0xFF192311)
private val darkError = Color(0xFFFB9989)

private val hallmarkLight = lightColorScheme(
    primary = lightMoss, onPrimary = lightMossInk, primaryContainer = lightHighlight, onPrimaryContainer = lightInk,
    secondary = lightMoss, onSecondary = lightMossInk, secondaryContainer = lightHighlight, onSecondaryContainer = lightInk,
    tertiary = lightMoss, onTertiary = lightMossInk, tertiaryContainer = lightPanel, onTertiaryContainer = lightInk,
    background = lightPaper, onBackground = lightInk, surface = lightPaper, onSurface = lightInk,
    surfaceVariant = lightWell, onSurfaceVariant = lightMuted, surfaceTint = lightMoss,
    surfaceContainerLowest = lightPaper, surfaceContainerLow = lightWell, surfaceContainer = lightPanel,
    surfaceContainerHigh = lightWell, surfaceContainerHighest = lightHighlight, surfaceBright = lightPaper, surfaceDim = lightWell,
    outline = lightOutline, outlineVariant = lightLine, error = lightError,
    inverseSurface = darkPaper, inverseOnSurface = darkInk, inversePrimary = darkMoss,
)

private val hallmarkDark = darkColorScheme(
    primary = darkMoss, onPrimary = darkMossInk, primaryContainer = darkHighlight, onPrimaryContainer = darkInk,
    secondary = darkMoss, onSecondary = darkMossInk, secondaryContainer = darkHighlight, onSecondaryContainer = darkInk,
    tertiary = darkMoss, onTertiary = darkMossInk, tertiaryContainer = darkPanel, onTertiaryContainer = darkInk,
    background = darkPaper, onBackground = darkInk, surface = darkPaper, onSurface = darkInk,
    surfaceVariant = darkWell, onSurfaceVariant = darkMuted, surfaceTint = darkMoss,
    surfaceContainerLowest = darkPaper, surfaceContainerLow = darkWell, surfaceContainer = darkPanel,
    surfaceContainerHigh = darkWell, surfaceContainerHighest = darkHighlight, surfaceBright = darkWell, surfaceDim = darkPaper,
    outline = darkOutline, outlineVariant = darkLine, error = darkError,
    inverseSurface = lightPaper, inverseOnSurface = lightInk, inversePrimary = lightMoss,
)

@OptIn(ExperimentalTextApi::class)
private val hallmarkBody = FontFamily(
    Font(R.font.source_sans_3, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.source_sans_3, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.source_sans_3, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.source_sans_3, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

@RequiresApi(Build.VERSION_CODES.Q)
private fun androidReadingFont(context: Context): FontFamily {
    val font = android.graphics.fonts.Font.Builder(context.resources, R.font.instrument_serif).build()
    val family = android.graphics.fonts.FontFamily.Builder(font).build()
    // Android supplies locale-appropriate CJK glyphs for titles outside Instrument Serif's repertoire.
    // Use a sans-serif CJK fallback so Chinese glyphs do not suddenly become
    // visibly heavier than the Latin Instrument Serif title on phones.
    return FontFamily(Typeface.CustomFallbackBuilder(family).setSystemFallback("sans-serif").build())
}

private fun readingStyle(family: FontFamily, size: Int, lineHeight: Int, tracking: Float = 0f) =
    TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = lineHeight.sp, letterSpacing = tracking.sp)

private fun hallmarkTypography(reading: FontFamily): Typography {
    val defaults = Typography()
    return Typography(
        displayLarge = readingStyle(reading, 57, 64),
        displayMedium = readingStyle(reading, 45, 51),
        displaySmall = readingStyle(reading, 43, 46, -1.9f),
        headlineLarge = readingStyle(reading, 33, 40, -1f),
        headlineMedium = readingStyle(reading, 29, 36),
        headlineSmall = readingStyle(reading, 28, 35),
        titleLarge = readingStyle(reading, 22, 29),
        // Keep every non-display style on the same bundled family. Material 3
        // otherwise mixes platform fallback glyphs and synthetic bold on small
        // screens, which makes adjacent Chinese labels look inconsistent.
        titleMedium = defaults.titleMedium.copy(fontFamily = hallmarkBody, letterSpacing = 0.sp),
        titleSmall = defaults.titleSmall.copy(fontFamily = hallmarkBody, letterSpacing = 0.sp),
        bodyLarge = defaults.bodyLarge.copy(fontFamily = hallmarkBody, letterSpacing = 0.sp),
        bodyMedium = defaults.bodyMedium.copy(fontFamily = hallmarkBody, letterSpacing = 0.sp),
        bodySmall = defaults.bodySmall.copy(fontFamily = hallmarkBody, letterSpacing = 0.sp),
        labelLarge = defaults.labelLarge.copy(fontFamily = hallmarkBody, letterSpacing = 0.sp),
        labelMedium = defaults.labelMedium.copy(fontFamily = hallmarkBody, letterSpacing = 0.sp),
        labelSmall = defaults.labelSmall.copy(fontFamily = hallmarkBody, letterSpacing = 0.sp),
    )
}

@Composable
internal fun HallmarkTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val typography = remember(context) {
        val reading = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            androidReadingFont(context)
        } else {
            FontFamily(Font(R.font.instrument_serif))
        }
        hallmarkTypography(reading)
    }
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) hallmarkDark else hallmarkLight,
        typography = typography,
        shapes = Shapes(small = HallmarkControlShape, medium = HallmarkPanelShape, large = HallmarkPanelShape),
        content = content,
    )
}
