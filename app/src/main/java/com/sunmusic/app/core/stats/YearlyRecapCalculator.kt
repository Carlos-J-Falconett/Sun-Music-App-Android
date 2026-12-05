package com.sunmusic.app.core.stats

import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.Track
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

data class RecapRankedEntry(
    val name: String,
    val subtitle: String = "",
    val playCount: Int,
    val totalDurationMs: Long,
    val artworkKey: String? = null,
    val trackId: String? = null
)

data class YearlyRecap(
    val year: Int,
    val generatedAtMs: Long,
    val isFinalized: Boolean,
    val totalMinutes: Int,
    val songsPlayed: Int,
    val uniqueArtists: Int,
    val uniqueTracks: Int,
    val activeDays: Int,
    val longestStreakDays: Int,
    val peakMonthName: String,
    val peakMonthPlays: Int,
    val peakDayIso: String = "",
    val peakDayPlays: Int = 0,
    val peakTimeOfDayLabel: String = "",
    val personalityTitle: String = "",
    val personalitySubtitle: String = "",
    val topArtists: List<RecapRankedEntry>,
    val topTracks: List<RecapRankedEntry>,
    val topAlbums: List<RecapRankedEntry>,
    val topGenres: List<RecapRankedEntry>
) {
    val hasActivity: Boolean get() = songsPlayed > 0 || totalMinutes > 0

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

object YearlyRecapCalculator {

    private fun isActiveListeningSession(session: ListenSession): Boolean =
        session.qualifiedPlay || session.durationHeardMs.coerceAtLeast(0L) >= 30_000L

    fun isYearUnlocked(
        year: Int,
        today: LocalDate = LocalDate.now(),
        previewCurrentYearEarly: Boolean = false
    ): Boolean = when {
        year < today.year -> true
        year == today.year -> today.monthValue == 12 || previewCurrentYearEarly
        else -> false
    }

    fun yearsWithSessions(
        sessions: List<ListenSession>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Set<Int> {
        val years = LinkedHashSet<Int>()
        for (s in sessions) {
            if (s.startedAt <= nowMillis && isActiveListeningSession(s)) {
                val y = Instant.ofEpochMilli(s.startedAt).atZone(zoneId).year
                if (y in 2000..2100) years += y
            }
        }
        return years
    }

    fun computeForYear(
        year: Int,
        sessions: List<ListenSession>,
        tracks: List<Track> = emptyList(),
        artistArtworkByName: Map<String, String?> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): YearlyRecap? {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val yearSessions = sessions.filter { s ->
            s.startedAt <= nowMillis && Instant.ofEpochMilli(s.startedAt).atZone(zoneId).year == year
        }
        val qualified = yearSessions.filter { it.qualifiedPlay }
        val totalMs = yearSessions.sumOf { it.durationHeardMs.coerceAtLeast(0L) }
        val totalMinutes = ((totalMs + 30_000L) / 60_000L).toInt()
        if (qualified.isEmpty() && totalMinutes == 0) return null

        // Build lookup maps for artwork resolution so top artists, tracks, and albums carry artwork keys
        val trackById = tracks.associateBy { it.id }
        val trackArtByTitleArtist = HashMap<String, String>()
        val albumArtByAlbumArtist = HashMap<String, String>()
        val artistFallbackArt = HashMap<String, String>()
        for (t in tracks) {
            val art = t.artworkKey?.takeIf { it.isNotBlank() } ?: continue
            val normArtist = t.artist.trim().lowercase(Locale.ROOT)
            val normOwner = t.ownerArtist.trim().lowercase(Locale.ROOT)
            val normTitle = t.title.trim().lowercase(Locale.ROOT)
            val normAlbum = t.album.trim().lowercase(Locale.ROOT)
            trackArtByTitleArtist.putIfAbsent("$normTitle::$normArtist", art)
            if (normOwner != normArtist) trackArtByTitleArtist.putIfAbsent("$normTitle::$normOwner", art)
            if (normAlbum.isNotEmpty()) {
                albumArtByAlbumArtist.putIfAbsent("$normAlbum::$normOwner", art)
                albumArtByAlbumArtist.putIfAbsent("$normAlbum::$normArtist", art)
            }
            artistFallbackArt.putIfAbsent(normOwner, art)
            artistFallbackArt.putIfAbsent(normArtist, art)
        }
        val artistCustomArt = artistArtworkByName.entries
            .mapNotNull { (k, v) -> v?.takeIf { it.isNotBlank() }?.let { k.trim().lowercase(Locale.ROOT) to it } }
            .toMap()

        val activeDates = LinkedHashSet<LocalDate>()
        val playsByDay = HashMap<LocalDate, Int>()
        val playsByMonth = IntArray(13) // 1..12
        var morningPlays = 0   // 05:00..11:59
        var afternoonPlays = 0 // 12:00..17:59
        var eveningPlays = 0   // 18:00..21:59
        var lateNightPlays = 0 // 22:00..04:59

        for (s in yearSessions) {
            if (isActiveListeningSession(s)) {
                val zoned = Instant.ofEpochMilli(s.startedAt).atZone(zoneId)
                val date = zoned.toLocalDate()
                activeDates += date
                if (s.qualifiedPlay) {
                    playsByMonth[date.monthValue]++
                    playsByDay[date] = (playsByDay[date] ?: 0) + 1
                }
                when (zoned.hour) {
                    in 5..11 -> morningPlays++
                    in 12..17 -> afternoonPlays++
                    in 18..21 -> eveningPlays++
                    else -> lateNightPlays++
                }
            }
        }
        if (playsByMonth.all { it == 0 }) {
            for (d in activeDates) {
                playsByMonth[d.monthValue]++
                playsByDay[d] = (playsByDay[d] ?: 0) + 1
            }
        }

        val longestStreak = computeLongestStreak(activeDates)

        var peakMonthIdx = 1
        var peakMonthPlays = 0
        for (m in 1..12) {
            if (playsByMonth[m] > peakMonthPlays) {
                peakMonthPlays = playsByMonth[m]
                peakMonthIdx = m
            }
        }
        val peakMonthName = if (peakMonthPlays > 0) {
            Month.of(peakMonthIdx).getDisplayName(TextStyle.FULL, Locale.US)
        } else {
            ""
        }

        val peakDayEntry = playsByDay.entries
            .sortedWith(compareByDescending<Map.Entry<LocalDate, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()
        val peakDayIso = peakDayEntry?.key?.toString().orEmpty()
        val peakDayPlays = peakDayEntry?.value ?: 0

        val topArtists = qualified
            .groupBy { it.artist.trim().ifEmpty { "Unknown Artist" }.lowercase(Locale.ROOT) }
            .entries
            .map { (normKey, list) ->
                val display = pickDisplayLabel(list.map { it.artist.trim().ifEmpty { "Unknown Artist" } })
                val art = artistCustomArt[normKey]
                    ?: artistFallbackArt[normKey]
                    ?: list.firstNotNullOfOrNull { trackById[it.trackId]?.artworkKey }
                RecapRankedEntry(
                    name = display,
                    playCount = list.size,
                    totalDurationMs = list.sumOf { it.durationHeardMs.coerceAtLeast(0L) },
                    artworkKey = art
                )
            }
            .sortedWith(
                compareByDescending<RecapRankedEntry> { it.playCount }
                    .thenByDescending { it.totalDurationMs }
                    .thenBy { it.name }
            )

        val topTracks = qualified
            .groupBy { "${it.trackTitle.trim().lowercase(Locale.ROOT)}::${it.artist.trim().lowercase(Locale.ROOT)}" }
            .entries
            .map { (key, list) ->
                val title = pickDisplayLabel(list.map { it.trackTitle.trim().ifEmpty { "Untitled" } })
                val artist = pickDisplayLabel(list.map { it.artist.trim().ifEmpty { "Unknown Artist" } })
                val resolvedTrackId = list.firstNotNullOfOrNull { s -> trackById[s.trackId]?.id }
                    ?: list.firstOrNull()?.trackId?.takeIf { it.isNotBlank() }
                val art = list.firstNotNullOfOrNull { trackById[it.trackId]?.artworkKey }
                    ?: trackArtByTitleArtist[key]
                RecapRankedEntry(
                    name = title,
                    subtitle = artist,
                    playCount = list.size,
                    totalDurationMs = list.sumOf { it.durationHeardMs.coerceAtLeast(0L) },
                    artworkKey = art,
                    trackId = resolvedTrackId
                )
            }
            .sortedWith(
                compareByDescending<RecapRankedEntry> { it.playCount }
                    .thenByDescending { it.totalDurationMs }
                    .thenBy { it.name }
            )

        val topAlbums = qualified
            .filter { it.album.isNotBlank() && !it.album.equals("Unknown Album", ignoreCase = true) }
            .groupBy { session ->
                val resolvedOwner = trackById[session.trackId]?.ownerArtist
                    ?.takeIf { it.isNotBlank() }
                    ?: ArtistCredits.primaryArtist(session.artist)
                "${session.album.trim().lowercase(Locale.ROOT)}::${resolvedOwner.trim().lowercase(Locale.ROOT)}"
            }
            .entries
            .map { (key, list) ->
                val album = pickDisplayLabel(list.map { it.album.trim() })
                val artist = pickDisplayLabel(
                    list.map { session ->
                        trackById[session.trackId]?.ownerArtist?.takeIf { it.isNotBlank() }
                            ?: ArtistCredits.primaryArtist(session.artist).ifBlank { "Unknown Artist" }
                    }
                )
                val art = list.firstNotNullOfOrNull { trackById[it.trackId]?.artworkKey }
                    ?: albumArtByAlbumArtist[key]
                RecapRankedEntry(
                    name = album,
                    subtitle = artist,
                    playCount = list.size,
                    totalDurationMs = list.sumOf { it.durationHeardMs.coerceAtLeast(0L) },
                    artworkKey = art
                )
            }
            .sortedWith(
                compareByDescending<RecapRankedEntry> { it.playCount }
                    .thenByDescending { it.totalDurationMs }
                    .thenBy { it.name }
            )

        val topGenres = qualified
            .filter { Track.isValidGenreTag(it.effectiveGenre) }
            .groupBy { it.effectiveGenre.trim().lowercase(Locale.ROOT) }
            .values
            .map { list ->
                val genre = pickDisplayLabel(list.map { it.effectiveGenre.trim() })
                RecapRankedEntry(
                    name = genre,
                    playCount = list.size,
                    totalDurationMs = list.sumOf { it.durationHeardMs.coerceAtLeast(0L) }
                )
            }
            .sortedWith(
                compareByDescending<RecapRankedEntry> { it.playCount }
                    .thenByDescending { it.totalDurationMs }
                    .thenBy { it.name }
            )

        val (peakTimeLabel, personalityTitle, personalitySubtitle) = computePersonality(
            morningPlays = morningPlays,
            afternoonPlays = afternoonPlays,
            eveningPlays = eveningPlays,
            lateNightPlays = lateNightPlays,
            totalQualified = qualified.size,
            topArtists = topArtists,
            topAlbums = topAlbums,
            topGenres = topGenres,
            longestStreak = longestStreak
        )

        return YearlyRecap(
            year = year,
            generatedAtMs = nowMillis,
            isFinalized = year < today.year,
            totalMinutes = totalMinutes,
            songsPlayed = qualified.size,
            uniqueArtists = topArtists.size,
            uniqueTracks = topTracks.size,
            activeDays = activeDates.size,
            longestStreakDays = longestStreak,
            peakMonthName = peakMonthName,
            peakMonthPlays = peakMonthPlays,
            peakDayIso = peakDayIso,
            peakDayPlays = peakDayPlays,
            peakTimeOfDayLabel = peakTimeLabel,
            personalityTitle = personalityTitle,
            personalitySubtitle = personalitySubtitle,
            topArtists = topArtists.take(5),
            topTracks = topTracks.take(25),
            topAlbums = topAlbums.take(5),
            topGenres = topGenres.take(5)
        )
    }

    internal fun computePersonality(
        morningPlays: Int,
        afternoonPlays: Int,
        eveningPlays: Int,
        lateNightPlays: Int,
        totalQualified: Int,
        topArtists: List<RecapRankedEntry>,
        topAlbums: List<RecapRankedEntry>,
        topGenres: List<RecapRankedEntry>,
        longestStreak: Int
    ): Triple<String, String, String> {
        val buckets = listOf(
            "Morning (5 AM – 12 PM)" to morningPlays,
            "Afternoon (12 PM – 6 PM)" to afternoonPlays,
            "Evening (6 PM – 10 PM)" to eveningPlays,
            "Late Night (10 PM – 5 AM)" to lateNightPlays
        )
        val rawBucketSum = buckets.sumOf { it.second }
        if (rawBucketSum == 0) {
            return Triple("", "The Quiet Listener", "Play a few more songs to unlock your listening vibe.")
        }
        val totalTimeBuckets = rawBucketSum.coerceAtLeast(1)
        val peakBucket = buckets.maxBy { it.second }
        val peakLabel = peakBucket.first

        val lateRatio = lateNightPlays.toFloat() / totalTimeBuckets.toFloat()
        val morningRatio = morningPlays.toFloat() / totalTimeBuckets.toFloat()
        val topArtistShare = (topArtists.firstOrNull()?.playCount ?: 0).toFloat() / totalQualified.coerceAtLeast(1).toFloat()
        val topAlbumShare = (topAlbums.firstOrNull()?.playCount ?: 0).toFloat() / totalQualified.coerceAtLeast(1).toFloat()

        return when {
            lateRatio >= 0.40f -> Triple(
                peakLabel,
                "The Night Owl",
                "${(lateRatio * 100).toInt()}% of your listening happened after 10 PM when the world went quiet."
            )
            morningRatio >= 0.40f -> Triple(
                peakLabel,
                "The Early Bird",
                "${(morningRatio * 100).toInt()}% of your plays kicked off before noon — soundtracking your mornings."
            )
            topArtistShare >= 0.30f && topArtists.isNotEmpty() -> Triple(
                peakLabel,
                "The Devoted Fan",
                "${topArtists.first().name} made up ${(topArtistShare * 100).toInt()}% of your plays this year."
            )
            topAlbumShare >= 0.28f && topAlbums.isNotEmpty() -> Triple(
                peakLabel,
                "The Album Purist",
                "You kept coming back to full records — led by ${topAlbums.first().name}."
            )
            topGenres.size >= 5 -> Triple(
                peakLabel,
                "The Genre Explorer",
                "You ranged across ${topGenres.size}+ genres this year without staying in one lane."
            )
            longestStreak >= 14 -> Triple(
                peakLabel,
                "The Daily Ritualist",
                "A $longestStreak-day streak kept your speakers spinning day after day."
            )
            else -> Triple(
                peakLabel,
                "The Golden-Hour Listener",
                "Your strongest listening sessions peaked during $peakLabel."
            )
        }
    }

    internal fun computeLongestStreak(activeDates: Set<LocalDate>): Int {
        if (activeDates.isEmpty()) return 0
        val sorted = activeDates.sorted()
        var best = 1
        var current = 1
        for (i in 1 until sorted.size) {
            if (sorted[i] == sorted[i - 1].plusDays(1)) {
                current++
                if (current > best) best = current
            } else {
                current = 1
            }
        }
        return best
    }

    private fun pickDisplayLabel(labels: List<String>): String {
        val counts = labels.groupingBy { it }.eachCount()
        return counts.entries.maxWith(
            compareBy<Map.Entry<String, Int>> { (label, _) ->
                val hasUpper = label.any { it.isUpperCase() }
                val hasLower = label.any { it.isLowerCase() }
                when {
                    hasUpper && hasLower -> 2
                    hasUpper -> 1
                    else -> 0
                }
            }.thenBy { it.value }
                .thenByDescending { it.key }
        ).key
    }
}

/**
 * Portable JSON serializer/deserializer for `YearlyRecap` used by:
 * - Room `yearly_recaps` persistence
 * - `.sunbackup.zip` full-library backups
 * - Standalone `.sunrecap.json` export/import files
 */
object YearlyRecapJsonCodec {

    fun toJsonObject(recap: YearlyRecap): JSONObject = JSONObject().apply {
        put("schemaVersion", YearlyRecap.CURRENT_SCHEMA_VERSION)
        put("year", recap.year)
        put("generatedAtMs", recap.generatedAtMs)
        put("isFinalized", recap.isFinalized)
        put("totalMinutes", recap.totalMinutes)
        put("songsPlayed", recap.songsPlayed)
        put("uniqueArtists", recap.uniqueArtists)
        put("uniqueTracks", recap.uniqueTracks)
        put("activeDays", recap.activeDays)
        put("longestStreakDays", recap.longestStreakDays)
        put("peakMonthName", recap.peakMonthName)
        put("peakMonthPlays", recap.peakMonthPlays)
        if (recap.peakDayIso.isNotBlank()) put("peakDayIso", recap.peakDayIso)
        put("peakDayPlays", recap.peakDayPlays)
        if (recap.peakTimeOfDayLabel.isNotBlank()) put("peakTimeOfDayLabel", recap.peakTimeOfDayLabel)
        if (recap.personalityTitle.isNotBlank()) put("personalityTitle", recap.personalityTitle)
        if (recap.personalitySubtitle.isNotBlank()) put("personalitySubtitle", recap.personalitySubtitle)
        put("topArtists", encodeEntries(recap.topArtists))
        put("topTracks", encodeEntries(recap.topTracks))
        put("topAlbums", encodeEntries(recap.topAlbums))
        put("topGenres", encodeEntries(recap.topGenres))
    }

    fun encode(recap: YearlyRecap, pretty: Boolean = false): String {
        val obj = toJsonObject(recap)
        return if (pretty) obj.toString(2) else obj.toString()
    }

    fun decode(raw: String): YearlyRecap {
        val obj = JSONObject(raw)
        val schemaVersion = obj.optInt("schemaVersion", YearlyRecap.CURRENT_SCHEMA_VERSION)
        require(schemaVersion <= YearlyRecap.CURRENT_SCHEMA_VERSION) {
            "This recap was created by a newer version of Sun Music (schema v$schemaVersion)."
        }
        return fromJsonObject(obj)
    }

    fun fromJsonObject(obj: JSONObject): YearlyRecap {
        val year = obj.optInt("year", -1)
        require(year in 2000..2100) { "Invalid recap year: $year" }
        return YearlyRecap(
            year = year,
            generatedAtMs = obj.optLong("generatedAtMs", System.currentTimeMillis()),
            isFinalized = obj.optBoolean("isFinalized", false),
            totalMinutes = obj.optInt("totalMinutes", 0).coerceAtLeast(0),
            songsPlayed = obj.optInt("songsPlayed", 0).coerceAtLeast(0),
            uniqueArtists = obj.optInt("uniqueArtists", 0).coerceAtLeast(0),
            uniqueTracks = obj.optInt("uniqueTracks", 0).coerceAtLeast(0),
            activeDays = obj.optInt("activeDays", 0).coerceAtLeast(0),
            longestStreakDays = obj.optInt("longestStreakDays", 0).coerceAtLeast(0),
            peakMonthName = obj.optClean("peakMonthName").orEmpty(),
            peakMonthPlays = obj.optInt("peakMonthPlays", 0).coerceAtLeast(0),
            peakDayIso = obj.optClean("peakDayIso").orEmpty(),
            peakDayPlays = obj.optInt("peakDayPlays", 0).coerceAtLeast(0),
            peakTimeOfDayLabel = obj.optClean("peakTimeOfDayLabel").orEmpty(),
            personalityTitle = obj.optClean("personalityTitle").orEmpty(),
            personalitySubtitle = obj.optClean("personalitySubtitle").orEmpty(),
            topArtists = decodeEntries(obj.optJSONArray("topArtists")),
            topTracks = decodeEntries(obj.optJSONArray("topTracks")),
            topAlbums = decodeEntries(obj.optJSONArray("topAlbums")),
            topGenres = decodeEntries(obj.optJSONArray("topGenres"))
        )
    }

    private fun encodeEntries(entries: List<RecapRankedEntry>): JSONArray = JSONArray().apply {
        entries.forEach { e ->
            put(JSONObject().apply {
                put("name", e.name)
                if (e.subtitle.isNotBlank()) put("subtitle", e.subtitle)
                put("playCount", e.playCount)
                put("totalDurationMs", e.totalDurationMs)
                if (!e.artworkKey.isNullOrBlank()) put("artworkKey", e.artworkKey)
                if (!e.trackId.isNullOrBlank()) put("trackId", e.trackId)
            })
        }
    }

    private fun decodeEntries(arr: JSONArray?): List<RecapRankedEntry> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optClean("name") ?: continue
                add(
                    RecapRankedEntry(
                        name = name,
                        subtitle = o.optClean("subtitle").orEmpty(),
                        playCount = o.optInt("playCount", 0).coerceAtLeast(0),
                        totalDurationMs = o.optLong("totalDurationMs", 0L).coerceAtLeast(0L),
                        artworkKey = o.optClean("artworkKey"),
                        trackId = o.optClean("trackId")
                    )
                )
            }
        }
    }

    private fun JSONObject.optClean(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key, "").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }
}
