package com.sunmusic.app.core.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sunmusic.app.MainActivity
import com.sunmusic.app.SunApplication
import com.sunmusic.app.core.database.toDomain
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import com.sunmusic.app.core.network.MediaServerProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Foreground WorkManager worker that keeps downloading music from the Media Server
 * cleanly in the background even when the user switches apps or locks the screen
 * (using ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC and resumable `.part` downloads).
 */
class SunDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val WORK_NAME = "sun_music_background_download"
        const val KEY_MODE = "mode"
        const val MODE_ALL_SERVER = "ALL_SERVER"
        const val MODE_TRACK_IDS_FILE = "TRACK_IDS_FILE"
        const val KEY_IDS_FILE_PATH = "ids_file_path"
        const val KEY_LABEL = "label"

        const val PROGRESS_COMPLETED = "completed"
        const val PROGRESS_TOTAL = "total"
        const val PROGRESS_FAILED = "failed"
        const val PROGRESS_TITLE = "current_title"

        private const val CHANNEL_ID = "sun_music_downloads"
        private const val NOTIFICATION_ID = 4102
        private const val COMPLETE_NOTIFICATION_ID = 4103
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        ensureNotificationChannel()
        return buildForegroundInfo(
            completed = 0,
            total = 0,
            currentTitle = "Preparing download..."
        )
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as? SunApplication ?: return Result.failure()
        val repo = app.container.mediaServerRepository
        val trackDao = app.container.database.trackDao()

        ensureNotificationChannel()
        repo.claimActiveDownloadWorkIfUnset(id)

        val mode = inputData.getString(KEY_MODE) ?: MODE_ALL_SERVER
        val label = inputData.getString(KEY_LABEL) ?: "server music"
        val config = repo.serverConfigFlow.first()
        val requiredQuality = if (config.protocol == MediaServerProtocol.SUN_SERVER) config.libraryQuality else null

        val allServerTracks = trackDao.getAllTracks()
            .map { it.toDomain() }
            .filter {
                (it.source == TrackSource.MEDIA_SERVER || it.source == TrackSource.PLEX) &&
                    (config.serverId.isBlank() || it.serverId.isNullOrBlank() || it.serverId == config.serverId)
            }

        val targetTracks: List<Track> = when (mode) {
            MODE_TRACK_IDS_FILE -> {
                val path = inputData.getString(KEY_IDS_FILE_PATH)
                val idSet = path?.let { File(it) }
                    ?.takeIf { it.exists() }
                    ?.readLines()
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.toSet()
                    ?: emptySet()
                allServerTracks.filter { it.id in idSet }
            }
            else -> allServerTracks
        }

        val pending = targetTracks.filter { !repo.isTrackDownloadedLocally(it, requiredQuality) }
        if (pending.isEmpty()) {
            inputData.getString(KEY_IDS_FILE_PATH)?.let { runCatching { File(it).delete() } }
            repo.updateDownloadProgress(
                DownloadProgressState(
                    isDownloading = false,
                    lastSummary = "All $label tracks are already downloaded on your phone."
                ),
                workId = id
            )
            return Result.success()
        }

        val total = pending.size
        var completed = 0
        var failed = 0

        // Promote to a dataSync foreground service so Android/One UI does not pause downloads when backgrounded
        runCatching {
            setForeground(buildForegroundInfo(0, total, pending.first().title))
        }

        repo.updateDownloadProgress(
            DownloadProgressState(
                isDownloading = true,
                completed = 0,
                total = total,
                failed = 0,
                currentTitle = pending.first().title
            ),
            workId = id
        )

        try {
            for (track in pending) {
                if (isStopped) {
                    repo.updateDownloadProgress(
                        DownloadProgressState(
                            isDownloading = false,
                            completed = completed,
                            total = total,
                            failed = failed,
                            lastSummary = "Download paused after $completed of $total song(s)."
                        ),
                        workId = id
                    )
                    return Result.success()
                }

                repo.updateDownloadProgress(
                    DownloadProgressState(
                        isDownloading = true,
                        completed = completed,
                        total = total,
                        failed = failed,
                        currentTitle = track.title
                    ),
                    workId = id
                )
                setProgress(
                    workDataOf(
                        PROGRESS_COMPLETED to completed,
                        PROGRESS_TOTAL to total,
                        PROGRESS_FAILED to failed,
                        PROGRESS_TITLE to track.title
                    )
                )
                runCatching {
                    setForeground(buildForegroundInfo(completed, total, track.title))
                }

                val res = repo.downloadTrackForOffline(track)
                if (res.isSuccess) {
                    completed++
                } else {
                    failed++
                }
            }

            // If network dropped mid-batch and every remaining track failed, let WorkManager retry when back online.
            // Keep the IDs file for the retry; only a final run cleans it up and announces the result.
            if (failed > 0 && completed == 0 && runAttemptCount < 3) {
                repo.updateDownloadProgress(
                    DownloadProgressState(
                        isDownloading = false,
                        total = total,
                        failed = failed,
                        lastSummary = "Couldn't reach the server — retrying when the connection is back."
                    ),
                    workId = id
                )
                return Result.retry()
            }

            inputData.getString(KEY_IDS_FILE_PATH)?.let { runCatching { File(it).delete() } }

            val summary = "Downloaded $completed of $total song(s) to your phone" +
                (if (failed > 0) " ($failed failed — tap Download again to retry)." else ".")

            repo.updateDownloadProgress(
                DownloadProgressState(
                    isDownloading = false,
                    completed = completed,
                    total = total,
                    failed = failed,
                    lastSummary = summary
                ),
                workId = id
            )
            postCompletionNotification(summary)
            return Result.success()
        } catch (ce: CancellationException) {
            repo.updateDownloadProgress(
                DownloadProgressState(
                    isDownloading = false,
                    completed = completed,
                    total = total,
                    failed = failed,
                    lastSummary = "Download paused after $completed of $total song(s)."
                ),
                workId = id
            )
            throw ce
        }
    }

    private fun buildForegroundInfo(completed: Int, total: Int, currentTitle: String): ForegroundInfo {
        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val openAppIntent = PendingIntent.getActivity(
            applicationContext,
            10,
            Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (total > 0) {
            "Downloading music ($completed / $total)"
        } else {
            "Downloading music..."
        }

        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(currentTitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openAppIntent)
            .setProgress(total.coerceAtLeast(1), completed.coerceIn(0, total.coerceAtLeast(1)), total == 0)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun postCompletionNotification(summary: String) {
        runCatching {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val openAppIntent = PendingIntent.getActivity(
                applicationContext,
                11,
                Intent(applicationContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Sun Music downloads complete")
                .setContentText(summary)
                .setAutoCancel(true)
                .setSilent(true)
                .setContentIntent(openAppIntent)
                .build()
            nm.notify(COMPLETE_NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Music Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows background progress when downloading music from your Media Server"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }
}
