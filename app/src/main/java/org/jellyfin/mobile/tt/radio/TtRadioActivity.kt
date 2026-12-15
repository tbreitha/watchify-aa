package org.jellyfin.mobile.tt.radio

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Tab
import androidx.compose.material.TabRow
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.material.darkColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.mobile.tt.auto.TtFavorites
import org.jellyfin.mobile.tt.auto.TtRadio

/**
 * Tuner-Tags: Radio auf Handy und Tablet – Favoriten als Logo-Raster (gedrückt halten: verschieben/entfernen),
 * Suche, beliebte Sender, Genres; oben die laufende Sendung mit Cover, Titel, Lyrics und Tasten.
 */
class TtRadioActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(this).apply { setContent { RadioTheme { RadioScreen() } } })
    }
}

private val Pink = Color(0xFFEC4899)
private val Bg = Color(0xFF0B1220)
private val Card = Color(0xFF1E1B4B)

@Composable
private fun RadioTheme(content: @Composable () -> Unit) =
    MaterialTheme(colors = darkColors(primary = Pink, secondary = Pink, background = Bg, surface = Card), content = content)

/** Weißen Rand um Logos abschneiden (wie im Auto). */
private object TrimWhite : Transformation() {
    override val cacheKey = "tt-trim-white"
    override suspend fun transform(input: android.graphics.Bitmap, size: Size) = TtRadio.trimWhiteMargin(input)
}

@Composable
private fun RadioScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by TtRadioPlayback.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<TtRadio.Station>?>(null) }
    var resultsTitle by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    // Favoriten neu lesen bei jeder Änderung (Stern, Verschieben, Entfernen)
    var favVersion by remember { mutableIntStateOf(0) }
    val favorites = remember(favVersion, s.station) { TtRadio.favorites(context).mapNotNull { TtRadioPlayback.stationOf(context, it) } }
    val keyboard = LocalSoftwareKeyboardController.current

    fun load(title: String, block: suspend () -> List<TtRadio.Station>) {
        resultsTitle = title
        results = null
        loading = true
        scope.launch {
            results = runCatching { block() }.getOrElse {
                Toast.makeText(context, "Radio-Datenbank nicht erreichbar", Toast.LENGTH_LONG).show()
                emptyList()
            }
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding()) {
        NowPlaying(s, onFav = { st -> TtRadioPlayback.toggleFavorite(context, st); favVersion++ })
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            singleLine = true,
            placeholder = { Text("Sender suchen, z. B. hr3, Antenne, SWR3") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                keyboard?.hide()
                if (query.isNotBlank()) {
                    tab = 3
                    load("„${query.trim()}“") { TtRadio.search(context, query) }
                }
            }),
            colors = TextFieldDefaults.outlinedTextFieldColors(textColor = Color.White),
        )
        TabRow(selectedTabIndex = tab, backgroundColor = Bg, contentColor = Pink) {
            listOf("Favoriten", "Beliebt", "Genres", "Suche").forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = {
                    tab = i
                    when (i) {
                        1 -> load("Beliebt in Deutschland") { TtRadio.top(context) }
                        2 -> { results = null; resultsTitle = "" }
                    }
                }, text = { Text(label, maxLines = 1) })
            }
        }
        Box(Modifier.fillMaxSize()) {
            when {
                tab == 0 -> FavoriteGrid(favorites, s.station?.url,
                    onPlay = { TtRadioPlayback.play(context, it) },
                    onChanged = { favVersion++ })
                tab == 2 && results == null && !loading -> GenreList { name, tag ->
                    load(name) { TtRadio.genre(context, tag) }
                }
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Pink)
                else -> StationList(results.orEmpty(), s.station?.url, favVersion,
                    onPlay = { TtRadioPlayback.play(context, it) },
                    onFav = { TtRadioPlayback.toggleFavorite(context, it); favVersion++ })
            }
        }
    }
}

@Composable
private fun NowPlaying(s: TtRadioPlayback.State, onFav: (TtRadio.Station) -> Unit) {
    val context = LocalContext.current
    val st = s.station ?: return
    var fav by remember(st.url, s) { mutableStateOf(TtRadioPlayback.isFavorite(context, st)) }
    val (artist, title) = s.artistTitle
    Column(
        Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1E1B4B), Color(0xFF3B0764)))).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(s.cover ?: s.logo, Modifier.size(104.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(TtRadio.cleanName(st.name), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    s.error ?: title ?: if (s.buffering) "Verbinde …" else if (s.playing) "Live" else "Angehalten",
                    color = Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (artist != null) Text(artist, color = Color(0xFFD1D5DB), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(st.details, color = Color(0xFFA5B4FC), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Lyrics(s)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { TtRadioPlayback.skip(context, -1) }) { Icon(Icons.Filled.SkipPrevious, "Vorheriger Favorit", tint = Color.White) }
            Box(Modifier.size(56.dp).clip(CircleShape).background(Pink).clickable { TtRadioPlayback.toggle(context) }, contentAlignment = Alignment.Center) {
                Icon(if (s.playing || s.buffering) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/Pause", tint = Color.White, modifier = Modifier.size(32.dp))
            }
            IconButton(onClick = { TtRadioPlayback.skip(context, 1) }) { Icon(Icons.Filled.SkipNext, "Nächster Favorit", tint = Color.White) }
            IconButton(onClick = { onFav(st); fav = !fav }) {
                Icon(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, "Favorit", tint = Color(0xFFFACC15))
            }
        }
    }
}

/** Drei Zeilen Lyrics (vorige, aktuelle, nächste) – getaktet bzw. gleichmäßig über die Liedlänge verteilt. */
@Composable
private fun Lyrics(s: TtRadioPlayback.State) {
    val l = s.lyrics ?: return
    val now by produceState(System.currentTimeMillis(), s.titleAt) {
        while (true) {
            value = System.currentTimeMillis()
            delay(500)
        }
    }
    val elapsed = now - s.titleAt
    val n = l.lines.size
    val i = l.times?.let { t -> t.indexOfLast { it <= elapsed } }
        ?: ((elapsed * n) / (l.durationMs.takeIf { it > 30_000 } ?: (n * 4_000L))).toInt().coerceAtMost(n - 1)
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x33000000)).padding(10.dp)) {
        Text(l.lines.getOrNull(i - 1).orEmpty(), color = Color(0x99FFFFFF), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (i < 0) "♪" else l.lines[i], color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        Text(l.lines.getOrNull(i + 1).orEmpty(), color = Color(0x99FFFFFF), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Logo/Cover: quadratisch mit eigenem Hintergrund -> randvoll, sonst auf Weiß eingepasst. */
@Composable
private fun Logo(url: String?, modifier: Modifier) {
    val context = LocalContext.current
    var square by remember(url) { mutableStateOf(true) }
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(if (square) Color(0x22FFFFFF) else Color.White), contentAlignment = Alignment.Center) {
        if (url == null) {
            Icon(Icons.Filled.Radio, null, tint = Color.White, modifier = Modifier.size(40.dp))
        } else {
            AsyncImage(
                model = ImageRequest.Builder(context).data(url).transformations(TrimWhite).build(),
                contentDescription = null,
                contentScale = if (square) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(if (square) 0.dp else 8.dp),
                onSuccess = { r ->
                    val img = r.result.image
                    val ratio = img.width.toFloat() / img.height
                    square = ratio in 0.85f..1.18f
                },
            )
        }
    }
}

/** Logo eines Senders (Ersatzlogo von TuneIn/Homepage, wenn das aus der Datenbank fehlt). */
@Composable
private fun StationLogo(st: TtRadio.Station, modifier: Modifier) {
    val context = LocalContext.current
    val url by produceState(st.logo.takeIf { st.logoChecked }, st.url) { value = TtRadio.workingLogo(context, st.url) ?: st.logo }
    Logo(url, modifier)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoriteGrid(favorites: List<TtRadio.Station>, playing: String?, onPlay: (TtRadio.Station) -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    if (favorites.isEmpty()) {
        Text(
            "Noch keine Favoriten.\nSender über die Suche, „Beliebt“ oder „Genres“ finden und mit dem Stern merken.",
            color = Color(0xFFD1D5DB), modifier = Modifier.padding(24.dp),
        )
        return
    }
    LazyVerticalGrid(columns = GridCells.Adaptive(96.dp), contentPadding = PaddingValues(12.dp), modifier = Modifier.fillMaxSize()) {
        items(favorites, key = { it.url }) { st ->
            var menu by remember { mutableStateOf(false) }
            Column(
                Modifier.padding(6.dp).combinedClickable(onClick = { onPlay(st) }, onLongClick = { menu = true }),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    StationLogo(st, Modifier.fillMaxWidth().aspectRatio(1f).then(if (st.url == playing) Modifier.background(Pink, RoundedCornerShape(16.dp)).padding(3.dp) else Modifier))
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        val favs = TtFavorites.favorites(context)
                        val index = favs.indexOfFirst { it.url == st.url }
                        DropdownMenuItem(onClick = {
                            menu = false
                            moveRadio(context, st.url, -1)
                            onChanged()
                        }) { Text("Nach vorne") }
                        DropdownMenuItem(onClick = {
                            menu = false
                            moveRadio(context, st.url, 1)
                            onChanged()
                        }) { Text("Nach hinten") }
                        DropdownMenuItem(onClick = {
                            menu = false
                            if (index >= 0) TtFavorites.toggle(context, favs[index])
                            onChanged()
                        }) { Text("Aus Favoriten entfernen") }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(TtRadio.cleanName(st.name), color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Radio-Favorit um einen Platz unter den Radio-Favoriten verschieben (TV-Favoriten bleiben unberührt). */
private fun moveRadio(context: android.content.Context, url: String, step: Int) {
    val radio = TtRadio.favorites(context).toMutableList()
    val i = radio.indexOfFirst { it.url == url }
    val j = i + step
    if (i < 0 || j !in radio.indices) return
    radio.add(j, radio.removeAt(i))
    TtFavorites.setRadio(context, radio) { it.isM3u && TtRadio.isRadio(context, it.url) }
}

@Composable
private fun StationList(stations: List<TtRadio.Station>, playing: String?, favVersion: Int, onPlay: (TtRadio.Station) -> Unit, onFav: (TtRadio.Station) -> Unit) {
    val context = LocalContext.current
    if (stations.isEmpty()) {
        Text("Keine Sender gefunden.", color = Color(0xFFD1D5DB), modifier = Modifier.padding(24.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(stations, key = { it.url }) { st ->
            val fav = remember(favVersion, st.url) { TtRadioPlayback.isFavorite(context, st) }
            Row(
                Modifier.fillMaxWidth().clickable { onPlay(st) }
                    .background(if (st.url == playing) Color(0x33EC4899) else Color.Transparent)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Logo(st.logo, Modifier.size(52.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(TtRadio.cleanName(st.name), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(st.details, color = Color(0xFFA5B4FC), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onFav(st) }) {
                    Icon(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, "Favorit", tint = Color(0xFFFACC15))
                }
            }
        }
    }
}

@Composable
private fun GenreList(onGenre: (String, String) -> Unit) {
    LazyVerticalGrid(columns = GridCells.Adaptive(150.dp), contentPadding = PaddingValues(12.dp), modifier = Modifier.fillMaxSize()) {
        items(TtRadio.GENRES) { (name, tag) ->
            Box(
                Modifier.padding(6.dp).height(64.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFEC4899), Color(0xFF6D28D9)))).clickable { onGenre(name, tag) },
                contentAlignment = Alignment.Center,
            ) { Text(name, color = Color.White, fontWeight = FontWeight.Bold) }
        }
    }
}
