package org.jellyfin.mobile.tt.auto

import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Tuner-Tags: eigene M3U-Listen am Handy anlegen, bearbeiten (Name, M3U, EPG), verschieben und löschen.
 * Im Auto stehen sie in der Übersicht unter „TV-Listen (M3U)“ und spielen direkt, ohne Jellyfin-Server.
 */
class TtM3uListsActivity : AppCompatActivity() {
    private lateinit var empty: TextView
    private var lists: List<TtM3uList> = emptyList()
    private lateinit var pluto: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "TV-Listen (M3U)"
        fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

        // je Liste zwei Zeilen: Name und Adresse
        val list = ListView(this).apply {
            adapter = object : ArrayAdapter<TtM3uList>(this@TtM3uListsActivity, android.R.layout.simple_list_item_2, android.R.id.text1) {
                override fun getCount() = lists.size
                override fun getItem(position: Int) = lists[position]
                override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View {
                    val v = super.getView(position, convertView, parent)
                    v.findViewById<TextView>(android.R.id.text1).text = lists[position].name
                    val l = lists[position]
                    v.findViewById<TextView>(android.R.id.text2).text = if (l.epg == null) l.url else "${l.url}\nEPG: ${l.epg}"
                    return v
                }
            }
            setOnItemClickListener { _, _, position, _ -> actions(position) }
        }
        empty = TextView(this).apply {
            text = "Noch keine Liste. Mit „Neue Liste“ einen Namen und die Adresse der M3U-Datei eintragen (EPG-Adresse optional) – im Auto erscheint sie in der Übersicht unter „TV-Listen (M3U)“ und spielt direkt, ohne Jellyfin-Server. Antippen einer Liste: bearbeiten, verschieben oder löschen."
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        val add = Button(this).apply {
            text = "Neue Liste"
            setOnClickListener { edit(null) }
        }
        // Pluto TV: eingebaute Liste (kostenlos, mit Werbung) – Sitzung holt die App selbst
        pluto = Button(this).apply {
            text = "Pluto TV hinzufügen"
            setOnClickListener {
                val entry = TtM3uList(TtPluto.LIST_NAME, TtPluto.LIST_URL)
                TtM3u.save(this@TtM3uListsActivity, lists + entry)
                reload()
                check(entry)
            }
        }
        // eigene Titelleiste: neuere Android-Versionen zeichnen bis unter Status- und Titelleiste (Edge-to-Edge),
        // die Listen lagen sonst versteckt dahinter
        val toolbar = androidx.appcompat.widget.Toolbar(this).apply {
            title = "TV-Listen (M3U)"
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationOnClickListener { finish() }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(
            root.apply {
                addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(pluto, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(16), dp(8), dp(16), 0) })
                addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(16), dp(8), dp(16), dp(16)) })
            },
        )
        reload(list)
    }

    private var listView: ListView? = null

    private fun reload(list: ListView? = listView) {
        listView = list
        lists = TtM3u.lists(this)
        empty.visibility = if (lists.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        pluto.visibility = if (lists.any { TtPluto.isList(it.url) }) android.view.View.GONE else android.view.View.VISIBLE
        (list?.adapter as? ArrayAdapter<*>)?.notifyDataSetChanged()
    }

    /** Antippen einer Liste: bearbeiten, nach oben/unten schieben oder löschen. */
    private fun actions(index: Int) {
        val l = lists.getOrNull(index) ?: return
        val items = buildList<Pair<String, () -> Unit>> {
            add("Bearbeiten" to { edit(index) })
            if (index > 0) add("Nach oben" to { move(index, -1) })
            if (index < lists.size - 1) add("Nach unten" to { move(index, +1) })
            add("Löschen" to { confirmDelete(index) })
        }
        AlertDialog.Builder(this)
            .setTitle(l.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    private fun move(index: Int, delta: Int) {
        val target = index + delta
        if (target !in lists.indices) return
        val updated = lists.toMutableList().apply { add(target, removeAt(index)) }
        TtM3u.save(this, updated)
        reload()
    }

    private fun confirmDelete(index: Int) {
        val l = lists.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle("„${l.name}“ löschen?")
            .setPositiveButton("Löschen") { _, _ ->
                TtM3u.save(this, lists.filterIndexed { i, _ -> i != index })
                reload()
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    /** Liste anlegen ([index] = null) oder bearbeiten: drei Zeilen Name, M3U-Adresse, EPG-Adresse (optional). */
    private fun edit(index: Int?) {
        val old = index?.let { lists[it] }
        fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
        fun label(text: String) = TextView(this).apply {
            this.text = text
            textSize = 13f
            alpha = 0.7f
            setPadding(0, dp(10), 0, 0)
        }
        val name = EditText(this).apply {
            hint = "z. B. Mein IPTV"
            setSingleLine()
            setText(old?.name.orEmpty())
        }
        val url = EditText(this).apply {
            hint = "https://…/liste.m3u"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
            setText(old?.url.orEmpty())
        }
        val epg = EditText(this).apply {
            hint = "leer = die EPG-Adresse aus der Liste"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
            setText(old?.epg.orEmpty())
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(label("Name"))
            addView(name)
            addView(label("M3U-Adresse"))
            addView(url)
            addView(label("EPG-Adresse (XMLTV, optional)"))
            addView(epg)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (old == null) "Neue M3U-Liste" else "„${old.name}“ bearbeiten")
            .setView(form)
            .setPositiveButton(if (old == null) "Hinzufügen" else "Speichern", null)
            .setNegativeButton("Abbrechen", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                fun isWeb(a: String) = a.startsWith("http://", true) || a.startsWith("https://", true)
                // M3U- und EPG-Adresse dürfen auch zusammen (mit Leerzeichen) im M3U-Feld stehen
                val parts = url.text.toString().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                val u = parts.firstOrNull().orEmpty()
                val e = epg.text.toString().trim().ifEmpty { parts.getOrNull(1).orEmpty() }
                val n = name.text.toString().trim().ifEmpty { runCatching { java.net.URI(u).host }.getOrNull().orEmpty() }
                when {
                    !(isWeb(u) || TtFast.list(u) != null) -> url.error = "Adresse muss mit http:// oder https:// beginnen"
                    n.isEmpty() -> name.error = "Bitte einen Namen eingeben"
                    e.isNotEmpty() && !isWeb(e) -> epg.error = "EPG-Adresse muss mit http:// oder https:// beginnen"
                    else -> {
                        val entry = TtM3uList(n, u, e.ifEmpty { null })
                        val updated = lists.toMutableList().apply { if (index == null) add(entry) else set(index, entry) }
                        TtM3u.save(this, updated)
                        reload()
                        dialog.dismiss()
                        check(entry)
                    }
                }
            }
        }
        dialog.show()
        name.requestFocus()
    }

    /** Liste einmal zur Probe laden und melden, wie viele Sender sie hat. */
    private fun check(entry: TtM3uList) {
        lifecycleScope.launch {
            val result = runCatching { TtM3u.load(entry) }
            val text = result.fold(
                onSuccess = {
                    val epg = if (it.epgUrls.isEmpty() && it.epg.isEmpty()) "ohne EPG-Adresse" else "mit EPG"
                    if (it.channels.isEmpty()) "„${entry.name}“ gespeichert – aber keine Sender in der Liste gefunden." else "„${entry.name}“ gespeichert: ${it.channels.size} Sender, $epg."
                },
                onFailure = { "„${entry.name}“ gespeichert – Liste ließ sich gerade nicht laden (${it.message ?: it.javaClass.simpleName})." },
            )
            Toast.makeText(this@TtM3uListsActivity, text, Toast.LENGTH_LONG).show()
        }
    }
}
