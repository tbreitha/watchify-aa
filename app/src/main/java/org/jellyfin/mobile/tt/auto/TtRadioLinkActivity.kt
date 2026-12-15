package org.jellyfin.mobile.tt.auto

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Tuner-Tags: Radiosender per Link als Favoriten hinzufügen –
 * `watchify://radio/add?uuids=<stationuuid>,<stationuuid>` (Kennungen aus radio-browser.info): vorhandene Favoriten
 * bleiben, neue kommen in der angegebenen Reihenfolge ans Ende. `watchify://radio/set?uuids=…` legt die
 * Radio-Favoriten genau so fest (TV-Favoriten bleiben unberührt).
 */
class TtRadioLinkActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent?.data
        // eigener Sender mit Stream-Adresse: watchify://radio/add?name=…&url=…[&homepage=…][&tags=…][&replace=<alte Stream-Adresse>]
        val streamUrl = data?.getQueryParameter("url")?.takeIf { it.startsWith("http") }
        val streamName = data?.getQueryParameter("name")?.trim()?.takeIf { it.isNotBlank() }
        if (streamUrl != null && streamName != null) {
            val station = TtRadio.Station(
                uuid = "",
                name = streamName,
                url = streamUrl,
                logo = data.getQueryParameter("logo")?.takeIf { it.startsWith("http") },
                tags = data.getQueryParameter("tags").orEmpty().split(',').map { it.trim() }.filter { it.isNotBlank() },
                country = data.getQueryParameter("country") ?: "Deutschland",
                codec = data.getQueryParameter("codec") ?: "MP3",
                bitrate = data.getQueryParameter("bitrate")?.toIntOrNull() ?: 0,
                homepage = data.getQueryParameter("homepage")?.takeIf { it.startsWith("http") },
            )
            TtRadio.addCustom(applicationContext, station)
            val fav = station.channel(0).asFav(TtRadio.FAV_LIST)
            val old = data.getQueryParameter("replace")
            val text = when {
                old != null && TtFavorites.replace(applicationContext, old, fav) -> "Radio: ${station.name} ersetzt den alten Sender"
                TtFavorites.isFavorite(applicationContext, fav) -> "Radio: ${station.name} ist schon Favorit"
                else -> { TtFavorites.toggle(applicationContext, fav); "Radio: ${station.name} als Favorit hinzugefügt" }
            }
            Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val uuids = data?.getQueryParameter("uuids").orEmpty().split(',').map { it.trim() }.filter { it.length in 8..64 }
        if (uuids.isEmpty()) {
            finish()
            return
        }
        scope.launch {
            val result = runCatching { TtRadio.byUuid(applicationContext, uuids) }
            val stations = result.getOrNull()
            val text = if (stations == null) {
                "Radio-Datenbank nicht erreichbar"
            } else if (intent?.data?.path == "/set") {
                // Radio-Favoriten genau so festlegen (Reihenfolge wie angegeben)
                val favs = stations.mapIndexed { i, st -> st.channel(i + 1).asFav(TtRadio.FAV_LIST) }
                TtFavorites.setRadio(applicationContext, favs) { it.isM3u && TtRadio.isRadio(applicationContext, it.url) }
                "Radio: ${favs.size} Favoriten festgelegt"
            } else {
                var added = 0
                stations.forEachIndexed { i, st ->
                    val fav = st.channel(i + 1).asFav(TtRadio.FAV_LIST)
                    if (!TtFavorites.isFavorite(applicationContext, fav)) {
                        TtFavorites.toggle(applicationContext, fav)
                        added++
                    }
                }
                "Radio: $added von ${uuids.size} Sendern als Favoriten hinzugefügt"
            }
            Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
