package com.sunmusic.app.core.files

import android.content.Context
import com.sunmusic.app.core.database.ListenSessionDao
import com.sunmusic.app.core.database.PlaylistDao
import com.sunmusic.app.core.database.PlaylistEntity
import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.database.toDomain
import com.sunmusic.app.core.database.toEntity
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates Sun's built-in playable synthetic demo library mirroring the iOS demo catalog
 * (Aurora Vale, The Tidewaters, Kenji Sato, Mira Santos, Hollow Pines, Bassline Theory,
 * Prism, Of Mice & Men). Every demo song is written as a real playable 16-bit PCM WAV audio file.
 */
class DemoLibraryGenerator(
    private val context: Context,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val listenSessionDao: ListenSessionDao
) {
    private val populateMutex = Mutex()
    private data class DemoTrackSpec(
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val genre: String,
        val language: String,
        val year: Int,
        val trackNumber: Int,
        val durationSec: Int,
        val rootFreqHz: Double,
        val favorite: Boolean = false
    )

    private val demoSpecs = listOf(
        // Aurora Vale — Northern Lights (2015, 7 tracks)
        DemoTrackSpec("demo-av-nl-1", "First Light", "Aurora Vale", "Northern Lights", "Indie Pop", "English", 2015, 1, 32, 261.63, favorite = true),
        DemoTrackSpec("demo-av-nl-2", "Frostline", "Aurora Vale", "Northern Lights", "Indie Pop", "English", 2015, 2, 34, 293.66),
        DemoTrackSpec("demo-av-nl-3", "Pine & Glass", "Aurora Vale", "Northern Lights", "Indie Pop", "English", 2015, 3, 30, 329.63),
        DemoTrackSpec("demo-av-nl-4", "Polar Drift", "Aurora Vale", "Northern Lights", "Indie Pop", "English", 2015, 4, 36, 349.23, favorite = true),
        DemoTrackSpec("demo-av-nl-5", "Snowmelt", "Aurora Vale", "Northern Lights", "Indie Pop", "English", 2015, 5, 33, 392.00),
        DemoTrackSpec("demo-av-nl-6", "Winter Radio", "Aurora Vale", "Northern Lights", "Indie Pop", "English", 2015, 6, 35, 246.94),
        DemoTrackSpec("demo-av-nl-7", "Horizon Glow", "Aurora Vale", "Northern Lights", "Indie Pop", "English", 2015, 7, 38, 220.00),

        // Aurora Vale — Glass Rooms (2024)
        DemoTrackSpec("demo-av-gr-1", "Paper Planes", "Aurora Vale", "Glass Rooms", "Electronic", "English", 2024, 1, 34, 277.18, favorite = true),
        DemoTrackSpec("demo-av-gr-2", "Undertow", "Aurora Vale", "Glass Rooms", "Electronic", "English", 2024, 2, 41, 246.94, favorite = true),
        DemoTrackSpec("demo-av-gr-3", "Sunlit Corridor", "Aurora Vale", "Glass Rooms", "Electronic", "English", 2024, 3, 36, 311.13),

        // Aurora Vale — Satellite (Single) (2026)
        DemoTrackSpec("demo-av-sat-1", "Satellite", "Aurora Vale", "Satellite (Single)", "Electronic", "English", 2026, 1, 27, 329.63, favorite = true),

        // The Tidewaters — Salt & Cedar (2022)
        DemoTrackSpec("demo-tw-1", "Low Tide", "The Tidewaters", "Salt & Cedar", "Folk", "English", 2022, 1, 35, 196.00),
        DemoTrackSpec("demo-tw-2", "Harbor Bell", "The Tidewaters", "Salt & Cedar", "Folk", "English", 2022, 2, 33, 220.00),
        DemoTrackSpec("demo-tw-3", "Driftwood", "The Tidewaters", "Salt & Cedar", "Folk", "English", 2022, 3, 37, 246.94),

        // Prism — Refraction (2025)
        DemoTrackSpec("demo-pr-1", "Amber Spectrum", "Prism", "Refraction", "Synthwave", "English", 2025, 1, 32, 293.66),
        DemoTrackSpec("demo-pr-2", "Velvet Lens", "Prism", "Refraction", "Synthwave", "English", 2025, 2, 36, 349.23),

        // Of Mice & Men — Ampersand (2025)
        DemoTrackSpec("demo-om-1", "Static Pulse", "Of Mice & Men", "Ampersand", "Rock", "English", 2025, 1, 31, 164.81),
        DemoTrackSpec("demo-om-2", "Iron Echo", "Of Mice & Men", "Ampersand", "Rock", "English", 2025, 2, 35, 185.00),

        // Mira Santos — Calor (2018)
        DemoTrackSpec("demo-ms-1", "Brisa de Verano", "Mira Santos", "Calor", "Latin Indie", "Spanish", 2018, 1, 34, 261.63),
        DemoTrackSpec("demo-ms-2", "Luz Dorada", "Mira Santos", "Calor", "Latin Indie", "Spanish", 2018, 2, 36, 293.66),
        DemoTrackSpec("demo-ms-3", "Noche Clara", "Mira Santos", "Calor", "", "Spanish", 2018, 3, 32, 329.63),

        // Kenji Sato — Night Train (2017)
        DemoTrackSpec("demo-ks-1", "Shinjuku Rain", "Kenji Sato", "Night Train", "Ambient", "Japanese", 2017, 1, 38, 220.00),
        DemoTrackSpec("demo-ks-2", "Last Platform", "Kenji Sato", "Night Train", "Ambient", "Japanese", 2017, 2, 35, 246.94),
        DemoTrackSpec("demo-ks-3", "Neon Window", "Kenji Sato", "Night Train", "", "Japanese", 2017, 3, 33, 277.18),

        // Hollow Pines — Winter Static (2020)
        DemoTrackSpec("demo-hp-1", "Cedar Smoke", "Hollow Pines", "Winter Static", "Folk", "English", 2020, 1, 34, 196.00),
        DemoTrackSpec("demo-hp-2", "Lantern Trail", "Hollow Pines", "Winter Static", "Folk", "English", 2020, 2, 32, 233.08),
        DemoTrackSpec("demo-hp-3", "Quiet Ridge", "Hollow Pines", "Winter Static", "Folk", "English", 2020, 3, 36, 261.63),

        // Bassline Theory — Subsurface (2019)
        DemoTrackSpec("demo-bt-1", "Deep Current", "Bassline Theory", "Subsurface", "Electronic", "English", 2019, 1, 33, 146.83),
        DemoTrackSpec("demo-bt-2", "Analog Drift", "Bassline Theory", "Subsurface", "Electronic", "French", 2019, 2, 35, 174.61)
    )

    suspend fun populateDemoLibrary(): Int = populateMutex.withLock {
        withContext(Dispatchers.IO) {
            val demoDir = File(context.applicationContext.filesDir, "Music/Demo").apply { mkdirs() }
            val now = System.currentTimeMillis()
            val existingById = trackDao.getTracksBySourceRef("sun_demo_library")
                .associateBy { it.id }

            val entities = demoSpecs.mapIndexed { idx, spec ->
                currentCoroutineContext().ensureActive()
                val fileName = "${spec.id}.wav"
                val relativePath = "Demo/$fileName"
                val audioFile = File(demoDir, fileName)
                val expectedBytes = 44L + 22050L * spec.durationSec * 2L
                if (!audioFile.exists() || audioFile.length() != expectedBytes) {
                    writeAmbientChordWav(
                        file = audioFile,
                        durationSeconds = spec.durationSec,
                        rootFreqHz = spec.rootFreqHz
                    )
                }
                val existing = existingById[spec.id]
                val existingDomain = existing?.toDomain()
                Track(
                    id = spec.id,
                    relativePath = relativePath,
                    contentUri = null,
                    source = TrackSource.DEMO,
                    sourceRef = "sun_demo_library",
                    title = spec.title,
                    artist = spec.artist,
                    albumArtist = spec.artist,
                    album = spec.album,
                    genre = spec.genre,
                    genreOverride = existing?.genreOverride,
                    autoGenre = existing?.autoGenre,
                    suggestedGenre = existing?.suggestedGenre,
                    genreSuggestionConfidence = existing?.genreSuggestionConfidence,
                    genreSuggestionSource = existing?.genreSuggestionSource,
                    genreLookupKey = existing?.genreLookupKey,
                    genreLookupAt = existing?.genreLookupAt,
                    language = spec.language,
                    languageOverride = existing?.languageOverride,
                    year = spec.year,
                    trackNumber = spec.trackNumber,
                    durationMs = spec.durationSec * 1000L,
                    artworkKey = existing?.artworkKey,
                    favorite = existing?.favorite ?: spec.favorite,
                    favoritedAt = existing?.favoritedAt,
                    addedAt = existing?.addedAt ?: (now - ((demoSpecs.size - idx) * 60_000L)),
                    codec = "WAV",
                    sampleRate = 22050.0,
                    bitDepth = 16,
                    bitRateKbps = 352,
                    eqGainsDb = existingDomain?.eqGainsDb
                ).toEntity()
            }

            trackDao.upsertAll(entities)

            // Create starter playlist "Audit Mix" matching screenshot
            val auditMixId = "demo-playlist-audit-mix"
            playlistDao.upsertPlaylist(
                PlaylistEntity(
                    id = auditMixId,
                    name = "Audit Mix",
                    coverStyle = "cdr_classic",
                    createdAt = now - 86_400_000L,
                    updatedAt = now
                )
            )
            playlistDao.addTracksToPlaylist(
                playlistId = auditMixId,
                trackIds = listOf("demo-av-gr-2", "demo-av-gr-1", "demo-ks-1", "demo-ms-1"),
                now = now
            )

            // No listening history is seeded: stats only ever come from what this person plays on
            // their own phone, so every install starts with empty stats.
            entities.size
        }
    }

    /**
     * Synthesizes a gentle, warm electric-piano/pad chord progression into a valid 16-bit mono WAV.
     */
    private suspend fun writeAmbientChordWav(file: File, durationSeconds: Int, rootFreqHz: Double) {
        val sampleRate = 22050
        val totalSamples = sampleRate * durationSeconds
        val dataBytes = totalSamples * 2
        val chordSteps = arrayOf(
            doubleArrayOf(1.0, 1.25, 1.5, 1.875),      // Maj7
            doubleArrayOf(0.89, 1.12, 1.33, 1.68),     // vi7
            doubleArrayOf(0.75, 1.0, 1.25, 1.5),       // IV
            doubleArrayOf(0.84, 1.06, 1.26, 1.59)      // Vadd9
        )

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1) // PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataBytes)
        }.array()

        val tmpFile = File(file.parentFile, "${file.name}.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(tmpFile).use { out ->
                out.write(header)
                val chunkSamples = 4096
                val pcmBuffer = ByteArray(chunkSamples * 2)
                var written = 0
                while (written < totalSamples) {
                    currentCoroutineContext().ensureActive()
                    val count = minOf(chunkSamples, totalSamples - written)
                    for (i in 0 until count) {
                        val sampleIdx = written + i
                        val t = sampleIdx.toDouble() / sampleRate.toDouble()
                        val chordIdx = ((t / 4.0).toInt()) % chordSteps.size
                        val chord = chordSteps[chordIdx]
                        val localT = t % 4.0
                        val envelope = when {
                            localT < 0.25 -> localT / 0.25
                            localT > 3.5 -> (4.0 - localT) / 0.5
                            else -> 1.0
                        }.coerceIn(0.0, 1.0)

                        val fadeOut = if (t > durationSeconds - 1.5) {
                            ((durationSeconds - t) / 1.5).coerceIn(0.0, 1.0)
                        } else 1.0

                        var signal = 0.0
                        for (ratio in chord) {
                            val freq = rootFreqHz * ratio
                            signal += sin(2.0 * PI * freq * t) * 0.22
                            signal += sin(4.0 * PI * freq * t) * 0.04
                        }
                        // Gentle rhythmic pulse
                        val lfo = 0.82 + 0.18 * sin(2.0 * PI * 0.5 * t)
                        val sample = (signal * envelope * fadeOut * lfo * 14000.0)
                            .toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

                        pcmBuffer[i * 2] = (sample and 0xFF).toByte()
                        pcmBuffer[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
                    }
                    out.write(pcmBuffer, 0, count * 2)
                    written += count
                }
            }
            if (file.exists()) {
                file.delete()
            }
            if (!tmpFile.renameTo(file)) {
                tmpFile.copyTo(file, overwrite = true)
                tmpFile.delete()
            }
        } catch (ce: CancellationException) {
            tmpFile.delete()
            throw ce
        } catch (e: Exception) {
            tmpFile.delete()
            throw e
        }
    }
}
