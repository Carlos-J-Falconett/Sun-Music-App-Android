package com.sunmusic.app.core.files

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sunmusic.app.MainActivity
import com.sunmusic.app.SunApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class LocalImportProgressState(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val currentName: String = "",
    val lastSummary: String? = null
)

/**
 * Foreground WorkManager worker for large local folder copy imports and linked-folder scans.
 * Survives Activity destruction and displays live notification + in-app progress.
 */
class SunLocalImportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val WORK_NAME = "sun_local_library_import"
        const val RESCAN_WORK_NAME = SunLinkedFolderRescanWorker.WORK_NAME
        const val KEY_MODE = "mode"
        const val KEY_TREE_URI = "tree_uri"
        const val MODE_IMPORT_FOLDER = "IMPORT_FOLDER"
        const val MODE_LINK_FOLDER = "LINK_FOLDER"

        private const val CHANNEL_ID = "sun_music_local_import"
        private const val NOTIFICATION_ID = 4110
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        ensureChannel()
        return buildForegroundInfo(0, 0, "Scanning local folder...")
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as? SunApplication ?: return Result.failure()
        val importer = app.container.libraryImporter
        importer.claimActiveWorkIfUnset(id)

        val mode = inputData.getString(KEY_MODE) ?: MODE_IMPORT_FOLDER
        val treeUriStr = inputData.getString(KEY_TREE_URI)?.takeIf { it.isNotBlank() }
        if (treeUriStr == null) {
            importer.updateImportProgress(
                LocalImportProgressState(
                    isRunning = false,
                    lastSummary = "Folder import error: missing folder URI."
                ),
                workId = id
            )
            return Result.failure()
        }
        val treeUri = treeUriStr.toUri()

        ensureChannel()
        try {
            setForeground(buildForegroundInfo(0, 0, "Indexing folder..."))
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Best-effort foreground promotion when backgrounded on API 31+
        }

        importer.updateImportProgress(
            LocalImportProgressState(
                isRunning = true,
                processed = 0,
                total = 0,
                currentName = "Scanning folder..."
            ),
            workId = id
        )

        val notificationManager =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

        return try {
            var lastNotified = 0
            val progressCallback: (Int, Int, String) -> Unit = { processed, total, name ->
                importer.updateImportProgress(
                    LocalImportProgressState(
                        isRunning = true,
                        processed = processed,
                        total = total,
                        currentName = name
                    ),
                    workId = id
                )
                if (processed == 1 || processed - lastNotified >= 5 || (total > 0 && processed >= total)) {
                    lastNotified = processed
                    runCatching {
                        notificationManager?.notify(NOTIFICATION_ID, buildNotification(processed, total, name))
                    }
                }
            }

            val res = when (mode) {
                MODE_LINK_FOLDER -> importer.linkFolder(treeUri, progressCallback)
                else -> importer.importFolderCopy(treeUri, progressCallback)
            }

            importer.updateImportProgress(
                LocalImportProgressState(
                    isRunning = false,
                    processed = res.importedCount + res.skippedCount,
                    total = res.importedCount + res.skippedCount,
                    currentName = "",
                    lastSummary = res.message
                ),
                workId = id
            )
            Result.success()
        } catch (ce: CancellationException) {
            importer.updateImportProgress(
                LocalImportProgressState(
                    isRunning = false,
                    lastSummary = "Folder import cancelled."
                ),
                workId = id
            )
            throw ce
        } catch (e: Exception) {
            importer.updateImportProgress(
                LocalImportProgressState(
                    isRunning = false,
                    lastSummary = "Folder import error: ${e.message ?: "unknown error"}"
                ),
                workId = id
            )
            Result.failure()
        } finally {
            if (mode == MODE_IMPORT_FOLDER) {
                withContext(NonCancellable) {
                    importer.releaseUriPermissionIfNotLinked(treeUri)
                }
            }
        }
    }

    private fun buildNotification(processed: Int, total: Int, currentName: String): Notification {
        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val openIntent = PendingIntent.getActivity(
            applicationContext,
            21,
            Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (total > 0) "Importing music ($processed / $total)" else "Importing music ($processed)..."
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(currentName)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .setProgress(total.coerceAtLeast(1), processed.coerceIn(0, total.coerceAtLeast(1)), total == 0)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()
    }

    private fun buildForegroundInfo(processed: Int, total: Int, currentName: String): ForegroundInfo {
        val notification = buildNotification(processed, total, currentName)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Local Library Import",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress while copying or scanning local music folders"
                    setShowBadge(false)
                }
            )
        }
    }
}

/**
 * Periodic WorkManager job that automatically rescans all linked SAF folders in the background
 * so added or deleted local audio files stay mirrored in Sun's Room library.
 */
class SunLinkedFolderRescanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val WORK_NAME = "sun_periodic_linked_folder_rescan"
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as? SunApplication ?: return Result.success()
        val folders = app.container.database.libraryMetaDao().getLinkedFolders()
        if (folders.isEmpty()) return Result.success()
        for (folder in folders) {
            if (isStopped) break
            try {
                app.container.libraryImporter.rescanLinkedFolder(
                    folderId = folder.id,
                    treeUriString = folder.treeUri,
                    displayName = folder.displayName
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Continue rescanning remaining folders
            }
        }
        return Result.success()
    }
}
