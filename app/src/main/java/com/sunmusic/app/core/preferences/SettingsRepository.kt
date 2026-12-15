package com.sunmusic.app.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sunmusic.app.core.model.AccentPreset
import com.sunmusic.app.core.model.AppSettings
import com.sunmusic.app.core.model.AppearanceMode
import com.sunmusic.app.core.model.BackgroundStyle
import com.sunmusic.app.core.model.EqPreset
import com.sunmusic.app.core.model.PaperPreset
import com.sunmusic.app.core.model.RepeatMode
import com.sunmusic.app.core.model.ShelfBrowseMode
import com.sunmusic.app.core.model.ShelfMaterial
import com.sunmusic.app.core.model.ShelfStyle
import com.sunmusic.app.core.model.ShelfSortOrder
import com.sunmusic.app.core.model.ArtworkColorMode
import com.sunmusic.app.core.model.SpaceCollectionStyle
import com.sunmusic.app.core.model.SpaceStatsBackground
import com.sunmusic.app.core.model.VisualizerStyle
import com.sunmusic.app.core.network.CellularStreamingPolicy
import com.sunmusic.app.core.network.MediaServerConfig
import com.sunmusic.app.core.network.MediaServerProtocol
import com.sunmusic.app.core.network.SunLibraryQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class PersistedPlaybackSnapshot(
    val queueTrackIds: List<String>,
    val unshuffledTrackIds: List<String> = emptyList(),
    val currentIndex: Int,
    val positionMs: Long,
    val shuffleEnabled: Boolean,
    val repeatMode: RepeatMode,
    val sourceLabel: String
)

class SettingsRepository(context: Context) {

    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { File(context.applicationContext.filesDir, "datastore/sun_settings.preferences_pb") }
    )

    private val playbackDataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { File(context.applicationContext.filesDir, "datastore/sun_playback_state.preferences_pb") }
    )

    private val safeSettingsData: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    private val safePlaybackData: Flow<Preferences> = playbackDataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    private object Keys {
        val APPEARANCE = stringPreferencesKey("appearance_mode")
        val BACKGROUND = stringPreferencesKey("background_style")
        val SHELF_MATERIAL = stringPreferencesKey("shelf_material")
        val SHELF_STYLE = stringPreferencesKey("shelf_style")
        val SHELF_STYLE_SWITCHER = booleanPreferencesKey("shelf_style_switcher")
        val ACCENT = stringPreferencesKey("accent_preset")
        val PAPER = stringPreferencesKey("paper_preset")
        val DISC_SPIN = booleanPreferencesKey("disc_spinning")
        val NOW_PLAYING_TIME_BAR_COLOR_MODE = stringPreferencesKey("now_playing_time_bar_color_mode")
        val NOW_PLAYING_BUTTON_COLOR_MODE = stringPreferencesKey("now_playing_button_color_mode")
        val VISUALIZER_COLOR_MODE = stringPreferencesKey("visualizer_color_mode")
        val VISUALIZER_STYLE = stringPreferencesKey("visualizer_style")
        val VISUALIZER = booleanPreferencesKey("visualizer_enabled")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val LANDSCAPE_RIGHT_MINI = booleanPreferencesKey("landscape_right_mini")
        val HIDE_BOTTOM_NOW_PLAYING_BAR = booleanPreferencesKey("hide_bottom_now_playing_bar")
        val PREVIEW_YEARLY_RECAP_EARLY = booleanPreferencesKey("preview_yearly_recap_early")
        val CONSTELLATION_LIBRARY = booleanPreferencesKey("constellation_library")
        val CONSTELLATION_SONG_NAMES_ON_PLANETS = booleanPreferencesKey("constellation_song_names_on_planets")
        val CONSTELLATION_FAVORITES_ONLY = booleanPreferencesKey("constellation_favorites_only")
        val CONSTELLATION_LETTER_INDEX = booleanPreferencesKey("constellation_letter_index")
        val CONSTELLATION_COLLECTION_STYLE = stringPreferencesKey("constellation_collection_style")
        val CONSTELLATION_SCIENCE_BOOK_PLAYLISTS = booleanPreferencesKey("constellation_science_book_playlists")
        val CONSTELLATION_STATS_BACKGROUND = stringPreferencesKey("constellation_stats_background")
        val CONSTELLATION_ARTIST_SHAPES = stringPreferencesKey("constellation_artist_shapes")
        val LASTFM_API_KEY = stringPreferencesKey("lastfm_api_key")
        val LIBRARY_INCLUDES_STREAMABLE = booleanPreferencesKey("library_includes_streamable")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_GAINS = stringPreferencesKey("eq_gains_db")

        val SHELF_BROWSE = stringPreferencesKey("shelf_browse_mode")
        val SHELF_SORT = stringPreferencesKey("shelf_sort_order")
        val DEMO_INITIALIZED = booleanPreferencesKey("demo_initialized")

        val QUEUE_TRACK_IDS = stringPreferencesKey("queue_track_ids")
        val QUEUE_UNSHUFFLED_TRACK_IDS = stringPreferencesKey("queue_unshuffled_track_ids")
        val QUEUE_CURRENT_INDEX = intPreferencesKey("queue_current_index")
        val QUEUE_POSITION_MS = longPreferencesKey("queue_position_ms")
        val QUEUE_SHUFFLE = booleanPreferencesKey("queue_shuffle")
        val QUEUE_REPEAT = stringPreferencesKey("queue_repeat")
        val QUEUE_SOURCE_LABEL = stringPreferencesKey("queue_source_label")

        val SERVER_URL = stringPreferencesKey("media_server_url")
        val SERVER_PROTOCOL = stringPreferencesKey("media_server_protocol")
        val SERVER_USERNAME = stringPreferencesKey("media_server_username")
        val SERVER_LIBRARY_QUALITY = stringPreferencesKey("media_server_library_quality")
        val SERVER_ALLOW_LOCAL_HTTP = booleanPreferencesKey("media_server_allow_local_http")
        val SERVER_CELLULAR_POLICY = stringPreferencesKey("media_server_cellular_policy")
        val SERVER_LAST_SYNC_AT = longPreferencesKey("media_server_last_sync_at")
    }

    val mediaServerConfigFlow: Flow<MediaServerConfig> = safeSettingsData.map { prefs ->
        MediaServerConfig(
            serverUrl = prefs[Keys.SERVER_URL].orEmpty(),
            protocol = enumOrDefault(prefs[Keys.SERVER_PROTOCOL], MediaServerProtocol.SUBSONIC),
            username = prefs[Keys.SERVER_USERNAME].orEmpty(),
            libraryQuality = enumOrDefault(prefs[Keys.SERVER_LIBRARY_QUALITY], SunLibraryQuality.LOWRES),
            allowLocalNetworkHttp = prefs[Keys.SERVER_ALLOW_LOCAL_HTTP] ?: true,
            cellularPolicy = enumOrDefault(prefs[Keys.SERVER_CELLULAR_POLICY], CellularStreamingPolicy.ASK_FOR_HIRES),
            lastSyncAt = prefs[Keys.SERVER_LAST_SYNC_AT]
        )
    }.distinctUntilChanged()

    suspend fun saveMediaServerConfig(config: MediaServerConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = config.serverUrl
            prefs[Keys.SERVER_PROTOCOL] = config.protocol.name
            prefs[Keys.SERVER_USERNAME] = config.username
            prefs[Keys.SERVER_LIBRARY_QUALITY] = config.libraryQuality.name
            prefs[Keys.SERVER_ALLOW_LOCAL_HTTP] = config.allowLocalNetworkHttp
            prefs[Keys.SERVER_CELLULAR_POLICY] = config.cellularPolicy.name
            if (config.lastSyncAt != null) {
                prefs[Keys.SERVER_LAST_SYNC_AT] = config.lastSyncAt
            } else {
                prefs.remove(Keys.SERVER_LAST_SYNC_AT)
            }
        }
    }

    suspend fun setSunLibraryQuality(quality: SunLibraryQuality) {
        dataStore.edit { it[Keys.SERVER_LIBRARY_QUALITY] = quality.name }
    }

    suspend fun updateMediaServerLastSync(timestamp: Long) {
        dataStore.edit { it[Keys.SERVER_LAST_SYNC_AT] = timestamp }
    }

    suspend fun setCellularStreamingPolicy(policy: CellularStreamingPolicy) {
        dataStore.edit { it[Keys.SERVER_CELLULAR_POLICY] = policy.name }
    }

    val settingsFlow: Flow<AppSettings> = safeSettingsData.map { prefs ->
        AppSettings(
            appearanceMode = enumOrDefault(prefs[Keys.APPEARANCE], AppearanceMode.AUTOMATIC),
            backgroundStyle = enumOrDefault(prefs[Keys.BACKGROUND], BackgroundStyle.SOLID),
            shelfMaterial = enumOrDefault(prefs[Keys.SHELF_MATERIAL], ShelfMaterial.WOOD),
            shelfStyle = enumOrDefault(prefs[Keys.SHELF_STYLE], ShelfStyle.STANDARD),
            shelfStyleSwitcher = prefs[Keys.SHELF_STYLE_SWITCHER] ?: false,
            accentPreset = enumOrDefault(prefs[Keys.ACCENT], AccentPreset.AMBER),
            paperPreset = enumOrDefault(prefs[Keys.PAPER], PaperPreset.SAGE_PAPER),
            discSpinningEnabled = prefs[Keys.DISC_SPIN] ?: true,
            nowPlayingTimeBarColorMode = enumOrDefault(prefs[Keys.NOW_PLAYING_TIME_BAR_COLOR_MODE], ArtworkColorMode.DEFAULT),
            nowPlayingButtonColorMode = enumOrDefault(prefs[Keys.NOW_PLAYING_BUTTON_COLOR_MODE], ArtworkColorMode.DEFAULT),
            visualizerColorMode = enumOrDefault(prefs[Keys.VISUALIZER_COLOR_MODE], ArtworkColorMode.DEFAULT),
            visualizerStyle = enumOrDefault(prefs[Keys.VISUALIZER_STYLE], VisualizerStyle.CANDLE_FLARE),
            visualizerEnabled = prefs[Keys.VISUALIZER] ?: true,
            reducedMotion = prefs[Keys.REDUCED_MOTION] ?: false,
            landscapeRightMiniPlayer = prefs[Keys.LANDSCAPE_RIGHT_MINI] ?: false,
            hideBottomNowPlayingBar = prefs[Keys.HIDE_BOTTOM_NOW_PLAYING_BAR] ?: false,
            previewYearlyRecapEarly = prefs[Keys.PREVIEW_YEARLY_RECAP_EARLY] ?: false,
            constellationLibrary = prefs[Keys.CONSTELLATION_LIBRARY] ?: false,
            constellationSongNamesOnPlanets = prefs[Keys.CONSTELLATION_SONG_NAMES_ON_PLANETS] ?: false,
            constellationFavoritesOnly = prefs[Keys.CONSTELLATION_FAVORITES_ONLY] ?: false,
            constellationLetterIndex = prefs[Keys.CONSTELLATION_LETTER_INDEX] ?: true,
            constellationCollectionStyle = enumOrDefault(prefs[Keys.CONSTELLATION_COLLECTION_STYLE], SpaceCollectionStyle.STELLAR_OBSERVATORY),
            constellationScienceBookPlaylists = prefs[Keys.CONSTELLATION_SCIENCE_BOOK_PLAYLISTS] ?: true,
            constellationStatsBackground = enumOrDefault(prefs[Keys.CONSTELLATION_STATS_BACKGROUND], SpaceStatsBackground.GALAXY),
            lastFmApiKey = prefs[Keys.LASTFM_API_KEY]?.trim().orEmpty(),
            libraryIncludesStreamable = prefs[Keys.LIBRARY_INCLUDES_STREAMABLE] ?: true,
            eqEnabled = prefs[Keys.EQ_ENABLED] ?: false,
            globalEqGainsDb = prefs[Keys.EQ_GAINS]
                ?.split(",")
                ?.mapNotNull { it.trim().toFloatOrNull() }
                ?.takeIf { it.size == 10 }
                ?: EqPreset.FLAT.gainsDb
        )
    }.distinctUntilChanged()

    val shelfBrowseModeFlow: Flow<ShelfBrowseMode> = safeSettingsData.map { prefs ->
        enumOrDefault(prefs[Keys.SHELF_BROWSE], ShelfBrowseMode.ALBUMS)
    }.distinctUntilChanged()

    val shelfSortOrderFlow: Flow<ShelfSortOrder> = safeSettingsData.map { prefs ->
        enumOrDefault(prefs[Keys.SHELF_SORT], ShelfSortOrder.NAME_AZ)
    }.distinctUntilChanged()

    val constellationArtistShapesFlow: Flow<Map<String, String>> = safeSettingsData.map { prefs ->
        decodeStringMap(prefs[Keys.CONSTELLATION_ARTIST_SHAPES])
    }.distinctUntilChanged()

    suspend fun setAppearanceMode(mode: AppearanceMode) {
        dataStore.edit { it[Keys.APPEARANCE] = mode.name }
    }

    suspend fun setBackgroundStyle(style: BackgroundStyle) {
        dataStore.edit { it[Keys.BACKGROUND] = style.name }
    }

    suspend fun setShelfMaterial(material: ShelfMaterial) {
        dataStore.edit { it[Keys.SHELF_MATERIAL] = material.name }
    }

    suspend fun setShelfStyle(style: ShelfStyle) {
        dataStore.edit { it[Keys.SHELF_STYLE] = style.name }
    }

    suspend fun setShelfStyleSwitcher(enabled: Boolean) {
        dataStore.edit { it[Keys.SHELF_STYLE_SWITCHER] = enabled }
    }

    suspend fun setAccentPreset(accent: AccentPreset) {
        dataStore.edit { it[Keys.ACCENT] = accent.name }
    }

    suspend fun setPaperPreset(paper: PaperPreset) {
        dataStore.edit { it[Keys.PAPER] = paper.name }
    }

    suspend fun setDiscSpinningEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DISC_SPIN] = enabled }
    }

    suspend fun setNowPlayingTimeBarColorMode(mode: ArtworkColorMode) {
        dataStore.edit { it[Keys.NOW_PLAYING_TIME_BAR_COLOR_MODE] = mode.name }
    }

    suspend fun setNowPlayingButtonColorMode(mode: ArtworkColorMode) {
        dataStore.edit { it[Keys.NOW_PLAYING_BUTTON_COLOR_MODE] = mode.name }
    }

    suspend fun setVisualizerColorMode(mode: ArtworkColorMode) {
        dataStore.edit { it[Keys.VISUALIZER_COLOR_MODE] = mode.name }
    }

    suspend fun setVisualizerStyle(style: VisualizerStyle) {
        dataStore.edit { it[Keys.VISUALIZER_STYLE] = style.name }
    }

    suspend fun setVisualizerEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.VISUALIZER] = enabled }
    }

    suspend fun setReducedMotion(enabled: Boolean) {
        dataStore.edit { it[Keys.REDUCED_MOTION] = enabled }
    }

    suspend fun setLandscapeRightMiniPlayer(enabled: Boolean) {
        dataStore.edit { it[Keys.LANDSCAPE_RIGHT_MINI] = enabled }
    }

    suspend fun setHideBottomNowPlayingBar(enabled: Boolean) {
        dataStore.edit { it[Keys.HIDE_BOTTOM_NOW_PLAYING_BAR] = enabled }
    }

    suspend fun setPreviewYearlyRecapEarly(enabled: Boolean) {
        dataStore.edit { it[Keys.PREVIEW_YEARLY_RECAP_EARLY] = enabled }
    }

    suspend fun setConstellationLibrary(enabled: Boolean) {
        dataStore.edit { it[Keys.CONSTELLATION_LIBRARY] = enabled }
    }

    suspend fun setLibraryIncludesStreamable(enabled: Boolean) {
        dataStore.edit { it[Keys.LIBRARY_INCLUDES_STREAMABLE] = enabled }
    }

    suspend fun setConstellationLetterIndex(enabled: Boolean) {
        dataStore.edit { it[Keys.CONSTELLATION_LETTER_INDEX] = enabled }
    }

    suspend fun setConstellationFavoritesOnly(enabled: Boolean) {
        dataStore.edit { it[Keys.CONSTELLATION_FAVORITES_ONLY] = enabled }
    }

    suspend fun setConstellationSongNamesOnPlanets(enabled: Boolean) {
        dataStore.edit { it[Keys.CONSTELLATION_SONG_NAMES_ON_PLANETS] = enabled }
    }

    suspend fun setConstellationCollectionStyle(style: SpaceCollectionStyle) {
        dataStore.edit { it[Keys.CONSTELLATION_COLLECTION_STYLE] = style.name }
    }

    suspend fun setConstellationScienceBookPlaylists(enabled: Boolean) {
        dataStore.edit { it[Keys.CONSTELLATION_SCIENCE_BOOK_PLAYLISTS] = enabled }
    }

    suspend fun setConstellationStatsBackground(background: SpaceStatsBackground) {
        dataStore.edit { it[Keys.CONSTELLATION_STATS_BACKGROUND] = background.name }
    }

    suspend fun setConstellationArtistShape(artistId: String, shapeWire: String?) {
        val key = artistId.trim()
        if (key.isEmpty()) return
        dataStore.edit { prefs ->
            val current = decodeStringMap(prefs[Keys.CONSTELLATION_ARTIST_SHAPES]).toMutableMap()
            val clean = shapeWire?.trim().orEmpty()
            if (clean.isEmpty()) {
                current.remove(key)
            } else {
                current[key] = clean
            }
            if (current.isEmpty()) {
                prefs.remove(Keys.CONSTELLATION_ARTIST_SHAPES)
            } else {
                prefs[Keys.CONSTELLATION_ARTIST_SHAPES] = encodeStringMap(current)
            }
        }
    }

    suspend fun setLastFmApiKey(apiKey: String) {
        dataStore.edit { prefs ->
            val trimmed = apiKey.trim()
            if (trimmed.isEmpty()) prefs.remove(Keys.LASTFM_API_KEY)
            else prefs[Keys.LASTFM_API_KEY] = trimmed
        }
    }

    suspend fun setEqEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.EQ_ENABLED] = enabled }
    }

    suspend fun setGlobalEqGains(gainsDb: List<Float>) {
        if (gainsDb.size == 10) {
            dataStore.edit { it[Keys.EQ_GAINS] = gainsDb.joinToString(",") }
        }
    }

    suspend fun applyRestoredSettings(settings: AppSettings) {
        dataStore.edit { prefs ->
            prefs[Keys.APPEARANCE] = settings.appearanceMode.name
            prefs[Keys.BACKGROUND] = settings.backgroundStyle.name
            prefs[Keys.SHELF_MATERIAL] = settings.shelfMaterial.name
            prefs[Keys.SHELF_STYLE] = settings.shelfStyle.name
            prefs[Keys.SHELF_STYLE_SWITCHER] = settings.shelfStyleSwitcher
            prefs[Keys.ACCENT] = settings.accentPreset.name
            prefs[Keys.PAPER] = settings.paperPreset.name
            prefs[Keys.DISC_SPIN] = settings.discSpinningEnabled
            prefs[Keys.NOW_PLAYING_TIME_BAR_COLOR_MODE] = settings.nowPlayingTimeBarColorMode.name
            prefs[Keys.NOW_PLAYING_BUTTON_COLOR_MODE] = settings.nowPlayingButtonColorMode.name
            prefs[Keys.VISUALIZER_COLOR_MODE] = settings.visualizerColorMode.name
            prefs[Keys.VISUALIZER_STYLE] = settings.visualizerStyle.name
            prefs[Keys.VISUALIZER] = settings.visualizerEnabled
            prefs[Keys.REDUCED_MOTION] = settings.reducedMotion
            prefs[Keys.LANDSCAPE_RIGHT_MINI] = settings.landscapeRightMiniPlayer
            prefs[Keys.HIDE_BOTTOM_NOW_PLAYING_BAR] = settings.hideBottomNowPlayingBar
            prefs[Keys.PREVIEW_YEARLY_RECAP_EARLY] = settings.previewYearlyRecapEarly
            prefs[Keys.CONSTELLATION_LIBRARY] = settings.constellationLibrary
            prefs[Keys.CONSTELLATION_SONG_NAMES_ON_PLANETS] = settings.constellationSongNamesOnPlanets
            prefs[Keys.CONSTELLATION_FAVORITES_ONLY] = settings.constellationFavoritesOnly
            prefs[Keys.CONSTELLATION_LETTER_INDEX] = settings.constellationLetterIndex
            prefs[Keys.CONSTELLATION_COLLECTION_STYLE] = settings.constellationCollectionStyle.name
            prefs[Keys.CONSTELLATION_SCIENCE_BOOK_PLAYLISTS] = settings.constellationScienceBookPlaylists
            prefs[Keys.CONSTELLATION_STATS_BACKGROUND] = settings.constellationStatsBackground.name
            prefs[Keys.LIBRARY_INCLUDES_STREAMABLE] = settings.libraryIncludesStreamable
            prefs[Keys.EQ_ENABLED] = settings.eqEnabled
            if (settings.globalEqGainsDb.size == 10) {
                prefs[Keys.EQ_GAINS] = settings.globalEqGainsDb.joinToString(",")
            }
        }
    }

    suspend fun setShelfBrowseMode(mode: ShelfBrowseMode) {
        dataStore.edit { it[Keys.SHELF_BROWSE] = mode.name }
    }

    suspend fun setShelfSortOrder(order: ShelfSortOrder) {
        dataStore.edit { it[Keys.SHELF_SORT] = order.name }
    }

    suspend fun isDemoInitialized(): Boolean =
        safeSettingsData.first()[Keys.DEMO_INITIALIZED] ?: false

    suspend fun markDemoInitialized(initialized: Boolean) {
        dataStore.edit { it[Keys.DEMO_INITIALIZED] = initialized }
    }

    suspend fun savePlaybackSnapshot(snapshot: PersistedPlaybackSnapshot) {
        playbackDataStore.edit { prefs ->
            prefs[Keys.QUEUE_TRACK_IDS] = encodeTrackIds(snapshot.queueTrackIds)
            prefs[Keys.QUEUE_UNSHUFFLED_TRACK_IDS] = encodeTrackIds(snapshot.unshuffledTrackIds)
            prefs[Keys.QUEUE_CURRENT_INDEX] = snapshot.currentIndex
            prefs[Keys.QUEUE_POSITION_MS] = snapshot.positionMs.coerceAtLeast(0L)
            prefs[Keys.QUEUE_SHUFFLE] = snapshot.shuffleEnabled
            prefs[Keys.QUEUE_REPEAT] = snapshot.repeatMode.name
            prefs[Keys.QUEUE_SOURCE_LABEL] = snapshot.sourceLabel
        }
    }

    suspend fun savePlaybackPositionOnly(positionMs: Long) {
        playbackDataStore.edit { prefs ->
            prefs[Keys.QUEUE_POSITION_MS] = positionMs.coerceAtLeast(0L)
        }
    }

    suspend fun clearPlaybackSnapshot() {
        playbackDataStore.edit { prefs ->
            prefs.remove(Keys.QUEUE_TRACK_IDS)
            prefs.remove(Keys.QUEUE_UNSHUFFLED_TRACK_IDS)
            prefs.remove(Keys.QUEUE_CURRENT_INDEX)
            prefs.remove(Keys.QUEUE_POSITION_MS)
            prefs.remove(Keys.QUEUE_SHUFFLE)
            prefs.remove(Keys.QUEUE_REPEAT)
            prefs.remove(Keys.QUEUE_SOURCE_LABEL)
        }
        val legacyPrefs = safeSettingsData.first()
        if (legacyPrefs[Keys.QUEUE_TRACK_IDS] != null) {
            dataStore.edit { prefs ->
                prefs.remove(Keys.QUEUE_TRACK_IDS)
                prefs.remove(Keys.QUEUE_UNSHUFFLED_TRACK_IDS)
                prefs.remove(Keys.QUEUE_CURRENT_INDEX)
                prefs.remove(Keys.QUEUE_POSITION_MS)
                prefs.remove(Keys.QUEUE_SHUFFLE)
                prefs.remove(Keys.QUEUE_REPEAT)
                prefs.remove(Keys.QUEUE_SOURCE_LABEL)
            }
        }
    }

    suspend fun loadPlaybackSnapshot(): PersistedPlaybackSnapshot? {
        val playbackPrefs = safePlaybackData.first()
        if (!playbackPrefs[Keys.QUEUE_TRACK_IDS].isNullOrBlank()) {
            return parsePlaybackSnapshot(playbackPrefs)
        }
        // One-time fallback to legacy playback keys previously stored in sun_settings.preferences_pb
        val legacyPrefs = safeSettingsData.first()
        val migrated = parsePlaybackSnapshot(legacyPrefs) ?: return null
        savePlaybackSnapshot(migrated)
        dataStore.edit { prefs ->
            prefs.remove(Keys.QUEUE_TRACK_IDS)
            prefs.remove(Keys.QUEUE_UNSHUFFLED_TRACK_IDS)
            prefs.remove(Keys.QUEUE_CURRENT_INDEX)
            prefs.remove(Keys.QUEUE_POSITION_MS)
            prefs.remove(Keys.QUEUE_SHUFFLE)
            prefs.remove(Keys.QUEUE_REPEAT)
            prefs.remove(Keys.QUEUE_SOURCE_LABEL)
        }
        return migrated
    }

    private fun parsePlaybackSnapshot(prefs: Preferences): PersistedPlaybackSnapshot? {
        val ids = decodeTrackIds(prefs[Keys.QUEUE_TRACK_IDS])
        if (ids.isEmpty()) return null
        val unshuffledIds = decodeTrackIds(prefs[Keys.QUEUE_UNSHUFFLED_TRACK_IDS])
        return PersistedPlaybackSnapshot(
            queueTrackIds = ids,
            unshuffledTrackIds = unshuffledIds,
            currentIndex = (prefs[Keys.QUEUE_CURRENT_INDEX] ?: 0).coerceIn(0, ids.lastIndex),
            positionMs = (prefs[Keys.QUEUE_POSITION_MS] ?: 0L).coerceAtLeast(0L),
            shuffleEnabled = prefs[Keys.QUEUE_SHUFFLE] ?: false,
            repeatMode = enumOrDefault(prefs[Keys.QUEUE_REPEAT], RepeatMode.OFF),
            sourceLabel = prefs[Keys.QUEUE_SOURCE_LABEL] ?: "LIBRARY"
        )
    }

    private fun encodeTrackIds(ids: List<String>): String =
        JSONArray().apply { ids.forEach { put(it) } }.toString()

    private fun decodeTrackIds(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            runCatching {
                val arr = JSONArray(trimmed)
                return buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val value = arr.optString(i, "")
                        if (value.isNotBlank()) add(value)
                    }
                }
            }
        }
        return trimmed.split("|").filter { it.isNotBlank() }
    }

    private fun encodeStringMap(entries: Map<String, String>): String =
        JSONObject().apply { entries.forEach { (k, v) -> put(k, v) } }.toString()

    private fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { key ->
                    val value = obj.optString(key, "").trim()
                    if (key.isNotBlank() && value.isNotEmpty()) {
                        put(key, value)
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, fallback: T): T {
        if (name.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
    }
}
