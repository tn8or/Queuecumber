// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The iOS app's accent (sRGB 0.29, 0.56, 0.18), a cucumber green. */
private val Cucumber = Color(0xFF4A8F2E)
private val CucumberLight = Color(0xFF8BCB6C)

// The rest is neutral grey, as iOS's system backgrounds are: Material's
// defaults are tinted purple, which clashed with the green.
private val Light = lightColorScheme(
    primary = Cucumber,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCEBBB),
    onPrimaryContainer = Color(0xFF0D2104),
    inversePrimary = CucumberLight,
    secondary = Color(0xFF55624C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE7D3),
    onSecondaryContainer = Color(0xFF131F0D),
    tertiary = Color(0xFF386667),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFBBEBEC),
    onTertiaryContainer = Color(0xFF002021),
    background = Color.White,
    onBackground = Color(0xFF1A1C19),
    surface = Color.White,
    onSurface = Color(0xFF1A1C19),
    surfaceVariant = Color(0xFFE3E3E3),
    onSurfaceVariant = Color(0xFF474747),
    surfaceTint = Cucumber,
    inverseSurface = Color(0xFF2F312D),
    inverseOnSurface = Color(0xFFF1F1EE),
    outline = Color(0xFF777777),
    outlineVariant = Color(0xFFC7C7C7),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFDADADA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7F7),
    surfaceContainer = Color(0xFFF2F2F2),
    surfaceContainerHigh = Color(0xFFECECEC),
    surfaceContainerHighest = Color(0xFFE6E6E6),
)

private val Dark = darkColorScheme(
    primary = CucumberLight,
    onPrimary = Color(0xFF0D2104),
    primaryContainer = Color(0xFF2F5F1C),
    onPrimaryContainer = Color(0xFFCCEBBB),
    inversePrimary = Cucumber,
    secondary = Color(0xFFBFCBB7),
    onSecondary = Color(0xFF283421),
    secondaryContainer = Color(0xFF3B4A34),
    onSecondaryContainer = Color(0xFFDCE7D3),
    tertiary = Color(0xFFA0CFD0),
    onTertiary = Color(0xFF003738),
    tertiaryContainer = Color(0xFF1E4E4F),
    onTertiaryContainer = Color(0xFFBBEBEC),
    background = Color.Black,
    onBackground = Color(0xFFE3E3E0),
    surface = Color.Black,
    onSurface = Color(0xFFE3E3E0),
    surfaceVariant = Color(0xFF3A3A3A),
    onSurfaceVariant = Color(0xFFC6C6C6),
    surfaceTint = CucumberLight,
    inverseSurface = Color(0xFFE3E3E0),
    inverseOnSurface = Color(0xFF2F312D),
    outline = Color(0xFF919191),
    outlineVariant = Color(0xFF474747),
    surfaceBright = Color(0xFF2C2C2C),
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF121212),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF242426),
    surfaceContainerHighest = Color(0xFF2C2C2E),
)

@Composable
fun QueuecumberTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
