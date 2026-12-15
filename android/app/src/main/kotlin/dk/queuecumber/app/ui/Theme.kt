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

private val Light = lightColorScheme(
    primary = Cucumber,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCEBBB),
    onPrimaryContainer = Color(0xFF0D2104),
    secondaryContainer = Color(0xFFDCE7D3),
)

private val Dark = darkColorScheme(
    primary = CucumberLight,
    onPrimary = Color(0xFF0D2104),
    primaryContainer = Color(0xFF2F5F1C),
    onPrimaryContainer = Color(0xFFCCEBBB),
    secondaryContainer = Color(0xFF3B4A34),
)

@Composable
fun QueuecumberTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
