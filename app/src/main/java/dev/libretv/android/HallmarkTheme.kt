package dev.libretv.android

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val HallmarkControlShape = RoundedCornerShape(9.dp)
internal val HallmarkPanelShape = RoundedCornerShape(16.dp)
internal val HallmarkTheatre = Color(0xFF12150C)
internal val HallmarkTheatreText = Color(0xFFFBF8F2)
internal val HallmarkTheatreScrim = Color(0xE00A0C07)
internal val LandscapeHeaderContentGap = 18.dp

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

internal val HallmarkWordmark = TextStyle(
    fontFamily = FontFamily(Font(R.font.instrument_serif)),
    fontSize = 43.sp,
    lineHeight = 46.sp,
    letterSpacing = (-0.6f).sp,
)

@Composable
internal fun isLandscapeLayout() = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

@Composable
internal fun CompactLandscapeHeader(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
internal fun CompactHeaderAction(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Text(
        label,
        modifier = Modifier.clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelLarge,
        color = if (enabled) colors.primary else colors.onSurface.copy(alpha = .38f),
        maxLines = 1,
    )
}

@Composable
internal fun CompactHeaderTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private val interfaceLocales = LocaleList("zh-CN")

private fun TextStyle.interfaceStyle() = copy(
    fontFamily = FontFamily.SansSerif,
    localeList = interfaceLocales,
    letterSpacing = 0.sp,
)

private val hallmarkTypography = run {
    val defaults = Typography()
    Typography(
        displayLarge = defaults.displayLarge.interfaceStyle(),
        displayMedium = defaults.displayMedium.interfaceStyle(),
        displaySmall = defaults.displaySmall.interfaceStyle(),
        headlineLarge = defaults.headlineLarge.interfaceStyle().copy(fontWeight = FontWeight.Medium),
        headlineMedium = defaults.headlineMedium.interfaceStyle().copy(fontWeight = FontWeight.Medium),
        headlineSmall = defaults.headlineSmall.interfaceStyle().copy(fontWeight = FontWeight.Medium),
        titleLarge = defaults.titleLarge.interfaceStyle().copy(fontWeight = FontWeight.Medium),
        titleMedium = defaults.titleMedium.interfaceStyle(),
        titleSmall = defaults.titleSmall.interfaceStyle(),
        bodyLarge = defaults.bodyLarge.interfaceStyle(),
        bodyMedium = defaults.bodyMedium.interfaceStyle().copy(fontSize = 15.sp, lineHeight = 22.sp),
        bodySmall = defaults.bodySmall.interfaceStyle().copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = defaults.labelLarge.interfaceStyle(),
        labelMedium = defaults.labelMedium.interfaceStyle().copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelSmall = defaults.labelSmall.interfaceStyle(),
    )
}

@Composable
internal fun HallmarkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) hallmarkDark else hallmarkLight,
        typography = hallmarkTypography,
        shapes = Shapes(small = HallmarkControlShape, medium = HallmarkPanelShape, large = HallmarkPanelShape),
        content = content,
    )
}
