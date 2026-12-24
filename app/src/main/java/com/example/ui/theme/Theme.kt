package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val XProtoDarkColorScheme = darkColorScheme(
    primary = SignalMint,
    onPrimary = SignalMintDark,
    primaryContainer = SignalMintContainer,
    onPrimaryContainer = SignalMintOnContainer,
    secondary = DiagnosticSky,
    onSecondary = DiagnosticSkyDark,
    secondaryContainer = DiagnosticSkyContainer,
    onSecondaryContainer = DiagnosticSkyOnContainer,
    tertiary = AmberWarn,
    onTertiary = AmberWarnDark,
    tertiaryContainer = AmberWarnContainer,
    onTertiaryContainer = AmberWarnOnContainer,
    error = SignalRed,
    onError = SignalRedDark,
    errorContainer = SignalRedContainer,
    onErrorContainer = SignalRedOnContainer,
    background = ObsidianBg,
    onBackground = SlateTextPrimary,
    surface = SlateSurface,
    onSurface = SlateTextPrimary,
    surfaceVariant = SlateSurfaceContainerHigh,
    onSurfaceVariant = SlateTextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = SlateSurfaceContainerLow,
    surfaceContainer = SlateSurfaceContainer,
    surfaceContainerHigh = SlateSurfaceContainerHigh,
    surfaceContainerHighest = SlateSurfaceContainerHighest,
    outline = SlateOutline,
    outlineVariant = SlateOutlineVariant,
)

private val XProtoLightColorScheme = lightColorScheme(
    primary = TealPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = TealContainerLight,
    onPrimaryContainer = TealOnContainerLight,
    secondary = BlueSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = BlueContainerLight,
    onSecondaryContainer = BlueOnContainerLight,
    tertiary = AmberTertiaryLight,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = AmberOnContainerLight,
    error = LabErrorLight,
    onError = Color.White,
    errorContainer = LabErrorContainerLight,
    onErrorContainer = LabOnErrorContainerLight,
    background = LabBg,
    onBackground = LabTextPrimary,
    surface = LabSurface,
    onSurface = LabTextPrimary,
    surfaceVariant = LabSurfaceContainerHigh,
    onSurfaceVariant = LabTextSecondary,
    surfaceContainerLowest = LabSurface,
    surfaceContainerLow = LabSurfaceContainerLow,
    surfaceContainer = LabSurfaceContainer,
    surfaceContainerHigh = LabSurfaceContainerHigh,
    surfaceContainerHighest = LabSurfaceContainerHighest,
    outline = LabOutline,
    outlineVariant = LabOutlineVariant,
)

val XProtoShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun XProtoTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) XProtoDarkColorScheme else XProtoLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = XProtoShapes,
        content = content,
    )
}
