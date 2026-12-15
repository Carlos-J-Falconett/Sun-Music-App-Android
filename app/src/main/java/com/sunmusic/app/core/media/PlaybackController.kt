package com.sunmusic.app.core.media

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.sunmusic.app.core.database.LibraryMetaDao
import com.sunmusic.app.core.database.ListenSessionDao
import com.sunmusic.app.core.database.PlaybackIssueEntity
import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.database.toEntity
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.EqPreset
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.QueueEntry
import com.sunmusic.app.core.model.RepeatMode
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.preferences.PersistedPlaybackSnapshot
import com.sunmusic.app.core.preferences.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class PlaybackUiState(
    val currentTrack: Track? = null,
    val previousTrack: Track? = null,
    val nextTrack: Track? = null,
    val currentEntryId: String? = null,
    val upcomingEntries: List<Pair<QueueEntry, Track>> = emptyList(),
    // Whole queue in play order (entries whose track is missing are skipped) and the current entry's
    // position in it: lets Now Playing lay the discs out as a row that slides along on every skip.
    val queueTracks: List<Pair<QueueEntry, Track>> = emptyList(),
    val currentQueueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val sourceLabel: String = "LIBRARY",
    val errorBanner: String? = null,
    val pendingCellularApproval: Pair<Track, String>? = null,
    val eqEnabled: Boolean = false,
    val activeEqGainsDb: List<Float> = EqPreset.FLAT.gainsDb,
    val isPerTrackEq: Boolean = false,
    // True while a phone / VoIP call owns the audio and is holding the song the user asked to play.
    // Playback is paused for the call and resumes on its own when the call ends.
    val heldByCall: Boolean = false,
    val trackTransitionNonce: Int = 0,
    val trackTransitionDirection: Int = 0 // +1 = forward/next, -1 = backward/prev, 0 = direct load
)

/**
 * Playback position published separately from [PlaybackUiState] so the rest of the UI does not
 * recompose on every position tick. While playing, UI extrapolates between samples with [positionAt].
 */
data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val sampledAtMs: Long = 0L,
    val entryId: String? = null
) {
    fun positionAt(nowMs: Long): Long {
        if (!isPlaying || sampledAtMs == 0L) return positionMs
        val projected = positionMs + (nowMs - sampledAtMs).coerceAtLeast(0L)
        return if (durationMs > 0L) projected.coerceAtMost(durationMs) else projected
    }
}

class PlaybackController(
    private val context: Context,
    private val trackDao: TrackDao,
    private val listenSessionDao: ListenSessionDao,
    private val metaDao: LibraryMetaDao,
    private val settingsRepository: SettingsRepository,
    private val sourceResolver: AudioSourceResolver,
    private val artworkCache: ArtworkCache? = null
) {
    private data class PendingPlayerLoad(
        val item: MediaItem,
        val autoPlay: Boolean,
        val seekPositionMs: Long
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queueManager = QueueManager()

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    private var mediaController: MediaController? = null
    private var isConnecting = false
    private var pendingLoad: PendingPlayerLoad? = null
    private var pendingPlayAfterConnect = false
    private var seekPersistJob: Job? = null
    private var eqPersistJob: Job? = null
    private var loadJob: Job? = null
    private var trackLookup: Map<String, Track> = emptyMap()
    private var globalEqGains: List<Float> = EqPreset.FLAT.gainsDb
    private var eqEnabled: Boolean = false
    private var eqPreviewDirty: Boolean = false

    private var positionTickerJob: Job? = null
    private var activeSessionId: String? = null
    private var activeSessionTrack: Track? = null
    private var activeSessionEntryId: String? = null
    private var activeSessionStartWallMs: Long = 0L
    private var activeSessionAccumulatedMs: Long = 0L
    private var activeSessionPlayStartElapsedMs: Long = 0L
    private var pendingCellularSeekMs: Long = 0L
    private var consecutiveErrorCount = 0
    private var transitionNonce = 0

    // Call hold: whether the user wants music (from the app, notification or headset buttons), and the
    // playWhenReady value the controller itself last set for a call so that change isn't mistaken
    // for a user pause/play.
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var wantsPlayback = false
    private var callHoldTarget: Boolean? = null
    private var callResumeJob: Job? = null

    init {
        SunPlaybackBridge.onSkipNext = { scope.launch { skipNext(automatic = false) } }
        SunPlaybackBridge.onSkipPrevious = { scope.launch { skipPrevious(forcePrevious = false) } }
        SunPlaybackBridge.onForceSkipPrevious = { scope.launch { skipPrevious(forcePrevious = true) } }
        SunPlaybackBridge.hasNext = { queueManager.state.nextEntry != null }
        SunPlaybackBridge.hasPrevious = { queueManager.state.previousEntry != null }

        ensureConnected()
        observeSettings()
        startPositionTicker()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager?.addOnModeChangedListener(ContextCompat.getMainExecutor(context)) { mode ->
                refreshCallHold(mode)
            }
        }
    }

    private fun activeController(): MediaController? = mediaController?.takeIf { it.isConnected }

    private fun isControllerOnActiveEntry(controller: MediaController): Boolean {
        val activeEntryId = _state.value.currentEntryId ?: return false
        return controller.mediaItemCount > 0 && controller.currentMediaItem?.mediaId == activeEntryId
    }

    private fun isCallAudioMode(mode: Int): Boolean =
        mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE

    private fun isInCallAudioMode(): Boolean =
        isCallAudioMode(audioManager?.mode ?: AudioManager.MODE_NORMAL)

    private fun cancelCallHold(clearWantsPlayback: Boolean) {
        callResumeJob?.cancel()
        callResumeJob = null
        callHoldTarget = null
        if (clearWantsPlayback) {
            wantsPlayback = false
        }
        if (_state.value.heldByCall) {
            _state.update { it.copy(heldByCall = false) }
        }
    }

    /**
     * Pauses the song while a call owns the audio (Android routes media to the call channel then,
     * so it would otherwise play on unheard) and resumes it when the call ends.
     */
    private fun refreshCallHold(mode: Int = audioManager?.mode ?: AudioManager.MODE_NORMAL) {
        val callActive = isCallAudioMode(mode)
        val wasHeld = _state.value.heldByCall
        val held = callActive && wantsPlayback && _state.value.currentTrack != null
        if (held != wasHeld) _state.update { it.copy(heldByCall = held) }
        val controller = activeController() ?: return
        if (held && controller.playWhenReady) {
            callHoldTarget = false
            controller.pause()
        } else if (wasHeld && !callActive && wantsPlayback && controller.mediaItemCount > 0) {
            resumeAfterCall()
        }
    }

    /**
     * The call app often releases audio focus a moment after the audio mode returns to normal, so the
     * first play() can be refused (paused again for focus loss). Keep retrying briefly until it sticks.
     */
    private fun resumeAfterCall() {
        callResumeJob?.cancel()
        callResumeJob = scope.launch {
            try {
                repeat(10) {
                    val controller = activeController() ?: return@launch
                    if (!wantsPlayback || isInCallAudioMode()) return@launch
                    if (controller.isPlaying) return@launch
                    if (!controller.playWhenReady) {
                        callHoldTarget = true
                        controller.play()
                    }
                    delay(500L)
                }
            } finally {
                callHoldTarget = null
                if (callResumeJob === coroutineContext[Job]) {
                    callResumeJob = null
                }
            }
        }
    }

    fun updateTrackCatalog(tracks: List<Track>) {
        trackLookup = tracks.associateBy { it.id }
        val activeEntry = queueManager.state.currentEntry
        if (activeEntry != null && activeEntry.trackId !in trackLookup) {
            stopAndClear()
            return
        }
        publishQueueState()
    }

    suspend fun restorePersistedQueueIfIdle(tracks: List<Track>) {
        trackLookup = tracks.associateBy { it.id }
        if (queueManager.state.entries.isNotEmpty() || tracks.isEmpty()) return
        val snapshot = settingsRepository.loadPlaybackSnapshot()
        // Re-check after suspension in case user already started playback
        if (queueManager.state.entries.isNotEmpty()) return
        if (snapshot != null) {
            val clampedSavedIdx = snapshot.currentIndex.coerceIn(0, snapshot.queueTrackIds.lastIndex.coerceAtLeast(0))
            val validIds = ArrayList<String>(snapshot.queueTrackIds.size)
            var survivingBefore = 0
            var savedCurrentSurvived = false
            snapshot.queueTrackIds.forEachIndexed { idx, id ->
                if (id in trackLookup) {
                    if (idx < clampedSavedIdx) survivingBefore++
                    if (idx == clampedSavedIdx) savedCurrentSurvived = true
                    validIds.add(id)
                }
            }
            if (validIds.isNotEmpty()) {
                val validUnshuffled = snapshot.unshuffledTrackIds.filter { it in trackLookup }
                val restoredIdx = survivingBefore.coerceIn(0, validIds.lastIndex)
                queueManager.restore(
                    trackIds = validIds,
                    currentIndex = restoredIdx,
                    shuffleEnabled = snapshot.shuffleEnabled,
                    repeatMode = snapshot.repeatMode,
                    sourceLabel = snapshot.sourceLabel,
                    unshuffledTrackIds = validUnshuffled
                )
                val currentEntry = queueManager.state.currentEntry
                val currentTrack = currentEntry?.let { trackLookup[it.trackId] }
                val rawPos = if (savedCurrentSurvived) snapshot.positionMs else 0L
                val seekPos = if (currentTrack != null && currentTrack.durationMs > 0L) {
                    rawPos.coerceIn(0L, currentTrack.durationMs)
                } else {
                    rawPos.coerceAtLeast(0L)
                }
                publishQueueState(initialPositionMs = seekPos)
                if (currentEntry != null && currentTrack != null) {
                    launchLoad {
                        loadTrackIntoPlayer(
                            track = currentTrack,
                            entryId = currentEntry.entryId,
                            autoPlay = false,
                            seekPositionMs = seekPos
                        )
                    }
                }
                return
            }
        }
        // Default ready track if queue empty so mini-player/Now Playing works immediately
        val defaultTrack = tracks.firstOrNull { it.title == "Undertow" } ?: tracks.firstOrNull()
        if (defaultTrack != null) {
            val albumTracks = tracks
                .filter { it.albumKey == defaultTrack.albumKey }
                .sortedWith(compareBy<Track> { it.trackNumber ?: Int.MAX_VALUE }.thenBy { it.title })
            val startIdx = albumTracks.indexOfFirst { it.id == defaultTrack.id }.coerceAtLeast(0)
            queueManager.setQueue(
                trackIds = albumTracks.map { it.id },
                startIndex = startIdx,
                sourceLabel = "ALBUM · ${defaultTrack.album}"
            )
            val entry = queueManager.state.currentEntry
            publishQueueState(initialPositionMs = 0L)
            if (entry != null) {
                launchLoad {
                    loadTrackIntoPlayer(
                        track = defaultTrack,
                        entryId = entry.entryId,
                        autoPlay = false,
                        seekPositionMs = 0L
                    )
                }
            }
        }
    }

    /**
     * Starts playback from [tracks].
     * - [shuffle] = `true`: turns shuffle ON (if [startIndex] is `null`, chooses a random first track).
     * - [shuffle] = `false`: turns shuffle OFF and plays in order starting at [startIndex] (default 0).
     * - [shuffle] = `null`: preserves the user's current shuffle toggle state while playing [startIndex] first.
     */
    fun playTracks(
        tracks: List<Track>,
        startIndex: Int? = 0,
        sourceLabel: String = "LIBRARY",
        shuffle: Boolean? = null
    ) {
        if (tracks.isEmpty()) return
        flushListenSession(forceQualify = false)
        consecutiveErrorCount = 0
        mergeTracksIntoLookup(tracks)

        val effectiveShuffle = shuffle ?: queueManager.state.shuffleEnabled
        val qs = queueManager.setQueue(
            trackIds = tracks.map { it.id },
            startIndex = startIndex,
            sourceLabel = sourceLabel,
            shuffle = effectiveShuffle
        )
        publishQueueState(transitionDirection = 0)
        val entry = qs.currentEntry ?: return
        val track = trackLookup[entry.trackId] ?: return
        launchLoad {
            loadTrackIntoPlayer(track, entry.entryId, autoPlay = true, seekPositionMs = 0L)
            persistSnapshot(0L)
        }
    }

    /** Explicitly pauses playback without toggling (safe for disc-spin scrubbing). */
    fun pause() {
        cancelCallHold(clearWantsPlayback = true)
        val controller = activeController()
        if (controller == null) {
            pendingPlayAfterConnect = false
            pendingLoad = pendingLoad?.copy(autoPlay = false)
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
            publishProgress()
            return
        }
        controller.pause()
        _state.update { it.copy(isPlaying = false, isBuffering = false) }
        publishProgress()
        pauseOrFlushSession()
        val pos = currentPositionMs()
        scope.launch { persistSnapshot(pos) }
    }

    /** Explicitly resumes playback without toggling (safe for disc-spin scrubbing). */
    fun resume() {
        val current = _state.value.currentTrack ?: return
        consecutiveErrorCount = 0
        cancelCallHold(clearWantsPlayback = false)

        val controller = activeController()
        if (controller == null) {
            wantsPlayback = true
            if (isInCallAudioMode()) {
                pendingLoad = pendingLoad?.copy(autoPlay = false)
                _state.update { it.copy(heldByCall = true, isPlaying = false) }
                publishProgress()
                ensureConnected()
                return
            }
            if (pendingLoad != null) {
                pendingLoad = pendingLoad?.copy(autoPlay = true)
                ensureConnected()
            } else {
                pendingPlayAfterConnect = true
                val entryId = queueManager.state.currentEntry?.entryId
                    ?: _state.value.currentEntryId
                    ?: UUID.randomUUID().toString()
                val resumeAt = currentPositionMs()
                ensureConnected()
                launchLoad {
                    loadTrackIntoPlayer(current, entryId, autoPlay = true, seekPositionMs = resumeAt)
                }
            }
            return
        }

        if (controller.mediaItemCount == 0 || !isControllerOnActiveEntry(controller)) {
            val entryId = queueManager.state.currentEntry?.entryId
                ?: _state.value.currentEntryId
                ?: UUID.randomUUID().toString()
            val resumeAt = currentPositionMs()
            launchLoad {
                loadTrackIntoPlayer(current, entryId, autoPlay = true, seekPositionMs = resumeAt)
            }
            return
        }

        startPlaybackOnController(controller)
    }

    fun togglePlayPause() {
        _state.value.currentTrack ?: return

        if (_state.value.heldByCall) {
            // The button shows "pause" while a call holds the song: pressing it cancels the resume
            cancelCallHold(clearWantsPlayback = true)
            return
        }

        val controller = activeController()
        if (controller == null) {
            val wantPlay = !(pendingLoad?.autoPlay ?: _state.value.isPlaying)
            if (wantPlay) resume() else pause()
            return
        }

        if (controller.mediaItemCount == 0 || !isControllerOnActiveEntry(controller)) {
            resume()
            return
        }

        val isPlayingOrBuffering = controller.playWhenReady && controller.playbackState != Player.STATE_ENDED
        if (isPlayingOrBuffering) {
            pause()
        } else {
            resume()
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = _state.value.durationMs
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        pendingLoad = pendingLoad?.copy(seekPositionMs = clamped)
        val controller = activeController()
        if (controller != null && isControllerOnActiveEntry(controller)) {
            controller.seekTo(clamped)
        }
        publishProgress(clamped)
        // Persist the new position (debounced for rapid scrubs) so a seek made while paused
        // survives process death instead of restoring the last 10s checkpoint.
        seekPersistJob?.cancel()
        seekPersistJob = scope.launch {
            delay(400L)
            persistSnapshot(clamped)
        }
    }

    fun seekToFraction(fraction: Float) {
        val dur = _state.value.durationMs
        if (dur > 0L) {
            seekTo((dur * fraction.coerceIn(0f, 1f)).toLong())
        }
    }

    fun skipNext(automatic: Boolean = false) {
        if (!automatic) {
            consecutiveErrorCount = 0
        }
        flushListenSession(forceQualify = automatic)
        val prevState = queueManager.state
        val oldEntryId = prevState.currentEntry?.entryId
        val next = advanceToNextValidEntry(automatic = automatic)
        val didAdvance = next != null && next.entryId != oldEntryId
        if (didAdvance) {
            transitionNonce++
            publishQueueState(transitionDirection = +1)
        } else {
            publishQueueState()
        }
        if (next == null) {
            activeController()?.pause()
            cancelCallHold(clearWantsPlayback = true)
            _state.update { it.copy(isPlaying = false) }
            publishProgress()
            return
        }
        if (!didAdvance && tryFastReplayActiveEntry(next.entryId)) {
            return
        }
        val track = trackLookup[next.trackId] ?: return
        launchLoad {
            loadTrackIntoPlayer(track, next.entryId, autoPlay = true, seekPositionMs = 0L)
            persistSnapshot(0L)
        }
    }

    fun skipPrevious(forcePrevious: Boolean = false) {
        consecutiveErrorCount = 0
        val currentPos = currentPositionMs()
        if (!forcePrevious && currentPos > 3_500L) {
            seekTo(0L)
            return
        }
        flushListenSession(forceQualify = false)
        val prevState = queueManager.state
        val oldEntryId = prevState.currentEntry?.entryId
        val prev = retreatToPreviousValidEntry()
        val didStepBack = prev != null && prev.entryId != oldEntryId
        if (didStepBack) {
            transitionNonce++
            publishQueueState(transitionDirection = -1)
        } else {
            publishQueueState()
        }
        if (prev == null) {
            activeController()?.pause()
            cancelCallHold(clearWantsPlayback = true)
            _state.update { it.copy(isPlaying = false) }
            publishProgress()
            return
        }
        if (!didStepBack && tryFastReplayActiveEntry(prev.entryId)) {
            return
        }
        val track = trackLookup[prev.trackId] ?: return
        launchLoad {
            loadTrackIntoPlayer(track, prev.entryId, autoPlay = true, seekPositionMs = 0L)
            persistSnapshot(0L)
        }
    }

    fun playNext(track: Track) {
        putTrackInLookup(track)
        val wasEmpty = queueManager.state.entries.isEmpty()
        queueManager.playNext(track.id)
        publishQueueState()
        scope.launch { persistSnapshot(currentPositionMs()) }
        if (wasEmpty) {
            consecutiveErrorCount = 0
            val entry = queueManager.state.currentEntry ?: return
            launchLoad { loadTrackIntoPlayer(track, entry.entryId, autoPlay = true, seekPositionMs = 0L) }
        }
    }

    fun addToQueue(track: Track) {
        putTrackInLookup(track)
        val wasEmpty = queueManager.state.entries.isEmpty()
        queueManager.addToQueue(track.id)
        publishQueueState()
        scope.launch { persistSnapshot(currentPositionMs()) }
        if (wasEmpty) {
            consecutiveErrorCount = 0
            val entry = queueManager.state.currentEntry ?: return
            launchLoad { loadTrackIntoPlayer(track, entry.entryId, autoPlay = true, seekPositionMs = 0L) }
        }
    }

    fun removeFromQueue(entryId: String) {
        queueManager.removeEntry(entryId)
        publishQueueState()
        scope.launch { persistSnapshot(currentPositionMs()) }
    }

    fun moveUpcomingEntry(fromUpcomingIndex: Int, toUpcomingIndex: Int) {
        queueManager.moveUpcoming(fromUpcomingIndex, toUpcomingIndex)
        publishQueueState()
        scope.launch { persistSnapshot(currentPositionMs()) }
    }

    fun moveUpcomingEntryById(fromEntryId: String, toEntryId: String) {
        queueManager.moveUpcomingByEntryId(fromEntryId, toEntryId)
        publishQueueState()
        scope.launch { persistSnapshot(currentPositionMs()) }
    }

    fun clearUpcoming() {
        queueManager.clearUpcoming()
        publishQueueState()
        scope.launch { persistSnapshot(currentPositionMs()) }
    }

    fun jumpToQueueEntry(entryId: String) {
        consecutiveErrorCount = 0
        flushListenSession(forceQualify = false)
        val before = queueManager.state
        val oldIndex = before.currentIndex
        val oldEntryId = before.currentEntry?.entryId
        val targetIndex = before.entries.indexOfFirst { it.entryId == entryId }
        queueManager.jumpToEntry(entryId)
        val dir = when {
            targetIndex > oldIndex -> +1
            targetIndex in 0 until oldIndex -> -1
            else -> 0
        }
        if (dir != 0) {
            transitionNonce++
            publishQueueState(transitionDirection = dir)
        } else {
            publishQueueState()
        }
        val entry = queueManager.state.currentEntry ?: return
        if (entry.entryId == oldEntryId && tryFastReplayActiveEntry(entry.entryId)) {
            return
        }
        val track = trackLookup[entry.trackId] ?: return
        launchLoad {
            loadTrackIntoPlayer(track, entry.entryId, autoPlay = true, seekPositionMs = 0L)
            persistSnapshot(0L)
        }
    }

    fun toggleShuffle() {
        queueManager.toggleShuffle()
        publishQueueState()
        scope.launch { persistSnapshot(currentPositionMs()) }
    }

    fun cycleRepeatMode() {
        queueManager.cycleRepeatMode()
        publishQueueState()
        scope.launch { persistSnapshot(currentPositionMs()) }
    }

    fun setEqEnabled(enabled: Boolean) {
        eqEnabled = enabled
        scope.launch { settingsRepository.setEqEnabled(enabled) }
        applyEqualizerBands(_state.value.activeEqGainsDb, enabled)
        _state.update { it.copy(eqEnabled = enabled) }
    }

    /**
     * Immediately updates live EQ DSP and UI state during slider drag without writing
     * to DataStore or Room. Call [commitEqBands] once the gesture completes.
     */
    fun previewEqBand(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..9) return
        val clamped = if (gainDb.isFinite()) gainDb.coerceIn(-12f, 12f) else 0f
        val updated = _state.value.activeEqGainsDb.toMutableList().apply { this[bandIndex] = clamped }
        val isPerTrack = _state.value.isPerTrackEq
        val currentTrack = _state.value.currentTrack
        eqPreviewDirty = true
        if (isPerTrack && currentTrack != null) {
            updateTrackEqInMemory(currentTrack.id, updated)
        } else {
            globalEqGains = updated
        }
        _state.update { it.copy(activeEqGainsDb = updated) }
        applyEqualizerBands(updated, eqEnabled)
    }

    /**
     * Persists the active EQ curve to Room (when per-track EQ is enabled) or DataStore (global).
     */
    fun commitEqBands() {
        eqPersistJob?.cancel()
        eqPersistJob = null
        eqPreviewDirty = false
        val gains = _state.value.activeEqGainsDb.toList()
        val isPerTrack = _state.value.isPerTrackEq
        val currentTrack = _state.value.currentTrack
        if (isPerTrack && currentTrack != null) {
            updateTrackEqInMemory(currentTrack.id, gains)
        } else {
            globalEqGains = gains
        }
        scope.launch {
            if (isPerTrack && currentTrack != null) {
                trackDao.updateTrackEq(currentTrack.id, gains.joinToString(","))
            } else {
                settingsRepository.setGlobalEqGains(gains)
            }
        }
    }

    fun updateEqBand(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..9) return
        previewEqBand(bandIndex, gainDb)
        val capturedGains = _state.value.activeEqGainsDb.toList()
        val capturedIsPerTrack = _state.value.isPerTrackEq
        val capturedTrackId = _state.value.currentTrack?.id
        eqPersistJob?.cancel()
        eqPersistJob = scope.launch {
            delay(250L)
            eqPersistJob = null
            eqPreviewDirty = false
            if (capturedIsPerTrack && capturedTrackId != null) {
                updateTrackEqInMemory(capturedTrackId, capturedGains)
                trackDao.updateTrackEq(capturedTrackId, capturedGains.joinToString(","))
            } else {
                globalEqGains = capturedGains
                settingsRepository.setGlobalEqGains(capturedGains)
            }
        }
    }

    fun applyEqPreset(preset: EqPreset) {
        eqPersistJob?.cancel()
        eqPersistJob = null
        eqPreviewDirty = false
        val gains = preset.gainsDb
        val isPerTrack = _state.value.isPerTrackEq
        val currentTrack = _state.value.currentTrack
        if (isPerTrack && currentTrack != null) {
            updateTrackEqInMemory(currentTrack.id, gains)
        } else {
            globalEqGains = gains
        }
        _state.update { it.copy(activeEqGainsDb = gains) }
        applyEqualizerBands(gains, eqEnabled)

        scope.launch {
            if (isPerTrack && currentTrack != null) {
                trackDao.updateTrackEq(currentTrack.id, gains.joinToString(","))
            } else {
                settingsRepository.setGlobalEqGains(gains)
            }
        }
    }

    fun toggleSaveEqForCurrentSong(savePerSong: Boolean) {
        val track = _state.value.currentTrack ?: return
        eqPersistJob?.cancel()
        eqPersistJob = null
        eqPreviewDirty = false
        if (savePerSong) {
            val gains = _state.value.activeEqGainsDb.toList()
            updateTrackEqInMemory(track.id, gains)
            _state.update { it.copy(isPerTrackEq = true) }
            scope.launch {
                trackDao.updateTrackEq(track.id, gains.joinToString(","))
            }
        } else {
            updateTrackEqInMemory(track.id, null)
            _state.update { it.copy(isPerTrackEq = false, activeEqGainsDb = globalEqGains) }
            applyEqualizerBands(globalEqGains, eqEnabled)
            scope.launch {
                trackDao.updateTrackEq(track.id, null)
            }
        }
    }

    fun dismissErrorBanner() {
        _state.update { it.copy(errorBanner = null) }
    }

    fun approveCellularStreaming(alwaysAllow: Boolean) {
        val pending = _state.value.pendingCellularApproval?.first ?: return
        val entryId = queueManager.state.currentEntry?.entryId ?: UUID.randomUUID().toString()
        val resumeSeekMs = pendingCellularSeekMs
        pendingCellularSeekMs = 0L
        consecutiveErrorCount = 0
        _state.update { it.copy(pendingCellularApproval = null) }
        launchLoad {
            if (alwaysAllow) {
                settingsRepository.setCellularStreamingPolicy(
                    com.sunmusic.app.core.network.CellularStreamingPolicy.ALWAYS_ALLOW
                )
            }
            loadTrackIntoPlayer(
                track = pending,
                entryId = entryId,
                autoPlay = true,
                seekPositionMs = resumeSeekMs,
                bypassCellularGate = true
            )
        }
    }

    fun cancelCellularApproval() {
        cancelCallHold(clearWantsPlayback = true)
        _state.update { it.copy(pendingCellularApproval = null, isPlaying = false) }
        publishProgress()
    }

    fun stopAndClear() {
        flushListenSession(forceQualify = false)
        loadJob?.cancel()
        loadJob = null
        seekPersistJob?.cancel()
        seekPersistJob = null
        eqPersistJob?.cancel()
        eqPersistJob = null
        pendingLoad = null
        pendingPlayAfterConnect = false
        consecutiveErrorCount = 0
        eqPreviewDirty = false
        cancelCallHold(clearWantsPlayback = true)
        activeController()?.let { controller ->
            controller.stop()
            controller.clearMediaItems()
        }
        queueManager.setQueue(emptyList())
        _state.value = PlaybackUiState(eqEnabled = eqEnabled, activeEqGainsDb = globalEqGains)
        _progress.value = PlaybackProgress()
    }

    private fun mergeTracksIntoLookup(tracks: List<Track>) {
        val merged = HashMap<String, Track>(trackLookup.size + tracks.size)
        merged.putAll(trackLookup)
        for (t in tracks) {
            merged[t.id] = t
        }
        trackLookup = merged
    }

    private fun putTrackInLookup(track: Track) {
        if (trackLookup[track.id] == track) return
        val merged = HashMap<String, Track>(trackLookup.size + 1)
        merged.putAll(trackLookup)
        merged[track.id] = track
        trackLookup = merged
    }

    private fun updateTrackEqInMemory(trackId: String, gains: List<Float>?) {
        val existing = trackLookup[trackId] ?: _state.value.currentTrack?.takeIf { it.id == trackId } ?: return
        val updatedTrack = existing.copy(eqGainsDb = gains)
        putTrackInLookup(updatedTrack)
        _state.update { s ->
            if (s.currentTrack?.id == trackId) s.copy(currentTrack = updatedTrack) else s
        }
    }

    private fun advanceToNextValidEntry(automatic: Boolean): QueueEntry? {
        val maxSteps = queueManager.state.entries.size.coerceAtLeast(1)
        repeat(maxSteps) {
            val candidate = queueManager.advance(automatic = automatic) ?: return null
            if (candidate.trackId in trackLookup) return candidate
            // Under RepeatMode.ONE automatic=true, advance stays on the same missing entry
            if (automatic && queueManager.state.repeatMode == RepeatMode.ONE) return null
        }
        return null
    }

    private fun retreatToPreviousValidEntry(): QueueEntry? {
        val maxSteps = queueManager.state.entries.size.coerceAtLeast(1)
        var lastCheckedId: String? = null
        repeat(maxSteps) {
            val candidate = queueManager.previous() ?: return null
            if (candidate.trackId in trackLookup) return candidate
            if (candidate.entryId == lastCheckedId) return null
            lastCheckedId = candidate.entryId
        }
        return null
    }

    private fun tryFastReplayActiveEntry(entryId: String): Boolean {
        val controller = activeController() ?: return false
        if (!isControllerOnActiveEntry(controller)) return false
        controller.seekTo(0L)
        startPlaybackOnController(controller)
        publishProgress(0L, entryId)
        scope.launch { persistSnapshot(0L) }
        return true
    }

    private fun skipAfterError() {
        flushListenSession(forceQualify = false)
        val prevState = queueManager.state
        val oldEntryId = prevState.currentEntry?.entryId
        // Advance with automatic=false so RepeatMode.ONE doesn't spin endlessly on a broken track
        val next = advanceToNextValidEntry(automatic = false)
        if (next == null || next.entryId == oldEntryId) {
            activeController()?.pause()
            cancelCallHold(clearWantsPlayback = true)
            publishQueueState()
            _state.update { it.copy(isPlaying = false) }
            publishProgress()
            return
        }
        transitionNonce++
        publishQueueState(transitionDirection = +1)
        val track = trackLookup[next.trackId] ?: return
        launchLoad {
            loadTrackIntoPlayer(track, next.entryId, autoPlay = true, seekPositionMs = 0L)
            persistSnapshot(0L)
        }
    }

    /**
     * Runs a track load, cancelling any load still resolving its source so rapid taps/skips
     * can never let an older, slower load replace the track the user picked last.
     */
    private fun launchLoad(block: suspend () -> Unit) {
        loadJob?.cancel()
        loadJob = scope.launch { block() }
    }

    private fun currentPositionMs(): Long {
        val controller = activeController()
        return if (controller != null && isControllerOnActiveEntry(controller)) {
            controller.currentPosition.coerceAtLeast(0L)
        } else {
            val p = _progress.value
            if (p.entryId == _state.value.currentEntryId) {
                p.positionAt(SystemClock.elapsedRealtime())
            } else {
                0L
            }
        }
    }

    private fun publishProgress(
        positionMs: Long = currentPositionMs(),
        entryId: String? = _state.value.currentEntryId
    ) {
        val s = _state.value
        _progress.value = PlaybackProgress(
            positionMs = positionMs,
            durationMs = s.durationMs,
            isPlaying = s.isPlaying,
            sampledAtMs = SystemClock.elapsedRealtime(),
            entryId = entryId
        )
    }

    private fun applyMediaItemToController(
        controller: MediaController,
        item: MediaItem,
        seekPositionMs: Long,
        autoPlay: Boolean
    ) {
        controller.setMediaItem(item, seekPositionMs)
        controller.prepare()
        if (autoPlay) {
            startPlaybackOnController(controller)
        } else {
            cancelCallHold(clearWantsPlayback = true)
            controller.pause()
        }
    }

    private fun startPlaybackOnController(controller: MediaController) {
        callResumeJob?.cancel()
        callResumeJob = null
        wantsPlayback = true
        if (isInCallAudioMode()) {
            callHoldTarget = false
            controller.pause()
            _state.update { it.copy(heldByCall = true, isPlaying = false) }
            publishProgress()
            return
        }
        callHoldTarget = null
        if (_state.value.heldByCall) {
            _state.update { it.copy(heldByCall = false) }
        }
        if (controller.playbackState == Player.STATE_ENDED) {
            controller.seekTo(0L)
        }
        controller.play()
    }

    private fun ensureConnected() {
        if (mediaController?.isConnected == true || isConnecting) return
        isConnecting = true
        val token = SessionToken(context, ComponentName(context, SunPlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (mediaController === controller) {
                        runCatching { controller.removeListener(playerListener) }
                        mediaController = null
                    }
                    callResumeJob?.cancel()
                    callResumeJob = null
                    callHoldTarget = null
                    pauseOrFlushSession()
                    _state.update { it.copy(isPlaying = false, heldByCall = false) }
                    publishProgress()
                }
            })
            .buildAsync()
        future.addListener(
            {
                isConnecting = false
                val controller = runCatching { future.get() }.getOrNull()
                if (controller == null || !controller.isConnected) {
                    if (controller != null) {
                        runCatching { controller.release() }
                    }
                    return@addListener
                }
                mediaController?.let { old ->
                    if (old !== controller) {
                        runCatching { old.removeListener(playerListener) }
                        runCatching { old.release() }
                    }
                }
                mediaController = controller
                controller.addListener(playerListener)

                // Flush any track load queued before MediaController finished binding
                val pending = pendingLoad
                if (pending != null) {
                    pendingLoad = null
                    pendingPlayAfterConnect = false
                    applyMediaItemToController(
                        controller = controller,
                        item = pending.item,
                        seekPositionMs = pending.seekPositionMs,
                        autoPlay = pending.autoPlay
                    )
                } else if (pendingPlayAfterConnect) {
                    pendingPlayAfterConnect = false
                    val current = _state.value.currentTrack
                    if (current != null) {
                        if (controller.mediaItemCount == 0 || !isControllerOnActiveEntry(controller)) {
                            val entryId = queueManager.state.currentEntry?.entryId
                                ?: _state.value.currentEntryId
                                ?: UUID.randomUUID().toString()
                            val resumeAt = currentPositionMs()
                            launchLoad {
                                loadTrackIntoPlayer(current, entryId, autoPlay = true, seekPositionMs = resumeAt)
                            }
                        } else {
                            startPlaybackOnController(controller)
                        }
                    }
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    private fun observeSettings() {
        scope.launch {
            settingsRepository.settingsFlow
                .map { it.eqEnabled to it.globalEqGainsDb }
                .distinctUntilChanged()
                .collect { (enabled, gains) ->
                    eqEnabled = enabled
                    globalEqGains = gains
                    val current = _state.value.currentTrack
                    val perTrack = current?.eqGainsDb
                    val activeGains = perTrack ?: globalEqGains
                    if (!eqPreviewDirty || perTrack != null) {
                        _state.update {
                            it.copy(
                                eqEnabled = eqEnabled,
                                activeEqGainsDb = activeGains,
                                isPerTrackEq = perTrack != null
                            )
                        }
                        applyEqualizerBands(activeGains, eqEnabled)
                    } else {
                        _state.update { it.copy(eqEnabled = eqEnabled) }
                        applyEqualizerBands(_state.value.activeEqGainsDb, eqEnabled)
                    }
                }
        }
    }

    private suspend fun loadTrackIntoPlayer(
        track: Track,
        entryId: String,
        autoPlay: Boolean,
        seekPositionMs: Long,
        bypassCellularGate: Boolean = false
    ) {
        val resolved = sourceResolver.resolve(track, bypassCellularGate = bypassCellularGate)
        // Guard against superseded loads while resolve() was suspending on IO
        if (queueManager.state.currentEntry?.entryId != entryId) return

        when (resolved) {
            is ResolvedMedia.RequiresCellularApproval -> {
                activeController()?.pause()
                cancelCallHold(clearWantsPlayback = true)
                pendingCellularSeekMs = seekPositionMs
                _state.update {
                    it.copy(
                        currentTrack = track,
                        currentEntryId = entryId,
                        isPlaying = false,
                        // Don't pop cellular prompt during passive cold-start restore while paused;
                        // user will be prompted as soon as they tap Play.
                        pendingCellularApproval = if (autoPlay) resolved.track to resolved.reason else null
                    )
                }
                publishProgress(seekPositionMs, entryId)
                return
            }
            is ResolvedMedia.Unavailable -> {
                activeController()?.pause()
                cancelCallHold(clearWantsPlayback = true)
                if (autoPlay) {
                    logIssue(track, "SOURCE_UNAVAILABLE", resolved.reason)
                }
                _state.update {
                    it.copy(
                        errorBanner = if (autoPlay) resolved.reason else it.errorBanner,
                        isPlaying = false
                    )
                }
                publishProgress(seekPositionMs, entryId)
                consecutiveErrorCount++
                if (autoPlay && consecutiveErrorCount < 5 && queueManager.state.nextEntry != null) {
                    skipAfterError()
                }
                return
            }
            is ResolvedMedia.PlayableUri -> {
                val extras = Bundle().apply {
                    putString("track_id", track.id)
                    putString("queue_entry_id", entryId)
                }
                val artworkBytes = artworkCache?.loadArtworkBytes(track.artworkKey)
                // Guard again after artwork disk read
                if (queueManager.state.currentEntry?.entryId != entryId) return

                val metadataBuilder = MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setExtras(extras)
                if (artworkBytes != null && artworkBytes.isNotEmpty()) {
                    metadataBuilder.setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                }
                val metadata = metadataBuilder.build()

                val item = MediaItem.Builder()
                    .setMediaId(entryId)
                    .setUri(resolved.uri)
                    .setMediaMetadata(metadata)
                    .build()

                val perTrackEq = track.eqGainsDb
                val activeGains = perTrackEq ?: globalEqGains
                _state.update { s ->
                    val existingDur = if (s.currentEntryId == entryId && s.durationMs > 0L) s.durationMs else 0L
                    val resolvedDur = track.durationMs.takeIf { it > 0L } ?: existingDur
                    s.copy(
                        currentTrack = track,
                        currentEntryId = entryId,
                        durationMs = resolvedDur,
                        errorBanner = null,
                        pendingCellularApproval = null,
                        activeEqGainsDb = activeGains,
                        isPerTrackEq = perTrackEq != null
                    )
                }
                publishProgress(seekPositionMs, entryId)
                applyEqualizerBands(activeGains, eqEnabled)

                val controller = activeController()
                if (controller != null) {
                    pendingLoad = null
                    pendingPlayAfterConnect = false
                    applyMediaItemToController(controller, item, seekPositionMs, autoPlay)
                } else {
                    if (autoPlay && isInCallAudioMode()) {
                        wantsPlayback = true
                        _state.update { it.copy(heldByCall = true, isPlaying = false) }
                        publishProgress(seekPositionMs, entryId)
                    }
                    pendingLoad = PendingPlayerLoad(
                        item = item,
                        autoPlay = autoPlay,
                        seekPositionMs = seekPositionMs
                    )
                    ensureConnected()
                }
            }
        }
    }

    private fun publishQueueState(
        transitionDirection: Int? = null,
        initialPositionMs: Long = 0L
    ) {
        val qs = queueManager.state
        val currentTrack = qs.currentEntry?.let { trackLookup[it.trackId] }
        val prevTrack = qs.previousEntry?.let { trackLookup[it.trackId] }
        val nextTrack = qs.nextEntry?.let { trackLookup[it.trackId] }
        val upcoming = qs.upcomingEntries.mapNotNull { entry ->
            trackLookup[entry.trackId]?.let { entry to it }
        }
        val queueTracks = qs.entries.mapNotNull { entry ->
            trackLookup[entry.trackId]?.let { entry to it }
        }
        val prevEntryId = _state.value.currentEntryId
        val currentEntryId = qs.currentEntry?.entryId
        val entryChanged = currentEntryId != prevEntryId
        if (entryChanged) {
            eqPreviewDirty = false
        }
        val currentQueueIndex = queueTracks.indexOfFirst { it.first.entryId == currentEntryId }
        val perTrackEq = currentTrack?.eqGainsDb
        _state.update {
            val sameEntry = !entryChanged && currentEntryId != null
            val resolvedDurationMs = when {
                currentTrack == null -> 0L
                currentTrack.durationMs > 0L -> currentTrack.durationMs
                sameEntry && it.durationMs > 0L -> it.durationMs
                else -> 0L
            }
            val keepPreviewEq = sameEntry && eqPreviewDirty
            it.copy(
                currentTrack = currentTrack,
                previousTrack = prevTrack,
                nextTrack = nextTrack,
                currentEntryId = currentEntryId,
                upcomingEntries = upcoming,
                queueTracks = queueTracks,
                currentQueueIndex = currentQueueIndex,
                shuffleEnabled = qs.shuffleEnabled,
                repeatMode = qs.repeatMode,
                sourceLabel = qs.sourceLabel,
                durationMs = resolvedDurationMs,
                pendingCellularApproval = if (entryChanged) null else it.pendingCellularApproval,
                isPerTrackEq = if (keepPreviewEq) it.isPerTrackEq else perTrackEq != null,
                activeEqGainsDb = if (keepPreviewEq) it.activeEqGainsDb else (perTrackEq ?: globalEqGains),
                trackTransitionNonce = if (transitionDirection != null) transitionNonce else it.trackTransitionNonce,
                trackTransitionDirection = transitionDirection ?: it.trackTransitionDirection
            )
        }
        if (entryChanged) {
            _progress.value = PlaybackProgress(
                positionMs = initialPositionMs.coerceAtLeast(0L),
                durationMs = _state.value.durationMs,
                isPlaying = false,
                sampledAtMs = SystemClock.elapsedRealtime(),
                entryId = currentEntryId
            )
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) {
                _state.update { it.copy(isBuffering = false) }
            }
            if (callHoldTarget == playWhenReady) {
                // Our own pause/resume for a call, not the user's
                callHoldTarget = null
                return
            }
            when (reason) {
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> {
                    if (!playWhenReady) {
                        callResumeJob?.cancel()
                        callResumeJob = null
                        callHoldTarget = null
                    }
                    wantsPlayback = playWhenReady
                    refreshCallHold()
                }
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
                Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> {
                    if (!playWhenReady) {
                        cancelCallHold(clearWantsPlayback = true)
                    }
                }
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> {
                    if (!playWhenReady) {
                        if (isInCallAudioMode()) {
                            refreshCallHold()
                        } else {
                            cancelCallHold(clearWantsPlayback = true)
                        }
                    }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val controller = activeController()
            if (controller != null && !isControllerOnActiveEntry(controller)) {
                return
            }
            if (isPlaying) {
                consecutiveErrorCount = 0
            }
            val bufferingNow = !isPlaying &&
                controller != null &&
                controller.playWhenReady &&
                controller.playbackState == Player.STATE_BUFFERING
            _state.update { it.copy(isPlaying = isPlaying, isBuffering = bufferingNow) }
            publishProgress()
            if (isPlaying) {
                val track = _state.value.currentTrack
                val entryId = _state.value.currentEntryId
                if (track != null && entryId != null) {
                    beginOrResumeSession(track, entryId)
                }
            } else {
                pauseOrFlushSession()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = activeController() ?: return
            if (!isControllerOnActiveEntry(controller)) return
            val bufferingNow = playbackState == Player.STATE_BUFFERING && controller.playWhenReady
            if (playbackState == Player.STATE_READY) {
                consecutiveErrorCount = 0
                val dur = controller.duration
                _state.update {
                    it.copy(
                        isBuffering = false,
                        durationMs = if (dur > 0L) dur else it.durationMs
                    )
                }
                publishProgress()
            } else if (playbackState == Player.STATE_ENDED) {
                _state.update { it.copy(isBuffering = false) }
                skipNext(automatic = true)
            } else {
                _state.update { it.copy(isBuffering = bufferingNow) }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            val controller = activeController()
            if (controller != null && !isControllerOnActiveEntry(controller)) return
            publishProgress(newPosition.positionMs.coerceAtLeast(0L))
        }

        override fun onPlayerError(error: PlaybackException) {
            val controller = activeController()
            if (controller != null && controller.currentMediaItem != null && !isControllerOnActiveEntry(controller)) {
                return
            }
            cancelCallHold(clearWantsPlayback = true)
            val track = _state.value.currentTrack
            val msg = error.localizedMessage ?: "Audio playback failed (${error.errorCodeName})"
            scope.launch { logIssue(track, "PLAYER_ERROR", msg) }
            _state.update { it.copy(errorBanner = msg, isPlaying = false, isBuffering = false) }
            publishProgress()
            consecutiveErrorCount++
            if (consecutiveErrorCount < 5 && queueManager.state.nextEntry != null) {
                skipAfterError()
            }
        }
    }

    /**
     * Low-frequency drift correction for [progress] that suspends completely while idle/paused.
     * Checkpoints playback position every ~10s via [SettingsRepository.savePlaybackPositionOnly]
     * without re-serializing the full queue.
     */
    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            _state
                .map { it.isPlaying || it.heldByCall }
                .distinctUntilChanged()
                .collectLatest { active ->
                    if (!active) return@collectLatest
                    var ticksSinceCheckpoint = 0
                    while (isActive) {
                        val controller = activeController()
                        val playing = controller != null &&
                            controller.isPlaying &&
                            isControllerOnActiveEntry(controller)
                        if (playing) {
                            val dur = controller.duration
                            if (dur > 0L && dur != _state.value.durationMs) {
                                _state.update { it.copy(durationMs = dur) }
                            }
                            val pos = controller.currentPosition.coerceAtLeast(0L)
                            publishProgress(pos)
                            if (++ticksSinceCheckpoint >= 20) {
                                ticksSinceCheckpoint = 0
                                settingsRepository.savePlaybackPositionOnly(pos)
                            }
                        }
                        // Android 12+ reports call audio-mode changes through a listener; poll on older versions
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) refreshCallHold()
                        delay(if (playing) 500L else 1_000L)
                    }
                }
        }
    }

    private fun beginOrResumeSession(track: Track, entryId: String) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (activeSessionEntryId != entryId || activeSessionTrack?.id != track.id) {
            activeSessionId = UUID.randomUUID().toString()
            activeSessionTrack = track
            activeSessionEntryId = entryId
            activeSessionStartWallMs = System.currentTimeMillis()
            activeSessionAccumulatedMs = 0L
            activeSessionPlayStartElapsedMs = 0L
        }
        if (activeSessionPlayStartElapsedMs == 0L) {
            activeSessionPlayStartElapsedMs = nowElapsed
        }
    }

    private fun accumulateElapsedListening(nowElapsed: Long = SystemClock.elapsedRealtime()): Long {
        if (activeSessionPlayStartElapsedMs > 0L) {
            val delta = (nowElapsed - activeSessionPlayStartElapsedMs).coerceAtLeast(0L)
            val cap = (activeSessionTrack?.durationMs?.takeIf { it > 0L } ?: 600_000L).coerceAtLeast(60_000L)
            activeSessionAccumulatedMs += delta.coerceAtMost(cap)
            activeSessionPlayStartElapsedMs = 0L
        }
        return activeSessionAccumulatedMs
    }

    /**
     * Captures elapsed playback time cleanly even when the screen was locked or app was backgrounded.
     * Upserts the same playthrough session ID on pause so closing the app never loses a qualified play,
     * while resuming continues accumulating total heard time into the same row without double-counting.
     */
    private fun pauseOrFlushSession() {
        val track = activeSessionTrack ?: return
        val heard = accumulateElapsedListening()
        val durMs = track.durationMs.takeIf { it > 0L } ?: _state.value.durationMs.coerceAtLeast(1L)
        if (heard >= 30_000L || (durMs > 1L && heard >= durMs / 2L)) {
            persistActiveSessionSnapshot(
                track = track,
                startedAt = activeSessionStartWallMs,
                heardMs = heard,
                forceQualify = false
            )
        }
    }

    private fun flushListenSession(forceQualify: Boolean) {
        val track = activeSessionTrack ?: return
        var heardMs = accumulateElapsedListening()
        val startedAt = activeSessionStartWallMs
        val sessionId = activeSessionId ?: UUID.randomUUID().toString()
        activeSessionId = null
        activeSessionTrack = null
        activeSessionEntryId = null
        activeSessionAccumulatedMs = 0L
        activeSessionPlayStartElapsedMs = 0L

        val durMs = track.durationMs.takeIf { it > 0L }
            ?: _state.value.durationMs.takeIf { it > 0L }
            ?: heardMs.coerceAtLeast(1L)

        // When a track finishes naturally (STATE_ENDED), ensure screen-off playback gets full duration credit
        if (forceQualify && heardMs <= durMs / 2L) {
            heardMs = durMs
        }
        if (heardMs < 3_000L && !forceQualify) return

        persistSessionRow(
            sessionId = sessionId,
            track = track,
            startedAt = startedAt,
            heardMs = heardMs,
            durMs = durMs,
            forceQualify = forceQualify
        )
    }

    private fun persistActiveSessionSnapshot(
        track: Track,
        startedAt: Long,
        heardMs: Long,
        forceQualify: Boolean
    ) {
        val sessionId = activeSessionId ?: UUID.randomUUID().toString().also { activeSessionId = it }
        val durMs = track.durationMs.takeIf { it > 0L }
            ?: _state.value.durationMs.takeIf { it > 0L }
            ?: heardMs.coerceAtLeast(1L)
        persistSessionRow(
            sessionId = sessionId,
            track = track,
            startedAt = startedAt,
            heardMs = heardMs,
            durMs = durMs,
            forceQualify = forceQualify
        )
    }

    private fun persistSessionRow(
        sessionId: String,
        track: Track,
        startedAt: Long,
        heardMs: Long,
        durMs: Long,
        forceQualify: Boolean
    ) {
        val nowWall = System.currentTimeMillis()
        val clampedHeardMs = heardMs.coerceIn(1_000L, durMs.coerceAtLeast(1_000L))
        val qualified = forceQualify || clampedHeardMs > (durMs / 2L)
        val session = ListenSession(
            id = sessionId,
            trackId = track.id,
            trackTitle = track.title,
            artist = track.artist,
            album = track.album,
            effectiveGenre = track.effectiveGenre,
            startedAt = startedAt,
            endedAt = nowWall,
            durationHeardMs = clampedHeardMs,
            trackDurationMs = durMs,
            qualifiedPlay = qualified
        )
        scope.launch(Dispatchers.IO) {
            runCatching {
                listenSessionDao.insert(session.toEntity())
            }
        }
    }

    private suspend fun persistSnapshot(positionMs: Long) {
        val qs = queueManager.state
        if (qs.entries.isEmpty()) return
        settingsRepository.savePlaybackSnapshot(
            PersistedPlaybackSnapshot(
                queueTrackIds = qs.entries.map { it.trackId },
                unshuffledTrackIds = queueManager.unshuffledTrackIds,
                currentIndex = qs.currentIndex.coerceAtLeast(0),
                positionMs = positionMs,
                shuffleEnabled = qs.shuffleEnabled,
                repeatMode = qs.repeatMode,
                sourceLabel = qs.sourceLabel
            )
        )
    }

    private suspend fun logIssue(track: Track?, category: String, message: String) {
        runCatching {
            metaDao.insertPlaybackIssueAndPrune(
                PlaybackIssueEntity(
                    id = UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    trackId = track?.id,
                    trackTitle = track?.title,
                    category = category,
                    message = message
                )
            )
        }
    }

    /**
     * Updates our real-time 10-band biquad EQ DSP running inside ExoPlayer's `DefaultAudioSink`
     * in [SunPlaybackService] (works reliably on every Android OEM with true 10-band precision).
     */
    private fun applyEqualizerBands(gainsDb: List<Float>, enabled: Boolean) {
        SunEqualizerBus.update(enabled, gainsDb)
    }
}
