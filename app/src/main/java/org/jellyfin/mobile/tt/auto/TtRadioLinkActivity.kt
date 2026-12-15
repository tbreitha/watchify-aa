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
        val uuids = intent?.data?.getQueryParameter("uuids").orEmpty().split(',').map { it.trim() }.filter { it.length in 8..64 }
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
