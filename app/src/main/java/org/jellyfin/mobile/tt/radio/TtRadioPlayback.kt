package org.jellyfin.mobile.tt.radio

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.metadata.icy.IcyInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jellyfin.mobile.tt.auto.TtFav
import org.jellyfin.mobile.tt.auto.TtFavorites
import org.jellyfin.mobile.tt.auto.TtRadio
import org.jellyfin.mobile.tt.auto.asFav
import timber.log.Timber

/**
 * Tuner-Tags: Radio auf Handy und Tablet (unabhängig vom Auto-Player). Ein ExoPlayer für die ganze App,
 * Zustand als [state] für Radio-Ansicht, Widget und Mediensitzung ([TtRadioService]). Titel kommen per ICY aus dem
 * Stream, Cover (iTunes) und Lyrics (lrclib.net) wie im Auto. Weiter/Zurück wechselt zwischen den Radio-Favoriten.
 */
object TtRadioPlayback {
    data class State(
        val station: TtRadio.Station? = null,
        val logo: String? = null,
        val title: String? = null,
        val titleAt: Long = 0,
        val cover: String? = null,
        val lyrics: TtRadio.Lyrics? = null,
        val playing: Boolean = false,
        val buffering: Boolean = false,
        val error: String? = null,
    ) {
        /** „Interpret - Titel“ -> (Interpret, Titel). */
        val artistTitle: Pair<String?, String?>
            get() = title?.split(" - ", limit = 2)?.takeIf { it.size == 2 && it.all(String::isNotBlank) }
                ?.let { it[0].trim() to it[1].trim() } ?: (null to title)
    }

    private const val PREFS = "tt_auto"
    private const val KEY_LAST = "radio_phone_last"

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    private var player: ExoPlayer? = null
    private var session: SessionPlayer? = null
    private var titleJob: Job? = null
    private var pausedAt = 0L

    private fun update(block: (State) -> State) {
        _state.value = block(_state.value)
        app?.let { TtRadioWidget.update(it, _state.value) }
        session?.notifyChanged()
    }

    private fun ensure(context: Context): ExoPlayer {
        player?.let { return it }
        check(Looper.myLooper() == Looper.getMainLooper())
        val ctx = context.applicationContext
        app = ctx
        val p = ExoPlayer.Builder(ctx).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) = update { it.copy(playing = isPlaying) }

                override fun onPlaybackStateChanged(state: Int) = update { it.copy(buffering = state == Player.STATE_BUFFERING) }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Timber.w(error, "Radio")
                    update { it.copy(playing = false, buffering = false, error = "Sender gerade nicht erreichbar") }
                }

                override fun onMetadata(metadata: Metadata) {
                    for (i in 0 until metadata.length()) {
                        val icy = metadata.get(i) as? IcyInfo ?: continue
                        val t = icy.title?.trim()?.takeIf { it.isNotBlank() && !it.equals(_state.value.station?.name, ignoreCase = true) }
                        newTitle(t)
                    }
                }
            })
        }
        player = p
        session = SessionPlayer(p)
        return p
    }

    /** Player für die Mediensitzung (Benachrichtigung, Sperrbildschirm, Bluetooth-Tasten). */
    fun sessionPlayer(context: Context): Player {
        ensure(context)
        return session!!
    }

    private fun newTitle(t: String?) {
        if (t == _state.value.title) return
        update { it.copy(title = t, titleAt = System.currentTimeMillis(), cover = null, lyrics = null) }
        titleJob?.cancel()
        if (t == null) return
        titleJob = scope.launch {
            launch {
                val c = TtRadio.cover(t)
                if (_state.value.title == t) update { it.copy(cover = c) }
            }
            launch {
                val l = TtRadio.lyrics(t)
                if (_state.value.title == t) update { it.copy(lyrics = l) }
            }
        }
    }

    /** Sender abspielen (startet die Mediensitzung als Hintergrunddienst). */
    fun play(context: Context, station: TtRadio.Station) {
        val p = ensure(context)
        val ctx = context.applicationContext
        TtRadio.addCustom(ctx, station)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST, station.url).apply()
        titleJob?.cancel()
        update { State(station = station, logo = station.logo, buffering = true) }
        p.setMediaItem(MediaItem.Builder().setMediaId(station.url).setUri(station.url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(station.name).setStation(station.name).build()).build())
        p.prepare()
        p.play()
        pausedAt = 0
        runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, TtRadioService::class.java)) }
            .onFailure { Timber.w(it, "Radio-Dienst") }
        scope.launch { TtRadio.click(station) }
        // Ersatzlogo (TuneIn, Homepage), falls das aus der Datenbank fehlt
        scope.launch {
            val logo = TtRadio.workingLogo(ctx, station.url)
            if (logo != null && _state.value.station?.url == station.url) update { it.copy(logo = logo) }
        }
    }

    /** Zuletzt gehörten Sender wieder starten (Widget nach Neustart der App); false = keiner bekannt. */
    fun playLast(context: Context): Boolean {
        val url = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST, null) ?: return false
        val st = TtRadio.station(context, url) ?: return false
        play(context, st)
        return true
    }

    fun toggle(context: Context) {
        val p = player
        if (p == null || _state.value.station == null) {
            playLast(context)
            return
        }
        if (p.playWhenReady) pause() else resume()
    }

    fun pause() {
        player?.pause()
        pausedAt = System.currentTimeMillis()
    }

    /** Weiter nach Pause – nach mehr als 5 s wieder live (Stream neu öffnen statt alten Puffer). */
    fun resume() {
        val p = player ?: return
        if (pausedAt > 0 && System.currentTimeMillis() - pausedAt > 5_000) {
            p.stop()
            p.prepare()
        }
        pausedAt = 0
        p.play()
    }

    fun stop() {
        player?.stop()
        titleJob?.cancel()
        update { it.copy(playing = false, buffering = false, title = null, cover = null, lyrics = null) }
    }

    /** Nächster/vorheriger Radio-Favorit. */
    fun skip(context: Context, step: Int) {
        val favs = TtRadio.favorites(context)
        if (favs.isEmpty()) return
        val i = favs.indexOfFirst { it.url == _state.value.station?.url }
        val next = if (i < 0) (if (step > 0) 0 else favs.size - 1) else (i + step).mod(favs.size)
        stationOf(context, favs[next])?.let { play(context, it) }
    }

    fun stationOf(context: Context, fav: TtFav): TtRadio.Station? = TtRadio.station(context, fav.url)

    fun isFavorite(context: Context, st: TtRadio.Station): Boolean = TtFavorites.isFavorite(context, st.channel(0).asFav(TtRadio.FAV_LIST))

    fun toggleFavorite(context: Context, st: TtRadio.Station): Boolean {
        TtRadio.addCustom(context, st)
        val now = TtFavorites.toggle(context, st.channel(0).asFav(TtRadio.FAV_LIST))
        update { it }
        return now
    }

    /** Mediensitzung: Titel/Sender/Cover aus dem Zustand, Weiter/Zurück = Favoriten, Play nach Pause wieder live. */
    private class SessionPlayer(p: ExoPlayer) : ForwardingPlayer(p) {
        private val listeners = java.util.concurrent.CopyOnWriteArrayList<Player.Listener>()
        private val skipCommands = intArrayOf(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        )

        override fun addListener(listener: Player.Listener) {
            listeners += listener
            super.addListener(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            listeners -= listener
            super.removeListener(listener)
        }

        fun notifyChanged() {
            val events = Player.Events(androidx.media3.common.FlagSet.Builder().add(Player.EVENT_MEDIA_METADATA_CHANGED).build())
            for (l in listeners) {
                l.onMediaMetadataChanged(mediaMetadata)
                l.onEvents(this, events)
            }
        }

        override fun getMediaMetadata(): MediaMetadata {
            val s = _state.value
            val st = s.station ?: return super.getMediaMetadata()
            val (artist, title) = s.artistTitle
            return MediaMetadata.Builder()
                .setTitle(title ?: st.name)
                .setArtist(if (title != null) artist ?: st.name else "Radio")
                .setAlbumTitle(st.name)
                .setStation(st.name)
                .apply { (s.cover ?: s.logo)?.let { setArtworkUri(android.net.Uri.parse(it)) } }
                .build()
        }

        override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon().addAll(*skipCommands).build()
        override fun isCommandAvailable(command: Int): Boolean = command in skipCommands || super.isCommandAvailable(command)
        override fun seekToNext() = app?.let { skip(it, 1) } ?: Unit
        override fun seekToNextMediaItem() = seekToNext()
        override fun seekToPrevious() = app?.let { skip(it, -1) } ?: Unit
        override fun seekToPreviousMediaItem() = seekToPrevious()
        override fun play() = resume()
        override fun pause() = TtRadioPlayback.pause()
    }
}
