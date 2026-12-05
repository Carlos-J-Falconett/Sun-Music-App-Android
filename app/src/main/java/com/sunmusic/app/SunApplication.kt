package com.sunmusic.app

import android.app.Application
import com.sunmusic.app.core.backup.LibraryBackupManager
import com.sunmusic.app.core.database.SunDatabase
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.files.DemoLibraryGenerator
import com.sunmusic.app.core.files.LibraryImporter
import com.sunmusic.app.core.library.LibraryRepository
import com.sunmusic.app.core.library.LibrarySnapshot
import com.sunmusic.app.core.lyrics.LyricsRepository
import com.sunmusic.app.core.media.CompositeAudioSourceResolver
import com.sunmusic.app.core.media.PlaybackController
import com.sunmusic.app.core.metadata.GenreInferenceEngine
import com.sunmusic.app.core.metadata.MetadataEnrichmentEngine
import com.sunmusic.app.core.model.AppSettings
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.network.AppleMusicBridge
import com.sunmusic.app.core.network.MediaServerClient
import com.sunmusic.app.core.network.SecureCredentialStore
import com.sunmusic.app.core.preferences.SettingsRepository
import com.sunmusic.app.core.stats.YearlyRecapRepository
import com.sunmusic.app.core.sync.MediaServerRepository
import com.sunmusic.app.ui.constellation.SkyPreload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SunAppContainer(application: Application) {
    val database: SunDatabase = SunDatabase.create(application)
    val settingsRepository: SettingsRepository = SettingsRepository(application)
    val artworkCache: ArtworkCache = ArtworkCache(application)

    val libraryBackupManager: LibraryBackupManager = LibraryBackupManager(
        database = database,
        trackDao = database.trackDao(),
        playlistDao = database.playlistDao(),
        listenSessionDao = database.listenSessionDao(),
        metaDao = database.libraryMetaDao(),
        pendingRestoreDao = database.pendingRestoreDao(),
        yearlyRecapDao = database.yearlyRecapDao(),
        artworkCache = artworkCache,
        settingsRepository = settingsRepository
    )

    val yearlyRecapRepository: YearlyRecapRepository = YearlyRecapRepository(
        yearlyRecapDao = database.yearlyRecapDao(),
        playlistDao = database.playlistDao()
    )

    val libraryImporter: LibraryImporter = LibraryImporter(
        context = application,
        trackDao = database.trackDao(),
        metaDao = database.libraryMetaDao(),
        artworkCache = artworkCache
    ).apply {
        setOnTracksImportedListener { libraryBackupManager.reconcilePendingRestores() }
    }

    val appleMusicBridge: AppleMusicBridge = AppleMusicBridge(
        trackDao = database.trackDao(),
        artworkCache = artworkCache
    )

    val demoLibraryGenerator: DemoLibraryGenerator = DemoLibraryGenerator(
        context = application,
        trackDao = database.trackDao(),
        playlistDao = database.playlistDao(),
        listenSessionDao = database.listenSessionDao()
    )

    val credentialStore: SecureCredentialStore = SecureCredentialStore(application)
    val mediaServerClient: MediaServerClient = MediaServerClient()

    val mediaServerRepository: MediaServerRepository = MediaServerRepository(
        context = application,
        trackDao = database.trackDao(),
        syncDao = database.syncDao(),
        metaDao = database.libraryMetaDao(),
        artworkCache = artworkCache,
        settingsRepository = settingsRepository,
        credentialStore = credentialStore,
        client = mediaServerClient
    ).apply {
        setOnTracksSyncedListener { libraryBackupManager.reconcilePendingRestores() }
    }

    val libraryRepository: LibraryRepository = LibraryRepository(
        context = application,
        trackDao = database.trackDao(),
        playlistDao = database.playlistDao(),
        listenSessionDao = database.listenSessionDao(),
        metaDao = database.libraryMetaDao(),
        syncDao = database.syncDao(),
        pendingRestoreDao = database.pendingRestoreDao(),
        yearlyRecapDao = database.yearlyRecapDao(),
        artworkCache = artworkCache,
        settingsRepository = settingsRepository
    )

    val lyricsRepository: LyricsRepository = LyricsRepository(
        context = application,
        metaDao = database.libraryMetaDao(),
        mediaServerRepository = mediaServerRepository
    )

    val genreInferenceEngine: GenreInferenceEngine = GenreInferenceEngine(
        trackDao = database.trackDao()
    )

    val metadataEnrichmentEngine: MetadataEnrichmentEngine = MetadataEnrichmentEngine(
        trackDao = database.trackDao(),
        metaDao = database.libraryMetaDao(),
        artworkCache = artworkCache,
        genreInferenceEngine = genreInferenceEngine
    )

    val playbackController: PlaybackController = PlaybackController(
        context = application,
        trackDao = database.trackDao(),
        listenSessionDao = database.listenSessionDao(),
        metaDao = database.libraryMetaDao(),
        settingsRepository = settingsRepository,
        sourceResolver = CompositeAudioSourceResolver(application, mediaServerRepository),
        artworkCache = artworkCache
    )

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Eagerly started in Application.onCreate so Room + DataStore + Constellation layout are
    // already loaded before the first frame draws, eliminating cold-start empty flashes.
    val settingsState: StateFlow<AppSettings?> = settingsRepository.settingsFlow
        .stateIn(appScope, SharingStarted.Eagerly, null)

    val librarySnapshotState: StateFlow<LibrarySnapshot?> = libraryRepository.librarySnapshotFlow
        .stateIn(appScope, SharingStarted.Eagerly, null)

    val listenSessionsState: StateFlow<List<ListenSession>> = libraryRepository.listenSessionsFlow
        .stateIn(appScope, SharingStarted.Eagerly, emptyList())

    init {
        appScope.launch {
            SkyPreload.loadSavedColors(application)
        }
        appScope.launch {
            combine(
                settingsState.filterNotNull(),
                librarySnapshotState.filterNotNull()
            ) { settings, snapshot ->
                settings.constellationLibrary to snapshot.artists
            }
                .distinctUntilChanged { a, b ->
                    a.first == b.first && SkyPreload.fingerprint(a.second) == SkyPreload.fingerprint(b.second)
                }
                .collectLatest { (constellationOn, artists) ->
                    if (constellationOn && SkyPreload.visibleArtists(artists).isNotEmpty()) {
                        SkyPreload.prepare(application, artists, artworkCache)
                    }
                }
        }
    }

    fun isStartupReadyNow(): Boolean {
        val settings = settingsState.value ?: return false
        val snapshot = librarySnapshotState.value ?: return false
        if (!settings.constellationLibrary) return true
        if (SkyPreload.visibleArtists(snapshot.artists).isEmpty()) return true
        return SkyPreload.peek(snapshot.artists) != null
    }
}

class SunApplication : Application() {
    lateinit var container: SunAppContainer
        private set

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!::container.isInitialized) return
        container.artworkCache.trimMemory(level)
        // The baked skies are full-screen bitmaps (tens of MB on the unfolded screen). Keep them while the
        // app is merely hidden so coming back is instant; give them up once Android starts reclaiming memory.
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            com.sunmusic.app.ui.constellation.StarryNight.trimMemory()
            com.sunmusic.app.ui.constellation.SkyBackground.trimMemory()
        }
    }

    override fun onCreate() {
        super.onCreate()
        container = SunAppContainer(this)

        // Run local startup tasks immediately and check optional media server reachability in parallel
        // so an offline/unreachable server never delays local folder rescans or first-launch setup.
        startupScope.launch {
            if (container.database.libraryMetaDao().getLinkedFolders().isNotEmpty()) {
                container.libraryImporter.schedulePeriodicLinkedFolderRescan()
            }
            if (!container.settingsRepository.isDemoInitialized()) {
                val existingTracks = container.database.trackDao().getAllTracks()
                if (existingTracks.isEmpty()) {
                    container.demoLibraryGenerator.populateDemoLibrary()
                    container.settingsRepository.markDemoInitialized(true)
                }
            }
        }
        startupScope.launch {
            container.mediaServerRepository.initializeStreamingAuth()
        }
    }
}
