package com.sunmusic.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.sunmusic.app.core.backup.BackupImportMode
import com.sunmusic.app.core.backup.BackupManifest
import com.sunmusic.app.core.database.toDomain
import com.sunmusic.app.core.stats.YearlyRecap
import com.sunmusic.app.core.stats.YearlyRecapJsonCodec
import com.sunmusic.app.ui.navigation.SunAppRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {

    private var statusEventNonce = 0L
    private var activityStatusEvent by mutableStateOf<Pair<Long, String>?>(null)
    private var pendingArtistPhotoName: String? = null
    private var pendingBackupImport by mutableStateOf<Pair<Uri, BackupManifest>?>(null)
    private var pendingExportRecapYear: Int? = null
    private var pendingExportRecap: YearlyRecap? = null

    private fun emitStatus(message: String) {
        statusEventNonce++
        activityStatusEvent = statusEventNonce to message
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Playback and download foreground services still work regardless of grant */ }

    private val openFilesLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val container = (application as SunApplication).container
            emitStatus("Importing ${uris.size} file(s)...")
            lifecycleScope.launch {
                val res = container.libraryImporter.importAudioDocuments(uris)
                emitStatus(res.message)
            }
        }
    }

    private val importFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val container = (application as SunApplication).container
            container.libraryImporter.enqueueFolderCopy(treeUri)
        }
    }

    private val linkFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val container = (application as SunApplication).container
            container.libraryImporter.enqueueLinkFolder(treeUri)
        }
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            val container = (application as SunApplication).container
            emitStatus("Exporting library backup...")
            lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            container.libraryBackupManager.exportBackup(out).getOrThrow()
                        } ?: throw IllegalStateException("Could not open destination file.")
                    }
                }
                emitStatus(
                    res.fold(
                        onSuccess = { m ->
                            "Backup saved: ${m.playlistCount} playlist(s), ${m.favoriteCount} favorite(s), ${m.listenSessionCount} play(s)."
                        },
                        onFailure = { err -> "Backup export failed: ${err.message}" }
                    )
                )
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val container = (application as SunApplication).container
            emitStatus("Inspecting backup file...")
            lifecycleScope.launch {
                val inspected = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.use { input ->
                            container.libraryBackupManager.inspectBackup(input).getOrThrow()
                        } ?: throw IllegalStateException("Could not read selected file.")
                    }
                }
                inspected.fold(
                    onSuccess = { manifest ->
                        activityStatusEvent = null
                        pendingBackupImport = uri to manifest
                    },
                    onFailure = { err ->
                        emitStatus("Invalid backup file: ${err.message}")
                    }
                )
            }
        }
    }

    private val exportRecapLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val year = pendingExportRecapYear
        val cachedRecap = pendingExportRecap
        pendingExportRecapYear = null
        pendingExportRecap = null
        if (uri != null) {
            val container = (application as SunApplication).container
            lifecycleScope.launch {
                val recap = cachedRecap ?: withContext(Dispatchers.IO) {
                    year?.let { y ->
                        container.database.yearlyRecapDao().getByYear(y)
                            ?.let { row -> runCatching { YearlyRecapJsonCodec.decode(row.payloadJson) }.getOrNull() }
                    }
                }
                if (recap == null) {
                    emitStatus("Could not find recap to export.")
                    return@launch
                }
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            container.yearlyRecapRepository.exportStandaloneRecap(recap, out).getOrThrow()
                        } ?: throw IllegalStateException("Could not open destination file.")
                    }
                }
                emitStatus(
                    res.fold(
                        onSuccess = { "Exported ${it.year} Recap (.sunrecap.json)." },
                        onFailure = { err -> "Recap export failed: ${err.message}" }
                    )
                )
            }
        }
    }

    private val importRecapLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val container = (application as SunApplication).container
            emitStatus("Importing yearly recap...")
            lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val localTracks = container.database.trackDao().getAllTracks().map { it.toDomain() }
                        val artistArt = container.database.libraryMetaDao().getAllArtistImages()
                            .associate { it.artistName.trim().lowercase() to it.artworkKey }
                        contentResolver.openInputStream(uri)?.use { input ->
                            container.yearlyRecapRepository.importStandaloneRecap(
                                inputStream = input,
                                localTracks = localTracks,
                                artistArtworkByName = artistArt
                            ).getOrThrow()
                        } ?: throw IllegalStateException("Could not read selected recap file.")
                    }
                }
                emitStatus(
                    res.fold(
                        onSuccess = { r -> "Imported ${r.year} Recap (${r.totalMinutes} min · ${r.songsPlayed} plays)." },
                        onFailure = { err -> "Invalid recap file: ${err.message}" }
                    )
                )
            }
        }
    }

    private val pickArtistPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val artistName = pendingArtistPhotoName
        pendingArtistPhotoName = null
        if (uri != null && !artistName.isNullOrBlank()) {
            val container = (application as SunApplication).container
            lifecycleScope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (bytes != null && bytes.isNotEmpty()) {
                    val saved = container.libraryRepository.setArtistCustomPhoto(artistName, bytes)
                    emitStatus(if (saved) "Updated photo for $artistName." else "Could not decode selected image.")
                } else {
                    emitStatus("Could not read selected image.")
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingArtistPhotoName?.let { outState.putString(KEY_PENDING_ARTIST_PHOTO, it) }
        pendingExportRecapYear?.let { outState.putInt(KEY_PENDING_EXPORT_RECAP_YEAR, it) }
        pendingBackupImport?.first?.toString()?.let { outState.putString(KEY_PENDING_BACKUP_URI, it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            requestNotificationPermissionIfNeeded()
        } else {
            pendingArtistPhotoName = savedInstanceState.getString(KEY_PENDING_ARTIST_PHOTO)
            if (savedInstanceState.containsKey(KEY_PENDING_EXPORT_RECAP_YEAR)) {
                pendingExportRecapYear = savedInstanceState.getInt(KEY_PENDING_EXPORT_RECAP_YEAR)
            }
            savedInstanceState.getString(KEY_PENDING_BACKUP_URI)?.let { uriStr ->
                val uri = uriStr.toUri()
                val container = (application as SunApplication).container
                lifecycleScope.launch {
                    val manifest = withContext(Dispatchers.IO) {
                        runCatching {
                            contentResolver.openInputStream(uri)?.use { input ->
                                container.libraryBackupManager.inspectBackup(input).getOrThrow()
                            }
                        }.getOrNull()
                    }
                    if (manifest != null) {
                        pendingBackupImport = uri to manifest
                    }
                }
            }
        }

        val container = (application as SunApplication).container

        // Hold the system splash screen briefly until Compose has actually composed the populated
        // initial library / constellations (with a 700ms safety cap) so the very first drawn frame
        // already shows the constellations with zero empty flash.
        val contentView = findViewById<View>(android.R.id.content)
        var firstReadyFrameComposed = false
        var startupTimedOut = false
        if (!container.isStartupReadyNow()) {
            val preDrawListener = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (firstReadyFrameComposed || startupTimedOut) {
                        contentView.viewTreeObserver.removeOnPreDrawListener(this)
                        return true
                    }
                    return false
                }
            }
            contentView.viewTreeObserver.addOnPreDrawListener(preDrawListener)
            lifecycleScope.launch {
                delay(700L)
                if (!firstReadyFrameComposed) {
                    startupTimedOut = true
                    contentView.invalidate()
                }
            }
        }

        setContent {
            SunAppRoot(
                container = container,
                onStartupContentComposed = { firstReadyFrameComposed = true },
                onLaunchImportFiles = { openFilesLauncher.launch(arrayOf("audio/*")) },
                onLaunchImportFolder = { importFolderLauncher.launch(null) },
                onLaunchLinkFolder = { linkFolderLauncher.launch(null) },
                onLaunchExportBackup = {
                    val stamp = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
                    exportBackupLauncher.launch("sun-music-backup-$stamp.sunbackup.zip")
                },
                onLaunchImportBackup = {
                    importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                },
                pendingBackupManifest = pendingBackupImport?.second,
                onConfirmBackupImport = { mode: BackupImportMode, restoreSettings: Boolean ->
                    val targetUri = pendingBackupImport?.first
                    pendingBackupImport = null
                    if (targetUri != null) {
                        emitStatus("Importing backup...")
                        lifecycleScope.launch {
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    contentResolver.openInputStream(targetUri)?.use { input ->
                                        container.libraryBackupManager.importBackup(input, mode, restoreSettings).getOrThrow()
                                    } ?: throw IllegalStateException("Could not read selected backup file.")
                                }
                            }
                            emitStatus(
                                res.fold(
                                    onSuccess = { it.formatMessage() },
                                    onFailure = { err -> "Backup import failed: ${err.message}" }
                                )
                            )
                        }
                    }
                },
                onDismissBackupImport = { pendingBackupImport = null },
                onLaunchExportRecap = { recap ->
                    pendingExportRecap = recap
                    pendingExportRecapYear = recap.year
                    exportRecapLauncher.launch("sun-recap-${recap.year}.sunrecap.json")
                },
                onLaunchImportRecap = {
                    importRecapLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onLaunchPickArtistPhoto = { artistName ->
                    pendingArtistPhotoName = artistName
                    pickArtistPhotoLauncher.launch(arrayOf("image/*"))
                },
                importStatusEvent = activityStatusEvent
            )
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        private const val KEY_PENDING_ARTIST_PHOTO = "pending_artist_photo_name"
        private const val KEY_PENDING_EXPORT_RECAP_YEAR = "pending_export_recap_year"
        private const val KEY_PENDING_BACKUP_URI = "pending_backup_import_uri"
    }
}
