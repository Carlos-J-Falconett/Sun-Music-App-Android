package com.sunmusic.app

import android.app.Application
import com.sunmusic.app.core.backup.LibraryBackupManager
import com.sunmusic.app.core.database.SunDatabase
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.files.DemoLibraryGenerator
import com.sunmusic.app.core.files.LibraryImporter
import com.sunmusic.app.core.library.LibraryRepository
import com.sunmusic.app.core.lyrics.LyricsRepository
import com.sunmusic.app.core.media.CompositeAudioSourceResolver
import com.sunmusic.app.core.media.PlaybackController
import com.sunmusic.app.core.metadata.GenreInferenceEngine
import com.sunmusic.app.core.metadata.MetadataEnrichmentEngine
import com.sunmusic.app.core.network.AppleMusicBridge
import com.sunmusic.app.core.network.MediaServerClient
import com.sunmusic.app.core.network.SecureCredentialStore
import com.sunmusic.app.core.preferences.SettingsRepository
import com.sunmusic.app.core.stats.YearlyRecapRepository
import com.sunmusic.app.core.sync.MediaServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
}

class SunApplication : Application() {
    lateinit var container: SunAppContainer
        private set

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = SunAppContainer(this)

        // Run local startup tasks immediately and check optional media server reachability in parallel
        // so an offline/unreachable server never delays local folder rescans or first-launch setup.
        startupScope.launch {
            if (container.database.libraryMetaDao().getLinkedFolders().isNotEmpty()) {
                container.libraryImporter.schedulePeriodicLinkedFolderRescan()
            }
            val existingTracks = container.database.trackDao().getAllTracks()
            if (existingTracks.isEmpty() && !container.settingsRepository.isDemoInitialized()) {
                container.demoLibraryGenerator.populateDemoLibrary()
                container.settingsRepository.markDemoInitialized(true)
            }
        }
        startupScope.launch {
            container.mediaServerRepository.initializeStreamingAuth()
        }
    }
}
