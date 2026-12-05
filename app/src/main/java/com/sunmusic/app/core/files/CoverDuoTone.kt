package com.sunmusic.app.core.files

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A cover's two colours: [main] is its most common colour, [second] the most common one that clearly
 * differs from it (another hue, or white/grey against a colourful main). Colours are ARGB ints.
 * [hasSecond] is false when the cover is essentially one colour; [second] is then a lighter, shifted
 * version of the main so the two still read apart.
 */
data class CoverDuoTone(val main: Int, val second: Int, val hasSecond: Boolean)

/**
 * Picks the two most common colours from [pixels] (ARGB). Near-black pixels are ignored: a black
 * flame would be invisible. Colourful pixels are grouped into 24 hue families, pale/grey pixels into
 * one "light" family; families are ranked by how many pixels they cover.
 */
fun coverDuoTone(pixels: IntArray): CoverDuoTone? {
    val families = HUES + 1 // the last one is light neutrals
    val count = IntArray(families)
    val sumS = FloatArray(families)
    val sumV = FloatArray(families)
    val sumR = FloatArray(families); val sumG = FloatArray(families); val sumB = FloatArray(families)
    val hsv = FloatArray(3)
    for (p in pixels) {
        if ((p ushr 24) < 128) continue
        val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
        rgbToHsv(r, g, b, hsv)
        val f = when {
            hsv[2] < 0.16f -> continue
            hsv[1] < 0.2f -> if (hsv[2] >= 0.5f) HUES else continue
            else -> ((hsv[0] + 7.5f) / 15f).toInt() % HUES
        }
        count[f]++
        sumS[f] += hsv[1]; sumV[f] += hsv[2]
        sumR[f] += r; sumG[f] += g; sumB[f] += b
    }
    // A hue family's neighbours belong to the same colour (an orange cover spans two or three families)
    fun score(f: Int): Int = if (f == HUES) count[f] else
        count[f] + (count[(f + 1) % HUES] + count[(f + HUES - 1) % HUES]) / 2
    val total = count.sum()
    if (total == 0) return null

    fun colorOf(f: Int): Int {
        val n = count[f].coerceAtLeast(1).toFloat()
        if (f == HUES) {
            val r = sumR[f] / n; val g = sumG[f] / n; val b = sumB[f] / n
            return argb(r.toInt(), g.toInt(), b.toInt())
        }
        return hsvToArgb(f * 15f, (sumS[f] / n).coerceIn(0.35f, 1f), (sumV[f] / n).coerceIn(0.62f, 1f))
    }

    val main = (0 until families).filter { count[it] > 0 }.maxBy { score(it) }
    val minShare = (total * 0.03f).toInt().coerceAtLeast(1)
    val second = (0 until families)
        .filter { it != main && count[it] >= minShare && differs(main, it) }
        .maxByOrNull { count[it] }
    val mainColor = colorOf(main)
    if (second != null) return CoverDuoTone(mainColor, colorOf(second), true)
    // One-colour cover: a paler colour 40° round the wheel, so the flares still stand apart
    val fallback = if (main == HUES) hsvToArgb(32f, 0.75f, 1f) else hsvToArgb((main * 15f + 40f) % 360f, 0.35f, 1f)
    return CoverDuoTone(mainColor, fallback, false)
}

private const val HUES = 24

/** Two families differ when one is neutral and the other colourful, or their hues are 45°+ apart. */
private fun differs(a: Int, b: Int): Boolean {
    if (a == HUES || b == HUES) return true
    val d = abs(a - b) % HUES
    return min(d, HUES - d) >= 3
}

private fun argb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

internal fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
    val rf = r / 255f; val gf = g / 255f; val bf = b / 255f
    val mx = max(rf, max(gf, bf)); val mn = min(rf, min(gf, bf))
    val d = mx - mn
    var h = when {
        d == 0f -> 0f
        mx == rf -> 60f * (((gf - bf) / d) % 6f)
        mx == gf -> 60f * ((bf - rf) / d + 2f)
        else -> 60f * ((rf - gf) / d + 4f)
    }
    if (h < 0f) h += 360f
    out[0] = h
    out[1] = if (mx == 0f) 0f else d / mx
    out[2] = mx
}

internal fun hsvToArgb(h: Float, s: Float, v: Float): Int {
    val c = v * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r, g, b) = when ((h / 60f).toInt().coerceIn(0, 5)) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return argb(((r + m) * 255f + 0.5f).toInt(), ((g + m) * 255f + 0.5f).toInt(), ((b + m) * 255f + 0.5f).toInt())
}

/** Test hook: HSV of an ARGB colour. */
internal fun rgbToHsvForTest(argb: Int, out: FloatArray) = rgbToHsv((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF, out)
