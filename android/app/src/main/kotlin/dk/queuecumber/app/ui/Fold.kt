// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

/** Where the fold crosses the window, from its top. Many folds have no height of their own. */
data class Fold(val top: Dp, val bottom: Dp)

/** With less than this on either side of the fold, half the window is no use (the fold can be near a split screen's edge). */
private val SMALLEST_HALF = 240.dp

/**
 * The fold while the phone stands half folded like a small laptop, with one
 * half of the window above the fold and one below; otherwise null. Half folded
 * like a book, the halves are side by side, and that counts as unfolded.
 */
@Composable
fun rememberHalfFold(): Fold? {
    val activity = LocalActivity.current
    val folds = remember(activity) {
        if (activity == null) {
            emptyFlow()
        } else {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { info ->
                info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull {
                    it.state == FoldingFeature.State.HALF_OPENED && it.orientation == FoldingFeature.Orientation.HORIZONTAL
                }?.bounds
            }
        }
    }
    val bounds by folds.collectAsStateWithLifecycle(null)
    val height = LocalWindowInfo.current.containerSize.height
    return with(LocalDensity.current) {
        bounds?.let { Fold(it.top.toDp(), it.bottom.toDp()) }
            ?.takeIf { it.top >= SMALLEST_HALF && height.toDp() - it.bottom >= SMALLEST_HALF }
    }
}
