package org.jellyfin.mobile.tt.radio

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Tuner-Tags: Mediensitzung fürs Radio auf Handy/Tablet. Media3 zeigt damit die Medien-Benachrichtigung
 * (Play/Pause, Weiter/Zurück = Favoriten), hält die Wiedergabe im Hintergrund am Leben und nimmt Bluetooth- und
 * Kopfhörertasten an.
 */
class TtRadioService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, TtRadioActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val s = MediaSession.Builder(this, TtRadioPlayback.sessionPlayer(this))
            .setId("watchify-radio")
            .setSessionActivity(open)
            .build()
        session = s
        addSession(s)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // App aus der Übersicht weggewischt: nur weiterlaufen, wenn gerade etwas spielt
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (session?.player?.playWhenReady != true) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.stop()
            release()
        }
        session = null
        super.onDestroy()
    }
}
