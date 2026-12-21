package org.jellyfin.mobile.tt.auto

import android.os.Bundle
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemSortBy
import timber.log.Timber
import java.text.Normalizer
import java.util.UUID

/**
 * Tuner-Tags: Sprachsuche für Musik aus der Mediathek („Hey Google, spiele Titel von Interpret auf Watchify“).
 * Liefert eine abspielbare Warteschlange (Titel, keine Ordner).
 *
 * - Interpret → seine Titel gemischt
 * - Titel von Interpret → genau dieses Lied, danach weitere Titel des Interpreten
 * - Titel → bestes Lied mit diesem Titel
 * - Album / Playlist → von vorne in Reihenfolge
 */
object TtMusicVoice {
    enum class Kind { ARTIST, ALBUM, PLAYLIST, TRACK }

    class Result(val kind: Kind, val label: String, val tracks: List<BaseItemDto>, val score: Int)

    private enum class Focus { ANY, ARTIST, ALBUM, PLAYLIST, TRACK }

    private const val MIN_SCORE = 60
    private const val MAX_TRACKS = 300

    // „spiele … auf Watchify“ – Füllwörter vorne/hinten (Assistant liefert sie je nach Sprache mit)
    private val PREFIXES = listOf("spiele", "spiel", "abspielen", "play", "hör", "höre", "starte", "start", "bitte")
    private val SUFFIXES = listOf("auf watchify", "in watchify", "mit watchify", "über watchify", "on watchify", "watchify", "abspielen", "bitte")
    private val FOCUS_WORDS = listOf(
        "musik von" to Focus.ARTIST, "lieder von" to Focus.ARTIST, "songs von" to Focus.ARTIST, "titel von" to Focus.ARTIST,
        "music by" to Focus.ARTIST, "songs by" to Focus.ARTIST, "den interpreten" to Focus.ARTIST, "den künstler" to Focus.ARTIST,
        "das album" to Focus.ALBUM, "album" to Focus.ALBUM,
        "die playlist" to Focus.PLAYLIST, "meine playlist" to Focus.PLAYLIST, "playlist" to Focus.PLAYLIST, "wiedergabeliste" to Focus.PLAYLIST,
        // nur mit Artikel – „Song 2“ oder „Band of Horses“ sollen nicht zerlegt werden
        "das lied" to Focus.TRACK, "den song" to Focus.TRACK, "den titel" to Focus.TRACK, "the song" to Focus.TRACK,
    )
    private val SPLITTERS = listOf(" von ", " by ", " vom ")

    // ---------- Vergleich ----------

    /** Vergleichsform: klein, ohne Akzente/Umlaut-Punkte, ohne Klammerzusätze („(Remix)“) und „feat. …“, ohne Satzzeichen. */
    fun fold(text: String): String {
        var t = text.lowercase()
            .replace(Regex("[(\\[][^)\\]]*[)\\]]"), " ")
            .replace(Regex("\\s(feat\\.?|ft\\.?|featuring)\\s.*$"), " ")
            .replace("ß", "ss")
            .replace("&", " und ")
        t = Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return t.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex("\\s+"), " ")
    }

    private fun compact(text: String) = fold(text).replace(" ", "")

    fun score(query: String, name: String?): Int {
        val q = compact(query)
        val n = compact(name.orEmpty())
        if (q.isEmpty() || n.isEmpty()) return 0
        val qWords = fold(query).split(' ')
        val nWords = fold(name.orEmpty()).split(' ')
        return when {
            n == q -> 100
            // „The Beatles“ ↔ „Beatles“
            n.removePrefix("the") == q.removePrefix("the") || n.removePrefix("die") == q.removePrefix("die") -> 95
            n.startsWith(q) && q.length >= 3 -> 85 - (n.length - q.length).coerceAtMost(20)
            q.startsWith(n) && n.length >= 3 -> 70 - (q.length - n.length).coerceAtMost(15)
            qWords.size > 1 && nWords.windowed(qWords.size).any { it == qWords } -> 72
            q.length >= 4 && n.contains(q) -> 60
            else -> 0
        }
    }

    // ---------- Aufbereitung des Sprachbefehls ----------

    private fun strip(text: String): Pair<String, Focus> {
        var t = text.trim().replace(Regex("\\s+"), " ")
        var focus = Focus.ANY
        var changed = true
        while (changed) {
            changed = false
            val low = t.lowercase()
            PREFIXES.firstOrNull { low.startsWith("$it ") }?.let { t = t.substring(it.length).trim(); changed = true }
            SUFFIXES.firstOrNull { t.lowercase().endsWith(" $it") }?.let { t = t.dropLast(it.length).trim(); changed = true }
            FOCUS_WORDS.firstOrNull { (w, _) -> t.lowercase().startsWith("$w ") }?.let { (w, f) ->
                t = t.substring(w.length).trim()
                if (focus == Focus.ANY) focus = f
                changed = true
            }
        }
        return t to focus
    }

    private fun Bundle?.str(key: String) = this?.getString(key)?.trim()?.takeIf { it.isNotEmpty() }

    // ---------- Suche ----------

    /** Beste Musik zum Sprachbefehl; null = nichts Passendes (Score unter Schwelle). */
    suspend fun find(api: ApiClient, query: String, extras: Bundle? = null, userId: UUID? = null): Result? = withContext(Dispatchers.IO) {
        runCatching { search(Search(api, userId), query, extras) }
            .onFailure { Timber.w(it, "Sprachsuche Musik") }
            .getOrNull()
            ?.also { Timber.i("Sprachsuche Musik: „%s“ -> %s %s (%d Titel, Score %d)", query, it.kind, it.label, it.tracks.size, it.score) }
    }

    private class Search(val api: ApiClient, val userId: UUID?) {
        suspend fun items(
            types: List<BaseItemKind>,
            term: String? = null,
            artistIds: List<UUID>? = null,
            parentId: UUID? = null,
            sortBy: List<ItemSortBy>? = null,
            limit: Int = 30,
            recursive: Boolean = true,
        ): List<BaseItemDto> = api.itemsApi.getItems(
            userId = userId,
            searchTerm = term,
            includeItemTypes = types.ifEmpty { null },
            artistIds = artistIds,
            parentId = parentId,
            sortBy = sortBy,
            recursive = recursive,
            limit = limit,
            imageTypeLimit = 1,
            enableImageTypes = listOf(ImageType.PRIMARY),
        ).content.items

        suspend fun artistTracks(artistId: UUID, limit: Int = MAX_TRACKS) =
            items(listOf(BaseItemKind.AUDIO), artistIds = listOf(artistId), sortBy = listOf(ItemSortBy.RANDOM), limit = limit)

        suspend fun albumTracks(albumId: UUID) = items(
            listOf(BaseItemKind.AUDIO), parentId = albumId, limit = MAX_TRACKS,
            sortBy = listOf(ItemSortBy.PARENT_INDEX_NUMBER, ItemSortBy.INDEX_NUMBER, ItemSortBy.SORT_NAME),
        )

        // Playlist-Inhalt in der gespeicherten Reihenfolge (ohne sortBy)
        suspend fun playlistTracks(playlistId: UUID) =
            items(emptyList(), parentId = playlistId, limit = MAX_TRACKS, recursive = false).filter { it.type == BaseItemKind.AUDIO }

        /** Lied → danach weitere Titel desselben Interpreten (gemischt). */
        suspend fun trackQueue(track: BaseItemDto): List<BaseItemDto> {
            val artistId = track.artistItems?.firstOrNull()?.id ?: track.albumArtists?.firstOrNull()?.id
            val more = if (artistId != null) runCatching { artistTracks(artistId, 100) }.getOrDefault(emptyList()) else emptyList()
            return listOf(track) + more.filter { it.id != track.id }
        }
    }

    private fun <T> best(term: String, items: List<T>, name: (T) -> String?): Pair<T, Int>? =
        items.map { it to score(term, name(it)) }.filter { it.second > 0 }.maxByOrNull { it.second }

    private suspend fun search(s: Search, query: String, extras: Bundle?): Result? {
        // 1. Extras von Assistant (falls Media3 sie durchreicht)
        val exArtist = extras.str(MediaStore.EXTRA_MEDIA_ARTIST)
        val exTitle = extras.str(MediaStore.EXTRA_MEDIA_TITLE)
        val exAlbum = extras.str(MediaStore.EXTRA_MEDIA_ALBUM)
        val exPlaylist = extras.str(MediaStore.EXTRA_MEDIA_PLAYLIST)
        val exFocus = extras.str(MediaStore.EXTRA_MEDIA_FOCUS)
        Timber.d("Sprachsuche Musik: query=%s artist=%s title=%s album=%s playlist=%s focus=%s", query, exArtist, exTitle, exAlbum, exPlaylist, exFocus)

        if (exTitle != null && exArtist != null) titleByArtist(s, exTitle, exArtist)?.let { return it }
        if (exPlaylist != null || exFocus == "vnd.android.cursor.item/playlist") {
            single(s, exPlaylist ?: query, Focus.PLAYLIST)?.let { return it }
        }
        if (exAlbum != null && exFocus == MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE) single(s, exAlbum, Focus.ALBUM)?.let { return it }
        if (exArtist != null && exFocus == MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE) single(s, exArtist, Focus.ARTIST)?.let { return it }
        if (exTitle != null && exFocus == "vnd.android.cursor.item/audio") single(s, exTitle, Focus.TRACK)?.let { return it }

        // 2. Freitext
        val (text, focus) = strip(query)
        if (text.isBlank()) return null

        // „X von Y“ / „X by Y“ → Titel X, Interpret Y (letztes „von“ zuerst: „Das Lied von der Erde von Mahler“)
        if (focus == Focus.ANY || focus == Focus.TRACK) {
            val low = text.lowercase()
            val cuts = SPLITTERS.flatMap { sp -> Regex(Regex.escape(sp)).findAll(low).map { it.range to sp } }.sortedByDescending { it.first.first }
            for ((range, _) in cuts) {
                val title = text.substring(0, range.first).trim()
                val artist = text.substring(range.last + 1).trim()
                if (title.isNotEmpty() && artist.isNotEmpty()) titleByArtist(s, title, artist)?.let { return it }
            }
        }

        val hit = single(s, text, focus)
        if (hit != null && hit.score >= 85) return hit

        // „Bohemian Rhapsody Queen“ ohne „von“: hintere 1–3 Wörter als Interpret probieren
        if (focus == Focus.ANY || focus == Focus.TRACK) {
            val words = text.split(' ')
            for (n in 1..minOf(3, words.size - 1)) {
                val title = words.dropLast(n).joinToString(" ")
                val artist = words.takeLast(n).joinToString(" ")
                titleByArtist(s, title, artist, minArtistScore = 90)?.let { return it }
            }
        }
        return hit
    }

    /** Lied „title“ des Interpreten „artist“. */
    private suspend fun titleByArtist(s: Search, title: String, artist: String, minArtistScore: Int = 70): Result? {
        val artists = s.items(listOf(BaseItemKind.MUSIC_ARTIST), term = artist, limit = 10)
        val (a, aScore) = best(artist, artists) { it.name } ?: return null
        if (aScore < minArtistScore) return null
        val tracks = s.items(listOf(BaseItemKind.AUDIO), term = title, artistIds = listOf(a.id), limit = 30)
            .ifEmpty {
                // Server-Suche findet den Titel nicht (Schreibweise): alle Titel des Interpreten vergleichen
                s.items(listOf(BaseItemKind.AUDIO), artistIds = listOf(a.id), sortBy = listOf(ItemSortBy.SORT_NAME), limit = 1000)
            }
        val (t, tScore) = best(title, tracks) { it.name } ?: return null
        if (tScore < MIN_SCORE) return null
        // eindeutig (Titel + Interpret) → vor allen Einzeltreffern
        return Result(Kind.TRACK, "${t.name} · ${a.name}", s.trackQueue(t), 100 + (tScore + aScore) / 2)
    }

    /** Ein Begriff: Interpret, Album, Playlist oder Lied – der beste Treffer (bei Gleichstand in dieser Reihenfolge). */
    private suspend fun single(s: Search, term: String, focus: Focus): Result? = coroutineScope {
        fun wanted(f: Focus) = focus == Focus.ANY || focus == f
        val artists = async { if (wanted(Focus.ARTIST)) s.items(listOf(BaseItemKind.MUSIC_ARTIST), term = term, limit = 15) else emptyList() }
        val albums = async { if (wanted(Focus.ALBUM)) s.items(listOf(BaseItemKind.MUSIC_ALBUM), term = term, limit = 15) else emptyList() }
        val playlists = async { if (wanted(Focus.PLAYLIST)) s.items(listOf(BaseItemKind.PLAYLIST), term = term, limit = 15) else emptyList() }
        val tracks = async { if (wanted(Focus.TRACK)) s.items(listOf(BaseItemKind.AUDIO), term = term, limit = 30) else emptyList() }

        // Rangfolge bei gleicher Übereinstimmung: Interpret > Album > Playlist > Lied
        val ranked = listOfNotNull(
            best(term, artists.await()) { it.name }?.let { Triple(Kind.ARTIST, it.first, it.second * 10 + 3) },
            best(term, albums.await()) { it.name }?.let { Triple(Kind.ALBUM, it.first, it.second * 10 + 2) },
            best(term, playlists.await()) { it.name }?.let { Triple(Kind.PLAYLIST, it.first, it.second * 10 + 1) },
            best(term, tracks.await()) { it.name }?.let { Triple(Kind.TRACK, it.first, it.second * 10) },
        ).filter { it.third / 10 >= MIN_SCORE }.sortedByDescending { it.third }

        for ((kind, item, rank) in ranked) {
            val queue = when (kind) {
                Kind.ARTIST -> s.artistTracks(item.id)
                Kind.ALBUM -> s.albumTracks(item.id)
                Kind.PLAYLIST -> s.playlistTracks(item.id)
                Kind.TRACK -> s.trackQueue(item)
            }
            if (queue.isNotEmpty()) return@coroutineScope Result(kind, item.name.orEmpty(), queue, rank / 10)
        }
        null
    }
}
