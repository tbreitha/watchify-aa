package org.jellyfin.mobile.tt.auto

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder

/**
 * Tuner-Tags: Internetradio über die freie Senderdatenbank radio-browser.info (über 50.000 Sender, keine Anmeldung).
 *
 * Radiosender laufen wie Sender einer TV-Liste ([TtM3uChannel]): Senderliste, Kanal +/−, Lenkradtasten, Favoriten
 * und „Zuletzt gesehen“ funktionieren unverändert. Wiedergabe über ExoPlayer (liefert die Titel-Infos der Sender per
 * ICY), Anzeige als Radio-OSD im [TtSurfaceRenderer]. Die Daten gespielter/gefundener Sender (Genre, Land, Qualität)
 * werden gemerkt, damit Favoriten auch ohne neue Suche als Radio erkannt werden.
 */
object TtRadio {
    const val LIST_NAME = "Radio"
    const val FAV_LIST = "$LIST_NAME · Meine Sender"
    // in tt_auto: wird mit „Einstellungen exportieren“ gesichert (Radio-Favoriten bleiben als Radio erkennbar)
    private const val PREFS = "tt_auto"
    private const val KEY_STATIONS = "radio_stations"
    private const val MAX_STORED = 400
    private const val LIMIT = 150
    // Logo-Prüfung: bei verbesserter Ersatzsuche erhöhen (dann wird neu gesucht)
    private const val LOGO_CHECK_VERSION = 3

    // Spiegel der Datenbank (wechseln, wenn einer nicht antwortet)
    private val SERVERS = listOf("de1", "de2", "fi1", "at1").map { "https://$it.api.radio-browser.info" }
    private var server = 0

    /** Genres: Anzeigename, Stichwort in der Datenbank. */
    val GENRES = listOf(
        "Pop" to "pop", "Rock" to "rock", "Nachrichten" to "news", "Schlager" to "schlager", "Charts & Hits" to "hits",
        "80er" to "80s", "90er" to "90s", "Oldies" to "oldies", "Dance & Electro" to "dance", "Hip-Hop" to "hip hop",
        "Jazz" to "jazz", "Klassik" to "classical", "Chillout & Lounge" to "chillout", "Metal" to "metal",
        "Country" to "country", "Kinder" to "kinder", "Sport" to "sport", "Comedy" to "comedy",
    )

    class Station(
        val uuid: String,
        val name: String,
        val url: String,
        val logo: String?,
        val tags: List<String>,
        val country: String?,
        val codec: String?,
        val bitrate: Int,
        val homepage: String? = null,
        /** Logo geprüft (funktioniert bzw. Ersatz gesucht)? */
        val logoChecked: Boolean = false,
    ) {
        /** „Pop · Rock · Deutschland · MP3 128 kbit/s“ */
        val details: String
            get() = (tags.take(3).map { it.replaceFirstChar(Char::uppercase) } + listOfNotNull(country, quality)).joinToString(" · ")

        val quality: String?
            get() = listOfNotNull(codec?.takeIf { it.isNotBlank() && it != "UNKNOWN" }, bitrate.takeIf { it > 0 }?.let { "$it kbit/s" })
                .joinToString(" ").ifBlank { null }

        fun toJson(): JSONObject = JSONObject().put("u", uuid).put("n", name).put("l", logo ?: "").put("t", tags.joinToString(","))
            .put("c", country ?: "").put("k", codec ?: "").put("b", bitrate).put("h", homepage ?: "").put("x", if (logoChecked) LOGO_CHECK_VERSION else 0)

        fun channel(number: Int) = TtM3uChannel(name = name, url = url, logo = logo, group = null, number = number, tvgId = "radio:$uuid")
    }

    // ---------- gemerkte Sender (URL -> Daten) ----------

    private var stored: LinkedHashMap<String, Station>? = null

    @Synchronized
    private fun store(context: Context): LinkedHashMap<String, Station> {
        stored?.let { return it }
        val map = LinkedHashMap<String, Station>()
        runCatching {
            val o = JSONObject(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_STATIONS, null) ?: "{}")
            o.keys().forEach { url ->
                val s = o.getJSONObject(url)
                map[url] = Station(
                    s.optString("u"), cleanName(s.optString("n")), url, s.optString("l").ifBlank { null },
                    s.optString("t").split(',').filter { it.isNotBlank() }, s.optString("c").ifBlank { null },
                    s.optString("k").ifBlank { null }, s.optInt("b"), s.optString("h").ifBlank { null }, s.optInt("x") >= LOGO_CHECK_VERSION,
                )
            }
        }.onFailure { Timber.w(it, "Radio: gemerkte Sender") }
        stored = map
        return map
    }

    @Synchronized
    private fun remember(context: Context, stations: List<Station>) {
        val map = store(context)
        // schon geprüftes Logo (evtl. Ersatz) nicht durch das kaputte aus der Datenbank ersetzen
        stations.forEach { st ->
            val old = map.remove(st.url)
            map[st.url] = if (old?.logoChecked == true) Station(st.uuid, st.name, st.url, old.logo, st.tags, st.country, st.codec, st.bitrate, st.homepage, true) else st
        }
        while (map.size > MAX_STORED) map.remove(map.keys.first())
        val o = JSONObject()
        map.forEach { (url, s) -> o.put(url, s.toJson()) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_STATIONS, o.toString()).apply()
    }

    /** Ist [url] ein Radiosender (gefunden oder gespielt)? */
    @Synchronized
    fun isRadio(context: Context, url: String?): Boolean = url != null && store(context).containsKey(url)

    @Synchronized
    fun station(context: Context, url: String?): Station? = url?.let { store(context)[it] }

    // ---------- Namen und Logos ----------

    private val NAME_JUNK = listOf(
        Regex("""\s*[(\[][^)\]]*(mp3|aac|ogg|kbps|kbit|\d+\s*k\b|high|low|hq|lq|stream)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE),
        Regex("""\s*\|\s*(mp3|aac|ogg|\d+\s*k).*$""", RegexOption.IGNORE_CASE),
        Regex("""\s+-\s+(mp3|aac)\b.*$""", RegexOption.IGNORE_CASE),
    )

    /** „YOU FM (mp3/high)“ -> „YOU FM“, „DLF | MP3 128k“ -> „DLF“. */
    fun cleanName(name: String): String = NAME_JUNK.fold(name) { n, r -> r.replace(n, "") }.trim().ifBlank { name.trim() }

    /** Erste Bytes sehen nach Bild aus (PNG, JPEG, GIF, WebP, ICO) – nicht nach einer Fehlerseite? */
    private fun isImage(b: ByteArray): Boolean = b.size > 64 && (
        (b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte()) || (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) ||
            (b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte()) || (b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte()) ||
            (b[0] == 0.toByte() && b[1] == 0.toByte() && b[2] == 1.toByte() && b[3] == 0.toByte())
        )

    /**
     * Funktionierendes Logo des Senders [url]: Logo aus der Datenbank, sonst App-Symbol bzw. Favicon der Homepage
     * (Googles Symboldienst). Ergebnis wird gemerkt; null = keins gefunden.
     */
    suspend fun workingLogo(context: Context, url: String): String? {
        var st = station(context, url) ?: return null
        if (st.logoChecked) return st.logo
        // früher gemerkt (ohne Homepage): einmal frisch aus der Datenbank holen
        if (st.homepage == null && st.uuid.isNotBlank()) {
            runCatching { byUuid(context, listOf(st.uuid)).firstOrNull() }.getOrNull()?.takeIf { it.url == url }?.let { st = it }
        }
        val station = st
        val found = withContext(Dispatchers.IO) {
            fun works(c: String) = runCatching { isImage(TtM3u.download(c, 2_000_000)) }.getOrDefault(false)
            // 1. Logo aus der Datenbank
            station.logo?.takeIf(::works)
                // 2. Icons, die die Homepage selbst angibt (apple-touch-icon, größtes icon, og:image)
                ?: station.homepage?.let { homepageIcons(it) }?.firstOrNull(::works)
                // 3. Logo eines gleichnamigen Eintrags (z. B. anderes Programm desselben Senders)
                ?: sameNameLogos(station).firstOrNull(::works)
        }
        remember(context.applicationContext, listOf(Station(st.uuid, st.name, st.url, found, st.tags, st.country, st.codec, st.bitrate, st.homepage, true)))
        return found
    }

    private val LINK_TAG = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val META_OG = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)""", RegexOption.IGNORE_CASE)
    private fun attr(tag: String, name: String) = Regex("""$name=["']([^"']+)""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)

    /** Icon-Adressen aus der Homepage: apple-touch-icon zuerst, dann nach Größe, zuletzt og:image. */
    private fun homepageIcons(home: String): List<String> = runCatching {
        val html = String(TtM3u.download(home, 800_000), Charsets.UTF_8)
        val base = java.net.URL(home)
        val icons = LINK_TAG.findAll(html).mapNotNull { m ->
            val tag = m.value
            val rel = attr(tag, "rel")?.lowercase() ?: return@mapNotNull null
            val href = attr(tag, "href") ?: return@mapNotNull null
            if ("icon" !in rel || href.endsWith(".svg")) return@mapNotNull null
            val size = attr(tag, "sizes")?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 16
            (if ("apple" in rel) 1000 + size else size) to java.net.URL(base, href.replace("&amp;", "&")).toString()
        }.sortedByDescending { it.first }.map { it.second }.distinct().take(3).toList()
        icons + listOfNotNull(META_OG.find(html)?.groupValues?.get(1)?.let { java.net.URL(base, it).toString() })
    }.getOrDefault(emptyList())

    /** Logos anderer Einträge mit gleichem (bzw. um ein Wort gekürztem) Namen. */
    private fun sameNameLogos(st: Station): List<String> {
        val names = listOf(st.name, st.name.substringBeforeLast(' ')).filter { it.length >= 4 }.distinct()
        // nur Einträge, deren Name mit dem gesuchten beginnt; keine erzeugten Buchstaben-Bilder (ui-avatars)
        return names.flatMap { n ->
            runCatching { parse(get("/json/stations/search?name=${enc(n)}&hidebroken=true&order=clickcount&reverse=true&limit=20")) }
                .getOrDefault(emptyList()).filter { it.name.startsWith(n, ignoreCase = true) }.mapNotNull { it.logo }
        }.filter { it != st.logo && "ui-avatars" !in it }.distinct().take(6)
    }

    // ---------- Abfragen ----------

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(path: String): String {
        var last: Throwable? = null
        repeat(SERVERS.size) {
            val base = SERVERS[server % SERVERS.size]
            try {
                return String(TtM3u.download(base + path), Charsets.UTF_8)
            } catch (e: Exception) {
                last = e
                server++
            }
        }
        throw last ?: IllegalStateException("Radio-Datenbank nicht erreichbar")
    }

    private fun parse(json: String): List<Station> {
        val array = JSONArray(json)
        val seen = HashSet<String>()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim()
            val name = o.optString("name").trim()
            if (url.isBlank() || name.isBlank() || !seen.add(url)) return@mapNotNull null
            if (o.optInt("lastcheckok", 1) == 0) return@mapNotNull null
            Station(
                uuid = o.optString("stationuuid"),
                name = cleanName(name),
                homepage = o.optString("homepage").trim().takeIf { it.startsWith("http") },
                url = url,
                logo = o.optString("favicon").trim().takeIf { it.startsWith("http") },
                tags = o.optString("tags").split(',').map { it.trim() }.filter { it.isNotBlank() && it.length < 24 }.distinct(),
                country = o.optString("country").trim().ifBlank { null }?.let(::countryName),
                codec = o.optString("codec").trim().uppercase().ifBlank { null },
                bitrate = o.optInt("bitrate"),
            )
        }
    }

    private fun countryName(c: String) = when (c) {
        "Germany" -> "Deutschland"
        "Austria" -> "Österreich"
        "Switzerland" -> "Schweiz"
        "The United States Of America" -> "USA"
        "The United Kingdom Of Great Britain And Northern Ireland" -> "UK"
        "The Netherlands" -> "Niederlande"
        "France" -> "Frankreich"
        "Italy" -> "Italien"
        "Spain" -> "Spanien"
        "Turkey", "Türkiye" -> "Türkei"
        else -> c
    }

    private suspend fun query(context: Context, path: String): List<Station> = withContext(Dispatchers.IO) {
        parse(get(path)).also { remember(context.applicationContext, it) }
    }

    /** Suche nach Name (beliebteste zuerst). */
    suspend fun search(context: Context, text: String): List<Station> =
        query(context, "/json/stations/search?name=${enc(text.trim())}&hidebroken=true&order=clickcount&reverse=true&limit=$LIMIT")

    /** Beliebteste Sender eines Landes. */
    suspend fun top(context: Context, countryCode: String = "DE"): List<Station> =
        query(context, "/json/stations/search?countrycode=$countryCode&hidebroken=true&order=clickcount&reverse=true&limit=$LIMIT")

    /** Sender eines Genres – zuerst aus Deutschland, aufgefüllt mit internationalen. */
    suspend fun genre(context: Context, tag: String): List<Station> {
        val de = query(context, "/json/stations/search?tag=${enc(tag)}&countrycode=DE&hidebroken=true&order=clickcount&reverse=true&limit=80")
        if (de.size >= 40) return de
        val all = query(context, "/json/stations/search?tag=${enc(tag)}&hidebroken=true&order=clickcount&reverse=true&limit=$LIMIT")
        val urls = de.map { it.url }.toHashSet()
        return de + all.filter { it.url !in urls }
    }

    /** Sender nach Kennung (Reihenfolge wie angefragt). */
    suspend fun byUuid(context: Context, uuids: List<String>): List<Station> {
        if (uuids.isEmpty()) return emptyList()
        val found = query(context, "/json/stations/byuuid?uuids=${enc(uuids.joinToString(","))}")
        return uuids.mapNotNull { u -> found.firstOrNull { it.uuid == u } }
    }

    /** Radio-Favoriten in der gespeicherten Reihenfolge. */
    fun favorites(context: Context): List<TtFav> = TtFavorites.favorites(context).filter { it.isM3u && isRadio(context, it.url) }

    /** Aufruf melden (Zähler der Datenbank, bestimmt die Beliebtheit – so wünscht es radio-browser.info). */
    suspend fun click(station: Station) = withContext(Dispatchers.IO) {
        if (station.uuid.isNotBlank()) runCatching { get("/json/url/${station.uuid}") }
    }

    // ---------- Lyrics zum laufenden Titel (lrclib.net, frei, ohne Schlüssel) ----------

    /** Liedtext: Zeilen und – falls getaktet – Startzeit je Zeile (ms ab Titelbeginn); Dauer des Titels. */
    class Lyrics(val lines: List<String>, val times: List<Long>?, val durationMs: Long)

    private val lyricsCache = object : LinkedHashMap<String, Lyrics?>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics?>?) = size > 100
    }
    private val LRC = Regex("""^\[(\d+):(\d+(?:\.\d+)?)]\s*(.*)$""")

    /** Lyrics zu „Interpret - Titel“; null = keine gefunden (oder kein Musiktitel). */
    suspend fun lyrics(nowPlaying: String): Lyrics? {
        val parts = nowPlaying.split(" - ", limit = 2).map { it.trim() }
        if (parts.size != 2 || parts.any { it.isBlank() }) return null
        val key = nowPlaying.trim().lowercase()
        synchronized(lyricsCache) { if (lyricsCache.containsKey(key)) return lyricsCache[key] }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val json = String(TtM3u.download("https://lrclib.net/api/search?artist_name=${enc(parts[0])}&track_name=${enc(parts[1])}"), Charsets.UTF_8)
                val array = JSONArray(json)
                val items = (0 until array.length()).map { array.getJSONObject(it) }.filter { !it.optBoolean("instrumental") }
                val best = items.firstOrNull { it.optString("syncedLyrics").isNotBlank() } ?: items.firstOrNull { it.optString("plainLyrics").isNotBlank() }
                best?.let { o ->
                    val duration = (o.optDouble("duration", 0.0) * 1000).toLong()
                    val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                    if (synced != null) {
                        val rows = synced.lines().mapNotNull { line ->
                            LRC.find(line.trim())?.let { m ->
                                (m.groupValues[1].toLong() * 60_000 + (m.groupValues[2].toDouble() * 1000).toLong()) to m.groupValues[3].trim()
                            }
                        }.filter { it.second.isNotBlank() }
                        if (rows.isNotEmpty()) Lyrics(rows.map { it.second }, rows.map { it.first }, duration) else null
                    } else {
                        val rows = o.optString("plainLyrics").lines().map { it.trim() }.filter { it.isNotBlank() }
                        if (rows.isNotEmpty()) Lyrics(rows, null, duration) else null
                    }
                }
            }.getOrNull()
        }
        synchronized(lyricsCache) { lyricsCache[key] = result }
        return result
    }

    // ---------- Cover zum laufenden Titel ----------

    private val covers = object : LinkedHashMap<String, String?>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>?) = size > 200
    }

    /**
     * Cover zum Titel „Interpret - Titel“ über die iTunes-Suche (frei, ohne Schlüssel); null = keins gefunden bzw.
     * kein Musiktitel (Nachrichten, Werbung, Sendername).
     */
    suspend fun cover(title: String): String? {
        val key = title.trim().lowercase()
        if (key.length < 4 || !key.contains(" - ")) return null
        synchronized(covers) { if (covers.containsKey(key)) return covers[key] }
        val url = withContext(Dispatchers.IO) {
            runCatching {
                val json = String(TtM3u.download("https://itunes.apple.com/search?media=music&entity=song&limit=1&term=${enc(title.trim())}"), Charsets.UTF_8)
                JSONObject(json).optJSONArray("results")?.optJSONObject(0)?.optString("artworkUrl100")
                    ?.takeIf { it.startsWith("http") }?.replace("100x100bb", "600x600bb")
            }.getOrNull()
        }
        synchronized(covers) { covers[key] = url }
        return url
    }
}
