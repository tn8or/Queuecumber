// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Lower than this, the bars and big artwork leave no room for what the screen is about (Material's "compact height"). */
private const val SHORT_WINDOW_DP = 480

/** Whether the app has little height: a flip phone's cover screen, a phone on its side, or half a split screen. */
@Composable
fun isShortWindow(): Boolean = LocalConfiguration.current.screenHeightDp < SHORT_WINDOW_DP

/**
 * A screen with its title bar on top. In a short window the bar is lower and
 * slides away as you scroll down, so the list gets the room.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(
    title: String,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val short = isShortWindow()
    val sliding = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Column(if (short) Modifier.nestedScroll(sliding.nestedScrollConnection) else Modifier) {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = navigationIcon,
            actions = actions,
            expandedHeight = if (short) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
            scrollBehavior = if (short) sliding else null,
        )
        content()
    }
}
