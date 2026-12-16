package org.jellyfin.mobile.tt.auto

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * Tuner-Tags: Das Radio ist seit aa.116 eine eigene App („Musify“, github.com/tbreitha/musify). Beim ersten Start
 * dieser Version werden die Radio-Favoriten aus den Watchify-Favoriten herausgenommen (sie wären sonst normale
 * TV-Listen-Favoriten) und zur Übergabe aufbewahrt. Musify liest sie einmalig über diesen Provider; lesen dürfen nur
 * Apps mit demselben Signierschlüssel (Berechtigung de.koweco.permission.RADIO_EXPORT, Schutzstufe „signature“).
 */
class TtRadioExport : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val ctx = context!!
        migrate(ctx)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val json = JSONObject()
            .put("stations", JSONObject(prefs.getString(KEY_STATIONS, null) ?: "{}"))
            .put("favorites", JSONArray(prefs.getString(KEY_EXPORT, null) ?: "[]"))
        return MatrixCursor(arrayOf("json")).apply { addRow(arrayOf(json.toString())) }
    }

    override fun getType(uri: Uri): String = "application/json"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val PREFS = "tt_auto"
        private const val KEY_STATIONS = "radio_stations"
        private const val KEY_EXPORT = "radio_export_favorites"
        private const val KEY_DONE = "radio_moved_to_musify"

        /** Einmalig: Radio-Favoriten (und Radio im Verlauf) aus Watchify herausnehmen, Reihenfolge für Musify merken. */
        @Synchronized
        fun migrate(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getBoolean(KEY_DONE, false)) return
            val radio = runCatching { JSONObject(prefs.getString(KEY_STATIONS, null) ?: "{}").keys().asSequence().toHashSet() }
                .getOrDefault(hashSetOf())
            val favs = TtFavorites.favorites(context)
            val radioFavs = favs.filter { it.isM3u && it.url in radio }
            prefs.edit().putString(KEY_EXPORT, JSONArray(radioFavs.mapNotNull { it.url }).toString()).putBoolean(KEY_DONE, true).apply()
            if (radioFavs.isNotEmpty()) TtFavorites.remove(context, radioFavs.map { it.key }.toSet())
            TtFavorites.removeRecent(context) { it.isM3u && it.url in radio }
            Timber.i("Radio an Musify übergeben: %d Favoriten", radioFavs.size)
        }
    }
}
