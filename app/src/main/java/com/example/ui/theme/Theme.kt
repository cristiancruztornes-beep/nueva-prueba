package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val XProtoAmoledColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = NeonCyanDeep,
    primaryContainer = NeonCyanContainer,
    onPrimaryContainer = NeonCyanOnContainer,
    secondary = IceBlue,
    onSecondary = IceBlueDeep,
    secondaryContainer = IceBlueContainer,
    onSecondaryContainer = IceBlueOnContainer,
    tertiary = LaserAmber,
    onTertiary = LaserAmberDeep,
    tertiaryContainer = LaserAmberContainer,
    onTertiaryContainer = LaserAmberOnContainer,
    error = CoralRed,
    onError = CoralRedDeep,
    errorContainer = CoralRedContainer,
    onErrorContainer = CoralRedOnContainer,
    background = AmoledBlack,
    onBackground = AmoledTextPrimary,
    surface = AmoledBlack,
    onSurface = AmoledTextPrimary,
    surfaceVariant = AmoledSurfaceHigh,
    onSurfaceVariant = AmoledTextSecondary,
    surfaceContainerLowest = AmoledAbyss,
    surfaceContainerLow = AmoledCarbon,
    surfaceContainer = AmoledSurface,
    surfaceContainerHigh = AmoledSurfaceHigh,
    surfaceContainerHighest = AmoledSurfaceHighest,
    outline = AmoledOutline,
    outlineVariant = AmoledOutlineVariant,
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
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun XProtoTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) XProtoAmoledColorScheme else XProtoLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = XProtoShapes,
        content = content,
    )
}
