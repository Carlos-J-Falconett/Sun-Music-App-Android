package com.sunmusic.app.ui.constellation

import java.text.Normalizer
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * One landmark star in a themed constellation template.
 *
 * Nodes are ordered by visual importance so taking the first `N` nodes (for an artist with `N` albums)
 * progressively refines the constellation from a minimal silhouette (3–5 stars) up to a rich 12-star
 * figure while keeping every subset connected:
 * - [parent] connects this node to an earlier node `< index` (unused for node 0).
 * - [splitEdge] optionally inserts this node cleanly in the middle of an earlier edge `(a, b)`,
 *   replacing `(a, b)` with `(a, index)` and `(index, b)` for smooth curves without extra crossing lines.
 */
internal data class MotifNode(
    val x: Float,
    val y: Float,
    val parent: Int = -1,
    val splitEdge: Pair<Int, Int>? = null
)

/** Resolved normalized points & edges for a specific album count `N`. */
internal data class MotifLayout(
    val points: List<Pair<Float, Float>>,
    val edges: List<Pair<Int, Int>>,
    val minPairwiseDist: Float,
    val width: Float,
    val height: Float
)

/**
 * Handcrafted pure star-and-line constellation motifs that match artist names or custom user picks.
 * All coordinates are authored in `x ∈ [-1.15, 1.15]`, `y ∈ [-0.92, 0.92]` with generous node
 * spacing so every motif up to 12 stars fits cleanly inside a sky region cell at `>= MIN_SPACING`.
 */
enum class ConstellationMotif(
    val displayName: String,
    val category: String,
    internal val nodes: List<MotifNode>,
    internal val extraEdges: List<Pair<Int, Int>> = emptyList()
) {
    DRAGON(
        displayName = "Dragon",
        category = "Mythical",
        nodes = listOf(
            MotifNode(-0.92f, -0.44f),                        // 0: snout / head
            MotifNode(-0.34f, -0.24f, parent = 0),            // 1: neck / shoulder
            MotifNode(-0.14f, -0.84f, parent = 1),            // 2: front wing tip
            MotifNode(0.22f, 0.06f, parent = 1),              // 3: torso / chest
            MotifNode(1.06f, 0.56f, parent = 3),              // 4: tail tip
            MotifNode(0.60f, -0.78f, parent = 2),             // 5: rear wing tip
            MotifNode(0.64f, 0.24f, splitEdge = 3 to 4),      // 6: sinuous mid-tail bend
            MotifNode(-0.68f, -0.88f, parent = 0),            // 7: dragon crest / horn
            MotifNode(-1.04f, 0.06f, parent = 0),             // 8: open lower jaw
            MotifNode(-0.22f, 0.42f, parent = 1),             // 9: front claw
            MotifNode(0.28f, 0.66f, parent = 3),              // 10: hind claw
            MotifNode(0.46f, -0.32f, parent = 5)              // 11: trailing wing strut
        ),
        extraEdges = listOf(2 to 3, 5 to 3, 11 to 3, 7 to 1)
    ),
    BUNNY(
        displayName = "Bunny",
        category = "Animals",
        nodes = listOf(
            MotifNode(-0.38f, -0.88f),                        // 0: left ear tip
            MotifNode(-0.16f, -0.24f, parent = 0),            // 1: head / brow
            MotifNode(0.22f, -0.88f, parent = 1),             // 2: right ear tip
            MotifNode(-0.62f, 0.04f, parent = 1),             // 3: nose / cheek
            MotifNode(0.32f, 0.16f, parent = 1),              // 4: upper back
            MotifNode(-0.24f, 0.52f, parent = 3),             // 5: front paws / chest
            MotifNode(0.76f, 0.50f, parent = 4),              // 6: haunch / rump
            MotifNode(0.26f, 0.74f, parent = 5),              // 7: hind foot
            MotifNode(1.04f, 0.08f, parent = 6),              // 8: fluffy cottontail
            MotifNode(-0.82f, -0.56f, parent = 0),            // 9: outer left ear curve
            MotifNode(0.66f, -0.54f, parent = 2),             // 10: outer right ear curve
            MotifNode(-0.68f, 0.66f, parent = 5)              // 11: ground / front toe
        ),
        extraEdges = listOf(4 to 5, 6 to 7, 1 to 5, 10 to 4)
    ),
    WOLF(
        displayName = "Wolf",
        category = "Animals",
        nodes = listOf(
            MotifNode(-0.96f, -0.46f),                        // 0: howling snout
            MotifNode(-0.38f, -0.32f, parent = 0),            // 1: brow / head
            MotifNode(-0.20f, -0.88f, parent = 1),            // 2: pointed ear
            MotifNode(0.14f, 0.08f, parent = 1),              // 3: chest / shoulder
            MotifNode(0.76f, 0.16f, parent = 3),              // 4: arched back
            MotifNode(-0.66f, 0.10f, parent = 0),             // 5: lower jaw / throat
            MotifNode(1.06f, 0.66f, parent = 4),              // 6: sweeping wolf tail
            MotifNode(-0.24f, 0.62f, parent = 3),             // 7: front leg
            MotifNode(0.56f, 0.72f, parent = 4),              // 8: hind leg
            MotifNode(0.32f, -0.68f, parent = 2),             // 9: back ear / ruff
            MotifNode(-0.86f, 0.68f, parent = 5),             // 10: outstretched forepaw
            MotifNode(0.92f, -0.36f, parent = 4)              // 11: raised tail tip
        ),
        extraEdges = listOf(5 to 3, 9 to 3, 7 to 8)
    ),
    BUTTERFLY(
        displayName = "Butterfly",
        category = "Animals",
        nodes = listOf(
            MotifNode(0.0f, -0.06f),                          // 0: thorax center
            MotifNode(-0.96f, -0.54f, parent = 0),            // 1: left upper wing tip
            MotifNode(0.96f, -0.54f, parent = 0),             // 2: right upper wing tip
            MotifNode(-0.64f, 0.56f, parent = 0),             // 3: left lower wing tip
            MotifNode(0.64f, 0.56f, parent = 0),              // 4: right lower wing tip
            MotifNode(0.0f, 0.62f, parent = 0),               // 5: lower body / abdomen
            MotifNode(-0.34f, -0.80f, parent = 0),            // 6: left antenna
            MotifNode(0.34f, -0.80f, parent = 0),             // 7: right antenna
            MotifNode(-1.02f, 0.08f, parent = 1),             // 8: left wing outer curve
            MotifNode(1.02f, 0.08f, parent = 2),              // 9: right wing outer curve
            MotifNode(-0.56f, -0.22f, parent = 1),            // 10: left wing inner spot
            MotifNode(0.56f, -0.22f, parent = 2)              // 11: right wing inner spot
        ),
        extraEdges = listOf(1 to 8, 8 to 3, 3 to 5, 2 to 9, 9 to 4, 4 to 5, 10 to 0, 11 to 0)
    ),
    OWL(
        displayName = "Owl",
        category = "Animals",
        nodes = listOf(
            MotifNode(0.0f, -0.34f),                          // 0: beak / brow center
            MotifNode(-0.54f, -0.84f, parent = 0),            // 1: left ear tuft
            MotifNode(0.54f, -0.84f, parent = 0),             // 2: right ear tuft
            MotifNode(-0.66f, 0.14f, parent = 1),             // 3: left wing edge
            MotifNode(0.66f, 0.14f, parent = 2),              // 4: right wing edge
            MotifNode(0.0f, 0.78f, parent = 3),               // 5: tail feather tip
            MotifNode(-0.46f, 0.68f, parent = 3),             // 6: left talon
            MotifNode(0.46f, 0.68f, parent = 4),              // 7: right talon
            MotifNode(0.0f, 0.22f, parent = 0),               // 8: chest center
            MotifNode(-1.06f, -0.26f, parent = 1),            // 9: left wing flare
            MotifNode(1.06f, -0.26f, parent = 2),             // 10: right wing flare
            MotifNode(0.0f, -0.88f, parent = 1)               // 11: crown top
        ),
        extraEdges = listOf(4 to 5, 3 to 8, 4 to 8, 8 to 5, 6 to 5, 7 to 5, 11 to 2, 9 to 3, 10 to 4)
    ),
    EAGLE(
        displayName = "Phoenix",
        category = "Mythical",
        nodes = listOf(
            MotifNode(0.0f, -0.06f),                          // 0: heart / chest
            MotifNode(-0.98f, -0.64f, parent = 0),            // 1: left wing tip
            MotifNode(0.98f, -0.64f, parent = 0),             // 2: right wing tip
            MotifNode(0.0f, -0.78f, parent = 0),              // 3: head / crest
            MotifNode(0.0f, 0.78f, parent = 0),               // 4: center tail plume
            MotifNode(-0.50f, -0.34f, splitEdge = 0 to 1),    // 5: left wing bend
            MotifNode(0.50f, -0.34f, splitEdge = 0 to 2),     // 6: right wing bend
            MotifNode(-0.56f, 0.56f, parent = 4),             // 7: left tail plume
            MotifNode(0.56f, 0.56f, parent = 4),              // 8: right tail plume
            MotifNode(-1.06f, -0.02f, parent = 1),            // 9: left trailing feather
            MotifNode(1.06f, -0.02f, parent = 2),             // 10: right trailing feather
            MotifNode(0.46f, -0.86f, parent = 3)              // 11: beak / crown flare
        ),
        extraEdges = listOf(5 to 3, 6 to 3, 7 to 0, 8 to 0, 9 to 5, 10 to 6)
    ),
    LION(
        displayName = "Lion",
        category = "Animals",
        nodes = listOf(
            MotifNode(-0.34f, -0.14f),                        // 0: face / mane center
            MotifNode(-0.88f, -0.56f, parent = 0),            // 1: upper mane / ear
            MotifNode(0.16f, -0.68f, parent = 0),             // 2: top mane crown
            MotifNode(-0.88f, 0.24f, parent = 0),             // 3: jaw / snout
            MotifNode(0.32f, 0.04f, parent = 0),              // 4: shoulders
            MotifNode(0.88f, 0.20f, parent = 4),              // 5: hindquarters
            MotifNode(-0.30f, 0.62f, parent = 0),             // 6: front paw
            MotifNode(0.48f, 0.68f, parent = 5),              // 7: hind paw
            MotifNode(1.06f, -0.38f, parent = 5),             // 8: tufted tail tip
            MotifNode(-0.36f, -0.86f, parent = 1),            // 9: mane top peak
            MotifNode(0.68f, -0.50f, parent = 2),             // 10: back mane flare
            MotifNode(-0.98f, 0.72f, parent = 3)              // 11: outstretched claw
        ),
        extraEdges = listOf(1 to 3, 2 to 4, 9 to 2, 10 to 4, 6 to 7)
    ),
    BEAR(
        displayName = "Bear",
        category = "Animals",
        nodes = listOf(
            MotifNode(-0.98f, -0.22f),                        // 0: snout
            MotifNode(-0.50f, -0.56f, parent = 0),            // 1: head / ear
            MotifNode(0.06f, -0.44f, parent = 1),             // 2: shoulder hump
            MotifNode(0.64f, -0.34f, parent = 2),             // 3: back / hip
            MotifNode(1.06f, 0.04f, parent = 3),              // 4: short tail / rump
            MotifNode(-0.36f, 0.14f, parent = 1),             // 5: chest
            MotifNode(-0.52f, 0.72f, parent = 5),             // 6: front paw
            MotifNode(0.24f, 0.66f, parent = 2),              // 7: mid-belly / foreleg
            MotifNode(0.86f, 0.68f, parent = 4),              // 8: hind paw
            MotifNode(-0.88f, 0.36f, parent = 0),             // 9: lower jaw
            MotifNode(-0.08f, -0.88f, parent = 1),            // 10: upper shoulder ridge
            MotifNode(0.44f, 0.18f, parent = 3)               // 11: flank
        ),
        extraEdges = listOf(5 to 2, 5 to 7, 11 to 7, 11 to 8, 9 to 5, 10 to 2)
    ),
    SCORPION(
        displayName = "Scorpion",
        category = "Animals",
        nodes = listOf(
            MotifNode(-0.26f, -0.28f),                        // 0: Antares heart
            MotifNode(-0.82f, -0.68f, parent = 0),            // 1: upper claw
            MotifNode(-0.88f, -0.06f, parent = 0),            // 2: lower claw
            MotifNode(0.22f, 0.12f, parent = 0),              // 3: mid body
            MotifNode(0.82f, 0.68f, parent = 3),              // 4: tail curve bottom
            MotifNode(1.06f, 0.10f, parent = 4),              // 5: curved stinger rise
            MotifNode(0.68f, -0.34f, parent = 5),             // 6: stinger tip
            MotifNode(0.28f, 0.68f, splitEdge = 3 to 4),      // 7: lower spine
            MotifNode(-0.44f, -0.86f, parent = 1),            // 8: upper pincer tip
            MotifNode(-1.06f, 0.44f, parent = 2),             // 9: lower pincer tip
            MotifNode(-0.24f, 0.48f, parent = 0),             // 10: left legs
            MotifNode(0.32f, -0.68f, parent = 0)              // 11: upper crest
        ),
        extraEdges = listOf(1 to 2, 10 to 3, 11 to 6)
    ),
    WHALE(
        displayName = "Whale",
        category = "Animals",
        nodes = listOf(
            MotifNode(-0.98f, 0.06f),                         // 0: nose / head front
            MotifNode(-0.56f, -0.48f, parent = 0),            // 1: forehead / brow
            MotifNode(0.08f, -0.44f, parent = 1),             // 2: arched back
            MotifNode(0.64f, 0.02f, parent = 2),              // 3: tail stock
            MotifNode(1.06f, -0.46f, parent = 3),             // 4: upper fluke
            MotifNode(1.02f, 0.56f, parent = 3),              // 5: lower fluke
            MotifNode(-0.46f, 0.36f, parent = 0),             // 6: belly
            MotifNode(0.14f, 0.38f, parent = 6),              // 7: lower flank
            MotifNode(-0.18f, 0.84f, parent = 6),             // 8: pectoral fin
            MotifNode(-0.62f, -0.92f, parent = 1),            // 9: water spout left
            MotifNode(-0.08f, -0.90f, parent = 1),            // 10: water spout right
            MotifNode(0.56f, -0.66f, parent = 2)              // 11: dorsal ridge
        ),
        extraEdges = listOf(7 to 3, 8 to 7, 11 to 3)
    ),
    HORSE(
        displayName = "Pegasus",
        category = "Mythical",
        nodes = listOf(
            MotifNode(-0.98f, -0.44f),                        // 0: muzzle
            MotifNode(-0.50f, -0.78f, parent = 0),            // 1: head / ears
            MotifNode(-0.22f, -0.14f, parent = 1),            // 2: shoulder / chest
            MotifNode(0.46f, -0.10f, parent = 2),             // 3: back / croup
            MotifNode(0.18f, -0.84f, parent = 2),             // 4: raised wing tip
            MotifNode(-0.66f, 0.50f, parent = 2),             // 5: prancing front leg
            MotifNode(0.86f, 0.58f, parent = 3),              // 6: galloping hind leg
            MotifNode(1.04f, -0.34f, parent = 3),             // 7: flowing tail
            MotifNode(-0.06f, 0.54f, parent = 2),             // 8: second front leg
            MotifNode(0.32f, 0.68f, parent = 3),              // 9: belly / rear leg
            MotifNode(0.74f, -0.82f, parent = 4),             // 10: rear wing tip
            MotifNode(-1.02f, 0.14f, parent = 0)              // 11: lower chin / bridle
        ),
        extraEdges = listOf(10 to 3, 8 to 9, 11 to 2)
    ),
    MONKEY(
        displayName = "Monkey",
        category = "Animals",
        nodes = listOf(
            MotifNode(-0.46f, -0.58f),                        // 0: head center
            MotifNode(-0.98f, -0.62f, parent = 0),            // 1: left ear
            MotifNode(0.06f, -0.76f, parent = 0),             // 2: right ear / crown
            MotifNode(-0.34f, 0.04f, parent = 0),             // 3: torso / chest
            MotifNode(0.24f, 0.24f, parent = 3),              // 4: lower back / hip
            MotifNode(0.86f, 0.12f, parent = 4),              // 5: tail curve out
            MotifNode(0.98f, -0.44f, parent = 5),             // 6: curled tail spiral up
            MotifNode(0.50f, -0.44f, parent = 6),             // 7: tail curl tip
            MotifNode(-0.88f, 0.18f, parent = 3),             // 8: reaching arm
            MotifNode(-0.50f, 0.68f, parent = 3),             // 9: front foot
            MotifNode(0.20f, 0.78f, parent = 4),              // 10: hind foot
            MotifNode(-0.98f, 0.72f, parent = 8)              // 11: hanging hand
        ),
        extraEdges = listOf(9 to 10, 2 to 3)
    ),
    SUN(
        displayName = "Sun",
        category = "Celestial",
        nodes = listOf(
            MotifNode(0.0f, -0.36f),                          // 0: solar disc top
            MotifNode(0.44f, 0.0f, parent = 0),               // 1: solar disc right
            MotifNode(0.0f, 0.36f, parent = 1),               // 2: solar disc bottom
            MotifNode(-0.44f, 0.0f, parent = 2),              // 3: solar disc left
            MotifNode(0.0f, -0.82f, parent = 0),              // 4: north ray
            MotifNode(0.94f, 0.0f, parent = 1),               // 5: east ray
            MotifNode(0.0f, 0.82f, parent = 2),               // 6: south ray
            MotifNode(-0.94f, 0.0f, parent = 3),              // 7: west ray
            MotifNode(0.74f, -0.64f, parent = 0),             // 8: NE ray
            MotifNode(0.74f, 0.64f, parent = 1),              // 9: SE ray
            MotifNode(-0.74f, 0.64f, parent = 2),             // 10: SW ray
            MotifNode(-0.74f, -0.64f, parent = 3)             // 11: NW ray
        ),
        extraEdges = listOf(3 to 0, 8 to 1, 9 to 2, 10 to 3, 11 to 0)
    ),
    CRESCENT(
        displayName = "Crescent Moon",
        category = "Celestial",
        nodes = listOf(
            MotifNode(0.38f, -0.80f),                         // 0: upper horn
            MotifNode(-0.56f, -0.52f, parent = 0),            // 1: upper outer arc
            MotifNode(-0.84f, 0.0f, parent = 1),              // 2: outer belly
            MotifNode(-0.56f, 0.52f, parent = 2),             // 3: lower outer arc
            MotifNode(0.38f, 0.80f, parent = 3),              // 4: lower horn
            MotifNode(-0.24f, 0.0f, parent = 0),              // 5: inner curve center
            MotifNode(0.62f, -0.02f, parent = 0),             // 6: companion evening star
            MotifNode(-0.04f, -0.44f, splitEdge = 0 to 5),    // 7: upper inner curve
            MotifNode(-0.04f, 0.44f, parent = 5),             // 8: lower inner curve
            MotifNode(0.96f, -0.50f, parent = 6),             // 9: upper starlight ray
            MotifNode(0.96f, 0.50f, parent = 6),              // 10: lower starlight ray
            MotifNode(1.12f, 0.0f, parent = 6)                // 11: east starlight tip
        ),
        extraEdges = listOf(5 to 4, 8 to 4)
    ),
    STAR(
        displayName = "Star",
        category = "Celestial",
        nodes = listOf(
            MotifNode(0.0f, -0.90f),                          // 0: top point
            MotifNode(0.92f, -0.24f, parent = 0),             // 1: right upper point
            MotifNode(0.58f, 0.82f, parent = 1),              // 2: right lower point
            MotifNode(-0.58f, 0.82f, parent = 2),             // 3: left lower point
            MotifNode(-0.92f, -0.24f, parent = 3),            // 4: left upper point
            MotifNode(0.0f, 0.04f, parent = 0),               // 5: center core
            MotifNode(0.36f, -0.36f, splitEdge = 0 to 1),     // 6: inner NE notch
            MotifNode(-0.36f, -0.36f, parent = 0),            // 7: inner NW notch
            MotifNode(0.46f, 0.24f, splitEdge = 1 to 2),      // 8: inner SE notch
            MotifNode(-0.46f, 0.24f, splitEdge = 3 to 4),     // 9: inner SW notch
            MotifNode(0.0f, 0.54f, splitEdge = 2 to 3),       // 10: inner bottom notch
            MotifNode(1.06f, -0.82f, parent = 1)              // 11: shooting star sparkle
        ),
        extraEdges = listOf(4 to 0, 7 to 4, 1 to 5, 2 to 5, 3 to 5, 4 to 5)
    ),
    FLAME(
        displayName = "Flame",
        category = "Elements",
        nodes = listOf(
            MotifNode(0.0f, -0.90f),                          // 0: flame apex
            MotifNode(-0.58f, -0.14f, parent = 0),            // 1: left body curve
            MotifNode(0.58f, -0.14f, parent = 0),             // 2: right body curve
            MotifNode(-0.48f, 0.52f, parent = 1),             // 3: left base
            MotifNode(0.48f, 0.52f, parent = 2),              // 4: right base
            MotifNode(0.0f, 0.84f, parent = 3),               // 5: bottom ember base
            MotifNode(0.0f, 0.14f, parent = 5),               // 6: inner flame tongue
            MotifNode(-0.54f, -0.74f, parent = 1),            // 7: left dancing lick
            MotifNode(0.56f, -0.72f, parent = 2),             // 8: right dancing lick
            MotifNode(-1.02f, 0.24f, parent = 1),             // 9: left outer spark
            MotifNode(1.02f, 0.24f, parent = 2),              // 10: right outer spark
            MotifNode(0.0f, -0.38f, parent = 6)               // 11: inner tip
        ),
        extraEdges = listOf(4 to 5, 6 to 3, 6 to 4, 11 to 0)
    ),
    WAVE(
        displayName = "Ocean Wave",
        category = "Elements",
        nodes = listOf(
            MotifNode(-1.06f, 0.42f),                         // 0: wave trough left
            MotifNode(-0.56f, -0.14f, parent = 0),            // 1: rising face
            MotifNode(-0.08f, -0.74f, parent = 1),            // 2: crest peak
            MotifNode(0.54f, -0.62f, parent = 2),             // 3: curling lip
            MotifNode(0.68f, -0.06f, parent = 3),             // 4: curl drop
            MotifNode(0.18f, 0.14f, parent = 4),              // 5: barrel center
            MotifNode(0.56f, 0.58f, parent = 0),              // 6: lower swell right
            MotifNode(1.08f, 0.44f, parent = 6),              // 7: trailing ripple
            MotifNode(-0.24f, 0.62f, splitEdge = 0 to 6),     // 8: base swell
            MotifNode(-0.62f, -0.78f, parent = 2),            // 9: sea spray left
            MotifNode(1.02f, -0.78f, parent = 3),             // 10: sea spray right
            MotifNode(-0.88f, 0.86f, parent = 0)              // 11: undertow
        ),
        extraEdges = listOf(5 to 1, 5 to 6)
    ),
    LIGHTNING(
        displayName = "Lightning",
        category = "Elements",
        nodes = listOf(
            MotifNode(0.38f, -0.90f),                         // 0: top cloud strike
            MotifNode(-0.26f, -0.22f, parent = 0),            // 1: first sharp bend left
            MotifNode(0.32f, -0.04f, parent = 1),             // 2: sharp zig right
            MotifNode(-0.34f, 0.88f, parent = 2),             // 3: ground strike tip
            MotifNode(0.06f, -0.56f, splitEdge = 0 to 1),     // 4: upper spine
            MotifNode(-0.02f, 0.42f, splitEdge = 2 to 3),     // 5: lower spine
            MotifNode(-0.84f, -0.44f, parent = 1),            // 6: left fork branch
            MotifNode(0.88f, -0.46f, parent = 0),             // 7: right cloud fork
            MotifNode(0.84f, 0.34f, parent = 2),              // 8: right spark branch
            MotifNode(-0.82f, 0.46f, parent = 5),             // 9: lower left fork
            MotifNode(0.28f, 0.86f, parent = 5),              // 10: ground splash right
            MotifNode(-0.30f, -0.88f, parent = 4)             // 11: upper cloud edge
        ),
        extraEdges = listOf(6 to 11, 7 to 2)
    ),
    MOUNTAIN(
        displayName = "Mountain",
        category = "Elements",
        nodes = listOf(
            MotifNode(-1.06f, 0.68f),                         // 0: left foot
            MotifNode(-0.32f, -0.82f, parent = 0),            // 1: main summit peak
            MotifNode(0.34f, 0.14f, parent = 1),              // 2: saddle valley
            MotifNode(0.68f, -0.48f, parent = 2),             // 3: twin secondary peak
            MotifNode(1.08f, 0.68f, parent = 3),              // 4: right foot
            MotifNode(-0.68f, -0.06f, splitEdge = 0 to 1),    // 5: left slope
            MotifNode(-0.18f, 0.68f, parent = 0),             // 6: valley floor left
            MotifNode(0.46f, 0.72f, parent = 6),              // 7: valley floor right
            MotifNode(-0.16f, -0.18f, parent = 1),            // 8: snow cap ridge
            MotifNode(-0.88f, -0.68f, parent = 1),            // 9: polar star above summit
            MotifNode(0.22f, -0.86f, parent = 1),             // 10: high cloud star
            MotifNode(1.04f, -0.82f, parent = 3)              // 11: eastern sky star
        ),
        extraEdges = listOf(7 to 4, 8 to 2, 8 to 5, 8 to 6)
    ),
    SNOWFLAKE(
        displayName = "Snowflake",
        category = "Elements",
        nodes = listOf(
            MotifNode(0.0f, 0.0f),                            // 0: crystal core
            MotifNode(0.0f, -0.88f, parent = 0),              // 1: 12 o'clock spoke
            MotifNode(0.84f, -0.44f, parent = 0),             // 2: 2 o'clock spoke
            MotifNode(0.84f, 0.44f, parent = 0),              // 3: 4 o'clock spoke
            MotifNode(0.0f, 0.88f, parent = 0),               // 4: 6 o'clock spoke
            MotifNode(-0.84f, 0.44f, parent = 0),             // 5: 8 o'clock spoke
            MotifNode(-0.84f, -0.44f, parent = 0),            // 6: 10 o'clock spoke
            MotifNode(-0.46f, -0.86f, parent = 1),            // 7: upper-left facet
            MotifNode(0.46f, -0.86f, parent = 1),             // 8: upper-right facet
            MotifNode(-0.46f, 0.86f, parent = 4),             // 9: lower-left facet
            MotifNode(0.46f, 0.86f, parent = 4),              // 10: lower-right facet
            MotifNode(1.12f, 0.0f, parent = 2)                // 11: eastern crystal tip
        ),
        extraEdges = listOf(7 to 6, 8 to 2, 9 to 5, 10 to 3, 11 to 3)
    ),
    CROWN(
        displayName = "Crown",
        category = "Royalty",
        nodes = listOf(
            MotifNode(-0.96f, 0.52f),                         // 0: left base corner
            MotifNode(-0.98f, -0.48f, parent = 0),            // 1: left peak
            MotifNode(-0.44f, 0.06f, parent = 1),             // 2: left valley
            MotifNode(0.0f, -0.82f, parent = 2),              // 3: center royal spire
            MotifNode(0.44f, 0.06f, parent = 3),              // 4: right valley
            MotifNode(0.98f, -0.48f, parent = 4),             // 5: right peak
            MotifNode(0.96f, 0.52f, parent = 5),              // 6: right base corner
            MotifNode(0.0f, 0.56f, splitEdge = 0 to 6),       // 7: center band jewel
            MotifNode(-0.48f, 0.72f, parent = 0),             // 8: lower left band trim
            MotifNode(0.48f, 0.72f, parent = 6),              // 9: lower right band trim
            MotifNode(-0.56f, -0.78f, parent = 1),            // 10: left floating jewel
            MotifNode(0.56f, -0.78f, parent = 5)              // 11: right floating jewel
        ),
        extraEdges = listOf(0 to 6, 8 to 7, 9 to 7, 10 to 3, 11 to 3)
    ),
    HEART(
        displayName = "Heart",
        category = "Symbols",
        nodes = listOf(
            MotifNode(0.0f, 0.86f),                           // 0: bottom point
            MotifNode(-0.88f, -0.06f, parent = 0),            // 1: left outer lobe
            MotifNode(0.88f, -0.06f, parent = 0),             // 2: right outer lobe
            MotifNode(-0.54f, -0.76f, parent = 1),            // 3: left top crest
            MotifNode(0.54f, -0.76f, parent = 2),             // 4: right top crest
            MotifNode(0.0f, -0.34f, parent = 3),              // 5: center cleft
            MotifNode(-0.48f, 0.46f, splitEdge = 0 to 1),     // 6: left lower curve
            MotifNode(0.48f, 0.46f, splitEdge = 0 to 2),      // 7: right lower curve
            MotifNode(0.0f, 0.24f, parent = 5),               // 8: inner heart glow
            MotifNode(-1.04f, -0.62f, parent = 3),            // 9: left sparkle
            MotifNode(1.04f, -0.62f, parent = 4),             // 10: right sparkle
            MotifNode(0.0f, -0.88f, parent = 5)               // 11: crown star above cleft
        ),
        extraEdges = listOf(5 to 4, 8 to 0)
    ),
    ROSE(
        displayName = "Rose",
        category = "Nature",
        nodes = listOf(
            MotifNode(0.0f, -0.36f),                          // 0: bloom center
            MotifNode(-0.56f, -0.74f, parent = 0),            // 1: upper-left petal
            MotifNode(0.56f, -0.74f, parent = 0),             // 2: upper-right petal
            MotifNode(0.0f, 0.20f, parent = 0),               // 3: calyx / top of stem
            MotifNode(0.0f, 0.86f, parent = 3),               // 4: stem base
            MotifNode(-0.74f, -0.18f, parent = 1),            // 5: outer left petal
            MotifNode(0.74f, -0.18f, parent = 2),             // 6: outer right petal
            MotifNode(0.58f, 0.56f, parent = 3),              // 7: right leaf
            MotifNode(-0.58f, 0.62f, parent = 4),             // 8: left leaf
            MotifNode(0.0f, -0.90f, parent = 1),              // 9: top crown petal
            MotifNode(-1.06f, -0.58f, parent = 5),            // 10: far left petal flare
            MotifNode(1.06f, -0.58f, parent = 6)              // 11: far right petal flare
        ),
        extraEdges = listOf(5 to 3, 6 to 3, 9 to 2, 7 to 4)
    ),
    TREE(
        displayName = "Tree",
        category = "Nature",
        nodes = listOf(
            MotifNode(0.0f, 0.86f),                           // 0: trunk base
            MotifNode(0.0f, 0.16f, parent = 0),               // 1: trunk fork
            MotifNode(0.0f, -0.86f, parent = 1),              // 2: treetop apex
            MotifNode(-0.84f, -0.22f, parent = 1),            // 3: left canopy branch
            MotifNode(0.84f, -0.22f, parent = 1),             // 4: right canopy branch
            MotifNode(-0.56f, -0.72f, parent = 2),            // 5: upper-left canopy
            MotifNode(0.56f, -0.72f, parent = 2),             // 6: upper-right canopy
            MotifNode(-0.62f, 0.78f, parent = 0),             // 7: left root
            MotifNode(0.62f, 0.78f, parent = 0),              // 8: right root
            MotifNode(-1.02f, 0.28f, parent = 3),             // 9: lower-left bough
            MotifNode(1.02f, 0.28f, parent = 4),              // 10: lower-right bough
            MotifNode(0.0f, -0.36f, splitEdge = 1 to 2)       // 11: heart of canopy
        ),
        extraEdges = listOf(5 to 3, 6 to 4, 3 to 11, 4 to 11)
    ),
    DIAMOND(
        displayName = "Diamond",
        category = "Symbols",
        nodes = listOf(
            MotifNode(0.0f, 0.88f),                           // 0: bottom pavilion tip
            MotifNode(-1.02f, -0.14f, parent = 0),            // 1: left girdle corner
            MotifNode(1.02f, -0.14f, parent = 0),             // 2: right girdle corner
            MotifNode(-0.56f, -0.82f, parent = 1),            // 3: top-left table
            MotifNode(0.56f, -0.82f, parent = 2),             // 4: top-right table
            MotifNode(0.0f, -0.14f, parent = 1),              // 5: center facet
            MotifNode(0.0f, -0.82f, splitEdge = 3 to 4),      // 6: top table center
            MotifNode(-0.52f, 0.42f, splitEdge = 0 to 1),     // 7: left pavilion facet
            MotifNode(0.52f, 0.42f, splitEdge = 0 to 2),      // 8: right pavilion facet
            MotifNode(-0.52f, -0.22f, parent = 3),            // 9: left star facet
            MotifNode(0.52f, -0.22f, parent = 4),             // 10: right star facet
            MotifNode(0.0f, 0.36f, parent = 5)                // 11: inner lower facet
        ),
        extraEdges = listOf(3 to 4, 5 to 2, 5 to 3, 5 to 4, 5 to 0, 11 to 0)
    ),
    ANGEL(
        displayName = "Angel",
        category = "Mythical",
        nodes = listOf(
            MotifNode(0.0f, -0.24f),                          // 0: heart / shoulders
            MotifNode(-0.98f, -0.58f, parent = 0),            // 1: left wing tip
            MotifNode(0.98f, -0.58f, parent = 0),             // 2: right wing tip
            MotifNode(0.0f, -0.84f, parent = 0),              // 3: halo / head
            MotifNode(0.0f, 0.78f, parent = 0),               // 4: robe hem center
            MotifNode(-0.96f, 0.04f, parent = 1),             // 5: left lower wing
            MotifNode(0.96f, 0.04f, parent = 2),              // 6: right lower wing
            MotifNode(-0.50f, 0.78f, parent = 4),             // 7: left robe corner
            MotifNode(0.50f, 0.78f, parent = 4),              // 8: right robe corner
            MotifNode(-0.48f, -0.78f, parent = 3),            // 9: halo left
            MotifNode(0.48f, -0.78f, parent = 3),             // 10: halo right
            MotifNode(0.0f, 0.28f, splitEdge = 0 to 4)        // 11: waist
        ),
        extraEdges = listOf(5 to 0, 6 to 0, 7 to 11, 8 to 11)
    ),
    SKULL(
        displayName = "Skull",
        category = "Symbols",
        nodes = listOf(
            MotifNode(0.0f, -0.86f),                          // 0: cranium top
            MotifNode(-0.86f, -0.44f, parent = 0),            // 1: left temple
            MotifNode(0.86f, -0.44f, parent = 0),             // 2: right temple
            MotifNode(-0.80f, 0.24f, parent = 1),             // 3: left cheekbone
            MotifNode(0.80f, 0.24f, parent = 2),              // 4: right cheekbone
            MotifNode(0.0f, 0.86f, parent = 3),               // 5: chin / jaw center
            MotifNode(-0.42f, -0.10f, parent = 1),            // 6: left eye socket
            MotifNode(0.42f, -0.10f, parent = 2),             // 7: right eye socket
            MotifNode(-0.48f, 0.72f, parent = 3),             // 8: left jaw
            MotifNode(0.48f, 0.72f, parent = 4),              // 9: right jaw
            MotifNode(0.0f, 0.34f, parent = 6),               // 10: nasal bridge
            MotifNode(0.0f, -0.38f, parent = 0)               // 11: brow center
        ),
        extraEdges = listOf(4 to 5, 8 to 5, 9 to 5, 10 to 7, 11 to 6, 11 to 7)
    ),
    SWORD(
        displayName = "Sword",
        category = "Symbols",
        nodes = listOf(
            MotifNode(0.0f, -0.88f),                          // 0: blade tip
            MotifNode(0.0f, 0.26f, parent = 0),               // 1: hilt / crossguard center
            MotifNode(-0.68f, 0.26f, parent = 1),             // 2: left crossguard tip
            MotifNode(0.68f, 0.26f, parent = 1),              // 3: right crossguard tip
            MotifNode(0.0f, 0.86f, parent = 1),               // 4: pommel
            MotifNode(0.0f, -0.32f, splitEdge = 0 to 1),      // 5: mid-blade fuller
            MotifNode(-0.46f, -0.52f, parent = 0),            // 6: left blade gleam
            MotifNode(0.46f, -0.52f, parent = 0),             // 7: right blade gleam
            MotifNode(-1.04f, -0.06f, parent = 2),            // 8: left guard flare
            MotifNode(1.04f, -0.06f, parent = 3),             // 9: right guard flare
            MotifNode(-0.46f, 0.74f, parent = 4),             // 10: pommel left spark
            MotifNode(0.46f, 0.74f, parent = 4)               // 11: pommel right spark
        ),
        extraEdges = listOf(6 to 2, 7 to 3)
    ),
    GUITAR(
        displayName = "Guitar",
        category = "Music",
        nodes = listOf(
            MotifNode(1.06f, -0.82f),                         // 0: headstock tip
            MotifNode(0.26f, -0.20f, parent = 0),             // 1: neck / body joint
            MotifNode(-0.22f, 0.18f, parent = 1),             // 2: soundhole center
            MotifNode(-0.96f, 0.12f, parent = 2),             // 3: upper bout left
            MotifNode(-1.02f, 0.78f, parent = 3),             // 4: bottom bout left
            MotifNode(-0.22f, 0.84f, parent = 4),             // 5: bottom bout right
            MotifNode(0.38f, 0.42f, parent = 5),              // 6: lower bout waist
            MotifNode(0.66f, -0.51f, splitEdge = 0 to 1),     // 7: mid-neck fret
            MotifNode(-0.34f, -0.36f, parent = 1),            // 8: upper bout shoulder
            MotifNode(0.38f, -0.88f, parent = 0),             // 9: tuning peg top
            MotifNode(1.10f, -0.26f, parent = 0),             // 10: tuning peg side
            MotifNode(-0.62f, 0.48f, parent = 2)              // 11: bridge
        ),
        extraEdges = listOf(6 to 1, 8 to 3, 11 to 4, 11 to 5)
    ),
    HOURGLASS(
        displayName = "Hourglass",
        category = "Symbols",
        nodes = listOf(
            MotifNode(0.0f, -0.06f),                          // 0: narrow waist
            MotifNode(-0.92f, -0.86f, parent = 0),            // 1: top-left corner
            MotifNode(0.92f, -0.86f, parent = 0),             // 2: top-right corner
            MotifNode(-0.92f, 0.86f, parent = 0),             // 3: bottom-left corner
            MotifNode(0.92f, 0.86f, parent = 0),              // 4: bottom-right corner
            MotifNode(0.0f, -0.86f, splitEdge = 1 to 2),      // 5: top rim center
            MotifNode(0.0f, 0.86f, splitEdge = 3 to 4),       // 6: bottom rim center
            MotifNode(-0.52f, -0.46f, splitEdge = 0 to 1),    // 7: upper-left glass
            MotifNode(0.52f, -0.46f, splitEdge = 0 to 2),     // 8: upper-right glass
            MotifNode(-0.52f, 0.42f, splitEdge = 0 to 3),     // 9: lower-left glass
            MotifNode(0.52f, 0.42f, splitEdge = 0 to 4),      // 10: lower-right glass
            MotifNode(0.0f, 0.40f, parent = 0)                // 11: falling sand grain
        ),
        extraEdges = listOf(1 to 2, 3 to 4, 11 to 6)
    );

    /**
     * Builds the progressive star coordinates and connected edge list for an artist with [starCount]
     * stars (clamped to `1..nodes.size`).
     */
    internal fun layoutForCount(starCount: Int): MotifLayout {
        val n = starCount.coerceIn(1, nodes.size)
        val pts = (0 until n).map { nodes[it].x to nodes[it].y }
        val edgeSet = LinkedHashSet<Pair<Int, Int>>()
        fun addEdge(a: Int, b: Int) {
            if (a == b || a !in 0 until n || b !in 0 until n) return
            val canonical = if (a < b) a to b else b to a
            edgeSet += canonical
        }
        fun removeEdge(a: Int, b: Int) {
            val canonical = if (a < b) a to b else b to a
            edgeSet.remove(canonical)
        }

        // First attach base tree edges & extra closed-shape chords among active nodes
        for (i in 1 until n) {
            val node = nodes[i]
            if (node.splitEdge == null && node.parent in 0 until i) {
                addEdge(node.parent, i)
            }
        }
        for ((a, b) in extraEdges) {
            if (a in 0 until n && b in 0 until n) {
                addEdge(a, b)
            }
        }
        // Apply curve-refinement split edges in order (replacing direct chord with smooth bend)
        for (i in 1 until n) {
            val split = nodes[i].splitEdge ?: continue
            val (a, b) = split
            if (a in 0 until i && b in 0 until i) {
                removeEdge(a, b)
                addEdge(a, i)
                addEdge(i, b)
            } else if (nodes[i].parent in 0 until i) {
                addEdge(nodes[i].parent, i)
            }
        }

        var minDist = Float.MAX_VALUE
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val d = hypot(pts[i].first - pts[j].first, pts[i].second - pts[j].second)
                if (d < minDist) minDist = d
            }
        }
        if (minDist == Float.MAX_VALUE) minDist = 1f

        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        pts.forEach { (x, y) ->
            minX = min(minX, x); maxX = max(maxX, x)
            minY = min(minY, y); maxY = max(maxY, y)
        }
        return MotifLayout(
            points = pts,
            edges = edgeSet.toList(),
            minPairwiseDist = minDist,
            width = max(0.1f, maxX - minX),
            height = max(0.1f, maxY - minY)
        )
    }
}

/**
 * Matches artist names to a themed [ConstellationMotif] (with strict word-boundary matching so
 * short keywords like `"mar"` or `"cat"` never misfire inside unrelated names), plus support for
 * explicit per-artist overrides saved in Settings.
 */
object ConstellationMotifs {
    /** Sentinel stored when a user explicitly disables a themed shape for an artist. */
    const val OVERRIDE_PROCEDURAL = "PROCEDURAL"

    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    fun byWireName(wire: String?): ConstellationMotif? =
        wire?.let { w -> ConstellationMotif.entries.firstOrNull { it.name.equals(w, ignoreCase = true) } }

    /**
     * Resolves the effective motif for an artist, honoring [overrideWire] (`null` = auto-match from
     * [artistName], [OVERRIDE_PROCEDURAL] = force procedural, or a [ConstellationMotif.name]).
     */
    fun resolve(artistName: String, overrideWire: String? = null): ConstellationMotif? {
        if (overrideWire != null) {
            if (overrideWire.equals(OVERRIDE_PROCEDURAL, ignoreCase = true)) return null
            byWireName(overrideWire)?.let { return it }
        }
        return match(artistName)
    }

    /** Auto-matches [artistName] against curated iconic artists and multilingual name keywords. */
    fun match(artistName: String): ConstellationMotif? {
        val folded = fold(artistName)
        if (folded.isEmpty()) return null

        // 1. Exact curated artist emblems (most specific)
        EXACT_ARTISTS[folded]?.let { return it }

        // 2. Exact whole-word token matches (English, Spanish, French, Japanese, Korean)
        val tokens = folded.split(' ').filter { it.isNotEmpty() }
        for (tok in tokens) {
            EXACT_KEYWORDS[tok]?.let { return it }
        }

        // 3. Safe long-root compound matches (length >= 5, prevents substring false positives like "lamar" -> "mar")
        for (tok in tokens) {
            if (tok.length < 5) continue
            for ((root, motif) in COMPOUND_ROOTS) {
                if (tok.contains(root)) return motif
            }
        }
        return null
    }

    private fun fold(raw: String): String {
        val nfd = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val stripped = COMBINING_MARKS.replace(nfd, "")
        return NON_ALNUM.replace(stripped.lowercase(), " ").trim()
    }

    private val EXACT_ARTISTS: Map<String, ConstellationMotif> = mapOf(
        // Mythical & Animals
        "drake" to ConstellationMotif.DRAGON,
        "imagine dragons" to ConstellationMotif.DRAGON,
        "dragonforce" to ConstellationMotif.DRAGON,
        "pendragon" to ConstellationMotif.DRAGON,
        "king gizzard and the lizard wizard" to ConstellationMotif.DRAGON,
        "king gizzard the lizard wizard" to ConstellationMotif.DRAGON,
        "jay chou" to ConstellationMotif.DRAGON,
        "bad bunny" to ConstellationMotif.BUNNY,
        "newjeans" to ConstellationMotif.BUNNY,
        "new jeans" to ConstellationMotif.BUNNY,
        "frightened rabbit" to ConstellationMotif.BUNNY,
        "snoop dogg" to ConstellationMotif.WOLF,
        "fleet foxes" to ConstellationMotif.WOLF,
        "los lobos" to ConstellationMotif.WOLF,
        "shakira" to ConstellationMotif.WOLF,
        "babymetal" to ConstellationMotif.WOLF,
        "mariah carey" to ConstellationMotif.BUTTERFLY,
        "olivia rodrigo" to ConstellationMotif.BUTTERFLY,
        "post malone" to ConstellationMotif.BUTTERFLY,
        "tyler the creator" to ConstellationMotif.BUTTERFLY,
        "sza" to ConstellationMotif.BUTTERFLY,
        "paramore" to ConstellationMotif.BUTTERFLY,
        "owl city" to ConstellationMotif.OWL,
        "ovo sound" to ConstellationMotif.OWL,
        "phoenix" to ConstellationMotif.EAGLE,
        "peso pluma" to ConstellationMotif.EAGLE,
        "twenty one pilots" to ConstellationMotif.EAGLE,
        "foo fighters" to ConstellationMotif.EAGLE,
        "sheryl crow" to ConstellationMotif.EAGLE,
        "counting crows" to ConstellationMotif.EAGLE,
        "the byrds" to ConstellationMotif.EAGLE,
        "doja cat" to ConstellationMotif.LION,
        "pinkpantheress" to ConstellationMotif.LION,
        "kings of leon" to ConstellationMotif.LION,
        "arijit singh" to ConstellationMotif.LION,
        "kanye west" to ConstellationMotif.BEAR,
        "ye" to ConstellationMotif.BEAR,
        "grizzly bear" to ConstellationMotif.BEAR,
        "scorpions" to ConstellationMotif.SCORPION,
        "whitesnake" to ConstellationMotif.SCORPION,
        "gojira" to ConstellationMotif.WHALE,
        "phish" to ConstellationMotif.WHALE,
        "tame impala" to ConstellationMotif.HORSE,
        "megan thee stallion" to ConstellationMotif.HORSE,
        "deftones" to ConstellationMotif.HORSE,
        "vicente fernandez" to ConstellationMotif.HORSE,
        "arctic monkeys" to ConstellationMotif.MONKEY,
        "gorillaz" to ConstellationMotif.MONKEY,
        "the monkees" to ConstellationMotif.MONKEY,

        // Celestial & Elements
        "luis miguel" to ConstellationMotif.SUN,
        "the beatles" to ConstellationMotif.SUN,
        "empire of the sun" to ConstellationMotif.SUN,
        "solange" to ConstellationMotif.SUN,
        "pink floyd" to ConstellationMotif.CRESCENT,
        "yoasobi" to ConstellationMotif.CRESCENT,
        "selena" to ConstellationMotif.CRESCENT,
        "ariana grande" to ConstellationMotif.CRESCENT,
        "the weeknd" to ConstellationMotif.STAR,
        "david bowie" to ConstellationMotif.STAR,
        "daft punk" to ConstellationMotif.STAR,
        "bts" to ConstellationMotif.STAR,
        "rauw alejandro" to ConstellationMotif.STAR,
        "lady gaga" to ConstellationMotif.STAR,
        "bruno mars" to ConstellationMotif.STAR,
        "nirvana" to ConstellationMotif.STAR,
        "muse" to ConstellationMotif.STAR,
        "zoe" to ConstellationMotif.STAR,
        "gustavo cerati" to ConstellationMotif.STAR,
        "juan gabriel" to ConstellationMotif.STAR,
        "kenshi yonezu" to ConstellationMotif.STAR,
        "radwimps" to ConstellationMotif.STAR,
        "travis scott" to ConstellationMotif.FLAME,
        "led zeppelin" to ConstellationMotif.FLAME,
        "red hot chili peppers" to ConstellationMotif.FLAME,
        "fall out boy" to ConstellationMotif.FLAME,
        "arcade fire" to ConstellationMotif.FLAME,
        "anitta" to ConstellationMotif.FLAME,
        "chayanne" to ConstellationMotif.FLAME,
        "lisa" to ConstellationMotif.FLAME,
        "frank ocean" to ConstellationMotif.WAVE,
        "beach house" to ConstellationMotif.WAVE,
        "the beach boys" to ConstellationMotif.WAVE,
        "mana" to ConstellationMotif.WAVE,
        "ac dc" to ConstellationMotif.LIGHTNING,
        "acdc" to ConstellationMotif.LIGHTNING,
        "metallica" to ConstellationMotif.LIGHTNING,
        "eminem" to ConstellationMotif.LIGHTNING,
        "linkin park" to ConstellationMotif.LIGHTNING,
        "the strokes" to ConstellationMotif.LIGHTNING,
        "j balvin" to ConstellationMotif.LIGHTNING,
        "stray kids" to ConstellationMotif.LIGHTNING,
        "one ok rock" to ConstellationMotif.LIGHTNING,
        "rolling stones" to ConstellationMotif.MOUNTAIN,
        "the rolling stones" to ConstellationMotif.MOUNTAIN,
        "system of a down" to ConstellationMotif.MOUNTAIN,
        "lauryn hill" to ConstellationMotif.MOUNTAIN,
        "coldplay" to ConstellationMotif.SNOWFLAKE,
        "snow patrol" to ConstellationMotif.SNOWFLAKE,
        "ice cube" to ConstellationMotif.SNOWFLAKE,
        "ice spice" to ConstellationMotif.SNOWFLAKE,

        // Royalty, Nature & Music Symbols
        "queen" to ConstellationMotif.CROWN,
        "prince" to ConstellationMotif.CROWN,
        "beyonce" to ConstellationMotif.CROWN,
        "lorde" to ConstellationMotif.CROWN,
        "michael jackson" to ConstellationMotif.CROWN,
        "elvis presley" to ConstellationMotif.CROWN,
        "kendrick lamar" to ConstellationMotif.CROWN,
        "j cole" to ConstellationMotif.CROWN,
        "lana del rey" to ConstellationMotif.CROWN,
        "blackpink" to ConstellationMotif.CROWN,
        "romeo santos" to ConstellationMotif.CROWN,
        "daddy yankee" to ConstellationMotif.CROWN,
        "marc anthony" to ConstellationMotif.CROWN,
        "maluma" to ConstellationMotif.CROWN,
        "jose jose" to ConstellationMotif.CROWN,
        "king gnu" to ConstellationMotif.CROWN,
        "taylor swift" to ConstellationMotif.HEART,
        "adele" to ConstellationMotif.HEART,
        "twice" to ConstellationMotif.HEART,
        "karol g" to ConstellationMotif.HEART,
        "enrique iglesias" to ConstellationMotif.HEART,
        "kiss" to ConstellationMotif.HEART,
        "rosalia" to ConstellationMotif.ROSE,
        "rose" to ConstellationMotif.ROSE,
        "guns n roses" to ConstellationMotif.ROSE,
        "red velvet" to ConstellationMotif.ROSE,
        "natalia lafourcade" to ConstellationMotif.ROSE,
        "mon laferte" to ConstellationMotif.ROSE,
        "ado" to ConstellationMotif.ROSE,
        "green day" to ConstellationMotif.TREE,
        "fleetwood mac" to ConstellationMotif.TREE,
        "feid" to ConstellationMotif.TREE,
        "nujabes" to ConstellationMotif.TREE,
        "rihanna" to ConstellationMotif.DIAMOND,
        "dua lipa" to ConstellationMotif.DIAMOND,
        "pearl jam" to ConstellationMotif.DIAMOND,
        "los angeles azules" to ConstellationMotif.ANGEL,
        "santana" to ConstellationMotif.ANGEL,
        "evanescence" to ConstellationMotif.ANGEL,
        "billie eilish" to ConstellationMotif.SKULL,
        "playboi carti" to ConstellationMotif.SKULL,
        "black sabbath" to ConstellationMotif.SKULL,
        "slipknot" to ConstellationMotif.SKULL,
        "my chemical romance" to ConstellationMotif.SKULL,
        "misfits" to ConstellationMotif.SKULL,
        "ghost" to ConstellationMotif.SKULL,
        "mago de oz" to ConstellationMotif.SKULL,
        "iron maiden" to ConstellationMotif.SWORD,
        "slayer" to ConstellationMotif.SWORD,
        "21 savage" to ConstellationMotif.SWORD,
        "celia cruz" to ConstellationMotif.SWORD,
        "soda stereo" to ConstellationMotif.GUITAR,
        "radiohead" to ConstellationMotif.GUITAR,
        "ed sheeran" to ConstellationMotif.GUITAR,
        "juanes" to ConstellationMotif.GUITAR,
        "hans zimmer" to ConstellationMotif.GUITAR,
        "joe hisaishi" to ConstellationMotif.GUITAR,
        "official hige dandism" to ConstellationMotif.GUITAR,
        "future" to ConstellationMotif.HOURGLASS,
        "tool" to ConstellationMotif.HOURGLASS,
        "dream theater" to ConstellationMotif.HOURGLASS,
        "blink 182" to ConstellationMotif.HOURGLASS
    )

    private val EXACT_KEYWORDS: Map<String, ConstellationMotif> = mapOf(
        // Dragon
        "drake" to ConstellationMotif.DRAGON, "dragon" to ConstellationMotif.DRAGON, "dragons" to ConstellationMotif.DRAGON,
        "wyvern" to ConstellationMotif.DRAGON, "wyrm" to ConstellationMotif.DRAGON, "hydra" to ConstellationMotif.DRAGON,
        "lizard" to ConstellationMotif.DRAGON, "ryu" to ConstellationMotif.DRAGON, "tatsu" to ConstellationMotif.DRAGON,
        // Bunny
        "bunny" to ConstellationMotif.BUNNY, "rabbit" to ConstellationMotif.BUNNY, "rabbits" to ConstellationMotif.BUNNY,
        "conejo" to ConstellationMotif.BUNNY, "conejito" to ConstellationMotif.BUNNY, "hare" to ConstellationMotif.BUNNY,
        "usagi" to ConstellationMotif.BUNNY, "tokki" to ConstellationMotif.BUNNY,
        // Wolf
        "wolf" to ConstellationMotif.WOLF, "wolves" to ConstellationMotif.WOLF, "lobo" to ConstellationMotif.WOLF,
        "lobos" to ConstellationMotif.WOLF, "fox" to ConstellationMotif.WOLF, "foxes" to ConstellationMotif.WOLF,
        "zorro" to ConstellationMotif.WOLF, "hound" to ConstellationMotif.WOLF, "dog" to ConstellationMotif.WOLF,
        "dogg" to ConstellationMotif.WOLF, "perro" to ConstellationMotif.WOLF, "coyote" to ConstellationMotif.WOLF,
        "jackal" to ConstellationMotif.WOLF, "okami" to ConstellationMotif.WOLF,
        // Butterfly
        "butterfly" to ConstellationMotif.BUTTERFLY, "butterflies" to ConstellationMotif.BUTTERFLY,
        "mariposa" to ConstellationMotif.BUTTERFLY, "mariposas" to ConstellationMotif.BUTTERFLY,
        "moth" to ConstellationMotif.BUTTERFLY, "papillon" to ConstellationMotif.BUTTERFLY,
        "wing" to ConstellationMotif.BUTTERFLY, "wings" to ConstellationMotif.BUTTERFLY, "alas" to ConstellationMotif.BUTTERFLY,
        // Owl
        "owl" to ConstellationMotif.OWL, "owls" to ConstellationMotif.OWL, "buho" to ConstellationMotif.OWL,
        "lechuza" to ConstellationMotif.OWL, "fukuro" to ConstellationMotif.OWL,
        // Phoenix / Eagle / Bird
        "phoenix" to ConstellationMotif.EAGLE, "fenix" to ConstellationMotif.EAGLE,
        "eagle" to ConstellationMotif.EAGLE, "eagles" to ConstellationMotif.EAGLE, "aguila" to ConstellationMotif.EAGLE,
        "hawk" to ConstellationMotif.EAGLE, "falcon" to ConstellationMotif.EAGLE, "halcon" to ConstellationMotif.EAGLE,
        "crow" to ConstellationMotif.EAGLE, "crows" to ConstellationMotif.EAGLE, "raven" to ConstellationMotif.EAGLE,
        "cuervo" to ConstellationMotif.EAGLE, "swan" to ConstellationMotif.EAGLE, "cisne" to ConstellationMotif.EAGLE,
        "dove" to ConstellationMotif.EAGLE, "paloma" to ConstellationMotif.EAGLE, "bird" to ConstellationMotif.EAGLE,
        "birds" to ConstellationMotif.EAGLE, "pajaro" to ConstellationMotif.EAGLE, "sparrow" to ConstellationMotif.EAGLE,
        "condor" to ConstellationMotif.EAGLE, "pluma" to ConstellationMotif.EAGLE, "tori" to ConstellationMotif.EAGLE,
        // Lion / Cat
        "lion" to ConstellationMotif.LION, "lions" to ConstellationMotif.LION, "leon" to ConstellationMotif.LION,
        "tiger" to ConstellationMotif.LION, "tigers" to ConstellationMotif.LION, "tigre" to ConstellationMotif.LION,
        "cat" to ConstellationMotif.LION, "cats" to ConstellationMotif.LION, "gato" to ConstellationMotif.LION,
        "panther" to ConstellationMotif.LION, "pantera" to ConstellationMotif.LION, "jaguar" to ConstellationMotif.LION,
        "leopard" to ConstellationMotif.LION, "puma" to ConstellationMotif.LION, "lynx" to ConstellationMotif.LION,
        "cheetah" to ConstellationMotif.LION, "kitty" to ConstellationMotif.LION, "neko" to ConstellationMotif.LION,
        // Bear
        "bear" to ConstellationMotif.BEAR, "bears" to ConstellationMotif.BEAR, "oso" to ConstellationMotif.BEAR,
        "panda" to ConstellationMotif.BEAR, "grizzly" to ConstellationMotif.BEAR, "kuma" to ConstellationMotif.BEAR,
        // Scorpion / Snake
        "scorpion" to ConstellationMotif.SCORPION, "scorpions" to ConstellationMotif.SCORPION,
        "escorpion" to ConstellationMotif.SCORPION, "spider" to ConstellationMotif.SCORPION,
        "arana" to ConstellationMotif.SCORPION, "cobra" to ConstellationMotif.SCORPION,
        "viper" to ConstellationMotif.SCORPION, "snake" to ConstellationMotif.SCORPION,
        "serpiente" to ConstellationMotif.SCORPION, "vibora" to ConstellationMotif.SCORPION,
        // Whale / Ocean creature
        "whale" to ConstellationMotif.WHALE, "whales" to ConstellationMotif.WHALE, "ballena" to ConstellationMotif.WHALE,
        "dolphin" to ConstellationMotif.WHALE, "delfin" to ConstellationMotif.WHALE, "shark" to ConstellationMotif.WHALE,
        "tiburon" to ConstellationMotif.WHALE, "fish" to ConstellationMotif.WHALE, "orca" to ConstellationMotif.WHALE,
        "kraken" to ConstellationMotif.WHALE, "leviathan" to ConstellationMotif.WHALE, "kujira" to ConstellationMotif.WHALE,
        // Horse / Pegasus / Deer
        "horse" to ConstellationMotif.HORSE, "horses" to ConstellationMotif.HORSE, "caballo" to ConstellationMotif.HORSE,
        "pegasus" to ConstellationMotif.HORSE, "unicorn" to ConstellationMotif.HORSE, "unicornio" to ConstellationMotif.HORSE,
        "stallion" to ConstellationMotif.HORSE, "mustang" to ConstellationMotif.HORSE, "pony" to ConstellationMotif.HORSE,
        "deer" to ConstellationMotif.HORSE, "stag" to ConstellationMotif.HORSE, "impala" to ConstellationMotif.HORSE,
        "venado" to ConstellationMotif.HORSE,
        // Monkey
        "monkey" to ConstellationMotif.MONKEY, "monkeys" to ConstellationMotif.MONKEY, "mono" to ConstellationMotif.MONKEY,
        "ape" to ConstellationMotif.MONKEY, "apes" to ConstellationMotif.MONKEY, "gorilla" to ConstellationMotif.MONKEY,
        "gorillaz" to ConstellationMotif.MONKEY,
        // Sun
        "sun" to ConstellationMotif.SUN, "sol" to ConstellationMotif.SUN, "solar" to ConstellationMotif.SUN,
        "sunshine" to ConstellationMotif.SUN, "sunrise" to ConstellationMotif.SUN, "sunset" to ConstellationMotif.SUN,
        "dawn" to ConstellationMotif.SUN, "amanecer" to ConstellationMotif.SUN, "helios" to ConstellationMotif.SUN,
        "apollo" to ConstellationMotif.SUN, "taiyou" to ConstellationMotif.SUN,
        // Crescent Moon
        "moon" to ConstellationMotif.CRESCENT, "luna" to ConstellationMotif.CRESCENT, "lune" to ConstellationMotif.CRESCENT,
        "lunar" to ConstellationMotif.CRESCENT, "crescent" to ConstellationMotif.CRESCENT,
        "midnight" to ConstellationMotif.CRESCENT, "medianoche" to ConstellationMotif.CRESCENT,
        "night" to ConstellationMotif.CRESCENT, "noche" to ConstellationMotif.CRESCENT,
        "eclipse" to ConstellationMotif.CRESCENT, "twilight" to ConstellationMotif.CRESCENT,
        "nocturne" to ConstellationMotif.CRESCENT, "tsuki" to ConstellationMotif.CRESCENT,
        // Star
        "star" to ConstellationMotif.STAR, "stars" to ConstellationMotif.STAR, "estrella" to ConstellationMotif.STAR,
        "estrellas" to ConstellationMotif.STAR, "stellar" to ConstellationMotif.STAR, "nova" to ConstellationMotif.STAR,
        "supernova" to ConstellationMotif.STAR, "astro" to ConstellationMotif.STAR, "cosmic" to ConstellationMotif.STAR,
        "cosmos" to ConstellationMotif.STAR, "galaxy" to ConstellationMotif.STAR, "galaxia" to ConstellationMotif.STAR,
        "nebula" to ConstellationMotif.STAR, "comet" to ConstellationMotif.STAR, "cometa" to ConstellationMotif.STAR,
        "meteor" to ConstellationMotif.STAR, "orbit" to ConstellationMotif.STAR, "planet" to ConstellationMotif.STAR,
        "planeta" to ConstellationMotif.STAR, "space" to ConstellationMotif.STAR, "sky" to ConstellationMotif.STAR,
        "cielo" to ConstellationMotif.STAR, "hoshi" to ConstellationMotif.STAR,
        // Flame
        "fire" to ConstellationMotif.FLAME, "fuego" to ConstellationMotif.FLAME, "flame" to ConstellationMotif.FLAME,
        "flames" to ConstellationMotif.FLAME, "llama" to ConstellationMotif.FLAME, "blaze" to ConstellationMotif.FLAME,
        "burn" to ConstellationMotif.FLAME, "ember" to ConstellationMotif.FLAME, "inferno" to ConstellationMotif.FLAME,
        "ash" to ConstellationMotif.FLAME, "ashes" to ConstellationMotif.FLAME, "smoke" to ConstellationMotif.FLAME,
        "volcano" to ConstellationMotif.FLAME, "lava" to ConstellationMotif.FLAME, "spark" to ConstellationMotif.FLAME,
        // Wave
        "wave" to ConstellationMotif.WAVE, "waves" to ConstellationMotif.WAVE, "ola" to ConstellationMotif.WAVE,
        "ocean" to ConstellationMotif.WAVE, "oceano" to ConstellationMotif.WAVE, "sea" to ConstellationMotif.WAVE,
        "mar" to ConstellationMotif.WAVE, "tide" to ConstellationMotif.WAVE, "marea" to ConstellationMotif.WAVE,
        "water" to ConstellationMotif.WAVE, "agua" to ConstellationMotif.WAVE, "river" to ConstellationMotif.WAVE,
        "rio" to ConstellationMotif.WAVE, "rain" to ConstellationMotif.WAVE, "lluvia" to ConstellationMotif.WAVE,
        "surf" to ConstellationMotif.WAVE, "beach" to ConstellationMotif.WAVE, "playa" to ConstellationMotif.WAVE,
        "island" to ConstellationMotif.WAVE, "isla" to ConstellationMotif.WAVE,
        // Lightning
        "lightning" to ConstellationMotif.LIGHTNING, "thunder" to ConstellationMotif.LIGHTNING,
        "rayo" to ConstellationMotif.LIGHTNING, "trueno" to ConstellationMotif.LIGHTNING,
        "electric" to ConstellationMotif.LIGHTNING, "electrico" to ConstellationMotif.LIGHTNING,
        "bolt" to ConstellationMotif.LIGHTNING, "volt" to ConstellationMotif.LIGHTNING,
        "flash" to ConstellationMotif.LIGHTNING, "storm" to ConstellationMotif.LIGHTNING,
        "tormenta" to ConstellationMotif.LIGHTNING, "shock" to ConstellationMotif.LIGHTNING,
        // Mountain
        "mountain" to ConstellationMotif.MOUNTAIN, "mountains" to ConstellationMotif.MOUNTAIN,
        "montana" to ConstellationMotif.MOUNTAIN, "peak" to ConstellationMotif.MOUNTAIN,
        "summit" to ConstellationMotif.MOUNTAIN, "alpine" to ConstellationMotif.MOUNTAIN,
        "sierra" to ConstellationMotif.MOUNTAIN, "hill" to ConstellationMotif.MOUNTAIN,
        "hills" to ConstellationMotif.MOUNTAIN, "canyon" to ConstellationMotif.MOUNTAIN,
        "valley" to ConstellationMotif.MOUNTAIN, "valle" to ConstellationMotif.MOUNTAIN,
        "stone" to ConstellationMotif.MOUNTAIN, "stones" to ConstellationMotif.MOUNTAIN,
        "piedra" to ConstellationMotif.MOUNTAIN, "earth" to ConstellationMotif.MOUNTAIN,
        "tierra" to ConstellationMotif.MOUNTAIN,
        // Snowflake
        "snow" to ConstellationMotif.SNOWFLAKE, "nieve" to ConstellationMotif.SNOWFLAKE,
        "ice" to ConstellationMotif.SNOWFLAKE, "hielo" to ConstellationMotif.SNOWFLAKE,
        "frost" to ConstellationMotif.SNOWFLAKE, "winter" to ConstellationMotif.SNOWFLAKE,
        "invierno" to ConstellationMotif.SNOWFLAKE, "cold" to ConstellationMotif.SNOWFLAKE,
        "frio" to ConstellationMotif.SNOWFLAKE, "arctic" to ConstellationMotif.SNOWFLAKE,
        "glacier" to ConstellationMotif.SNOWFLAKE, "crystal" to ConstellationMotif.SNOWFLAKE,
        "cristal" to ConstellationMotif.SNOWFLAKE, "frozen" to ConstellationMotif.SNOWFLAKE,
        "yuki" to ConstellationMotif.SNOWFLAKE,
        // Crown
        "king" to ConstellationMotif.CROWN, "kings" to ConstellationMotif.CROWN, "rey" to ConstellationMotif.CROWN,
        "reyes" to ConstellationMotif.CROWN, "queen" to ConstellationMotif.CROWN, "queens" to ConstellationMotif.CROWN,
        "reina" to ConstellationMotif.CROWN, "prince" to ConstellationMotif.CROWN, "principe" to ConstellationMotif.CROWN,
        "princess" to ConstellationMotif.CROWN, "princesa" to ConstellationMotif.CROWN,
        "royal" to ConstellationMotif.CROWN, "crown" to ConstellationMotif.CROWN, "corona" to ConstellationMotif.CROWN,
        "emperor" to ConstellationMotif.CROWN, "empress" to ConstellationMotif.CROWN,
        "lord" to ConstellationMotif.CROWN, "lorde" to ConstellationMotif.CROWN, "duke" to ConstellationMotif.CROWN,
        "monarch" to ConstellationMotif.CROWN, "throne" to ConstellationMotif.CROWN, "trono" to ConstellationMotif.CROWN,
        // Heart
        "heart" to ConstellationMotif.HEART, "hearts" to ConstellationMotif.HEART, "corazon" to ConstellationMotif.HEART,
        "love" to ConstellationMotif.HEART, "amor" to ConstellationMotif.HEART, "amores" to ConstellationMotif.HEART,
        "valentine" to ConstellationMotif.HEART, "cupid" to ConstellationMotif.HEART, "cupido" to ConstellationMotif.HEART,
        "kiss" to ConstellationMotif.HEART, "beso" to ConstellationMotif.HEART, "sweet" to ConstellationMotif.HEART,
        "honey" to ConstellationMotif.HEART, "kokoro" to ConstellationMotif.HEART, "sarang" to ConstellationMotif.HEART,
        // Rose
        "rose" to ConstellationMotif.ROSE, "roses" to ConstellationMotif.ROSE, "rosa" to ConstellationMotif.ROSE,
        "rosas" to ConstellationMotif.ROSE, "flower" to ConstellationMotif.ROSE, "flowers" to ConstellationMotif.ROSE,
        "flor" to ConstellationMotif.ROSE, "flores" to ConstellationMotif.ROSE, "blossom" to ConstellationMotif.ROSE,
        "bloom" to ConstellationMotif.ROSE, "petal" to ConstellationMotif.ROSE, "lily" to ConstellationMotif.ROSE,
        "lotus" to ConstellationMotif.ROSE, "daisy" to ConstellationMotif.ROSE, "orchid" to ConstellationMotif.ROSE,
        "violet" to ConstellationMotif.ROSE, "sakura" to ConstellationMotif.ROSE, "hana" to ConstellationMotif.ROSE,
        "garden" to ConstellationMotif.ROSE, "jardin" to ConstellationMotif.ROSE,
        // Tree
        "tree" to ConstellationMotif.TREE, "trees" to ConstellationMotif.TREE, "arbol" to ConstellationMotif.TREE,
        "forest" to ConstellationMotif.TREE, "bosque" to ConstellationMotif.TREE, "wood" to ConstellationMotif.TREE,
        "woods" to ConstellationMotif.TREE, "leaf" to ConstellationMotif.TREE, "leaves" to ConstellationMotif.TREE,
        "hoja" to ConstellationMotif.TREE, "pine" to ConstellationMotif.TREE, "oak" to ConstellationMotif.TREE,
        "willow" to ConstellationMotif.TREE, "palm" to ConstellationMotif.TREE, "palma" to ConstellationMotif.TREE,
        "jungle" to ConstellationMotif.TREE, "selva" to ConstellationMotif.TREE, "green" to ConstellationMotif.TREE,
        "verde" to ConstellationMotif.TREE, "mori" to ConstellationMotif.TREE,
        // Diamond
        "diamond" to ConstellationMotif.DIAMOND, "diamonds" to ConstellationMotif.DIAMOND,
        "diamante" to ConstellationMotif.DIAMOND, "gem" to ConstellationMotif.DIAMOND,
        "jewel" to ConstellationMotif.DIAMOND, "joya" to ConstellationMotif.DIAMOND,
        "gold" to ConstellationMotif.DIAMOND, "oro" to ConstellationMotif.DIAMOND,
        "silver" to ConstellationMotif.DIAMOND, "plata" to ConstellationMotif.DIAMOND,
        "pearl" to ConstellationMotif.DIAMOND, "perla" to ConstellationMotif.DIAMOND,
        "ruby" to ConstellationMotif.DIAMOND, "emerald" to ConstellationMotif.DIAMOND,
        "sapphire" to ConstellationMotif.DIAMOND, "jade" to ConstellationMotif.DIAMOND,
        "amber" to ConstellationMotif.DIAMOND,
        // Angel
        "angel" to ConstellationMotif.ANGEL, "angels" to ConstellationMotif.ANGEL, "angeles" to ConstellationMotif.ANGEL,
        "seraph" to ConstellationMotif.ANGEL, "halo" to ConstellationMotif.ANGEL,
        "saint" to ConstellationMotif.ANGEL, "santo" to ConstellationMotif.ANGEL, "santa" to ConstellationMotif.ANGEL,
        "divine" to ConstellationMotif.ANGEL, "heaven" to ConstellationMotif.ANGEL, "tenshi" to ConstellationMotif.ANGEL,
        // Skull / Ghost
        "skull" to ConstellationMotif.SKULL, "skulls" to ConstellationMotif.SKULL, "calavera" to ConstellationMotif.SKULL,
        "skeleton" to ConstellationMotif.SKULL, "bone" to ConstellationMotif.SKULL, "bones" to ConstellationMotif.SKULL,
        "ghost" to ConstellationMotif.SKULL, "ghosts" to ConstellationMotif.SKULL, "fantasma" to ConstellationMotif.SKULL,
        "phantom" to ConstellationMotif.SKULL, "shadow" to ConstellationMotif.SKULL, "sombra" to ConstellationMotif.SKULL,
        "death" to ConstellationMotif.SKULL, "muerte" to ConstellationMotif.SKULL, "dead" to ConstellationMotif.SKULL,
        "reaper" to ConstellationMotif.SKULL, "demon" to ConstellationMotif.SKULL, "devil" to ConstellationMotif.SKULL,
        "diablo" to ConstellationMotif.SKULL, "vampire" to ConstellationMotif.SKULL,
        // Sword
        "sword" to ConstellationMotif.SWORD, "espada" to ConstellationMotif.SWORD, "blade" to ConstellationMotif.SWORD,
        "knife" to ConstellationMotif.SWORD, "dagger" to ConstellationMotif.SWORD, "knight" to ConstellationMotif.SWORD,
        "warrior" to ConstellationMotif.SWORD, "guerrero" to ConstellationMotif.SWORD,
        "samurai" to ConstellationMotif.SWORD, "ninja" to ConstellationMotif.SWORD,
        "spear" to ConstellationMotif.SWORD, "spears" to ConstellationMotif.SWORD,
        "arrow" to ConstellationMotif.SWORD, "flecha" to ConstellationMotif.SWORD,
        "shield" to ConstellationMotif.SWORD, "cross" to ConstellationMotif.SWORD, "cruz" to ConstellationMotif.SWORD,
        "iron" to ConstellationMotif.SWORD, "steel" to ConstellationMotif.SWORD, "savage" to ConstellationMotif.SWORD,
        // Guitar / Music
        "guitar" to ConstellationMotif.GUITAR, "guitarra" to ConstellationMotif.GUITAR,
        "lyre" to ConstellationMotif.GUITAR, "harp" to ConstellationMotif.GUITAR, "violin" to ConstellationMotif.GUITAR,
        "piano" to ConstellationMotif.GUITAR, "symphony" to ConstellationMotif.GUITAR,
        "orchestra" to ConstellationMotif.GUITAR, "orquesta" to ConstellationMotif.GUITAR,
        "stereo" to ConstellationMotif.GUITAR, "radio" to ConstellationMotif.GUITAR,
        "melody" to ConstellationMotif.GUITAR, "vinyl" to ConstellationMotif.GUITAR,
        // Hourglass / Time
        "time" to ConstellationMotif.HOURGLASS, "tiempo" to ConstellationMotif.HOURGLASS,
        "clock" to ConstellationMotif.HOURGLASS, "reloj" to ConstellationMotif.HOURGLASS,
        "eternal" to ConstellationMotif.HOURGLASS, "infinity" to ConstellationMotif.HOURGLASS,
        "infinito" to ConstellationMotif.HOURGLASS, "forever" to ConstellationMotif.HOURGLASS,
        "future" to ConstellationMotif.HOURGLASS, "futuro" to ConstellationMotif.HOURGLASS,
        "chrono" to ConstellationMotif.HOURGLASS, "dream" to ConstellationMotif.HOURGLASS,
        "dreams" to ConstellationMotif.HOURGLASS, "sueno" to ConstellationMotif.HOURGLASS
    )

    // Unambiguous >= 5-char roots that safely match inside compound words (e.g. "DragonForce", "Wolfmother", "Radiohead", "Soundgarden", "Coldplay", "Starset", "Whitesnake")
    private val COMPOUND_ROOTS: List<Pair<String, ConstellationMotif>> = listOf(
        "dragon" to ConstellationMotif.DRAGON,
        "bunny" to ConstellationMotif.BUNNY,
        "rabbit" to ConstellationMotif.BUNNY,
        "butterfly" to ConstellationMotif.BUTTERFLY,
        "mariposa" to ConstellationMotif.BUTTERFLY,
        "phoenix" to ConstellationMotif.EAGLE,
        "eagle" to ConstellationMotif.EAGLE,
        "falcon" to ConstellationMotif.EAGLE,
        "raven" to ConstellationMotif.EAGLE,
        "panther" to ConstellationMotif.LION,
        "tiger" to ConstellationMotif.LION,
        "scorpion" to ConstellationMotif.SCORPION,
        "snake" to ConstellationMotif.SCORPION,
        "spider" to ConstellationMotif.SCORPION,
        "whale" to ConstellationMotif.WHALE,
        "shark" to ConstellationMotif.WHALE,
        "dolphin" to ConstellationMotif.WHALE,
        "pegasus" to ConstellationMotif.HORSE,
        "unicorn" to ConstellationMotif.HORSE,
        "horse" to ConstellationMotif.HORSE,
        "monkey" to ConstellationMotif.MONKEY,
        "gorilla" to ConstellationMotif.MONKEY,
        "wolf" to ConstellationMotif.WOLF,
        "lunar" to ConstellationMotif.CRESCENT,
        "eclipse" to ConstellationMotif.CRESCENT,
        "midnight" to ConstellationMotif.CRESCENT,
        "solar" to ConstellationMotif.SUN,
        "sunshine" to ConstellationMotif.SUN,
        "stellar" to ConstellationMotif.STAR,
        "galaxy" to ConstellationMotif.STAR,
        "nebula" to ConstellationMotif.STAR,
        "comet" to ConstellationMotif.STAR,
        "astro" to ConstellationMotif.STAR,
        "flame" to ConstellationMotif.FLAME,
        "inferno" to ConstellationMotif.FLAME,
        "ocean" to ConstellationMotif.WAVE,
        "lightning" to ConstellationMotif.LIGHTNING,
        "thunder" to ConstellationMotif.LIGHTNING,
        "storm" to ConstellationMotif.LIGHTNING,
        "electric" to ConstellationMotif.LIGHTNING,
        "mountain" to ConstellationMotif.MOUNTAIN,
        "crystal" to ConstellationMotif.SNOWFLAKE,
        "frost" to ConstellationMotif.SNOWFLAKE,
        "winter" to ConstellationMotif.SNOWFLAKE,
        "glacier" to ConstellationMotif.SNOWFLAKE,
        "crown" to ConstellationMotif.CROWN,
        "heart" to ConstellationMotif.HEART,
        "corazon" to ConstellationMotif.HEART,
        "flower" to ConstellationMotif.ROSE,
        "blossom" to ConstellationMotif.ROSE,
        "garden" to ConstellationMotif.ROSE,
        "sakura" to ConstellationMotif.ROSE,
        "forest" to ConstellationMotif.TREE,
        "diamond" to ConstellationMotif.DIAMOND,
        "angel" to ConstellationMotif.ANGEL,
        "skull" to ConstellationMotif.SKULL,
        "ghost" to ConstellationMotif.SKULL,
        "phantom" to ConstellationMotif.SKULL,
        "shadow" to ConstellationMotif.SKULL,
        "vampire" to ConstellationMotif.SKULL,
        "sword" to ConstellationMotif.SWORD,
        "blade" to ConstellationMotif.SWORD,
        "knight" to ConstellationMotif.SWORD,
        "guitar" to ConstellationMotif.GUITAR,
        "radio" to ConstellationMotif.GUITAR,
        "dream" to ConstellationMotif.HOURGLASS
    )
}
