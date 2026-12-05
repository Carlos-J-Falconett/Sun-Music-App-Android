package com.sunmusic.app.ui.shelf

import kotlin.math.abs

/**
 * Pure geometry & projection model for the physical CD-rack shelf scene.
 */
class RackGeometry {
    fun clampSelection(value: Float, count: Int): Float {
        if (count <= 1) return 0f
        return value.coerceIn(0f, (count - 1).toFloat())
    }

    /**
     * Computes depth/scale transform for a spine at [itemIndex] relative to the current
     * continuous rack selection [selectedFloat].
     */
    fun spineScale(itemIndex: Int, selectedFloat: Float): Float =
        spineScaleForDistance(itemIndex - selectedFloat)

    /**
     * Computes depth/scale transform for a spine at signed pitch distance [signedDistance]
     * from the viewport center.
     */
    fun spineScaleForDistance(signedDistance: Float): Float {
        val distance = abs(signedDistance)
        return (1f - (distance * 0.012f)).coerceIn(0.90f, 1f)
    }

    companion object {
        val ALPHABET_INDEX = listOf("#") + ('A'..'Z').map { it.toString() }
    }
}
