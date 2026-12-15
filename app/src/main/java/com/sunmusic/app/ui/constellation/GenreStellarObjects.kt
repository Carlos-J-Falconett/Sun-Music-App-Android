package com.sunmusic.app.ui.constellation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class GenreStellarObject {
    ASTEROID,          // Rock family
    METEORS,           // Metal family
    SUPERNOVA,         // Pop family
    PULSAR,            // Electronic family
    BLACK_HOLE,        // Hip-Hop / Rap family
    NEBULA,            // Ambient / Chill / Shoegaze family
    SPIRAL_GALAXY,     // Classical / Soundtrack family
    COMET,             // Indie / Alternative family
    CRESCENT_MOON,     // R&B / Soul / Blues family
    BINARY_STARS,      // Jazz family
    SOLAR_FLARE,       // Latin / Reggae / Afrobeats family
    CONSTELLATION,     // Folk / Country / Acoustic family
    QUASAR,            // Punk / Experimental / Industrial family
    RINGED_ICE_WORLD,  // Disco / Funk / Vaporwave family
    GLOBULAR_CLUSTER   // World / Traditional / Holiday family
}

/**
 * Visual variant within a parent [GenreStellarObject]:
 * - [BASE] is used for the general/root genre (e.g., "Rock", "Metal", "Pop", "Jazz").
 * - [VARIANT_A], [VARIANT_B], [VARIANT_C] give subgenres distinct morphology, lighting,
 *   or secondary features while staying unmistakably part of the same celestial family.
 */
internal enum class SubgenreVariant {
    BASE,
    VARIANT_A,
    VARIANT_B,
    VARIANT_C
}

internal data class GenreVisualSpec(
    val obj: GenreStellarObject,
    val variant: SubgenreVariant
)

/**
 * Resolves a genre title into its parent [GenreStellarObject] plus a [SubgenreVariant].
 * General genres get [SubgenreVariant.BASE]; subgenres keep their parent's stellar object
 * while receiving a distinct thematic (or deterministic) visual variation.
 */
internal fun resolveGenreVisualSpec(title: String, seed: Int): GenreVisualSpec {
    val g = title.trim().lowercase()
    val fallbackVariant = when (abs(seed) % 3) {
        0 -> SubgenreVariant.VARIANT_A
        1 -> SubgenreVariant.VARIANT_B
        else -> SubgenreVariant.VARIANT_C
    }

    // 1. METAL family -> METEORS
    // Checked before Rock so "Heavy Metal", "Metalcore", "Nu Metal", "Thrash" stay Meteors.
    if ("metal" in g || "thrash" in g || "doom" in g || "djent" in g || "grind" in g ||
        "sludge" in g || g == "hardcore" || "deathcore" in g
    ) {
        val variant = when {
            g == "metal" -> SubgenreVariant.BASE
            "black" in g || "doom" in g || "sludge" in g || "industrial" in g || "goth" in g ->
                SubgenreVariant.VARIANT_A // Void dark-plasma bolide
            "thrash" in g || "death" in g || "grind" in g || "metalcore" in g || "hardcore" in g ->
                SubgenreVariant.VARIANT_B // Dense 5-meteor crimson swarm
            "power" in g || "symphonic" in g || "prog" in g || "heavy" in g || "nu" in g || "djent" in g ->
                SubgenreVariant.VARIANT_C // Airburst fragmenting / golden-sapphire meteor arc
            else -> fallbackVariant
        }
        return GenreVisualSpec(GenreStellarObject.METEORS, variant)
    }

    // 2. PUNK / EXPERIMENTAL / INDUSTRIAL family -> QUASAR
    // Checked before Rock & Pop so "Pop Punk", "Post-Hardcore", "Punk Rock" stay Quasars.
    if ("punk" in g || "post-hardcore" in g || "noise" in g || "experimental" in g ||
        "avant" in g || "industrial" in g || "goth" in g || "darkwave" in g
    ) {
        val variant = when {
            g == "punk" -> SubgenreVariant.BASE
            "pop" in g || "skate" in g || "hardcore" in g || "rock" in g ->
                SubgenreVariant.VARIANT_A // High-energy crackle-flare quasar
            "post" in g || "goth" in g || "darkwave" in g || "industrial" in g ->
                SubgenreVariant.VARIANT_B // Counter-rotating vortex quasar
            else -> SubgenreVariant.VARIANT_C // Prism multi-ring experimental quasar
        }
        return GenreVisualSpec(GenreStellarObject.QUASAR, variant)
    }

    // 3. ROCK family -> ASTEROID
    // Captures "Rock", "Hard Rock", "Indie Rock", "Classic Rock", "Psychedelic Rock", "J-Rock", "Grunge", etc.
    if ("rock" in g || "grunge" in g || "stoner" in g || "garage" in g || "surf" in g || "britpop" in g) {
        val variant = when {
            g == "rock" -> SubgenreVariant.BASE
            "hard" in g || "stoner" in g || "grunge" in g || "garage" in g || "latin" in g || "southern" in g ->
                SubgenreVariant.VARIANT_A // Volcanic lava-fissured asteroid
            "psychedel" in g || "prog" in g || "math" in g || "art" in g || "glam" in g || "space" in g ->
                SubgenreVariant.VARIANT_B // Crystalline mineral-vein asteroid
            "indie" in g || "alt" in g || "folk" in g || "classic" in g || "soft" in g ||
                "post" in g || "surf" in g || "britpop" in g || "j-rock" in g ->
                SubgenreVariant.VARIANT_C // Binary asteroid pair with dust trail
            else -> fallbackVariant
        }
        return GenreVisualSpec(GenreStellarObject.ASTEROID, variant)
    }

    // 4. HIP-HOP / RAP family -> BLACK HOLE
    if ("hip hop" in g || "hip-hop" in g || "hiphop" in g || "rap" in g || "trap" in g ||
        "drill" in g || "grime" in g || "phonk" in g || "boom bap" in g
    ) {
        val variant = when {
            g == "hip-hop" || g == "hip hop" || g == "hiphop" || g == "rap" -> SubgenreVariant.BASE
            "trap" in g || "drill" in g || "phonk" in g || "grime" in g ->
                SubgenreVariant.VARIANT_A // Relativistic twin-jet black hole
            "boom bap" in g || "lo-fi" in g || "lofi" in g || "cloud" in g || "jazz" in g || "conscious" in g ->
                SubgenreVariant.VARIANT_B // Pronounced Einstein gravitational lensing double-halo
            else -> SubgenreVariant.VARIANT_C // Wide segmented accretion rings
        }
        return GenreVisualSpec(GenreStellarObject.BLACK_HOLE, variant)
    }

    // 5. JAZZ family -> BINARY STARS
    if ("jazz" in g || "swing" in g || "bebop" in g || "bossa" in g || "lounge" in g || "big band" in g) {
        val variant = when {
            g == "jazz" -> SubgenreVariant.BASE
            "fusion" in g || "bebop" in g || "free" in g || "acid" in g || "big band" in g ->
                SubgenreVariant.VARIANT_A // Trinary 3-star orbital system
            "smooth" in g || "cool" in g || "bossa" in g || "lounge" in g || "swing" in g ->
                SubgenreVariant.VARIANT_B // Figure-8 rose-gold & pearl twin stars
            else -> SubgenreVariant.VARIANT_C
        }
        return GenreVisualSpec(GenreStellarObject.BINARY_STARS, variant)
    }

    // 6. R&B / SOUL / BLUES family -> CRESCENT MOON
    if ("r&b" in g || "rnb" in g || "soul" in g || "blues" in g || "gospel" in g || "motown" in g) {
        val variant = when {
            g == "r&b" || g == "rnb" || g == "soul" -> SubgenreVariant.BASE
            "blues" in g || "alt" in g ->
                SubgenreVariant.VARIANT_A // Cool silver-sapphire slender blue moon + moonbow halo
            "neo" in g || "motown" in g || "gospel" in g || "funk" in g ->
                SubgenreVariant.VARIANT_B // Warm copper-gold harvest gibbous moon
            else -> SubgenreVariant.VARIANT_C
        }
        return GenreVisualSpec(GenreStellarObject.CRESCENT_MOON, variant)
    }

    // 7. DISCO / FUNK / VAPORWAVE family -> RINGED ICE WORLD
    if ("disco" in g || "funk" in g || "boogie" in g || "vaporwave" in g || "city pop" in g || "retro" in g) {
        val variant = when {
            g == "disco" || g == "funk" -> SubgenreVariant.BASE
            "vapor" in g || "city" in g || "synth" in g ->
                SubgenreVariant.VARIANT_A // Split-tilt dual iridescent neon rings
            "nu" in g || "italo" in g || "boogie" in g || "retro" in g ->
                SubgenreVariant.VARIANT_B // Multi-glint diamond ring ice world
            else -> SubgenreVariant.VARIANT_C
        }
        return GenreVisualSpec(GenreStellarObject.RINGED_ICE_WORLD, variant)
    }

    // 8. POP family -> SUPERNOVA
    // Subgenres like "Indie Pop", "Synth-Pop", "Dream Pop", "K-Pop", "J-Pop", "Latin Pop" stay Supernovas!
    if ("pop" in g) {
        val variant = when {
            g == "pop" -> SubgenreVariant.BASE
            "synth" in g || "electro" in g || "hyper" in g || "dance" in g ->
                SubgenreVariant.VARIANT_A // Electric multi-ring neon supernova
            "indie" in g || "dream" in g || "art" in g || "chamber" in g || "bedroom" in g ->
                SubgenreVariant.VARIANT_B // Soft pastel pearl-halo nova
            "k-pop" in g || "kpop" in g || "j-pop" in g || "jpop" in g || "c-pop" in g ||
                "mandopop" in g || "cantopop" in g || "latin" in g ->
                SubgenreVariant.VARIANT_C // Sparkle-cluster satellite supernova
            else -> fallbackVariant
        }
        return GenreVisualSpec(GenreStellarObject.SUPERNOVA, variant)
    }

    // 9. ELECTRONIC family -> PULSAR
    if ("electronic" in g || "edm" in g || "house" in g || "techno" in g || "trance" in g ||
        "dubstep" in g || "dnb" in g || "drum and bass" in g || "drum & bass" in g ||
        "synthwave" in g || "idm" in g || "electro" in g || "breakbeat" in g ||
        "club" in g || "ukg" in g || "garage" in g || "dance" in g
    ) {
        val variant = when {
            g == "electronic" -> SubgenreVariant.BASE
            "house" in g || "techno" in g || "club" in g || "dance" in g || "minimal" in g ->
                SubgenreVariant.VARIANT_A // Concentric equatorial pulse-ring pulsar
            "dubstep" in g || "dnb" in g || "drum" in g || "break" in g || "electro" in g ->
                SubgenreVariant.VARIANT_B // Wide-cone hyper-beam pulsar
            "synthwave" in g || "trance" in g || "idm" in g || "edm" in g ->
                SubgenreVariant.VARIANT_C // Dual-tone magenta/gold & cyan horizon pulsar
            else -> fallbackVariant
        }
        return GenreVisualSpec(GenreStellarObject.PULSAR, variant)
    }

    // 10. AMBIENT / LO-FI / SHOEGAZE family -> NEBULA
    if ("ambient" in g || "chill" in g || "lo-fi" in g || "lofi" in g || "downtempo" in g ||
        "shoegaze" in g || "dream" in g || "drone" in g || "new age" in g ||
        "trip-hop" in g || "trip hop" in g || "ethereal" in g || "meditat" in g || "sleep" in g
    ) {
        val variant = when {
            g == "ambient" -> SubgenreVariant.BASE
            "lo-fi" in g || "lofi" in g || "chill" in g || "downtempo" in g || "trip" in g || "sleep" in g ->
                SubgenreVariant.VARIANT_A // Planetary ring / Helix-style luminous shell nebula
            "dark" in g || "drone" in g || "shoegaze" in g || "dream" in g || "ethereal" in g ->
                SubgenreVariant.VARIANT_B // Backlit cosmic dust-pillar nebula
            else -> SubgenreVariant.VARIANT_C
        }
        return GenreVisualSpec(GenreStellarObject.NEBULA, variant)
    }

    // 11. CLASSICAL / SOUNDTRACK family -> SPIRAL GALAXY
    if ("classical" in g || "orchestr" in g || "symphon" in g || "baroque" in g || "opera" in g ||
        "chamber" in g || "piano" in g || "instrumental" in g || "soundtrack" in g || "score" in g ||
        "film" in g || "cinematic" in g || "anime" in g || "video game" in g || "ost" in g
    ) {
        val variant = when {
            g == "classical" -> SubgenreVariant.BASE
            "baroque" in g || "opera" in g || "symphon" in g || "orchestr" in g || "romantic" in g ->
                SubgenreVariant.VARIANT_A // Barred grand spiral galaxy
            "piano" in g || "chamber" in g || "instrumental" in g || "modern" in g ->
                SubgenreVariant.VARIANT_B // Face-on 3-arm whirlpool galaxy
            "soundtrack" in g || "score" in g || "film" in g || "cinematic" in g || "anime" in g ||
                "video game" in g || "ost" in g ->
                SubgenreVariant.VARIANT_C // Edge-on Sombrero galaxy with crisp dark dust lane
            else -> fallbackVariant
        }
        return GenreVisualSpec(GenreStellarObject.SPIRAL_GALAXY, variant)
    }

    // 12. FOLK / COUNTRY / ACOUSTIC family -> CONSTELLATION
    if ("folk" in g || "acoustic" in g || "country" in g || "bluegrass" in g || "americana" in g ||
        "singer-songwriter" in g || "singer songwriter" in g || "celtic" in g || "ballad" in g
    ) {
        val variant = when {
            g == "folk" -> SubgenreVariant.BASE
            "country" in g || "americana" in g || "bluegrass" in g ->
                SubgenreVariant.VARIANT_A // Horizon constellation crossed by a golden shooting star
            "acoustic" in g || "singer" in g || "celtic" in g || "indie" in g || "ballad" in g ->
                SubgenreVariant.VARIANT_B // Corona Borealis curved crown constellation
            else -> SubgenreVariant.VARIANT_C
        }
        return GenreVisualSpec(GenreStellarObject.CONSTELLATION, variant)
    }

    // 13. LATIN / REGGAE / AFROBEATS family -> SOLAR FLARE
    if ("latin" in g || "reggaeton" in g || "salsa" in g || "bachata" in g || "cumbia" in g ||
        "merengue" in g || "samba" in g || "tropical" in g || "afro" in g || "reggae" in g ||
        "ska" in g || "dub" in g || "dancehall" in g || "flamenco" in g || "urbano" in g ||
        "corrido" in g || "norteñ" in g || "banda" in g || "regional" in g || "mariachi" in g
    ) {
        val variant = when {
            g == "latin" -> SubgenreVariant.BASE
            "reggaeton" in g || "urbano" in g || "salsa" in g || "bachata" in g || "dancehall" in g ->
                SubgenreVariant.VARIANT_A // High-energy spiky coronal flare sun
            "reggae" in g || "dub" in g || "ska" in g || "afro" in g || "samba" in g || "cumbia" in g || "tropical" in g ->
                SubgenreVariant.VARIANT_B // Sun with harmonic emerald-gold aurora corona rings
            "flamenco" in g || "corrido" in g || "regional" in g || "mariachi" in g || "banda" in g || "indie" in g ->
                SubgenreVariant.VARIANT_C // Deep copper-crimson giant star
            else -> fallbackVariant
        }
        return GenreVisualSpec(GenreStellarObject.SOLAR_FLARE, variant)
    }

    // 14. INDIE / ALTERNATIVE family -> COMET
    if ("indie" in g || "alternative" in g || "emo" in g || "bedroom" in g) {
        val variant = when {
            g == "indie" -> SubgenreVariant.BASE
            "alternative" in g || "emo" in g ->
                SubgenreVariant.VARIANT_A // Twin parallel companion comets
            else ->
                SubgenreVariant.VARIANT_B // Sweeping warm golden-rose broad-tail comet
        }
        return GenreVisualSpec(GenreStellarObject.COMET, variant)
    }

    // 15. WORLD / TRADITIONAL / HOLIDAY family -> GLOBULAR CLUSTER
    if ("world" in g || "traditional" in g || "bollywood" in g || "enka" in g || "chanson" in g ||
        "tango" in g || "holiday" in g || "christmas" in g || "spoken" in g || "kids" in g
    ) {
        val variant = when {
            g == "world" -> SubgenreVariant.BASE
            "holiday" in g || "christmas" in g || "bollywood" in g || "tango" in g ->
                SubgenreVariant.VARIANT_A // Jewel Box cluster with ruby/sapphire/gold giant stars
            else -> SubgenreVariant.VARIANT_B // Haloed rich starlight mist cluster
        }
        return GenreVisualSpec(GenreStellarObject.GLOBULAR_CLUSTER, variant)
    }

    // Custom/unmatched genre: spread across the 15 stellar objects & variants deterministically
    val entries = GenreStellarObject.entries
    val obj = entries[abs(seed) % entries.size]
    val variant = SubgenreVariant.entries[(abs(seed ushr 5)) % SubgenreVariant.entries.size]
    return GenreVisualSpec(obj, variant)
}

internal fun resolveGenreStellarObject(title: String, seed: Int): GenreStellarObject =
    resolveGenreVisualSpec(title, seed).obj

@Composable
internal fun GenreStellarVisual(
    item: PlanetItem,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    isHero: Boolean,
    modifier: Modifier = Modifier
) {
    val spec = remember(item.title, item.seed) { resolveGenreVisualSpec(item.title, item.seed) }
    when (spec.obj) {
        GenreStellarObject.ASTEROID -> AsteroidVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.METEORS -> MeteorsVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.SUPERNOVA -> SupernovaVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.PULSAR -> PulsarVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.BLACK_HOLE -> BlackHoleVisual(item, palette, size, spin, modifier, spec.variant)
        GenreStellarObject.NEBULA -> NebulaGenreVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.SPIRAL_GALAXY -> SpiralGalaxyVisual(item, spec.variant, palette, size, spin, isHero, modifier)
        GenreStellarObject.COMET -> CometVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.CRESCENT_MOON -> CrescentMoonVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.BINARY_STARS -> BinaryStarsVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.SOLAR_FLARE -> SolarFlareVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.CONSTELLATION -> ConstellationGenreVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.QUASAR -> QuasarVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.RINGED_ICE_WORLD -> RingedIceWorldVisual(item, spec.variant, palette, size, spin, modifier)
        GenreStellarObject.GLOBULAR_CLUSTER -> GlobularClusterVisual(item, spec.variant, palette, size, spin, isHero, modifier)
    }
}

// =================================================================================================
// 1. ASTEROID (Rock family)
//    BASE      -> Classic cratered slate/silicate asteroid + debris pebbles
//    VARIANT_A -> Volcanic basalt asteroid cracked with glowing magma fissures
//    VARIANT_B -> Crystalline asteroid with glowing mineral crystal shards/veins
//    VARIANT_C -> Binary asteroid pair (primary + companion moonlet) + dust arc
// =================================================================================================

private data class AsteroidCrater(val x: Float, val y: Float, val rx: Float, val ry: Float, val rot: Float)
private data class AsteroidPebble(val x: Float, val y: Float, val r: Float)
private data class AsteroidGeometry(val outline: List<Offset>, val craters: List<AsteroidCrater>, val pebbles: List<AsteroidPebble>)

@Composable
private fun AsteroidVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val geom = remember(item.id, variant) {
        val rnd = Random(item.seed.toLong() xor 0xA57E201L)
        val verts = if (variant == SubgenreVariant.VARIANT_B) 10 else 12
        val scale = if (variant == SubgenreVariant.VARIANT_C) 0.78f else 1f
        val aspectX = (0.90f + rnd.nextFloat() * 0.22f) * scale
        val aspectY = (0.72f + rnd.nextFloat() * 0.20f) * scale
        val outline = List(verts) { i ->
            val a = i * (2f * PI.toFloat() / verts) + (rnd.nextFloat() - 0.5f) * 0.16f
            val rad = 0.62f + rnd.nextFloat() * 0.28f
            Offset(cos(a) * rad * aspectX, sin(a) * rad * aspectY)
        }
        val craters = List(6) { i ->
            val ang = rnd.nextFloat() * 2f * PI.toFloat()
            val d = (if (i == 0) 0.12f else 0.18f + rnd.nextFloat() * 0.34f)
            val cr = if (i == 0) 0.16f else 0.06f + rnd.nextFloat() * 0.09f
            AsteroidCrater(cos(ang) * d * aspectX, sin(ang) * d * aspectY, cr * scale, cr * scale * (0.68f + rnd.nextFloat() * 0.25f), rnd.nextFloat() * 180f)
        }
        val pebbles = List(5) { i ->
            val ang = i * (2f * PI.toFloat() / 5f) + rnd.nextFloat() * 0.8f
            val d = 0.86f + rnd.nextFloat() * 0.20f
            AsteroidPebble(cos(ang) * d, sin(ang) * d, 0.025f + rnd.nextFloat() * 0.032f)
        }
        AsteroidGeometry(outline, craters, pebbles)
    }

    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f
        val thin = (r * 0.02f).coerceAtLeast(1f)
        val bodyCenter = if (variant == SubgenreVariant.VARIANT_C) Offset(c.x - r * 0.18f, c.y + r * 0.10f) else c

        val mineralTint = when (variant) {
            SubgenreVariant.VARIANT_A -> Color(0xFF7B645C)
            SubgenreVariant.VARIANT_B -> lerp(Color(0xFF8C8AA0), palette[0], 0.35f)
            SubgenreVariant.VARIANT_C -> lerp(Color(0xFFA8B4C2), palette[0], 0.25f)
            SubgenreVariant.BASE -> lerp(Color(0xFF9C9690), palette[0], 0.20f)
        }
        val rockMid = when (variant) {
            SubgenreVariant.VARIANT_A -> Color(0xFF392E2B)
            SubgenreVariant.VARIANT_B -> Color(0xFF424052)
            else -> lerp(Color(0xFF56524F), palette[0], 0.15f)
        }
        val rockDark = Color(0xFF16151A)

        // Ambient glow
        val haloCol = if (variant == SubgenreVariant.VARIANT_A) Color(0xFFFF6A2B) else mineralTint
        drawCircle(
            Brush.radialGradient(listOf(haloCol.copy(alpha = if (variant == SubgenreVariant.VARIANT_A) 0.24f else 0.16f), Color.Transparent), center = c, radius = r * 1.12f),
            radius = r * 1.12f,
            center = c
        )

        val tumble = spin() * 360f * 0.35f

        // VARIANT_C: subtle orbital dust ring + tumbling companion moonlet asteroid
        if (variant == SubgenreVariant.VARIANT_C) {
            rotate(-22f, pivot = c) {
                drawOval(
                    Color.White.copy(alpha = 0.18f),
                    topLeft = Offset(c.x - r * 0.92f, c.y - r * 0.32f),
                    size = Size(r * 1.84f, r * 0.64f),
                    style = Stroke(width = thin * 0.9f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.08f, r * 0.09f)))
                )
            }
            val orbitAng = spin() * 2f * PI.toFloat() - 0.65f
            val moonCenter = Offset(c.x + cos(orbitAng) * r * 0.62f, c.y + sin(orbitAng) * r * 0.42f - r * 0.18f)
            val mr = r * 0.22f
            val moonPath = Path().apply {
                for (i in 0 until 7) {
                    val a = i * (2f * PI.toFloat() / 7f) + tumble * 0.02f
                    val rad = mr * (0.76f + 0.24f * (i % 2))
                    val px = moonCenter.x + cos(a) * rad
                    val py = moonCenter.y + sin(a) * rad
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            drawPath(
                moonPath,
                Brush.radialGradient(
                    listOf(mineralTint, rockMid, rockDark),
                    center = Offset(moonCenter.x - mr * 0.3f, moonCenter.y - mr * 0.3f),
                    radius = mr * 1.4f
                )
            )
            drawPath(moonPath, Color.White.copy(alpha = 0.36f), style = Stroke(width = thin * 0.8f))
        }

        rotate(tumble, pivot = bodyCenter) {
            // Orbiting pebbles for BASE & VARIANT_A
            if (variant == SubgenreVariant.BASE || variant == SubgenreVariant.VARIANT_A) {
                geom.pebbles.forEach { p ->
                    val po = Offset(bodyCenter.x + p.x * r, bodyCenter.y + p.y * r)
                    drawCircle(rockMid, p.r * r, po)
                    drawCircle(Color.White.copy(alpha = 0.38f), p.r * r * 0.45f, Offset(po.x - p.r * r * 0.25f, po.y - p.r * r * 0.25f))
                }
            }

            // VARIANT_B: glowing crystalline mineral shards jutting from the asteroid silhouette
            if (variant == SubgenreVariant.VARIANT_B) {
                val crystalCol = lerp(palette[0], Color.White, 0.25f)
                val crystalAlt = lerp(palette[1 % palette.size], Color.White, 0.35f)
                for (k in 0 until 3) {
                    val v = geom.outline[(k * 3) % geom.outline.size]
                    val base = Offset(bodyCenter.x + v.x * r * 0.72f, bodyCenter.y + v.y * r * 0.72f)
                    val tip = Offset(bodyCenter.x + v.x * r * 1.24f, bodyCenter.y + v.y * r * 1.24f)
                    val perp = Offset(-v.y, v.x) * (r * 0.12f)
                    val shard = Path().apply {
                        moveTo(base.x + perp.x, base.y + perp.y)
                        lineTo(tip.x, tip.y)
                        lineTo(base.x - perp.x, base.y - perp.y)
                        close()
                    }
                    val col = if (k % 2 == 0) crystalCol else crystalAlt
                    drawPath(shard, Brush.linearGradient(listOf(col.copy(alpha = 0.92f), Color.White.copy(alpha = 0.85f)), base, tip))
                    drawPath(shard, Color.White.copy(alpha = 0.75f), style = Stroke(width = thin * 0.8f))
                }
            }

            // Main craggy polygon body
            val body = Path().apply {
                val p0 = Offset(bodyCenter.x + geom.outline[0].x * r, bodyCenter.y + geom.outline[0].y * r)
                moveTo(p0.x, p0.y)
                for (i in 1 until geom.outline.size) {
                    lineTo(bodyCenter.x + geom.outline[i].x * r, bodyCenter.y + geom.outline[i].y * r)
                }
                close()
            }

            clipPath(body) {
                drawPath(
                    body,
                    Brush.radialGradient(
                        0f to mineralTint,
                        0.48f to rockMid,
                        0.88f to rockDark,
                        1f to Color(0xFF0A0A0D),
                        center = Offset(bodyCenter.x - r * 0.35f, bodyCenter.y - r * 0.35f),
                        radius = r * 1.45f
                    )
                )
                geom.craters.forEach { cr ->
                    val cc = Offset(bodyCenter.x + cr.x * r, bodyCenter.y + cr.y * r)
                    val crx = cr.rx * r
                    val cry = cr.ry * r
                    rotate(cr.rot, pivot = cc) {
                        drawOval(Color.Black.copy(alpha = 0.52f), Offset(cc.x - crx, cc.y - cry), Size(crx * 2f, cry * 2f))
                        drawOval(
                            mineralTint.copy(alpha = 0.38f),
                            Offset(cc.x - crx * 0.85f + thin, cc.y - cry * 0.85f + thin),
                            Size(crx * 1.7f, cry * 1.7f),
                            style = Stroke(width = thin)
                        )
                    }
                }
                // VARIANT_A: glowing molten lava fissures branching across the rock
                if (variant == SubgenreVariant.VARIANT_A) {
                    val crack = Path().apply {
                        moveTo(bodyCenter.x - r * 0.45f, bodyCenter.y - r * 0.12f)
                        lineTo(bodyCenter.x - r * 0.10f, bodyCenter.y + r * 0.04f)
                        lineTo(bodyCenter.x + r * 0.22f, bodyCenter.y - r * 0.14f)
                        lineTo(bodyCenter.x + r * 0.48f, bodyCenter.y + r * 0.08f)
                        moveTo(bodyCenter.x - r * 0.10f, bodyCenter.y + r * 0.04f)
                        lineTo(bodyCenter.x + r * 0.06f, bodyCenter.y + r * 0.38f)
                    }
                    drawPath(crack, Color(0xFFFF4D1A).copy(alpha = 0.55f), style = Stroke(width = r * 0.075f, cap = StrokeCap.Round))
                    drawPath(crack, Color(0xFFFFD080).copy(alpha = 0.92f), style = Stroke(width = thin * 1.2f, cap = StrokeCap.Round))
                }
                // VARIANT_B: glowing mineral crystal veins inside the rock
                if (variant == SubgenreVariant.VARIANT_B) {
                    val vein = Path().apply {
                        moveTo(bodyCenter.x - r * 0.35f, bodyCenter.y + r * 0.28f)
                        lineTo(bodyCenter.x + r * 0.04f, bodyCenter.y - r * 0.04f)
                        lineTo(bodyCenter.x + r * 0.36f, bodyCenter.y - r * 0.26f)
                    }
                    drawPath(vein, palette[0].copy(alpha = 0.55f), style = Stroke(width = r * 0.06f, cap = StrokeCap.Round))
                    drawPath(vein, Color.White.copy(alpha = 0.8f), style = Stroke(width = thin, cap = StrokeCap.Round))
                }
                // Crisp sunlit upper-left ridge glow
                drawCircle(
                    Brush.radialGradient(
                        0f to Color.White.copy(alpha = 0.26f),
                        0.6f to Color.Transparent,
                        center = Offset(bodyCenter.x - r * 0.42f, bodyCenter.y - r * 0.42f),
                        radius = r * 0.9f
                    ),
                    radius = r,
                    center = bodyCenter
                )
            }
            drawPath(body, Color.White.copy(alpha = 0.34f), style = Stroke(width = thin * 0.9f))
        }
    }
}

// =================================================================================================
// 2. METEORS (Metal family)
//    BASE      -> Classic 3-meteor fiery orange/gold diagonal shower
//    VARIANT_A -> Void bolide: massive dark-cored meteor with cold violet/ice plasma corona
//    VARIANT_B -> Crimson swarm: steep 5-meteor high-velocity barrage
//    VARIANT_C -> Airburst fragmenting meteor splitting into 3 golden-sapphire trails
// =================================================================================================

private data class MeteorSpec(val headX: Float, val headY: Float, val tailLen: Float, val width: Float, val phase: Float)

@Composable
private fun MeteorsVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val meteors = remember(item.id, variant) {
        val rnd = Random(item.seed.toLong() xor 0x3E7E02L)
        val baseList = when (variant) {
            SubgenreVariant.BASE -> listOf(
                MeteorSpec(-0.26f, 0.26f, 1.05f, 0.135f, 0.0f),
                MeteorSpec(-0.56f, -0.10f, 0.72f, 0.072f, 0.33f),
                MeteorSpec(0.14f, 0.56f, 0.62f, 0.064f, 0.67f)
            )
            SubgenreVariant.VARIANT_A -> listOf(
                // Massive lone void bolide + one trailing shard
                MeteorSpec(-0.22f, 0.24f, 1.18f, 0.185f, 0.0f),
                MeteorSpec(0.22f, 0.42f, 0.60f, 0.058f, 0.5f)
            )
            SubgenreVariant.VARIANT_B -> listOf(
                // 5-meteor dense crimson barrage
                MeteorSpec(-0.34f, 0.38f, 1.06f, 0.115f, 0.0f),
                MeteorSpec(-0.58f, 0.02f, 0.88f, 0.078f, 0.2f),
                MeteorSpec(-0.08f, 0.54f, 0.84f, 0.082f, 0.4f),
                MeteorSpec(-0.42f, -0.34f, 0.68f, 0.056f, 0.6f),
                MeteorSpec(0.26f, 0.46f, 0.72f, 0.062f, 0.8f)
            )
            SubgenreVariant.VARIANT_C -> listOf(
                // Airburst: 3 diverging streaks
                MeteorSpec(-0.36f, 0.30f, 0.96f, 0.120f, 0.0f),
                MeteorSpec(-0.18f, 0.56f, 0.82f, 0.076f, 0.35f),
                MeteorSpec(-0.54f, 0.02f, 0.82f, 0.076f, 0.7f)
            )
        }
        baseList.map { m ->
            m.copy(
                headX = m.headX + (rnd.nextFloat() - 0.5f) * 0.06f,
                headY = m.headY + (rnd.nextFloat() - 0.5f) * 0.06f
            )
        }
    }
    val sparks = remember(item.id) {
        val rnd = Random(item.seed.toLong() xor 0x59A2C5L)
        List(18) {
            Triple(rnd.nextFloat(), (rnd.nextFloat() - 0.5f) * 0.28f, 0.014f + rnd.nextFloat() * 0.022f)
        }
    }

    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val (accent, hotCore) = when (variant) {
            SubgenreVariant.BASE -> lerp(Color(0xFFFF6E2E), palette[0], 0.25f) to Color(0xFFFFD891)
            SubgenreVariant.VARIANT_A -> lerp(Color(0xFF9C6CFF), palette[0], 0.30f) to Color(0xFFD6E6FF)
            SubgenreVariant.VARIANT_B -> Color(0xFFFF2E4C) to Color(0xFFFFB28A)
            SubgenreVariant.VARIANT_C -> lerp(Color(0xFF66B8FF), SpaceTheme.accent, 0.45f) to Color(0xFFFFF0B8)
        }
        val pulse = sin(spin() * 2f * PI.toFloat())
        // Direction from head back toward tail
        val (dx, dy) = when (variant) {
            SubgenreVariant.VARIANT_B -> 0.56f to -0.828f // steeper dive
            SubgenreVariant.VARIANT_C -> -0.707f to -0.707f // opposite upper-left -> lower-right sweep
            else -> 0.707f to -0.707f
        }
        val px = -dy
        val py = dx

        // VARIANT_C: bright atmospheric airburst shock ring at the split point
        if (variant == SubgenreVariant.VARIANT_C) {
            val burst = Offset(c.x + r * 0.14f, c.y - r * 0.14f)
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.75f), hotCore.copy(alpha = 0.35f), Color.Transparent), center = burst, radius = r * 0.44f),
                radius = r * 0.44f,
                center = burst
            )
            drawCircle(hotCore.copy(alpha = 0.48f), r * 0.28f, burst, style = Stroke(width = (r * 0.022f).coerceAtLeast(1f)))
            drawStarSpikes(burst, r * 0.38f, (r * 0.02f).coerceAtLeast(1f), Color.White.copy(alpha = 0.85f))
        }

        meteors.forEachIndexed { idx, m ->
            val hx = if (variant == SubgenreVariant.VARIANT_C) -m.headX else m.headX
            val drift = sin(spin() * 2f * PI.toFloat() + m.phase * 6f) * 0.04f * r
            val head = Offset(c.x + hx * r - dx * drift, c.y + m.headY * r - dy * drift)
            val tailEnd = Offset(head.x + dx * m.tailLen * r, head.y + dy * m.tailLen * r)
            val w = m.width * r

            val cone = Path().apply {
                moveTo(head.x + px * w * 0.9f, head.y + py * w * 0.9f)
                lineTo(tailEnd.x, tailEnd.y)
                lineTo(head.x - px * w * 0.9f, head.y - py * w * 0.9f)
                close()
            }
            drawPath(
                cone,
                Brush.linearGradient(
                    0f to hotCore.copy(alpha = 0.85f),
                    0.35f to accent.copy(alpha = 0.58f),
                    1f to Color.Transparent,
                    start = head,
                    end = tailEnd
                )
            )
            drawLine(
                Brush.linearGradient(
                    0f to Color.White,
                    0.45f to hotCore.copy(alpha = 0.75f),
                    1f to Color.Transparent,
                    start = head,
                    end = Offset(head.x + dx * m.tailLen * r * 0.75f, head.y + dy * m.tailLen * r * 0.75f)
                ),
                start = head,
                end = Offset(head.x + dx * m.tailLen * r * 0.75f, head.y + dy * m.tailLen * r * 0.75f),
                strokeWidth = w * 0.55f,
                cap = StrokeCap.Round
            )

            drawCircle(
                Brush.radialGradient(
                    0f to Color.White,
                    0.35f to hotCore.copy(alpha = 0.85f),
                    0.7f to accent.copy(alpha = 0.35f),
                    1f to Color.Transparent,
                    center = head,
                    radius = w * (2.4f + 0.2f * pulse)
                ),
                radius = w * (2.4f + 0.2f * pulse),
                center = head
            )
            // VARIANT_A: dark obsidian meteoric core inside the ghostly plasma bow shock
            if (variant == SubgenreVariant.VARIANT_A && idx == 0) {
                drawCircle(Color(0xFF0E0B1A), w * 0.56f, head)
                drawCircle(hotCore, w * 0.56f, head, style = Stroke(width = (w * 0.16f).coerceAtLeast(1.2f)))
            } else {
                drawCircle(Color.White, w * 0.62f, head)
            }
            if (idx == 0) {
                drawStarSpikes(head, w * 2.2f, (w * 0.14f).coerceAtLeast(1f), Color.White.copy(alpha = 0.85f))
                sparks.forEach { (prog, perp, sr) ->
                    val sPos = Offset(
                        head.x + dx * prog * m.tailLen * r * 0.92f + px * perp * r,
                        head.y + dy * prog * m.tailLen * r * 0.92f + py * perp * r
                    )
                    val col = if (prog < 0.4f) hotCore else accent
                    drawCircle(col.copy(alpha = (1f - prog) * 0.9f), sr * r, sPos)
                }
            }
        }
    }
}

// =================================================================================================
// 3. SUPERNOVA (Pop family)
//    BASE      -> Classic radiant 8-point starburst + double shockwave rings
//    VARIANT_A -> Electric multi-ring neon supernova + crisp diamond shockwave
//    VARIANT_B -> Soft dreamy pastel-pearl halo nova with scattered stardust
//    VARIANT_C -> Sparkle-cluster nova surrounded by 5 miniature satellite star-flares
// =================================================================================================

@Composable
private fun SupernovaVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val rays = remember(item.id, variant) {
        val rnd = Random(item.seed.toLong() xor 0x509E2A0L)
        val n = if (variant == SubgenreVariant.VARIANT_B) 10 else 16
        List(n) { i ->
            val a = i * (2f * PI.toFloat() / n) + (rnd.nextFloat() - 0.5f) * 0.14f
            val len = 0.52f + rnd.nextFloat() * 0.44f
            Triple(a, len, i)
        }
    }
    val satellites = remember(item.id) {
        val rnd = Random(item.seed.toLong() xor 0x9095A7L)
        List(5) { i ->
            val a = i * (2f * PI.toFloat() / 5f) + rnd.nextFloat() * 0.35f
            val d = 0.62f + rnd.nextFloat() * 0.24f
            Triple(cos(a) * d, sin(a) * d, 0.14f + rnd.nextFloat() * 0.08f)
        }
    }

    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val p1 = palette[0]
        val p2 = palette[1 % palette.size]
        val p3 = palette[2 % palette.size]
        val pulse = 0.92f + 0.08f * sin(spin() * 2f * PI.toFloat())
        val thin = (r * 0.018f).coerceAtLeast(1f)

        // Outer halo
        val coreGlow = if (variant == SubgenreVariant.VARIANT_B) lerp(p1, Color.White, 0.6f) else lerp(p1, Color.White, 0.35f)
        drawCircle(
            Brush.radialGradient(
                0f to Color.White.copy(alpha = 0.92f),
                0.30f to coreGlow.copy(alpha = 0.65f),
                0.65f to p2.copy(alpha = 0.30f),
                0.88f to p3.copy(alpha = 0.16f),
                1f to Color.Transparent,
                center = c,
                radius = r * 1.06f * pulse
            ),
            radius = r * 1.06f * pulse,
            center = c
        )

        when (variant) {
            SubgenreVariant.VARIANT_A -> {
                // Electric concentric shockwave rings + rotated neon diamond frame
                for (k in 0 until 3) {
                    val rr = r * (0.42f + k * 0.22f) * pulse
                    drawCircle(
                        (if (k == 1) p1 else p2).copy(alpha = 0.62f - k * 0.14f),
                        radius = rr,
                        center = c,
                        style = Stroke(width = thin * (1.8f - k * 0.35f))
                    )
                }
                rotate(45f + spin() * 360f * 0.2f, pivot = c) {
                    val d = r * 0.56f * pulse
                    val diamond = Path().apply {
                        moveTo(c.x, c.y - d); lineTo(c.x + d, c.y); lineTo(c.x, c.y + d); lineTo(c.x - d, c.y); close()
                    }
                    drawPath(diamond, Color.White.copy(alpha = 0.55f), style = Stroke(width = thin * 1.2f))
                }
            }
            SubgenreVariant.VARIANT_B -> {
                // Soft dreamy multi-layered pearl rings
                drawCircle(Color.White.copy(alpha = 0.28f), r * 0.54f * pulse, c, style = Stroke(width = r * 0.06f))
                drawCircle(lerp(p2, Color.White, 0.55f).copy(alpha = 0.35f), r * 0.80f, c, style = Stroke(width = thin * 1.2f))
            }
            else -> {
                drawCircle(lerp(p1, Color.White, 0.45f).copy(alpha = 0.48f), r * 0.68f * pulse, c, style = Stroke(width = r * 0.04f))
                drawCircle(
                    p2.copy(alpha = 0.32f),
                    r * 0.86f,
                    c,
                    style = Stroke(width = thin * 1.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.12f, r * 0.08f)))
                )
            }
        }

        rotate(spin() * 360f * 0.25f, pivot = c) {
            if (variant != SubgenreVariant.VARIANT_B) {
                rays.forEach { (ang, len, idx) ->
                    val col = lerp(palette[idx % palette.size], Color.White, 0.45f)
                    val end = Offset(c.x + cos(ang) * r * len, c.y + sin(ang) * r * len)
                    drawLine(
                        Brush.linearGradient(listOf(col.copy(alpha = 0.85f), Color.Transparent), c, end),
                        c, end,
                        strokeWidth = (r * 0.025f).coerceAtLeast(1.1f),
                        cap = StrokeCap.Round
                    )
                }
            }
            drawStarSpikes(c, r * (if (variant == SubgenreVariant.VARIANT_B) 0.78f else 0.98f) * pulse, thin * 1.6f, Color.White.copy(alpha = 0.92f))
            rotate(45f, pivot = c) {
                drawStarSpikes(c, r * 0.62f * pulse, thin * 1.1f, lerp(p1, Color.White, 0.6f).copy(alpha = 0.78f))
            }

            // VARIANT_C: sparkling companion satellite flares orbiting the nova
            if (variant == SubgenreVariant.VARIANT_C) {
                satellites.forEachIndexed { i, (sx, sy, sLen) ->
                    val sp = Offset(c.x + sx * r, c.y + sy * r)
                    val sc = lerp(palette[i % palette.size], Color.White, 0.6f)
                    drawCircle(sc.copy(alpha = 0.45f), sLen * r * 0.9f, sp)
                    drawStarSpikes(sp, sLen * r, thin * 0.9f, Color.White.copy(alpha = 0.92f))
                    drawCircle(Color.White, thin * 1.4f, sp)
                }
            }
        }
        drawCircle(Color.White, r * 0.18f * pulse, c)
    }
}

// =================================================================================================
// 4. PULSAR (Electronic family)
//    BASE      -> Classic tilted cyan dipole pulsar + twin jets
//    VARIANT_A -> House/Techno: rhythmic concentric equatorial shock-rings
//    VARIANT_B -> DnB/Dubstep: wide-cone hyper-beam + crackling electric arcs
//    VARIANT_C -> Synthwave/Trance: dual-tone magenta/gold & cyan horizon pulsar
// =================================================================================================

@Composable
private fun PulsarVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val baseTilt = remember(item.id, variant) {
        when (variant) {
            SubgenreVariant.VARIANT_A -> -14f
            SubgenreVariant.VARIANT_B -> 34f
            SubgenreVariant.VARIANT_C -> -26f
            SubgenreVariant.BASE -> -32f + (abs(item.seed) % 24).toFloat()
        }
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val thin = (r * 0.018f).coerceAtLeast(1f)
        val electric = when (variant) {
            SubgenreVariant.VARIANT_C -> Color(0xFFFF6EC7)
            SubgenreVariant.VARIANT_B -> lerp(Color(0xFF42F5C8), palette[0], 0.35f)
            else -> lerp(Color(0xFF6AE4FF), palette[0], 0.35f)
        }
        val secondary = when (variant) {
            SubgenreVariant.VARIANT_C -> Color(0xFF5CE1FF)
            else -> SpaceTheme.accent
        }
        val wobble = sin(spin() * 2f * PI.toFloat()) * 14f
        val pulse = 0.86f + 0.14f * cos(spin() * 4f * PI.toFloat())

        rotate(baseTilt + wobble, pivot = c) {
            // Dipole magnetic field loops
            val loopCount = if (variant == SubgenreVariant.VARIANT_B) 2 else 3
            for (k in 1..loopCount) {
                val rx = r * (0.26f + k * 0.18f)
                val ry = r * (0.24f + k * 0.14f)
                val alpha = 0.52f - k * 0.11f
                val loopCol = if (variant == SubgenreVariant.VARIANT_C && k % 2 == 0) secondary else electric
                drawOval(loopCol.copy(alpha = alpha), Offset(c.x, c.y - ry), Size(rx * 2f, ry * 2f), style = Stroke(width = thin * (1.2f - k * 0.15f)))
                drawOval(loopCol.copy(alpha = alpha), Offset(c.x - rx * 2f, c.y - ry), Size(rx * 2f, ry * 2f), style = Stroke(width = thin * (1.2f - k * 0.15f)))
            }

            // Twin relativistic polar beams
            val beamTop = Offset(c.x, c.y - r * 1.05f)
            val beamBot = Offset(c.x, c.y + r * 1.05f)
            val coneW = r * (if (variant == SubgenreVariant.VARIANT_B) 0.34f else 0.22f) * pulse
            val topCone = Path().apply { moveTo(c.x, c.y); lineTo(beamTop.x - coneW, beamTop.y); lineTo(beamTop.x + coneW, beamTop.y); close() }
            val botCone = Path().apply { moveTo(c.x, c.y); lineTo(beamBot.x - coneW, beamBot.y); lineTo(beamBot.x + coneW, beamBot.y); close() }
            drawPath(topCone, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f), electric.copy(alpha = 0.45f), Color.Transparent), c, beamTop))
            drawPath(botCone, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f), electric.copy(alpha = 0.45f), Color.Transparent), c, beamBot))
            drawLine(Brush.linearGradient(listOf(Color.Transparent, Color.White, Color.Transparent), beamTop, beamBot), beamTop, beamBot, strokeWidth = thin * 2.2f, cap = StrokeCap.Round)

            // Equatorial rings (VARIANT_A gets 3 pulsing harmonic rings)
            val ringCount = if (variant == SubgenreVariant.VARIANT_A) 3 else 1
            for (i in 0 until ringCount) {
                val frac = 0.46f + i * 0.22f
                drawOval(
                    secondary.copy(alpha = 0.65f - i * 0.18f),
                    topLeft = Offset(c.x - r * frac, c.y - r * frac * 0.27f),
                    size = Size(r * frac * 2f, r * frac * 0.54f),
                    style = Stroke(width = thin * (1.25f - i * 0.2f))
                )
            }

            drawCircle(Brush.radialGradient(listOf(Color.White, electric.copy(alpha = 0.7f), Color.Transparent), center = c, radius = r * 0.34f), r * 0.34f, c)
            drawCircle(Color.White, r * 0.12f, c)
        }
    }
}

// =================================================================================================
// 5. BLACK HOLE (Hip-Hop / Rap family)
//    BASE      -> Classic event horizon + warm glowing tilted accretion disc
//    VARIANT_A -> Active relativistic twin-jet black hole (Trap / Drill / Phonk)
//    VARIANT_B -> Pronounced Einstein lensing double-halo (Boom Bap / Cloud / Lo-Fi Rap)
//    VARIANT_C -> Wide segmented cold-silver accretion disc
// =================================================================================================

@Composable
internal fun BlackHoleVisual(
    item: PlanetItem,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier,
    variant: SubgenreVariant = SubgenreVariant.BASE
) {
    val tiltDeg = remember(item.id, variant) {
        when (variant) {
            SubgenreVariant.VARIANT_A -> -22f
            SubgenreVariant.VARIANT_B -> -8f
            SubgenreVariant.VARIANT_C -> 18f
            SubgenreVariant.BASE -> -16f - (abs(item.seed) % 14).toFloat()
        }
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f
        val bhR = r * 0.42f
        val thin = (r * 0.022f).coerceAtLeast(1.1f)
        val primary = palette[0]
        val secondary = palette[1 % palette.size]
        val hot = when (variant) {
            SubgenreVariant.VARIANT_A -> lerp(Color(0xFFFF4D5A), primary, 0.35f)
            SubgenreVariant.VARIANT_C -> lerp(Color(0xFFA8C6FF), primary, 0.35f)
            else -> lerp(primary, SpaceTheme.accent, 0.55f)
        }
        val shimmer = 0.85f + 0.15f * sin(spin() * 2f * PI.toFloat())

        rotate(tiltDeg, pivot = c) {
            // VARIANT_A: polar relativistic plasma jets shooting above and below the shadow
            if (variant == SubgenreVariant.VARIANT_A) {
                val jTop = Offset(c.x, c.y - r * 1.06f)
                val jBot = Offset(c.x, c.y + r * 1.06f)
                drawLine(
                    Brush.linearGradient(listOf(Color.Transparent, hot.copy(alpha = 0.72f), Color.White, hot.copy(alpha = 0.72f), Color.Transparent), jTop, jBot),
                    jTop, jBot, strokeWidth = r * 0.11f, cap = StrokeCap.Round
                )
                drawLine(
                    Brush.linearGradient(listOf(Color.Transparent, Color.White, Color.Transparent), jTop, jBot),
                    jTop, jBot, strokeWidth = thin * 1.2f, cap = StrokeCap.Round
                )
            }

            // Gravitational lensing halo
            drawCircle(
                Brush.radialGradient(
                    0.38f to Color.Transparent,
                    0.55f to hot.copy(alpha = 0.72f * shimmer),
                    0.74f to secondary.copy(alpha = 0.28f),
                    1f to Color.Transparent,
                    center = c,
                    radius = r * (if (variant == SubgenreVariant.VARIANT_B) 0.96f else 0.88f)
                ),
                radius = r * (if (variant == SubgenreVariant.VARIANT_B) 0.96f else 0.88f),
                center = c
            )

            // VARIANT_B: crisp Einstein lensing ring arching boldly above and below the black hole
            if (variant == SubgenreVariant.VARIANT_B) {
                drawCircle(hot.copy(alpha = 0.65f), bhR * 1.48f, c, style = Stroke(width = thin * 1.8f))
                drawCircle(Color.White.copy(alpha = 0.42f), bhR * 1.28f, c, style = Stroke(width = thin * 0.9f))
            }

            fun drawAccretionHalf(front: Boolean) {
                val dash = if (variant == SubgenreVariant.VARIANT_C) PathEffect.dashPathEffect(floatArrayOf(r * 0.22f, r * 0.08f)) else null
                for (band in 0 until 4) {
                    val rx = r * (0.64f + band * 0.11f)
                    val ry = rx * 0.25f
                    val col = when (band) {
                        0 -> Color.White.copy(alpha = 0.88f)
                        1 -> hot.copy(alpha = 0.76f)
                        2 -> primary.copy(alpha = 0.52f)
                        else -> secondary.copy(alpha = 0.28f)
                    }
                    val rect = Rect(c.x - rx, c.y - ry, c.x + rx, c.y + ry)
                    drawArc(
                        color = col,
                        startAngle = if (front) 0f else 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = rect.topLeft,
                        size = rect.size,
                        style = Stroke(width = r * (0.068f - band * 0.011f), cap = StrokeCap.Round, pathEffect = if (band >= 2) dash else null)
                    )
                }
            }

            drawAccretionHalf(front = false)
            drawCircle(Color.Black, bhR, c)
            drawCircle(lerp(hot, Color.White, 0.65f).copy(alpha = 0.92f), bhR, c, style = Stroke(width = thin * 1.1f))
            drawAccretionHalf(front = true)

            val spotAng = spin() * 2f * PI.toFloat()
            if (sin(spotAng) >= -0.15f) {
                val sx = c.x + cos(spotAng) * r * 0.72f
                val sy = c.y + sin(spotAng) * r * 0.18f
                drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), hot.copy(alpha = 0.3f), Color.Transparent), center = Offset(sx, sy), radius = r * 0.14f),
                    radius = r * 0.14f,
                    center = Offset(sx, sy)
                )
            }
        }
    }
}

// =================================================================================================
// 6. NEBULA (Ambient / Lo-Fi / Shoegaze family)
//    BASE      -> Classic emission nebula with filaments and dark rift
//    VARIANT_A -> Planetary / Helix-style glowing ring nebula with central white dwarf
//    VARIANT_B -> Silhouetted cosmic dust pillars backlit by glowing rims
//    VARIANT_C -> Soft bi-polar butterfly nebula
// =================================================================================================

@Composable
private fun NebulaGenreVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    if (variant == SubgenreVariant.BASE) {
        NebulaVisual(item, palette, size, spin, modifier)
        return
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val p1 = palette[0]
        val p2 = palette[1 % palette.size]
        val drift = sin(spin() * 2f * PI.toFloat())

        when (variant) {
            SubgenreVariant.VARIANT_A -> {
                // Planetary ring / Helix nebula
                rotate(-18f + drift * 8f, pivot = c) {
                    drawOval(
                        Brush.radialGradient(
                            0.25f to Color.Transparent,
                            0.55f to p1.copy(alpha = 0.52f),
                            0.80f to p2.copy(alpha = 0.42f),
                            1f to Color.Transparent,
                            center = c,
                            radius = r * 0.98f
                        ),
                        topLeft = Offset(c.x - r * 0.95f, c.y - r * 0.74f),
                        size = Size(r * 1.90f, r * 1.48f)
                    )
                    drawOval(
                        lerp(p1, Color.White, 0.45f).copy(alpha = 0.42f),
                        topLeft = Offset(c.x - r * 0.66f, c.y - r * 0.48f),
                        size = Size(r * 1.32f, r * 0.96f),
                        style = Stroke(width = r * 0.14f)
                    )
                    // Central white dwarf star
                    drawCircle(Color.White.copy(alpha = 0.35f), r * 0.16f, c)
                    drawCircle(Color.White, r * 0.055f, c)
                    drawStarSpikes(c, r * 0.22f, (r * 0.016f).coerceAtLeast(1f), Color.White.copy(alpha = 0.75f))
                }
            }
            SubgenreVariant.VARIANT_B -> {
                // Backlit cosmic dust pillars ("Pillars of Creation")
                drawCircle(
                    Brush.radialGradient(listOf(lerp(p1, Color.White, 0.3f).copy(alpha = 0.55f), p2.copy(alpha = 0.22f), Color.Transparent), center = Offset(c.x, c.y - r * 0.12f), radius = r * 1.05f),
                    radius = r * 1.05f,
                    center = Offset(c.x, c.y - r * 0.12f)
                )
                val pillars = listOf(
                    Triple(-0.34f, 0.85f, 0.16f),
                    Triple(0.02f, 1.05f, 0.18f),
                    Triple(0.36f, 0.72f, 0.14f)
                )
                pillars.forEach { (px, h, w) ->
                    val topY = c.y + r * 0.56f - h * r
                    val botY = c.y + r * 0.66f
                    val pillar = Path().apply {
                        moveTo(c.x + px * r - w * r, botY)
                        quadraticTo(c.x + px * r - w * r * 0.7f, (topY + botY) * 0.5f, c.x + px * r, topY)
                        quadraticTo(c.x + px * r + w * r * 0.7f, (topY + botY) * 0.5f, c.x + px * r + w * r, botY)
                        close()
                    }
                    drawPath(pillar, Color(0xFF0A0A10).copy(alpha = 0.90f))
                    drawPath(pillar, lerp(p1, Color.White, 0.65f).copy(alpha = 0.65f), style = Stroke(width = (r * 0.024f).coerceAtLeast(1.1f)))
                }
                drawCircle(Color.White, r * 0.042f, Offset(c.x - r * 0.42f, c.y - r * 0.46f))
                drawCircle(Color.White, r * 0.032f, Offset(c.x + r * 0.38f, c.y - r * 0.36f))
            }
            else -> {
                // Bipolar butterfly nebula (two symmetric glowing wings)
                rotate(-24f + drift * 6f, pivot = c) {
                    val leftWing = Offset(c.x - r * 0.38f, c.y)
                    val rightWing = Offset(c.x + r * 0.38f, c.y)
                    drawOval(
                        Brush.radialGradient(listOf(p1.copy(alpha = 0.65f), p2.copy(alpha = 0.25f), Color.Transparent), center = leftWing, radius = r * 0.64f),
                        topLeft = Offset(leftWing.x - r * 0.52f, leftWing.y - r * 0.64f),
                        size = Size(r * 1.04f, r * 1.28f)
                    )
                    drawOval(
                        Brush.radialGradient(listOf(p2.copy(alpha = 0.65f), p1.copy(alpha = 0.25f), Color.Transparent), center = rightWing, radius = r * 0.64f),
                        topLeft = Offset(rightWing.x - r * 0.52f, rightWing.y - r * 0.64f),
                        size = Size(r * 1.04f, r * 1.28f)
                    )
                    drawCircle(Color.White, r * 0.08f, c)
                    drawStarSpikes(c, r * 0.34f, (r * 0.018f).coerceAtLeast(1f), Color.White.copy(alpha = 0.85f))
                }
            }
        }
    }
}

// =================================================================================================
// 7. SPIRAL GALAXY (Classical / Soundtrack family)
//    BASE      -> Classic tilted 2-arm spiral galaxy
//    VARIANT_A -> Barred grand spiral galaxy (Baroque / Orchestral / Opera)
//    VARIANT_B -> Face-on open 3-arm whirlpool galaxy (Piano / Chamber / Instrumental)
//    VARIANT_C -> Edge-on Sombrero galaxy with crisp dust lane (Soundtrack / Film / Anime)
// =================================================================================================

@Composable
private fun SpiralGalaxyVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    isHero: Boolean,
    modifier: Modifier
) {
    if (variant == SubgenreVariant.BASE) {
        GalaxyVisual(item, palette, size, spin, isHero, modifier)
        return
    }
    if (variant == SubgenreVariant.VARIANT_C) {
        // Edge-on Sombrero galaxy
        val tiltDeg = remember(item.id) { -18f + (abs(item.seed) % 24).toFloat() }
        Canvas(modifier.size(size)) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension * 0.46f
            val p1 = lerp(SpaceTheme.accent, palette[0], 0.35f)
            val pulse = 0.94f + 0.06f * sin(spin() * 2f * PI.toFloat())

            rotate(tiltDeg, pivot = c) {
                // Spherical golden galactic halo bulge
                drawCircle(
                    Brush.radialGradient(
                        0f to Color.White.copy(alpha = 0.95f),
                        0.32f to p1.copy(alpha = 0.58f),
                        0.68f to palette[0].copy(alpha = 0.16f),
                        1f to Color.Transparent,
                        center = c,
                        radius = r * 0.62f * pulse
                    ),
                    radius = r * 0.62f * pulse,
                    center = c
                )
                // Razor-thin luminous edge-on disc
                drawOval(
                    Brush.horizontalGradient(listOf(Color.Transparent, p1.copy(alpha = 0.85f), Color.White, p1.copy(alpha = 0.85f), Color.Transparent), c.x - r, c.x + r),
                    topLeft = Offset(c.x - r, c.y - r * 0.13f),
                    size = Size(r * 2f, r * 0.26f)
                )
                // Signature dark equatorial dust lane bisecting the disc
                drawOval(
                    Color(0xFF06070B).copy(alpha = 0.88f),
                    topLeft = Offset(c.x - r * 0.92f, c.y + r * 0.01f),
                    size = Size(r * 1.84f, r * 0.075f)
                )
            }
        }
        return
    }

    // VARIANT_A (Barred 2-arm) & VARIANT_B (Face-on 3-arm whirlpool)
    val pts = remember(item.id, variant, isHero) {
        val rnd = Random(item.seed.toLong() xor 0x6A1A3L)
        val count = if (isHero) 360 else 200
        val arms = if (variant == SubgenreVariant.VARIANT_B) 3 else 2
        List(count) { i ->
            val t = rnd.nextFloat().pow(0.75f)
            val arm = i % arms
            val ang = arm * (2f * PI.toFloat() / arms) + t * 3.0f + rnd.nextGaussian().toFloat() * (0.12f + 0.24f * t)
            val rad = (0.12f + 0.84f * t).coerceIn(0.05f, 0.96f)
            Triple(cos(ang) * rad, sin(ang) * rad, (0.9f - t * 0.55f).coerceIn(0.2f, 0.92f))
        }
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f
        val squash = if (variant == SubgenreVariant.VARIANT_B) 0.86f else 0.52f
        val spinRad = spin() * 2f * PI.toFloat()
        val cs = cos(spinRad); val sn = sin(spinRad)
        val primary = palette[0]

        rotate(if (variant == SubgenreVariant.VARIANT_B) 0f else -24f, pivot = c) {
            drawOval(
                Brush.radialGradient(listOf(primary.copy(alpha = 0.36f), Color.Transparent), center = c, radius = r),
                topLeft = Offset(c.x - r, c.y - r * squash),
                size = Size(r * 2f, r * 2f * squash)
            )
            pts.forEachIndexed { idx, (lx, ly, alpha) ->
                val rx = lx * cs - ly * sn
                val ry = lx * sn + ly * cs
                val col = lerp(Color.White, palette[idx % palette.size], 0.55f)
                drawCircle(col.copy(alpha = alpha), r * (if (idx % 12 == 0) 0.024f else 0.013f), Offset(c.x + rx * r, c.y + ry * r * squash))
            }
            // VARIANT_A: bright luminous straight central star-bar
            if (variant == SubgenreVariant.VARIANT_A) {
                val bx = cs * r * 0.36f
                val by = sn * r * 0.36f * squash
                drawLine(
                    Brush.linearGradient(listOf(Color.Transparent, SpaceTheme.accent, Color.White, SpaceTheme.accent, Color.Transparent), Offset(c.x - bx, c.y - by), Offset(c.x + bx, c.y + by)),
                    Offset(c.x - bx, c.y - by), Offset(c.x + bx, c.y + by),
                    strokeWidth = r * 0.14f, cap = StrokeCap.Round
                )
            }
            drawCircle(
                Brush.radialGradient(listOf(Color.White, SpaceTheme.accent.copy(alpha = 0.5f), Color.Transparent), center = c, radius = r * 0.28f),
                radius = r * 0.28f,
                center = c
            )
        }
    }
}

// =================================================================================================
// 8. COMET (Indie / Alternative family)
//    BASE      -> Classic icy blue-white comet + curved golden dust tail
//    VARIANT_A -> Twin parallel companion comets gliding together
//    VARIANT_B -> Opposite-sweeping warm rose-gold broad-fan comet
// =================================================================================================

@Composable
private fun CometVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val dust = remember(item.id) {
        val rnd = Random(item.seed.toLong() xor 0xC03E7L)
        List(18) { Triple(rnd.nextFloat(), (rnd.nextFloat() - 0.5f) * 0.34f, 0.012f + rnd.nextFloat() * 0.018f) }
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val icy = if (variant == SubgenreVariant.VARIANT_B) lerp(Color(0xFFFFB5D8), palette[0], 0.35f) else lerp(Color(0xFF9BE7FF), palette[0], 0.32f)
        val warmDust = lerp(SpaceTheme.accent, palette[1 % palette.size], 0.35f)
        val drift = sin(spin() * 2f * PI.toFloat()) * 0.03f * r
        val flipX = if (variant == SubgenreVariant.VARIANT_B) -1f else 1f

        fun drawOneComet(centerOffset: Offset, scale: Float) {
            val head = Offset(c.x + (centerOffset.x - r * 0.44f * scale) * flipX - drift * flipX, c.y + centerOffset.y + r * 0.38f * scale + drift)
            val ionEnd = Offset(c.x + (centerOffset.x + r * 0.92f * scale) * flipX, c.y + centerOffset.y - r * 0.78f * scale)
            val dustEnd = Offset(c.x + (centerOffset.x + r * 0.88f * scale) * flipX, c.y + centerOffset.y - r * 0.28f * scale)

            val dustTail = Path().apply {
                moveTo(head.x - r * 0.08f * scale, head.y - r * 0.08f * scale)
                quadraticTo(c.x + (centerOffset.x + r * 0.16f * scale) * flipX, c.y + centerOffset.y - r * 0.20f * scale, dustEnd.x, dustEnd.y - r * 0.22f * scale)
                lineTo(dustEnd.x, dustEnd.y + r * 0.18f * scale)
                quadraticTo(c.x + (centerOffset.x + r * 0.14f * scale) * flipX, c.y + centerOffset.y + r * 0.12f * scale, head.x + r * 0.10f * scale, head.y + r * 0.10f * scale)
                close()
            }
            drawPath(dustTail, Brush.linearGradient(listOf(warmDust.copy(alpha = 0.58f), warmDust.copy(alpha = 0.16f), Color.Transparent), head, dustEnd))

            val ionTail = Path().apply {
                moveTo(head.x - r * 0.06f * scale, head.y - r * 0.06f * scale)
                lineTo(ionEnd.x - r * 0.10f * scale, ionEnd.y - r * 0.08f * scale)
                lineTo(ionEnd.x + r * 0.06f * scale, ionEnd.y + r * 0.10f * scale)
                lineTo(head.x + r * 0.06f * scale, head.y + r * 0.06f * scale)
                close()
            }
            drawPath(ionTail, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.82f), icy.copy(alpha = 0.48f), Color.Transparent), head, ionEnd))

            if (scale >= 0.85f) {
                dust.forEach { (t, spread, sr) ->
                    val sx = head.x + (ionEnd.x - head.x) * t + spread * r * t
                    val sy = head.y + (dustEnd.y - head.y) * t * 0.85f + spread * r * 0.6f
                    drawCircle(Color.White.copy(alpha = (1f - t) * 0.78f), sr * r, Offset(sx, sy))
                }
            }
            drawCircle(Brush.radialGradient(listOf(Color.White, icy.copy(alpha = 0.65f), Color.Transparent), center = head, radius = r * 0.44f * scale), r * 0.44f * scale, head)
            drawCircle(Color.White, r * 0.13f * scale, head)
            drawStarSpikes(head, r * 0.34f * scale, (r * 0.02f * scale).coerceAtLeast(1f), Color.White.copy(alpha = 0.85f))
        }

        if (variant == SubgenreVariant.VARIANT_A) {
            drawOneComet(Offset(-r * 0.06f, -r * 0.18f), 0.78f)
            drawOneComet(Offset(r * 0.16f, r * 0.24f), 0.62f)
        } else {
            drawOneComet(Offset.Zero, 1f)
        }
    }
}

// =================================================================================================
// 9. CRESCENT MOON (R&B / Soul / Blues family)
//    BASE      -> Classic warm crescent moon + evening star
//    VARIANT_A -> Cool silver-sapphire slender "Blue Moon" + misty moonbow halo
//    VARIANT_B -> Warm copper-gold harvest gibbous moon with atmospheric ring
// =================================================================================================

@Composable
private fun CrescentMoonVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val tiltDeg = remember(item.id, variant) {
        when (variant) {
            SubgenreVariant.VARIANT_A -> 16f
            SubgenreVariant.VARIANT_B -> -10f
            else -> -18f + (abs(item.seed) % 24).toFloat()
        }
    }
    val craters = remember(item.id) {
        val rnd = Random(item.seed.toLong() xor 0x3004L)
        List(7) { Triple(-0.65f + rnd.nextFloat() * 0.55f, (rnd.nextFloat() - 0.5f) * 1.1f, 0.06f + rnd.nextFloat() * 0.11f) }
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.40f
        val moonColor = when (variant) {
            SubgenreVariant.VARIANT_A -> Color(0xFFAAD8FF)
            SubgenreVariant.VARIANT_B -> Color(0xFFFFBC75)
            else -> lerp(Color(0xFFF6E8C8), palette[0], 0.18f)
        }
        val sway = sin(spin() * 2f * PI.toFloat()) * 6f

        drawCircle(
            Brush.radialGradient(listOf(moonColor.copy(alpha = 0.30f), Color.Transparent), center = c, radius = r * 1.35f),
            radius = r * 1.35f,
            center = c
        )

        // VARIANT_A: delicate misty moonbow halo ring
        if (variant == SubgenreVariant.VARIANT_A) {
            drawCircle(moonColor.copy(alpha = 0.26f), r * 1.24f, c, style = Stroke(width = r * 0.07f))
        }

        rotate(tiltDeg + sway, pivot = c) {
            drawCircle(Color(0xFF10131C), r, c)
            drawCircle(Color.White.copy(alpha = 0.14f), r, c, style = Stroke(width = (r * 0.02f).coerceAtLeast(1f)))

            val fullMoon = Path().apply { addOval(Rect(c, r)) }
            val shadowOffsetX = when (variant) {
                SubgenreVariant.VARIANT_A -> r * 0.34f // slender crisp crescent
                SubgenreVariant.VARIANT_B -> r * 0.92f // fuller harvest gibbous
                else -> r * 0.52f
            }
            val shadow = Path().apply { addOval(Rect(Offset(c.x + shadowOffsetX, c.y - r * 0.10f), r * 0.96f)) }
            val litArea = Path().apply { op(fullMoon, shadow, PathOperation.Difference) }

            clipPath(litArea) {
                drawPath(
                    litArea,
                    Brush.radialGradient(
                        0f to Color.White,
                        0.6f to moonColor,
                        1f to lerp(moonColor, Color(0xFF5A4E3A), 0.45f),
                        center = Offset(c.x - r * 0.55f, c.y - r * 0.15f),
                        radius = r * 1.45f
                    )
                )
                craters.forEach { (cx, cy, cr) ->
                    drawCircle(Color(0xFF3E352B).copy(alpha = 0.24f), cr * r, Offset(c.x + cx * r, c.y + cy * r))
                }
            }

            val star = Offset(c.x + r * 0.36f, c.y - r * 0.12f)
            drawCircle(moonColor.copy(alpha = 0.45f), r * 0.15f, star)
            drawCircle(Color.White, r * 0.055f, star)
            drawStarSpikes(star, r * 0.18f, (r * 0.018f).coerceAtLeast(0.9f), Color.White.copy(alpha = 0.85f))
            if (variant == SubgenreVariant.VARIANT_A) {
                val star2 = Offset(c.x + r * 0.56f, c.y + r * 0.22f)
                drawCircle(Color.White.copy(alpha = 0.85f), r * 0.036f, star2)
            }
        }
    }
}

// =================================================================================================
// 10. BINARY STARS (Jazz family)
//    BASE      -> Warm gold giant + cool sapphire companion + tidal bridge
//    VARIANT_A -> Trinary 3-star orbital system (Fusion / Bebop / Big Band / Acid Jazz)
//    VARIANT_B -> Smooth rose-gold & pearl twin stars on a figure-8 lemniscate glow
// =================================================================================================

@Composable
private fun BinaryStarsVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val tiltDeg = remember(item.id, variant) {
        if (variant == SubgenreVariant.VARIANT_A) -12f else -24f + (abs(item.seed) % 32).toFloat()
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f
        val thin = (r * 0.018f).coerceAtLeast(1f)
        val ang = spin() * 2f * PI.toFloat()
        val warmStar = if (variant == SubgenreVariant.VARIANT_B) Color(0xFFFFB2C2) else lerp(SpaceTheme.accent, palette[0], 0.30f)
        val coolStar = if (variant == SubgenreVariant.VARIANT_B) Color(0xFFFFF0D8) else lerp(Color(0xFF9AD8FF), palette[1 % palette.size], 0.35f)
        val thirdStar = lerp(Color(0xFF8CFFB8), palette[2 % palette.size], 0.45f)

        rotate(tiltDeg, pivot = c) {
            drawOval(
                Color.White.copy(alpha = 0.22f),
                topLeft = Offset(c.x - r * 0.78f, c.y - r * 0.38f),
                size = Size(r * 1.56f, r * 0.76f),
                style = Stroke(width = thin, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.08f, r * 0.08f)))
            )
            if (variant == SubgenreVariant.VARIANT_A) {
                // Second cross-inclined orbit for the third star
                rotate(58f, pivot = c) {
                    drawOval(
                        thirdStar.copy(alpha = 0.24f),
                        topLeft = Offset(c.x - r * 0.74f, c.y - r * 0.32f),
                        size = Size(r * 1.48f, r * 0.64f),
                        style = Stroke(width = thin * 0.9f)
                    )
                }
            }

            val s1 = Offset(c.x - cos(ang) * r * 0.46f, c.y - sin(ang) * r * 0.22f)
            val s2 = Offset(c.x + cos(ang) * r * 0.56f, c.y + sin(ang) * r * 0.26f)

            val bridge = Path().apply {
                moveTo(s1.x, s1.y)
                if (variant == SubgenreVariant.VARIANT_B) {
                    cubicTo(c.x - r * 0.1f, c.y - r * 0.32f, c.x + r * 0.1f, c.y + r * 0.32f, s2.x, s2.y)
                } else {
                    quadraticTo(c.x, c.y - r * 0.16f, s2.x, s2.y)
                }
            }
            drawPath(bridge, Brush.linearGradient(listOf(warmStar.copy(alpha = 0.55f), coolStar.copy(alpha = 0.55f)), s1, s2), style = Stroke(width = r * 0.08f, cap = StrokeCap.Round))
            drawPath(bridge, Color.White.copy(alpha = 0.55f), style = Stroke(width = thin * 1.2f, cap = StrokeCap.Round))

            drawCircle(Brush.radialGradient(listOf(Color.White, warmStar.copy(alpha = 0.72f), Color.Transparent), center = s1, radius = r * 0.46f), r * 0.46f, s1)
            drawCircle(lerp(warmStar, Color.White, 0.5f), r * 0.18f, s1)
            drawStarSpikes(s1, r * 0.38f, thin * 1.2f, warmStar.copy(alpha = 0.75f))

            drawCircle(Brush.radialGradient(listOf(Color.White, coolStar.copy(alpha = 0.72f), Color.Transparent), center = s2, radius = r * 0.36f), r * 0.36f, s2)
            drawCircle(lerp(coolStar, Color.White, 0.55f), r * 0.13f, s2)
            drawStarSpikes(s2, r * 0.30f, thin, Color.White.copy(alpha = 0.8f))

            if (variant == SubgenreVariant.VARIANT_A) {
                val s3 = Offset(c.x + cos(ang * 1.5f + 1.8f) * r * 0.24f, c.y - sin(ang * 1.5f + 1.8f) * r * 0.56f)
                drawCircle(Brush.radialGradient(listOf(Color.White, thirdStar.copy(alpha = 0.72f), Color.Transparent), center = s3, radius = r * 0.30f), r * 0.30f, s3)
                drawCircle(Color.White, r * 0.10f, s3)
                drawStarSpikes(s3, r * 0.24f, thin * 0.9f, thirdStar.copy(alpha = 0.85f))
            }
        }
    }
}

// =================================================================================================
// 11. SOLAR FLARE (Latin / Reggae / Afrobeats family)
//    BASE      -> Classic golden sun with 4 magnetic prominence loops
//    VARIANT_A -> High-energy spiky coronal flare sun (Reggaeton / Salsa / Dancehall)
//    VARIANT_B -> Sun with emerald-gold harmonic corona rings (Reggae / Afrobeats / Samba)
//    VARIANT_C -> Deep copper-crimson red-giant star (Flamenco / Corridos / Regional)
// =================================================================================================

@Composable
private fun SolarFlareVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val loops = remember(item.id) {
        val rnd = Random(item.seed.toLong() xor 0x501A2L)
        List(4) { i -> (i * 90f + rnd.nextFloat() * 45f) to (0.24f + rnd.nextFloat() * 0.20f) }
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f
        val sunR = r * (if (variant == SubgenreVariant.VARIANT_C) 0.60f else 0.54f)
        val (flareHot, flareMid, flareDeep) = when (variant) {
            SubgenreVariant.VARIANT_A -> Triple(Color(0xFFFFF0A8), Color(0xFFFF5A24), Color(0xFFB81B2C))
            SubgenreVariant.VARIANT_B -> Triple(Color(0xFFFFEE9C), Color(0xFFFFA834), Color(0xFF4AD97C))
            SubgenreVariant.VARIANT_C -> Triple(Color(0xFFFFC082), Color(0xFFE04826), Color(0xFF7A1414))
            SubgenreVariant.BASE -> Triple(Color(0xFFFFE59A), lerp(Color(0xFFFF8C2B), palette[0], 0.28f), Color(0xFFD93B1F))
        }
        val pulse = 0.94f + 0.06f * sin(spin() * 2f * PI.toFloat())
        val thin = (r * 0.02f).coerceAtLeast(1f)

        drawCircle(
            Brush.radialGradient(
                0.35f to flareHot.copy(alpha = 0.65f),
                0.65f to flareMid.copy(alpha = 0.35f),
                1f to Color.Transparent,
                center = c,
                radius = r * 1.15f * pulse
            ),
            radius = r * 1.15f * pulse,
            center = c
        )

        // VARIANT_B: harmonic emerald-gold corona wind rings
        if (variant == SubgenreVariant.VARIANT_B) {
            drawCircle(flareDeep.copy(alpha = 0.42f), r * 0.84f * pulse, c, style = Stroke(width = thin * 1.5f))
            drawCircle(flareHot.copy(alpha = 0.32f), r * 0.98f, c, style = Stroke(width = thin, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.14f, r * 0.10f))))
        }

        rotate(spin() * 360f * 0.2f, pivot = c) {
            if (variant == SubgenreVariant.VARIANT_A) {
                // Spiky radial coronal streamers
                for (i in 0 until 12) {
                    val a = i * (2f * PI.toFloat() / 12f)
                    val len = r * (if (i % 2 == 0) 1.06f else 0.82f) * pulse
                    drawLine(
                        Brush.linearGradient(listOf(flareHot, flareMid, Color.Transparent), c, Offset(c.x + cos(a) * len, c.y + sin(a) * len)),
                        Offset(c.x + cos(a) * sunR * 0.9f, c.y + sin(a) * sunR * 0.9f),
                        Offset(c.x + cos(a) * len, c.y + sin(a) * len),
                        strokeWidth = r * 0.045f,
                        cap = StrokeCap.Round
                    )
                }
            } else {
                loops.forEach { (deg, height) ->
                    rotate(deg, pivot = c) {
                        val arch = Path().apply {
                            moveTo(c.x - sunR * 0.26f, c.y - sunR * 0.92f)
                            cubicTo(c.x - sunR * 0.42f, c.y - sunR * (1.15f + height), c.x + sunR * 0.42f, c.y - sunR * (1.15f + height), c.x + sunR * 0.26f, c.y - sunR * 0.92f)
                        }
                        drawPath(arch, flareDeep.copy(alpha = 0.42f), style = Stroke(width = r * 0.09f, cap = StrokeCap.Round))
                        drawPath(arch, flareMid.copy(alpha = 0.78f), style = Stroke(width = r * 0.036f, cap = StrokeCap.Round))
                        drawPath(arch, flareHot.copy(alpha = 0.85f), style = Stroke(width = (r * 0.015f).coerceAtLeast(1f), cap = StrokeCap.Round))
                    }
                }
            }
        }

        drawCircle(
            Brush.radialGradient(
                0f to Color.White,
                0.45f to flareHot,
                0.82f to flareMid,
                1f to flareDeep,
                center = Offset(c.x - sunR * 0.15f, c.y - sunR * 0.15f),
                radius = sunR * 1.15f
            ),
            radius = sunR,
            center = c
        )
    }
}

// =================================================================================================
// 12. CONSTELLATION (Folk / Country / Acoustic family)
//    BASE      -> Classic star cluster constellation
//    VARIANT_A -> Wide constellation crossed by a golden shooting star arc (Country / Americana)
//    VARIANT_B -> Corona Borealis curved star-crown + celestial compass arc (Acoustic / Celtic)
// =================================================================================================

@Composable
private fun ConstellationGenreVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    if (variant == SubgenreVariant.BASE) {
        ClusterVisual(item, palette, size, spin, modifier)
        return
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f
        val thin = (r * 0.02f).coerceAtLeast(1f)
        val gold = SpaceTheme.accent

        when (variant) {
            SubgenreVariant.VARIANT_A -> {
                // Big Dipper / horizon constellation + golden shooting star streaking across
                val pts = listOf(
                    Offset(c.x - r * 0.72f, c.y + r * 0.22f),
                    Offset(c.x - r * 0.36f, c.y + r * 0.04f),
                    Offset(c.x - r * 0.06f, c.y + r * 0.18f),
                    Offset(c.x + r * 0.24f, c.y + r * 0.34f),
                    Offset(c.x + r * 0.62f, c.y + r * 0.12f),
                    Offset(c.x + r * 0.46f, c.y - r * 0.18f),
                    Offset(c.x + r * 0.06f, c.y - r * 0.08f)
                )
                for (i in 0 until pts.size - 1) {
                    drawLine(Color.White.copy(alpha = 0.28f), pts[i], pts[i + 1], thin)
                }
                pts.forEachIndexed { idx, p ->
                    val col = if (idx == 0 || idx == 4) gold else palette[idx % palette.size]
                    val sr = r * (if (idx == 0 || idx == 4) 0.065f else 0.042f)
                    drawCircle(col.copy(alpha = 0.42f), sr * 3f, p)
                    drawCircle(Color.White, sr, p)
                    if (idx == 0 || idx == 4) drawStarSpikes(p, sr * 3.4f, thin * 0.9f, gold.copy(alpha = 0.8f))
                }
                // Delicate shooting star gliding above
                val head = Offset(c.x + r * 0.48f, c.y - r * 0.54f)
                val tail = Offset(c.x - r * 0.62f, c.y - r * 0.32f)
                drawLine(Brush.linearGradient(listOf(Color.White, gold.copy(alpha = 0.65f), Color.Transparent), head, tail), head, tail, strokeWidth = thin * 1.6f, cap = StrokeCap.Round)
                drawCircle(Color.White, r * 0.045f, head)
            }
            else -> {
                // Corona Borealis curved star-crown + delicate celestial arc
                drawArc(
                    gold.copy(alpha = 0.24f),
                    startAngle = 15f, sweepAngle = 150f, useCenter = false,
                    topLeft = Offset(c.x - r * 0.82f, c.y - r * 0.62f),
                    size = Size(r * 1.64f, r * 1.24f),
                    style = Stroke(width = thin * 0.9f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.08f, r * 0.08f)))
                )
                val crown = List(7) { i ->
                    val a = Math.toRadians((20.0 + i * 23.3)).toFloat()
                    Offset(c.x + cos(a) * r * 0.72f, c.y - r * 0.14f + sin(a) * r * 0.56f)
                }
                for (i in 0 until crown.size - 1) {
                    drawLine(Color.White.copy(alpha = 0.32f), crown[i], crown[i + 1], thin)
                }
                crown.forEachIndexed { idx, p ->
                    val isCenter = idx == 3
                    val col = if (isCenter) gold else lerp(palette[idx % palette.size], Color.White, 0.45f)
                    val sr = r * (if (isCenter) 0.085f else 0.048f)
                    drawCircle(col.copy(alpha = 0.48f), sr * 3.2f, p)
                    drawCircle(Color.White, sr, p)
                    if (isCenter) drawStarSpikes(p, sr * 3.8f, thin * 1.1f, gold.copy(alpha = 0.9f))
                }
            }
        }
    }
}

// =================================================================================================
// 13. QUASAR (Punk / Experimental / Industrial family)
//    BASE      -> Classic skewed twin-jet quasar + triple shock rings
//    VARIANT_A -> Crackle-flare asymmetric jet quasar (Pop Punk / Skate / Hardcore)
//    VARIANT_B -> Counter-rotating dashed vortex core (Post-Hardcore / Goth / Industrial)
//    VARIANT_C -> Multi-axis prism shock quasar (Experimental / Noise / Avant-Garde)
// =================================================================================================

@Composable
private fun QuasarVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val tiltDeg = remember(item.id, variant) {
        when (variant) {
            SubgenreVariant.VARIANT_A -> -32f
            SubgenreVariant.VARIANT_B -> 12f
            else -> 26f + (abs(item.seed) % 28).toFloat()
        }
    }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val thin = (r * 0.02f).coerceAtLeast(1f)
        val p1 = palette[0]
        val p2 = palette[1 % palette.size]
        val pulse = 0.88f + 0.12f * sin(spin() * 4f * PI.toFloat())

        rotate(tiltDeg, pivot = c) {
            val jTop = Offset(c.x, c.y - r * 1.08f)
            val jBot = Offset(c.x, c.y + r * 1.08f)
            drawLine(Brush.linearGradient(listOf(Color.Transparent, p1.copy(alpha = 0.72f), Color.White, p1.copy(alpha = 0.72f), Color.Transparent), jTop, jBot), jTop, jBot, strokeWidth = r * 0.16f * pulse, cap = StrokeCap.Round)
            drawLine(Brush.linearGradient(listOf(Color.Transparent, Color.White, Color.Transparent), jTop, jBot), jTop, jBot, strokeWidth = thin * 2.0f, cap = StrokeCap.Round)

            // VARIANT_C: secondary perpendicular cross-jet
            if (variant == SubgenreVariant.VARIANT_C) {
                val jLeft = Offset(c.x - r * 0.85f, c.y)
                val jRight = Offset(c.x + r * 0.85f, c.y)
                drawLine(Brush.linearGradient(listOf(Color.Transparent, p2.copy(alpha = 0.7f), Color.White, p2.copy(alpha = 0.7f), Color.Transparent), jLeft, jRight), jLeft, jRight, strokeWidth = r * 0.08f, cap = StrokeCap.Round)
            }

            // VARIANT_A: jagged lightning crackle spikes off the core
            if (variant == SubgenreVariant.VARIANT_A) {
                val bolt = Path().apply {
                    moveTo(c.x - r * 0.55f, c.y - r * 0.25f)
                    lineTo(c.x - r * 0.22f, c.y - r * 0.05f)
                    lineTo(c.x + r * 0.18f, c.y + r * 0.14f)
                    lineTo(c.x + r * 0.58f, c.y - r * 0.12f)
                }
                drawPath(bolt, SpaceTheme.accent.copy(alpha = 0.85f), style = Stroke(width = thin * 1.4f, cap = StrokeCap.Round))
            }

            for (k in 0 until 3) {
                val rx = r * (0.48f + k * 0.18f)
                val ry = rx * (if (variant == SubgenreVariant.VARIANT_B) 0.55f else 0.30f)
                val col = if (k == 0) Color.White else if (k == 1) p1 else p2
                val dash = if (variant == SubgenreVariant.VARIANT_B) PathEffect.dashPathEffect(floatArrayOf(r * 0.14f, r * 0.08f)) else null
                rotate((k - 1) * 14f + spin() * 360f * 0.15f * (if (k % 2 == 0) 1f else -1f), pivot = c) {
                    drawOval(col.copy(alpha = 0.75f - k * 0.18f), Offset(c.x - rx, c.y - ry), Size(rx * 2f, ry * 2f), style = Stroke(width = thin * (1.8f - k * 0.35f), pathEffect = dash))
                }
            }

            drawCircle(Brush.radialGradient(listOf(Color.White, p1.copy(alpha = 0.7f), Color.Transparent), center = c, radius = r * 0.42f * pulse), r * 0.42f * pulse, c)
            drawCircle(Color.White, r * 0.14f, c)
            drawStarSpikes(c, r * 0.55f * pulse, thin * 1.3f, Color.White.copy(alpha = 0.9f))
        }
    }
}

// =================================================================================================
// 14. RINGED ICE WORLD (Disco / Funk / Vaporwave family)
//    BASE      -> Pearlescent ice sphere with 4 tilted rings + starlight glint
//    VARIANT_A -> Split-tilt dual iridescent neon ring system (Vaporwave / City Pop)
//    VARIANT_B -> Multi-glint diamond ring world (Nu-Disco / Boogie / Italo)
// =================================================================================================

@Composable
private fun RingedIceWorldVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val tiltDeg = remember(item.id) { -20f - (abs(item.seed) % 12).toFloat() }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.30f
        val p1 = if (variant == SubgenreVariant.VARIANT_A) Color(0xFF7AF0FF) else lerp(Color(0xFFC2E9FF), palette[0], 0.35f)
        val p2 = if (variant == SubgenreVariant.VARIANT_A) Color(0xFFFF7AD9) else lerp(Color(0xFFFFC4F0), palette[1 % palette.size], 0.35f)

        drawCircle(Brush.radialGradient(listOf(p1.copy(alpha = 0.32f), Color.Transparent), center = c, radius = r * 1.6f), r * 1.6f, c)

        fun drawRings(front: Boolean, angle: Float, scale: Float) {
            rotate(angle, pivot = c) {
                for (k in 0 until 4) {
                    val rx = r * (1.36f + k * 0.15f) * scale
                    val ry = rx * 0.28f
                    val col = if (k % 2 == 0) p1 else p2
                    drawArc(
                        col.copy(alpha = 0.72f - k * 0.12f),
                        startAngle = if (front) 0f else 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(c.x - rx, c.y - ry),
                        size = Size(rx * 2f, ry * 2f),
                        style = Stroke(width = r * (0.095f - k * 0.015f))
                    )
                }
            }
        }

        drawRings(front = false, angle = tiltDeg, scale = 1f)
        if (variant == SubgenreVariant.VARIANT_A) drawRings(front = false, angle = -tiltDeg * 0.8f, scale = 0.88f)

        drawCircle(
            Brush.radialGradient(
                0f to Color.White,
                0.45f to p1,
                0.85f to lerp(p2, Color(0xFF1A1C2C), 0.55f),
                1f to Color(0xFF0A0B12),
                center = Offset(c.x - r * 0.35f, c.y - r * 0.35f),
                radius = r * 1.45f
            ),
            radius = r,
            center = c
        )
        drawRings(front = true, angle = tiltDeg, scale = 1f)
        if (variant == SubgenreVariant.VARIANT_A) drawRings(front = true, angle = -tiltDeg * 0.8f, scale = 0.88f)

        rotate(tiltDeg, pivot = c) {
            val glintCount = if (variant == SubgenreVariant.VARIANT_B) 3 else 1
            for (g in 0 until glintCount) {
                val ang = spin() * 2f * PI.toFloat() + g * (2f * PI.toFloat() / glintCount)
                val gx = c.x + cos(ang) * r * 1.52f
                val gy = c.y + sin(ang) * r * 0.42f
                drawStarSpikes(Offset(gx, gy), r * 0.38f, (r * 0.04f).coerceAtLeast(1f), Color.White.copy(alpha = 0.9f))
                drawCircle(Color.White, r * 0.07f, Offset(gx, gy))
            }
        }
    }
}

// =================================================================================================
// 15. GLOBULAR CLUSTER (World / Traditional / Holiday family)
//    BASE      -> Classic dense spherical globular cluster
//    VARIANT_A -> Jewel Box cluster with ruby/sapphire/gold sparkling giant stars
//    VARIANT_B -> Double-core elliptical starlight mist cluster
// =================================================================================================

private data class GlobularStar(val x: Float, val y: Float, val r: Float, val alpha: Float, val colorIdx: Int, val jewel: Boolean)

@Composable
private fun GlobularClusterVisual(
    item: PlanetItem,
    variant: SubgenreVariant,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    isHero: Boolean,
    modifier: Modifier
) {
    val stars = remember(item.id, variant, isHero) {
        val rnd = Random(item.seed.toLong() xor 0x610B01L)
        val n = if (isHero) 240 else 130
        List(n) { i ->
            val ang = rnd.nextFloat() * 2f * PI.toFloat()
            val rad = (abs(rnd.nextGaussian().toFloat()) * 0.32f).coerceAtMost(0.96f)
            val isJewel = variant == SubgenreVariant.VARIANT_A && i < 5
            val sr = when {
                isJewel -> 0.048f + rnd.nextFloat() * 0.018f
                i < 6 -> 0.032f + rnd.nextFloat() * 0.018f
                else -> 0.008f + rnd.nextFloat() * 0.016f
            }
            val alpha = (1f - rad * 0.58f).coerceIn(0.22f, 0.98f)
            val ox = if (variant == SubgenreVariant.VARIANT_B && i % 2 == 0) 0.18f else if (variant == SubgenreVariant.VARIANT_B) -0.18f else 0f
            GlobularStar((cos(ang) * rad + ox).coerceIn(-0.95f, 0.95f), sin(ang) * rad, sr, alpha, i, isJewel)
        }
    }
    val jewelColors = listOf(Color(0xFFFF6B7A), Color(0xFF7CC8FF), SpaceTheme.accent, Color(0xFF7EFFB2), Color(0xFFD89EFF))
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f
        val warmCore = lerp(SpaceTheme.accent, palette[0], 0.25f)

        drawCircle(
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.65f), warmCore.copy(alpha = 0.28f), Color.Transparent), center = c, radius = r * 0.95f),
            radius = r * 0.95f,
            center = c
        )
        rotate(spin() * 360f * 0.12f, pivot = c) {
            stars.forEach { s ->
                val p = Offset(c.x + s.x * r, c.y + s.y * r)
                val col = if (s.jewel) jewelColors[s.colorIdx % jewelColors.size] else lerp(Color.White, palette[s.colorIdx % palette.size], 0.35f)
                if (s.jewel) {
                    drawCircle(col.copy(alpha = 0.45f), s.r * r * 2.8f, p)
                    drawStarSpikes(p, s.r * r * 3.5f, (s.r * r * 0.35f).coerceAtLeast(1f), col.copy(alpha = 0.85f))
                }
                drawCircle(col.copy(alpha = s.alpha), s.r * r, p)
            }
        }
    }
}
