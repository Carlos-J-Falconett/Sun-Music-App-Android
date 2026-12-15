package com.sunmusic.app.core.files

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.sunmusic.app.core.database.LibraryMetaDao
import com.sunmusic.app.core.database.LinkedFolderEntity
import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.database.toEntity
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class ImportResult(
    val importedCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val message: String
)

class LibraryImporter(
    private val context: Context,
    private val trackDao: TrackDao,
    private val metaDao: LibraryMetaDao,
    private val artworkCache: ArtworkCache
) {
    private val musicRootDir: File
        get() = File(context.applicationContext.filesDir, "Music").apply { mkdirs() }

    private val importMutex = Mutex()
    private val activeWorkId = AtomicReference<UUID?>(null)

    private val _importProgress = MutableStateFlow(LocalImportProgressState())
    val importProgressFlow: StateFlow<LocalImportProgressState> = _importProgress.asStateFlow()

    @Volatile
    private var onTracksImported: (suspend () -> Unit)? = null

    fun setOnTracksImportedListener(listener: suspend () -> Unit) {
        onTracksImported = listener
    }

    internal fun claimActiveWorkIfUnset(workId: UUID) {
        activeWorkId.compareAndSet(null, workId)
    }

    internal fun updateImportProgress(state: LocalImportProgressState, workId: UUID? = null) {
        if (workId != null) {
            val active = activeWorkId.get()
            if (active != null && active != workId) return
        }
        _importProgress.value = state
    }

    internal suspend fun releaseUriPermissionIfNotLinked(treeUri: Uri) = withContext(Dispatchers.IO) {
        val isLinked = try {
            metaDao.getLinkedFolders().any { it.treeUri == treeUri.toString() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            true // Fail safe: keep permission if DB check failed
        }
        if (!isLinked) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }

    fun enqueueFolderCopy(treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val request = OneTimeWorkRequestBuilder<SunLocalImportWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    SunLocalImportWorker.KEY_MODE to SunLocalImportWorker.MODE_IMPORT_FOLDER,
                    SunLocalImportWorker.KEY_TREE_URI to treeUri.toString()
                )
            )
            .build()
        activeWorkId.set(request.id)
        _importProgress.value = LocalImportProgressState(
            isRunning = true,
            currentName = "Starting background folder import..."
        )
        WorkManager.getInstance(context).enqueueUniqueWork(
            SunLocalImportWorker.WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun enqueueLinkFolder(treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val request = OneTimeWorkRequestBuilder<SunLocalImportWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    SunLocalImportWorker.KEY_MODE to SunLocalImportWorker.MODE_LINK_FOLDER,
                    SunLocalImportWorker.KEY_TREE_URI to treeUri.toString()
                )
            )
            .build()
        activeWorkId.set(request.id)
        _importProgress.value = LocalImportProgressState(
            isRunning = true,
            currentName = "Linking & scanning folder in background..."
        )
        WorkManager.getInstance(context).enqueueUniqueWork(
            SunLocalImportWorker.WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
        schedulePeriodicLinkedFolderRescan()
    }

    fun cancelActiveImport() {
        activeWorkId.set(UUID.randomUUID())
        WorkManager.getInstance(context).cancelUniqueWork(SunLocalImportWorker.WORK_NAME)
        _importProgress.value = LocalImportProgressState(
            isRunning = false,
            lastSummary = "Folder import cancelled."
        )
    }

    fun schedulePeriodicLinkedFolderRescan() {
        val request = PeriodicWorkRequestBuilder<SunLinkedFolderRescanWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SunLinkedFolderRescanWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    companion object {
        val SUPPORTED_EXTENSIONS = setOf(
            "mp3", "m4a", "aac", "alac", "flac", "wav", "aiff", "aif", "caf", "mp4", "ogg", "opus"
        )
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val PREFERRED_COVER_NAMES = listOf("cover", "folder", "front", "album", "albumart")
        private val UNSAFE_SEGMENT_REGEX = Regex("[\\\\/:*?\"<>|]")
        private const val MAX_WALK_DEPTH = 20
        private const val MAX_COVER_ART_BYTES = 15 * 1024 * 1024
    }

    /**
     * Copies selected audio documents into app-managed Music/ storage without modifying originals.
     */
    suspend fun importAudioDocuments(uris: List<Uri>): ImportResult = importMutex.withLock {
        withContext(Dispatchers.IO) {
            if (uris.isEmpty()) return@withContext ImportResult(0, 0, 0, "No files selected.")
            var imported = 0
            var skipped = 0
            var failed = 0
            val batch = mutableListOf<Track>()
            val existingPaths = trackDao.getAllRelativePaths().toMutableSet()

            for (uri in uris) {
                currentCoroutineContext().ensureActive()
                val fileName = resolveDisplayName(uri) ?: "track_${System.currentTimeMillis()}.mp3"
                val ext = fileName.substringAfterLast('.', "").lowercase()
                if (ext !in SUPPORTED_EXTENSIONS) {
                    skipped++
                    continue
                }

                val sanitizedName = sanitizeSegment(fileName)
                val dotIndex = sanitizedName.lastIndexOf('.')
                val baseName = if (dotIndex > 0) sanitizedName.substring(0, dotIndex) else sanitizedName
                val extPart = if (dotIndex > 0) sanitizedName.substring(dotIndex + 1) else null

                var candidateName = sanitizedName
                var relativePath = "Imported/$candidateName"
                var destFile = File(musicRootDir, relativePath)
                var suffix = 2
                while (relativePath in existingPaths || destFile.exists()) {
                    candidateName = if (extPart != null) "${baseName}_$suffix.$extPart" else "${baseName}_$suffix"
                    relativePath = "Imported/$candidateName"
                    destFile = File(musicRootDir, relativePath)
                    suffix++
                }

                if (!isUnderMusicRoot(destFile)) {
                    failed++
                    continue
                }
                destFile.parentFile?.mkdirs()

                val copied = copyUriToFile(uri, destFile)
                if (!copied) {
                    destFile.delete()
                    failed++
                    continue
                }

                val track = extractTrackFromFile(
                    file = destFile,
                    relativePath = relativePath,
                    source = TrackSource.LOCAL_IMPORT,
                    sourceRef = null,
                    resolveFolderArtwork = { null }
                )
                if (track != null) {
                    existingPaths.add(relativePath)
                    batch.add(track)
                    imported++
                } else {
                    destFile.delete()
                    failed++
                }
            }

            if (batch.isNotEmpty()) {
                trackDao.upsertAll(batch.map { it.toEntity() })
            }
            if (imported > 0) {
                runCatching { onTracksImported?.invoke() }
            }

            ImportResult(
                importedCount = imported,
                skippedCount = skipped,
                failedCount = failed,
                message = "Imported $imported song(s)" +
                    (if (skipped > 0) ", skipped $skipped" else "") +
                    (if (failed > 0) ", $failed failed" else "")
            )
        }
    }

    /**
     * Copies a SAF folder tree into app-managed Music/ preserving relative subfolders and folder art.
     */
    suspend fun importFolderCopy(
        treeUri: Uri,
        onProgress: (processed: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): ImportResult = importMutex.withLock {
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root == null || !root.exists() || !root.canRead()) {
                return@withContext ImportResult(0, 0, 1, "Could not access selected folder.")
            }
            val rootFolderName = sanitizeSegment(root.name ?: "ImportedFolder")

            var imported = 0
            var skipped = 0
            var failed = 0
            var processed = 0
            val tracksToInsert = mutableListOf<Track>()
            val existingPaths = trackDao.getAllRelativePaths().toMutableSet()
            val visitedDirUris = mutableSetOf<String>()

            suspend fun flushIfNeeded() {
                if (tracksToInsert.size >= 25) {
                    trackDao.upsertAll(tracksToInsert.map { it.toEntity() })
                    tracksToInsert.clear()
                }
            }

            suspend fun walk(dir: DocumentFile, relativePrefix: String, depth: Int) {
                currentCoroutineContext().ensureActive()
                if (depth > MAX_WALK_DEPTH) return
                if (!visitedDirUris.add(dir.uri.toString())) return

                val children = try {
                    dir.listFiles()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    return
                }

                var folderArtResolved = false
                var cachedFolderArtKey: String? = null
                val resolveFolderArt: suspend () -> String? = {
                    if (!folderArtResolved) {
                        folderArtResolved = true
                        cachedFolderArtKey = extractFolderArtworkKey(children)
                    }
                    cachedFolderArtKey
                }

                for (child in children) {
                    currentCoroutineContext().ensureActive()
                    val childName = child.name ?: continue
                    if (child.isDirectory) {
                        walk(child, "$relativePrefix/${sanitizeSegment(childName)}", depth + 1)
                    } else if (child.isFile) {
                        val ext = childName.substringAfterLast('.', "").lowercase()
                        if (ext !in SUPPORTED_EXTENSIONS) continue
                        processed++
                        onProgress(processed, 0, childName)
                        val relPath = "$relativePrefix/${sanitizeSegment(childName)}"
                        if (relPath in existingPaths) {
                            skipped++
                            continue
                        }
                        val destFile = File(musicRootDir, relPath)
                        if (!isUnderMusicRoot(destFile)) {
                            failed++
                            continue
                        }
                        destFile.parentFile?.mkdirs()
                        if (!copyUriToFile(child.uri, destFile)) {
                            destFile.delete()
                            failed++
                            continue
                        }
                        val track = extractTrackFromFile(
                            file = destFile,
                            relativePath = relPath,
                            source = TrackSource.LOCAL_IMPORT,
                            sourceRef = null,
                            resolveFolderArtwork = resolveFolderArt
                        )
                        if (track != null) {
                            existingPaths.add(relPath)
                            tracksToInsert.add(track)
                            imported++
                            flushIfNeeded()
                        } else {
                            destFile.delete()
                            failed++
                        }
                    }
                }
            }

            walk(root, rootFolderName, 0)
            if (tracksToInsert.isNotEmpty()) {
                trackDao.upsertAll(tracksToInsert.map { it.toEntity() })
            }
            if (imported > 0) {
                runCatching { onTracksImported?.invoke() }
            }

            ImportResult(
                importedCount = imported,
                skippedCount = skipped,
                failedCount = failed,
                message = "Copied $imported song(s) from ${root.name ?: "folder"}" +
                    (if (skipped > 0) " ($skipped already imported)" else "")
            )
        }
    }

    /**
     * Links a SAF folder in-place without copying audio files by persisting read URI permissions.
     */
    suspend fun linkFolder(
        treeUri: Uri,
        onProgress: (processed: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): ImportResult = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val root = DocumentFile.fromTreeUri(context, treeUri)
        if (root == null || !root.exists() || !root.canRead()) {
            return@withContext ImportResult(0, 0, 1, "Could not open linked folder.")
        }
        val displayName = root.name ?: "Linked Folder"
        val existingFolders = metaDao.getLinkedFolders()
        val folderId = existingFolders.firstOrNull { it.treeUri == treeUri.toString() }?.id
            ?: UUID.randomUUID().toString()

        val result = scanLinkedFolder(folderId, treeUri, displayName, onProgress)
        schedulePeriodicLinkedFolderRescan()
        result
    }

    suspend fun rescanLinkedFolder(folderId: String, treeUriString: String, displayName: String): ImportResult =
        withContext(Dispatchers.IO) {
            scanLinkedFolder(folderId, treeUriString.toUri(), displayName)
        }

    suspend fun unlinkFolder(folderId: String) = withContext(Dispatchers.IO) {
        val folder = metaDao.getLinkedFolderById(folderId)
        trackDao.deleteBySourceRef(folderId)
        metaDao.deleteLinkedFolder(folderId)
        val remaining = metaDao.getLinkedFolders()
        if (folder != null && remaining.none { it.treeUri == folder.treeUri }) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    folder.treeUri.toUri(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        if (remaining.isEmpty()) {
            WorkManager.getInstance(context).cancelUniqueWork(SunLinkedFolderRescanWorker.WORK_NAME)
        }
    }

    private suspend fun scanLinkedFolder(
        folderId: String,
        treeUri: Uri,
        displayName: String,
        onProgress: (processed: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): ImportResult = importMutex.withLock {
        val hasPersistedRead = context.contentResolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isReadPermission
        }
        if (!hasPersistedRead) {
            return@withLock ImportResult(0, 0, 1, "Folder permission lost or folder unavailable.")
        }

        val root = DocumentFile.fromTreeUri(context, treeUri)
        if (root == null || !root.exists() || !root.canRead()) {
            return@withLock ImportResult(0, 0, 1, "Folder permission lost or folder unavailable.")
        }

        // Persist the LinkedFolder row BEFORE walking so cancelling mid-scan never orphans
        // flushed tracks and never lets a replaced copy-folder worker revoke this URI permission.
        val existingFolder = metaDao.getLinkedFolderById(folderId)
        val scanStartedAt = System.currentTimeMillis()
        metaDao.upsertLinkedFolder(
            LinkedFolderEntity(
                id = folderId,
                treeUri = treeUri.toString(),
                displayName = displayName,
                addedAt = existingFolder?.addedAt ?: scanStartedAt,
                lastScannedAt = existingFolder?.lastScannedAt,
                trackCount = existingFolder?.trackCount ?: 0
            )
        )

        var imported = 0
        var skipped = 0
        var failed = 0
        var processed = 0
        var hadListingError = false
        val seenUris = mutableSetOf<String>()
        val existingUris = trackDao.getContentUrisForSourceRef(folderId).toMutableSet()
        val visitedDirUris = mutableSetOf<String>()
        val batch = mutableListOf<Track>()

        suspend fun flushIfNeeded() {
            if (batch.size >= 25) {
                trackDao.upsertAll(batch.map { it.toEntity() })
                batch.clear()
            }
        }

        suspend fun walk(dir: DocumentFile, relativePrefix: String, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (depth > MAX_WALK_DEPTH) return
            if (!visitedDirUris.add(dir.uri.toString())) return
            if (!dir.exists() || !dir.canRead()) {
                hadListingError = true
                return
            }

            val children = try {
                dir.listFiles()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                hadListingError = true
                return
            }

            var folderArtResolved = false
            var cachedFolderArtKey: String? = null
            val resolveFolderArt: suspend () -> String? = {
                if (!folderArtResolved) {
                    folderArtResolved = true
                    cachedFolderArtKey = extractFolderArtworkKey(children)
                }
                cachedFolderArtKey
            }

            for (child in children) {
                currentCoroutineContext().ensureActive()
                val childName = child.name ?: continue
                if (child.isDirectory) {
                    walk(child, "$relativePrefix/$childName", depth + 1)
                } else if (child.isFile) {
                    val ext = childName.substringAfterLast('.', "").lowercase()
                    if (ext !in SUPPORTED_EXTENSIONS) continue
                    processed++
                    onProgress(processed, 0, childName)
                    val uriStr = child.uri.toString()
                    seenUris += uriStr
                    if (uriStr in existingUris) {
                        skipped++
                        continue
                    }
                    val track = extractTrackFromContentUri(
                        uri = child.uri,
                        fileName = childName,
                        relativePath = "$relativePrefix/$childName",
                        folderId = folderId,
                        resolveFolderArtwork = resolveFolderArt
                    )
                    if (track != null) {
                        existingUris.add(uriStr)
                        batch.add(track)
                        imported++
                        flushIfNeeded()
                    } else {
                        failed++
                    }
                }
            }
        }

        var removed = 0
        try {
            walk(root, displayName, 0)
            if (batch.isNotEmpty()) {
                trackDao.upsertAll(batch.map { it.toEntity() })
                batch.clear()
            }

            // Only prune missing tracks if the folder remained readable and no listing error occurred.
            if (!hadListingError && root.exists() && root.canRead()) {
                val existingLinked = trackDao.getTracksBySourceRef(folderId)
                val idsToDelete = existingLinked
                    .filter { old -> old.contentUri != null && old.contentUri !in seenUris }
                    .map { it.id }
                removed = idsToDelete.size
                idsToDelete.chunked(500).forEach { chunk ->
                    trackDao.deleteByIds(chunk)
                }
            }
        } finally {
            withContext(NonCancellable) {
                if (batch.isNotEmpty()) {
                    runCatching { trackDao.upsertAll(batch.map { it.toEntity() }) }
                    batch.clear()
                }
                if (imported > 0) {
                    runCatching { onTracksImported?.invoke() }
                }
                val now = System.currentTimeMillis()
                val accurateTrackCount = runCatching { trackDao.getTracksBySourceRef(folderId).size }.getOrDefault(0)
                runCatching {
                    metaDao.upsertLinkedFolder(
                        LinkedFolderEntity(
                            id = folderId,
                            treeUri = treeUri.toString(),
                            displayName = displayName,
                            addedAt = existingFolder?.addedAt ?: scanStartedAt,
                            lastScannedAt = now,
                            trackCount = accurateTrackCount
                        )
                    )
                }
            }
        }

        ImportResult(
            importedCount = imported,
            skippedCount = skipped,
            failedCount = failed,
            message = "Linked $displayName: $imported new, $skipped existing" +
                (if (removed > 0) ", $removed removed" else "") +
                (if (hadListingError) " (partial scan; pruning skipped)" else "")
        )
    }

    private suspend fun extractFolderArtworkKey(children: Array<DocumentFile>): String? {
        val images = children.filter { child ->
            child.isFile && child.name?.substringAfterLast('.', "")?.lowercase() in IMAGE_EXTENSIONS
        }
        if (images.isEmpty()) return null
        val chosen = PREFERRED_COVER_NAMES.firstNotNullOfOrNull { preferred ->
            images.firstOrNull { img ->
                img.name?.substringBeforeLast('.')?.lowercase() == preferred
            }
        } ?: images.first()

        val bytes = readBoundedBytes(chosen.uri, MAX_COVER_ART_BYTES) ?: return null
        return artworkCache.saveArtworkBytes(bytes)
    }

    private suspend fun readBoundedBytes(uri: Uri, maxBytes: Int): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun extractTrackFromFile(
        file: File,
        relativePath: String,
        source: TrackSource,
        sourceRef: String?,
        resolveFolderArtwork: suspend () -> String?
    ): Track? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            buildTrackFromRetriever(
                retriever = retriever,
                fallbackTitle = file.nameWithoutExtension,
                ext = file.extension.lowercase(),
                relativePath = relativePath,
                contentUri = null,
                source = source,
                sourceRef = sourceRef,
                resolveFolderArtwork = resolveFolderArtwork
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun extractTrackFromContentUri(
        uri: Uri,
        fileName: String,
        relativePath: String,
        folderId: String,
        resolveFolderArtwork: suspend () -> String?
    ): Track? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            buildTrackFromRetriever(
                retriever = retriever,
                fallbackTitle = fileName.substringBeforeLast('.'),
                ext = fileName.substringAfterLast('.', "").lowercase(),
                relativePath = relativePath,
                contentUri = uri.toString(),
                source = TrackSource.LINKED_FOLDER,
                sourceRef = folderId,
                resolveFolderArtwork = resolveFolderArtwork
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun buildTrackFromRetriever(
        retriever: MediaMetadataRetriever,
        fallbackTitle: String,
        ext: String,
        relativePath: String,
        contentUri: String?,
        source: TrackSource,
        sourceRef: String?,
        resolveFolderArtwork: suspend () -> String?
    ): Track? {
        val durationMs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L).coerceAtLeast(0L)
        if (ext == "mp4") {
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            if (hasAudio != "yes" || durationMs <= 0L) return null
        }

        val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            ?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackTitle
        val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            ?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Artist"
        val albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            ?.trim()?.takeIf { it.isNotEmpty() }
        val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            ?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Album"
        val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            ?.trim().orEmpty()
        val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
            ?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2100 }
        val trackNumber = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            ?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        val bitRateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
            ?.toIntOrNull()
        // Sample rate and bit depth keys only exist from Android 12
        val sampleRate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toDoubleOrNull()
        } else null
        val bitDepth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
        } else null

        val embeddedArtKey = retriever.embeddedPicture?.let { bytes ->
            artworkCache.saveArtworkBytes(bytes)
        }
        val artworkKey = embeddedArtKey ?: resolveFolderArtwork()

        return Track(
            id = UUID.randomUUID().toString(),
            relativePath = relativePath,
            contentUri = contentUri,
            source = source,
            sourceRef = sourceRef,
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            genre = genre,
            language = detectLanguageHeuristic(title, artist, album),
            year = year,
            trackNumber = trackNumber,
            durationMs = durationMs,
            artworkKey = artworkKey,
            favorite = false,
            addedAt = System.currentTimeMillis(),
            codec = ext.uppercase().ifBlank { "AUDIO" },
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            bitRateKbps = bitRateBps?.let { it / 1000 }
        )
    }

    private suspend fun copyUriToFile(uri: Uri, destFile: File): Boolean {
        return try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            output.write(buffer, 0, read)
                        }
                    }
                }
                true
            } ?: false
            if (!copied) {
                destFile.delete()
            }
            copied
        } catch (ce: CancellationException) {
            destFile.delete()
            throw ce
        } catch (_: Exception) {
            destFile.delete()
            false
        }
    }

    private fun isUnderMusicRoot(file: File): Boolean {
        val rootCanonical = runCatching { musicRootDir.canonicalPath }.getOrNull() ?: return false
        val fileCanonical = runCatching { file.canonicalPath }.getOrNull() ?: return false
        return fileCanonical.startsWith(rootCanonical + File.separator)
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun sanitizeSegment(name: String): String {
        val cleaned = name.replace(UNSAFE_SEGMENT_REGEX, "_").trim()
        return when {
            cleaned.isEmpty() || cleaned == "." || cleaned == ".." -> "file"
            else -> cleaned
        }
    }

    private fun detectLanguageHeuristic(title: String, artist: String, album: String): String? {
        // Only assign an initial language on import when the title/album uses an unambiguous
        // non-Latin script (Kana, Hangul, Devanagari, Arabic, Cyrillic, Thai, etc.).
        // Latin diacritics and Kanji-only CJK are intentionally left null so the full enrichment
        // engine (lyrics + MusicBrainz + ML Kit + regional genres) resolves them without false guesses.
        return com.sunmusic.app.core.metadata.MetadataTextAnalyzer.detectLanguageFromScript(
            "$title $album",
            allowAmbiguousCjk = false
        )
    }
}
