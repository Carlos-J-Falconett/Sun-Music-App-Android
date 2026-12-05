package com.sunmusic.app.ui.details

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.ui.shelf.PictureDisc
import com.sunmusic.app.ui.shelf.discLandingSite
import com.sunmusic.app.ui.theme.LocalAppSettings

/** Same speed as the Now Playing disc: one turn every nine seconds. */
private const val DegreesPerSecond = 40f

/**
 * The album's disc, large at the top of its page. It turns while one of the album's songs is
 * playing and stops where it is on pause. A disc pulled from the CD wallet lands here.
 */
@Composable
internal fun AlbumDiscHero(
    collection: CollectionGroup,
    artworkCache: ArtworkCache,
    seed: String,
    spinning: Boolean,
    modifier: Modifier = Modifier
) {
    val settings = LocalAppSettings.current
    val shouldSpin = spinning && settings.discSpinningEnabled && !settings.reducedMotion
    val angle = remember(collection.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(shouldSpin) {
        if (!shouldSpin) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                angle.floatValue = (angle.floatValue + (now - last) / 1_000_000_000f * DegreesPerSecond) % 360f
                last = now
            }
        }
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        val side = min(maxWidth * 0.78f, 320.dp)
        Box(
            Modifier
                .size(side)
                .discLandingSite(collection.id)
                .graphicsLayer { rotationZ = angle.floatValue }
        ) {
            PictureDisc(
                seed = seed,
                artworkKey = collection.artworkKey,
                artworkCache = artworkCache
            )
        }
    }
}
