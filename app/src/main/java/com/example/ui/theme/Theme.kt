package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val StageColorScheme = darkColorScheme(
    primary = StageGoldenAmber,
    onPrimary = Color.Black,
    secondary = StageGoldenAmber,
    background = StageBackground,
    surface = StageDarkGreySurface,
    onBackground = StageLightGreyText,
    onSurface = StageLightGreyText,
    outline = StageSubduedBorder
)

private val NaturalColorScheme = lightColorScheme(
    primary = NaturalEarthyPrimary,
    onPrimary = Color.White,
    secondary = NaturalEarthyPrimary,
    background = NaturalBackground,
    surface = NaturalWoodSurface,
    onBackground = NaturalInkCharcoal,
    onSurface = NaturalInkCharcoal,
    outline = NaturalWarmBorder
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // Tied to the user's preferred theme setting
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) StageColorScheme else NaturalColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
