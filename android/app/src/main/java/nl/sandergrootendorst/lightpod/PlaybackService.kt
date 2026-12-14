package nl.sandergrootendorst.lightpod

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.PlayerMessage
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

// Nieuw ten opzichte van iOS: Android speelt op de achtergrond alleen met een zichtbare mediamelding
// (PLAN.md, hoofdstuk 3). Deze dienst toont die melding en geeft het vergrendelscherm en de
// koptelefoonknoppen toegang tot de speler. Alle keuzes blijven in Playback.kt.

/** Media3 ExoPlayer achter AudioPlayer. Leeft zo lang als de app; de dienst leent hem alleen. */
@OptIn(UnstableApi::class)
class MediaPlayer(private val context: Context) : AudioPlayer, Player.Listener {
    val exo: ExoPlayer = ExoPlayer.Builder(context)
        // Speech: Android mag bij een korte melding het geluid even zachter zetten of pauzeren.
        // true = Media3 regelt de audiofocus: een telefoontje of ander geluid pauzeert de aflevering,
        // en na een kort telefoontje gaat hij vanzelf verder (zoals .shouldResume op iOS).
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
            true,
        )
        // Koptelefoon eruit = pauze.
        .setHandleAudioBecomingNoisy(true)
        // Alleen wakker houden zolang er iets speelt; Media3 laat dit bij pauze zelf los.
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setLoadControl(PausedLoadControl())
        // Doorverwijzingen van http naar https (en terug) volgen, zoals AVPlayer op iOS. Media3 doet dat
        // standaard niet, terwijl audiolinks van podcasts vaak via zo'n doorverwijzing lopen.
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true))
            )
        )
        .setSeekBackIncrementMs(15_000)
        .setSeekForwardIncrementMs(15_000)
        .build()

    /** Wat de dienst aan de melding en het vergrendelscherm geeft. */
    private val sessionPlayer = SessionPlayer(exo)
    val session: Player get() = sessionPlayer

    lateinit var playback: Playback

    override var listener: AudioPlayer.Listener? = null

    init {
        exo.addListener(this)
    }

    override val loaded: Boolean get() = exo.mediaItemCount > 0
    override val playing: Boolean get() = exo.isPlaying
    override val position: Long get() = exo.currentPosition
    override val duration: Long? get() = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 }

    private var checkpoint: PlayerMessage? = null

    /** Deze aflevering heeft al geklonken: wachten op de verbinding is dan haperen, geen opstarten. */
    private var played = false

    override fun checkpointAt(ms: Long?) {
        checkpoint?.cancel()
        checkpoint = null
        if (ms == null || !loaded) return
        // Een bericht op een plek in de aflevering: ExoPlayer meldt het pas als het afspelen daar is.
        checkpoint = exo.createMessage { _, _ -> listener?.onCheckpoint() }
            .setLooper(Looper.getMainLooper())
            .setPosition(ms)
            .setDeleteAfterDelivery(true)
            .send()
    }

    override fun load(episode: Episode, uri: String, startMs: Long) {
        // Een gedownloade aflevering speelt van het toestel: dan hoeft alleen de processor aan te blijven.
        exo.setWakeMode(if (uri.startsWith("file:")) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NETWORK)
        val metadata = MediaMetadata.Builder().setTitle(episode.title).setArtist(episode.show).build()
        val item = MediaItem.Builder().setMediaId(episode.id).setUri(uri).setMediaMetadata(metadata).build()
        played = false
        exo.setMediaItem(item, startMs)
        exo.prepare()
    }

    override fun play() {
        PlaybackService.start(context)
        exo.play()
    }

    override fun pause() = exo.pause()

    override fun seekTo(ms: Long) {
        if (loaded) exo.seekTo(ms)
    }

    override fun unload() {
        exo.stop()
        exo.clearMediaItems()
    }

    override fun advancingChanged() = sessionPlayer.refresh()

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            played = true
            listener?.onPlaying()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        // Na het begin weer wachten op audio terwijl hij moet spelen: de stream hapert (sinds iOS 50d7d2f).
        if (playbackState == Player.STATE_BUFFERING && exo.playWhenReady && played) listener?.onStalled()
        if (playbackState == Player.STATE_READY) listener?.onDurationChanged()
        if (playbackState == Player.STATE_ENDED) listener?.onEnded()
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (loaded) listener?.onDurationChanged()
    }

    override fun onPlayerError(error: PlaybackException) {
        listener?.onFailed()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady && reason in SYSTEM_PAUSES) listener?.onSystemPause()
    }

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS) {
            listener?.onInterrupted()
        }
    }

    /**
     * De speler zoals de melding, het vergrendelscherm en de koptelefoon hem zien. Alleen afspelen,
     * pauze, afspelen/pauze en 15 seconden terug of vooruit (en stoppen bij het wegvegen van de melding).
     * Geen snelheid en geen schuiven op het vergrendelscherm, net als op iOS. Elke opdracht loopt via
     * Playback, net als de MPRemoteCommandCenter-opdrachten op iOS.
     */
    private inner class SessionPlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
        /** De laatste toestand met een aflevering erin, voor tijdens de overstap naar de volgende. */
        private var lastLoaded: State? = null

        fun refresh() = invalidateState()

        override fun getState(): State {
            val actual = super.getState()
            if (!actual.timeline.isEmpty) lastLoaded = actual
            val state = handover(actual) ?: actual
            val commands = Player.Commands.Builder()
            for (command in ALLOWED) if (state.availableCommands.contains(command)) commands.add(command)
            return state.buildUpon().setAvailableCommands(commands.build()).build()
        }

        /**
         * Speelt de volgende aflevering uit de playlist na afloop (Playback.advancing), dan ziet de melding
         * de speler tijdens de overstap als "aan het laden". Anders haalt Media3 de dienst meteen van de
         * voorgrond, en vanaf Android 12 mag een app op de achtergrond daar niet meer terug: dan zou de
         * volgende aflevering met het scherm uit niet starten.
         */
        private fun handover(actual: State): State? {
            if (!::playback.isInitialized) return null
            val engaged = actual.playWhenReady &&
                (actual.playbackState == Player.STATE_READY || actual.playbackState == Player.STATE_BUFFERING)
            val holding = playback.advancing ||
                (actual.playbackState == Player.STATE_ENDED && playback.continuesAfterEnd)
            if (engaged || !holding) return null
            val base = if (!actual.timeline.isEmpty) actual else lastLoaded ?: return null
            return base.buildUpon()
                .setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(Player.STATE_BUFFERING)
                .setPlayerError(null)
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            if (playWhenReady) playback.play() else playback.pause()
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            if (seekCommand == Player.COMMAND_SEEK_BACK) playback.rewind()
            if (seekCommand == Player.COMMAND_SEEK_FORWARD) playback.forward()
            return Futures.immediateVoidFuture()
        }

        override fun handleStop(): ListenableFuture<*> {
            playback.dismiss()
            PlaybackService.stop()
            return Futures.immediateVoidFuture()
        }
    }

    private companion object {
        val ALLOWED = intArrayOf(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_STOP,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_METADATA,
            Player.COMMAND_GET_TIMELINE,
        )

        val SYSTEM_PAUSES = setOf(
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG,
        )
    }
}

/**
 * Begrenst de buffer en laadt tijdens pauze niets bij (zoals canUseNetworkResourcesForLiveStreamingWhilePaused
 * = false op iOS). Standaard laadt Media3 tot 50 seconden vooruit, ook tijdens pauze. Hier laadt hij bij tot
 * 40 seconden en begint pas weer als er minder dan 20 over is: zo staat de radio niet steeds even aan.
 * De precieze waarden meten we in fase 5.
 */
@OptIn(UnstableApi::class)
private class PausedLoadControl : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    20_000, // streamen: weer bijladen onder 20 seconden
    DefaultLoadControl.DEFAULT_MIN_BUFFER_FOR_LOCAL_PLAYBACK_MS,
    40_000, // streamen: hooguit 40 seconden vooruit
    DefaultLoadControl.DEFAULT_MAX_BUFFER_FOR_LOCAL_PLAYBACK_MS,
    DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_FOR_LOCAL_PLAYBACK_MS,
    DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS,
    DefaultLoadControl.DEFAULT_TARGET_BUFFER_BYTES,
    DefaultLoadControl.DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS,
    DefaultLoadControl.DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS_FOR_LOCAL_PLAYBACK,
    DefaultLoadControl.DEFAULT_BACK_BUFFER_DURATION_MS,
    DefaultLoadControl.DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME,
) {
    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        super.shouldContinueLoading(parameters) && parameters.playWhenReady
}

/** De mediadienst: melding, vergrendelscherm en koptelefoonknoppen. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // Na pauze meteen van de voorgrond af (standaard pas na 10 minuten), zodat je de melding kunt wegvegen.
        setForegroundServiceTimeoutMs(0)
        val player = shared(this).player
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val back = CommandButton.Builder(CommandButton.ICON_SKIP_BACK_15)
            .setDisplayName(getString(R.string.back_15_seconds))
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setSlots(CommandButton.SLOT_BACK)
            .build()
        val forward = CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_15)
            .setDisplayName(getString(R.string.forward_15_seconds))
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setSlots(CommandButton.SLOT_FORWARD)
            .build()
        val created = MediaSession.Builder(this, player.session)
            .setSessionActivity(open)
            .setMediaButtonPreferences(listOf(back, forward))
            .build()
        session = created
        addSession(created)
        running = this
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // Niet vanzelf herstarten na het stoppen van de app: er speelt dan niets.
        if (intent == null) stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = null
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        private var running: PlaybackService? = null

        /** Start de dienst als die nog niet draait. Media3 zet hem op de voorgrond zodra er iets speelt. */
        fun start(context: Context) {
            if (running != null) return
            try {
                context.startService(Intent(context, PlaybackService::class.java))
            } catch (_: IllegalStateException) {
                // De app staat op de achtergrond; dan mag Android geen dienst starten.
            }
        }

        fun stop() {
            running?.stopSelf()
        }
    }
}
