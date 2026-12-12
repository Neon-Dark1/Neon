package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioColorScheme = darkColorScheme(
    primary = StudioMint,
    onPrimary = StudioBackground,
    primaryContainer = StudioMintDim,
    onPrimaryContainer = StudioMint,
    secondary = StudioHdrYellow,
    onSecondary = StudioBackground,
    secondaryContainer = StudioCardElevated,
    onSecondaryContainer = StudioHdrYellow,
    tertiary = StudioTitleRed,
    onTertiary = StudioTextPrimary,
    background = StudioBackground,
    onBackground = StudioTextPrimary,
    surface = StudioCard,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioCardElevated,
    onSurfaceVariant = StudioTextSecondary,
    outline = StudioBorder,
    outlineVariant = StudioBorder,
    error = StudioErrorRed,
    onError = StudioBackground,
    errorContainer = StudioErrorSurface,
    onErrorContainer = StudioErrorRed
)

val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun RyzenDvStudioTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = StudioColorScheme,
        typography = StudioTypography,
        shapes = StudioShapes,
        content = content
    )
}
