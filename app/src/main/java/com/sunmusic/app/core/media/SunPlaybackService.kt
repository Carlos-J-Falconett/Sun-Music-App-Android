package com.sunmusic.app.core.media

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.sunmusic.app.MainActivity
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * In-process bridge allowing [SunPlaybackService]'s [MediaSession] (lock screen,
 * notification controls, Bluetooth headphones, Android Auto) to route Next/Previous
 * commands directly through [PlaybackController]'s [QueueManager].
 */
object SunPlaybackBridge {
    @Volatile
    var onSkipNext: (() -> Unit)? = null

    @Volatile
    var onSkipPrevious: (() -> Unit)? = null

    @Volatile
    var onForceSkipPrevious: (() -> Unit)? = null

    @Volatile
    var hasNext: () -> Boolean = { false }

    @Volatile
    var hasPrevious: () -> Boolean = { false }
}

/**
 * Foreground Media3 MediaSessionService owning the single ExoPlayer instance,
 * 10-band biquad EQ DSP, real-time FFT spectrum analyzer, audio focus,
 * noisy-headset pause, lock-screen/Bluetooth queue controls, and origin-scoped
 * authenticated HTTP Range streaming (`Authorization: Bearer <token>`) per ANDROID_GUIDE.md §5.
 */
class SunPlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val dataSourceFactory = DefaultDataSource.Factory(this, sharedAuthenticatedHttpDataSourceFactory)

        // Chain: 10-band biquad EQ -> bit-perfect FFT spectrum tap -> AudioTrack
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(
                        arrayOf(
                            SunEqualizerAudioProcessor(),
                            SunSpectrumAudioProcessor()
                        )
                    )
                    .build()
            }
        }

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        // Wrap ExoPlayer so MediaSession exposes Next/Previous on lock screen, notification & Bluetooth
        // even when ExoPlayer holds only the active single MediaItem managed by QueueManager.
        val sessionPlayer = object : ForwardingPlayer(exoPlayer) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = SunPlaybackBridge.hasNext()

            override fun hasPreviousMediaItem(): Boolean = SunPlaybackBridge.hasPrevious()

            override fun seekToNext() {
                SunPlaybackBridge.onSkipNext?.invoke() ?: super.seekToNext()
            }

            override fun seekToNextMediaItem() {
                SunPlaybackBridge.onSkipNext?.invoke() ?: super.seekToNextMediaItem()
            }

            override fun seekToPrevious() {
                SunPlaybackBridge.onSkipPrevious?.invoke() ?: super.seekToPrevious()
            }

            override fun seekToPreviousMediaItem() {
                (SunPlaybackBridge.onForceSkipPrevious ?: SunPlaybackBridge.onSkipPrevious)?.invoke()
                    ?: super.seekToPreviousMediaItem()
            }
        }

        // Restrict external MediaSession controllers (Bluetooth, Auto, SystemUI, other apps)
        // from injecting arbitrary URIs via COMMAND_SET_MEDIA_ITEM / COMMAND_CHANGE_MEDIA_ITEMS.
        val sessionCallback = object : MediaSession.Callback {
            @OptIn(UnstableApi::class)
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val playerCommands = if (controller.packageName == packageName) {
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                } else {
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                        .remove(Player.COMMAND_SET_MEDIA_ITEM)
                        .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                        .build()
                }
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS)
                    .setAvailablePlayerCommands(playerCommands)
                    .build()
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        player = exoPlayer
        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setCallback(sessionCallback)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val currentPlayer = player
        if (currentPlayer == null ||
            !currentPlayer.playWhenReady ||
            currentPlayer.mediaItemCount == 0 ||
            currentPlayer.playbackState == Player.STATE_IDLE ||
            currentPlayer.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        SunAudioSpectrumBus.clear()
        mediaSession?.release()
        mediaSession = null
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        private data class AuthOrigin(
            val token: String,
            val scheme: String,
            val host: String,
            val port: Int
        )

        private val authOriginRef = AtomicReference<AuthOrigin?>(null)

        private val sharedAuthenticatedHttpDataSourceFactory: DataSource.Factory =
            buildAuthenticatedHttpDataSourceFactory()

        // Built in a function so the opt-in covers the builder calls (lint can't see one on a property initializer)
        @OptIn(UnstableApi::class)
        private fun buildAuthenticatedHttpDataSourceFactory(): DataSource.Factory {
            val baseHttpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent("SunMusicAndroid/0.1")
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(30_000)
                .setAllowCrossProtocolRedirects(false)

            return ResolvingDataSource.Factory(baseHttpFactory) { dataSpec ->
                val origin = authOriginRef.get()
                if (origin != null && matchesOrigin(dataSpec.uri, origin)) {
                    dataSpec.withAdditionalHeaders(
                        mapOf("Authorization" to "Bearer ${origin.token}")
                    )
                } else {
                    dataSpec
                }
            }
        }

        /**
         * Updates the Bearer token and restricts attachment strictly to requests whose
         * `(scheme, host, effectivePort)` match [allowedOriginUrl]. If either [token] or
         * [allowedOriginUrl] is null/blank/invalid, no `Authorization` header is sent.
         */
        @OptIn(UnstableApi::class)
        fun updateBearerToken(token: String?, allowedOriginUrl: String? = null) {
            val cleanToken = token?.trim().orEmpty()
            val cleanOrigin = allowedOriginUrl?.trim().orEmpty()
            if (cleanToken.isEmpty() || cleanOrigin.isEmpty()) {
                authOriginRef.set(null)
                return
            }
            val parsed = parseAuthOrigin(cleanToken, cleanOrigin)
            authOriginRef.set(parsed)
        }

        private fun parseAuthOrigin(token: String, originUrl: String): AuthOrigin? {
            return runCatching {
                val uri = URI(originUrl)
                val scheme = uri.scheme?.lowercase(Locale.ROOT)?.takeIf { it == "http" || it == "https" }
                    ?: return@runCatching null
                val host = uri.host?.trimStart('[')?.trimEnd(']')?.lowercase(Locale.ROOT)
                    ?.takeIf { it.isNotBlank() }
                    ?: return@runCatching null
                val port = effectivePort(scheme, uri.port)
                if (port <= 0) return@runCatching null
                AuthOrigin(token = token, scheme = scheme, host = host, port = port)
            }.getOrNull()
        }

        private fun matchesOrigin(uri: Uri, origin: AuthOrigin): Boolean {
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
            val host = uri.host?.trimStart('[')?.trimEnd(']')?.lowercase(Locale.ROOT) ?: return false
            val port = effectivePort(scheme, uri.port)
            return scheme == origin.scheme && host == origin.host && port == origin.port
        }

        private fun effectivePort(scheme: String, port: Int): Int = when {
            port > 0 -> port
            scheme == "https" -> 443
            scheme == "http" -> 80
            else -> -1
        }
    }
}
