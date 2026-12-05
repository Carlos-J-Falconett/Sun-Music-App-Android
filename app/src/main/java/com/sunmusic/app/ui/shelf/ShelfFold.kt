package com.sunmusic.app.ui.shelf

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.map

/**
 * Where the device's fold crosses a shelf, in the shelf's own coordinates.
 * [vertical] is a crease running top to bottom (book posture / the Z Fold's inner screen held upright).
 */
internal data class ShelfFold(
    val vertical: Boolean,
    val position: Dp
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** The window's folding feature, or null on devices without one (and in previews). */
@Composable
private fun rememberFoldingFeature(): FoldingFeature? {
    val activity = LocalContext.current.findActivity() ?: return null
    val features = remember(activity) {
        WindowInfoTracker.getOrCreate(activity)
            .windowLayoutInfo(activity)
            .map { info -> info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() }
    }
    val feature by features.collectAsStateWithLifecycle(initialValue = null)
    return feature
}

/** Tracks a shelf's window position so the fold can be expressed relative to it. */
internal class ShelfFoldTracker {
    var origin by mutableStateOf<Offset?>(null)
    val modifier: Modifier = Modifier.onGloballyPositioned { origin = it.positionInWindow() }
}

/**
 * Returns the fold relative to the shelf that applies [ShelfFoldTracker.modifier], or null when the
 * window has no fold or it falls outside the shelf (e.g. the outer cover screen).
 */
@Composable
internal fun rememberShelfFold(tracker: ShelfFoldTracker, width: Dp, height: Dp): ShelfFold? {
    val feature = rememberFoldingFeature() ?: return null
    val origin = tracker.origin ?: return null
    val density = LocalDensity.current
    val vertical = feature.orientation == FoldingFeature.Orientation.VERTICAL
    val position = with(density) {
        if (vertical) (feature.bounds.exactCenterX() - origin.x).toDp() else (feature.bounds.exactCenterY() - origin.y).toDp()
    }
    val extent = if (vertical) width else height
    if (position <= Dp(0f) || position >= extent) return null
    return ShelfFold(
        vertical = vertical,
        position = position
    )
}
