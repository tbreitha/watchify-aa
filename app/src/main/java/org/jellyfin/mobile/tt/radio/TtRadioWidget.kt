package org.jellyfin.mobile.tt.radio

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jellyfin.mobile.R
import org.jellyfin.mobile.tt.auto.TtRadio

/**
 * Tuner-Tags: Radio-Widget für den Startbildschirm. Zeigt Cover des laufenden Titels (sonst Senderlogo), Sender und
 * Titel; Zurück/Weiter wechselt zwischen den Radio-Favoriten, Play/Pause startet auch den zuletzt gehörten Sender.
 */
class TtRadioWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context, TtRadioPlayback.state.value)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TOGGLE -> TtRadioPlayback.toggle(context)
            ACTION_NEXT -> TtRadioPlayback.skip(context, 1)
            ACTION_PREV -> TtRadioPlayback.skip(context, -1)
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val ACTION_TOGGLE = "org.jellyfin.mobile.tt.radio.TOGGLE"
        private const val ACTION_NEXT = "org.jellyfin.mobile.tt.radio.NEXT"
        private const val ACTION_PREV = "org.jellyfin.mobile.tt.radio.PREV"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private var artJob: Job? = null
        private var artUrl: String? = null
        private var art: Bitmap? = null

        private fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TtRadioWidget::class.java))

        private fun action(context: Context, action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
            context, code, Intent(context, TtRadioWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Alle Widgets neu zeichnen (vom Player bei jeder Änderung aufgerufen). */
        fun update(context: Context, s: TtRadioPlayback.State) {
            val ctx = context.applicationContext
            val ids = ids(ctx)
            if (ids.isEmpty()) return
            val (artist, title) = s.artistTitle
            val views = RemoteViews(ctx.packageName, R.layout.tt_radio_widget).apply {
                setTextViewText(R.id.tt_radio_station, s.station?.let { TtRadio.cleanName(it.name) } ?: "Watchify Radio")
                setTextViewText(
                    R.id.tt_radio_title,
                    when {
                        s.station == null -> "Tippen zum Öffnen"
                        s.error != null -> s.error
                        title != null -> listOfNotNull(title, artist).joinToString(" · ")
                        s.buffering -> "Verbinde …"
                        s.playing -> "Live"
                        else -> "Angehalten"
                    },
                )
                setImageViewResource(R.id.tt_radio_play, if (s.playing || s.buffering) R.drawable.ic_tt_pause else R.drawable.ic_tt_play)
                val want = s.cover ?: s.logo
                if (art != null && want == artUrl) setImageViewBitmap(R.id.tt_radio_art, art) else setImageViewResource(R.id.tt_radio_art, R.drawable.ic_tt_radio)
                setOnClickPendingIntent(R.id.tt_radio_play, action(ctx, ACTION_TOGGLE, 1))
                setOnClickPendingIntent(R.id.tt_radio_next, action(ctx, ACTION_NEXT, 2))
                setOnClickPendingIntent(R.id.tt_radio_prev, action(ctx, ACTION_PREV, 3))
                setOnClickPendingIntent(
                    R.id.tt_radio_root,
                    PendingIntent.getActivity(ctx, 4, Intent(ctx, TtRadioActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                )
            }
            AppWidgetManager.getInstance(ctx).updateAppWidget(ids, views)
            // Bild nachladen (Cover bzw. Logo), danach nochmal zeichnen
            val want = s.cover ?: s.logo
            if (want != null && want != artUrl) {
                artUrl = want
                art = null
                artJob?.cancel()
                artJob = scope.launch {
                    val image = runCatching {
                        SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(want).size(256).allowHardware(false).build()).image
                    }.getOrNull() ?: return@launch
                    if (artUrl != want) return@launch
                    art = TtRadio.trimWhiteMargin(image.toBitmap())
                    update(ctx, TtRadioPlayback.state.value)
                }
            }
        }
    }
}
