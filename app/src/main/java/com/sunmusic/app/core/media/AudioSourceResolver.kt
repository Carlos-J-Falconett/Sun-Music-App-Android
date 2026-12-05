package com.sunmusic.app.core.media

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.net.toUri
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import com.sunmusic.app.core.network.CellularStreamingPolicy
import com.sunmusic.app.core.sync.MediaServerRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ResolvedMedia {
    data class PlayableUri(val uri: Uri) : ResolvedMedia
    data class RequiresCellularApproval(val track: Track, val reason: String) : ResolvedMedia
    data class Unavailable(val reason: String) : ResolvedMedia
}

interface AudioSourceResolver {
    suspend fun resolve(track: Track, bypassCellularGate: Boolean = false): ResolvedMedia
}

class CompositeAudioSourceResolver(
    private val context: Context,
    private val mediaServerRepository: MediaServerRepository
) : AudioSourceResolver {

    // File checks and SAF descriptor probes are blocking I/O, so keep them off the main thread
    override suspend fun resolve(track: Track, bypassCellularGate: Boolean): ResolvedMedia = withContext(Dispatchers.IO) {
        when (track.source) {
            TrackSource.LOCAL_IMPORT, TrackSource.DEMO -> {
                val file = resolveSafeLocalFile(track.relativePath)
                if (file != null) {
                    ResolvedMedia.PlayableUri(file.toUri())
                } else {
                    ResolvedMedia.Unavailable("Audio file missing from app storage: ${track.relativePath}")
                }
            }
            TrackSource.LINKED_FOLDER -> {
                val uriStr = track.contentUri
                if (uriStr.isNullOrBlank()) {
                    ResolvedMedia.Unavailable("Linked folder track is missing its content URI.")
                } else {
                    val uri = uriStr.toUri()
                    val readable = runCatching {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
                    }.getOrDefault(false)
                    if (readable) {
                        ResolvedMedia.PlayableUri(uri)
                    } else {
                        ResolvedMedia.Unavailable("Linked folder permission revoked or file moved.")
                    }
                }
            }
            TrackSource.MEDIA_SERVER, TrackSource.PLEX -> {
                val config = mediaServerRepository.serverConfigFlow.first()
                val localFile = resolveSafeLocalFile(track.relativePath)

                // 1. Prefer locally downloaded copy when it matches the active library quality tier
                if (localFile != null) {
                    val matchesQuality = !config.isConfigured ||
                        !track.relativePath.startsWith("Server/") ||
                        track.relativePath.contains("/${config.libraryQuality.wireValue}/")
                    if (matchesQuality) {
                        return@withContext ResolvedMedia.PlayableUri(localFile.toUri())
                    }
                }

                // 2. Fall back to any valid locally downloaded file when unconfigured or offline
                if (!config.isConfigured) {
                    if (localFile != null) {
                        return@withContext ResolvedMedia.PlayableUri(localFile.toUri())
                    }
                    return@withContext ResolvedMedia.Unavailable("Media server is not configured.")
                }

                if (isDeviceOffline()) {
                    if (localFile != null) {
                        return@withContext ResolvedMedia.PlayableUri(localFile.toUri())
                    }
                    return@withContext ResolvedMedia.Unavailable("You are offline and ${track.title} is not downloaded.")
                }

                // 3. Check cellular policy before remote streaming; fall back to local download on WIFI_ONLY
                val onCellular = mediaServerRepository.isOnCellularNetwork()
                if (onCellular && !bypassCellularGate) {
                    when (config.cellularPolicy) {
                        CellularStreamingPolicy.WIFI_ONLY -> {
                            if (localFile != null) {
                                return@withContext ResolvedMedia.PlayableUri(localFile.toUri())
                            }
                            return@withContext ResolvedMedia.Unavailable("Streaming over cellular is disabled in Media Server settings (Wi-Fi Only).")
                        }
                        CellularStreamingPolicy.ASK_FOR_HIRES -> {
                            if (track.isLossless || (track.bitRateKbps ?: 0) >= 500) {
                                return@withContext ResolvedMedia.RequiresCellularApproval(
                                    track = track,
                                    reason = "${track.title} (${track.codec ?: "Hi-Res"}) is a lossless/hi-res stream over cellular data."
                                )
                            }
                        }
                        CellularStreamingPolicy.ALWAYS_ALLOW -> Unit
                    }
                }

                val streamUrl = mediaServerRepository.buildStreamUrlForTrack(track)
                if (streamUrl.isNullOrBlank()) {
                    if (localFile != null) {
                        ResolvedMedia.PlayableUri(localFile.toUri())
                    } else {
                        ResolvedMedia.Unavailable("Could not build stream URL for ${track.title}.")
                    }
                } else {
                    ResolvedMedia.PlayableUri(streamUrl.toUri())
                }
            }
            TrackSource.APPLE_MUSIC -> {
                val streamUrl = track.sourceRef?.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: track.contentUri?.takeIf { it.startsWith("http", ignoreCase = true) }
                if (!streamUrl.isNullOrBlank()) {
                    ResolvedMedia.PlayableUri(streamUrl.toUri())
                } else {
                    ResolvedMedia.Unavailable("Apple Music track has no playable preview/stream URL. Full DRM playback requires Apple MusicKit SDK.")
                }
            }
        }
    }

    private fun resolveSafeLocalFile(relativePath: String): File? {
        if (relativePath.isBlank()) return null
        val musicRoot = File(context.applicationContext.filesDir, "Music")
        val candidate = File(musicRoot, relativePath)
        val rootCanonical = runCatching { musicRoot.canonicalPath }.getOrNull() ?: return null
        val fileCanonical = runCatching { candidate.canonicalPath }.getOrNull() ?: return null
        val expectedPrefix = if (rootCanonical.endsWith(File.separator)) rootCanonical else rootCanonical + File.separator
        if (!fileCanonical.startsWith(expectedPrefix)) return null
        return candidate.takeIf { it.isFile && it.canRead() && it.length() > 0L }
    }

    private fun isDeviceOffline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return true
        val caps = cm.getNetworkCapabilities(network) ?: return true
        val hasTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        return !hasTransport
    }
}
