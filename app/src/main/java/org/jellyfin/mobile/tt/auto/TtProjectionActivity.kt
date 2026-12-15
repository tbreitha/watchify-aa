package org.jellyfin.mobile.tt.auto

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.annotation.DrawableRes
import android.view.inputmethod.EditorInfo
import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService
import org.jellyfin.mobile.R
import org.jellyfin.sdk.model.api.BaseItemDto

/**
 * Tuner-Tags: Einstieg „Jellyfin AA Live TV (geteilt)“ über die Projektions-Schnittstelle von Android Auto.
 * Läuft wie eine normale App und kann deshalb im geteilten Bildschirm neben Google Maps stehen
 * (die Vollbild-Variante [TtCarAppService] ist eine Navigations-App und belegt die ganze Fläche).
 */
class TtProjectionService : CarActivityService() {
    override fun getCarActivity(): Class<out CarActivity> = TtProjectionActivity::class.java
}

/** Live-TV-Bild mit eigener Bedienleiste und Senderliste (Bedienung per Touch im Auto). */
class TtProjectionActivity : CarActivity() {
    private lateinit var live: TtLiveController
    private lateinit var gps: TtGpsMotion
    private lateinit var root: FrameLayout
    private lateinit var controls: View
    private lateinit var pauseButton: ImageButton
    private lateinit var mediaPauseButton: ImageButton
    private lateinit var tvButtons: List<View>
    private lateinit var mediaButtons: List<View>
    private lateinit var prevButton: ImageButton
    private lateinit var nextButton: ImageButton
    private lateinit var lockButton: ImageButton
    private lateinit var aspectButton: View
    private lateinit var ytBar: LinearLayout
    private lateinit var searchBar: LinearLayout
    private lateinit var searchText: TtCarEditText
    private val handler = Handler(Looper.getMainLooper())
    private val hideControls = Runnable {
        // Radio: kein Bild, das frei bleiben muss -> Bedienleiste bleibt stehen (sonst Tippen ins Leere)
        if (radioControls()) return@Runnable
        controls.visibility = View.GONE
        if (::ytBar.isInitialized) ytBar.visibility = View.GONE
    }

    // Suche: Mediathek (true) oder YouTube
    private var searchLibrary = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Größe ändert sich im geteilten Bildschirm -> nicht neu erzeugen, Ansicht passt sich an
        setIgnoreConfigChanges(-1)
        runCatching {
            carUiController.statusBarController.hideAppHeader()
            carUiController.menuController.hideMenuButton()
        }
        live = TtLiveController(this, "Android Auto (geteilt)")
        live.onChanged = { updatePause(); updateMode(); updateLock() }
        live.onDriveLockChanged = { on -> if (on) gps.start() else gps.stop() }
        live.renderer.onTap = { toggleControls() }
        live.onSteering = ::steeringKey
        live.browser.onSearch = { openSearch(library = true) }
        setContentView(buildViews(this))
        fullScreen()
        reportWindow()
        val reported = mutableSetOf<String>()
        gps = TtGpsMotion(this) { moving, message ->
            live.setMoving(moving, message)
            // Standort-Probleme einmal je Art ans Server-Protokoll melden (Fehlersuche aus der Ferne)
            if (moving && message != TtLiveController.DRIVING && reported.add(message)) live.reportInfo("Standort: $message")
        }
        live.start()
        // Start mit der Übersicht: Bedienleiste erst, wenn etwas läuft (Tippen ins Bild holt sie)
        if (!live.browser.isOpen) showControls()
    }

    /**
     * Vollbild wie bei Fermata Auto: Android Auto legt im geteilten Bildschirm einen grauen Balken (wie eine
     * Statusleiste) über den oberen Rand der App – mit den Vollbild-Flags blendet es ihn aus.
     */
    @Suppress("DEPRECATION")
    private fun fullScreen() {
        if (!::root.isInitialized) return
        root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LOW_PROFILE or View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    override fun onStart() {
        super.onStart()
        fullScreen()
        if (::live.isInitialized) live.resume()
        // Standort-Freigabe bei jeder Rückkehr neu prüfen (und solange sie fehlt alle paar Sekunden)
        if (::gps.isInitialized) {
            if (live.driveLock) gps.start() else gps.stop()
        }
        updateLock()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::gps.isInitialized) gps.stop()
        if (::live.isInitialized) live.release()
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (searchBar.visibility == View.VISIBLE) {
            closeSearch()
        } else if (live.youtubeActive) {
            if (!live.youtube.back()) live.closeYouTube()
        } else if (live.browser.isOpen) {
            live.browser.back()
        } else {
            super.onBackPressed()
        }
    }

    /** Einmal melden, wo das Fenster liegt und was Android Auto überdeckt (Fehlersuche aus der Ferne). */
    private fun reportWindow() {
        var insets = "keine"
        root.setOnApplyWindowInsetsListener { v, i ->
            @Suppress("DEPRECATION")
            insets = "oben ${i.systemWindowInsetTop}, unten ${i.systemWindowInsetBottom}, links ${i.systemWindowInsetLeft}, rechts ${i.systemWindowInsetRight}"
            v.onApplyWindowInsets(i)
        }
        root.postDelayed({
            val loc = IntArray(2).also(root::getLocationOnScreen)
            val d = resources.displayMetrics
            live.reportInfo("Fenster (geteilt): ${root.width}×${root.height} bei ${loc[0]},${loc[1]} · Dichte ${d.density} · Ränder: $insets")
        }, 2_000)
    }

    // ---------- Drehknopf / Richtungstasten (MMI-Dreh-Drück-Steller, Lenkrad-Steuerkreuz) ----------
    // Android Auto gibt im geteilten Bildschirm Kippen (hoch/runter/links/rechts) und Drücken als Richtungstasten
    // bzw. OK an die App; Drehen wechselt dort zwischen den Bereichen des Bildschirms.

    // Tasten, deren Drücken hier behandelt wurde: das zugehörige Loslassen ebenfalls schlucken
    private val knobDown = HashSet<Int>()

    private fun knobKey(event: android.view.KeyEvent): Boolean {
        val code = event.keyCode
        val dir = when (code) {
            android.view.KeyEvent.KEYCODE_DPAD_UP -> "up"
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> "down"
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> "left"
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> "ok"
            android.view.KeyEvent.KEYCODE_BACK -> "back"
            else -> return false
        }
        if (event.action == android.view.KeyEvent.ACTION_UP) return knobDown.remove(code)
        if (event.action != android.view.KeyEvent.ACTION_DOWN) return false
        if (searchBar.visibility == View.VISIBLE) return false
        val handled = runCatching {
            when {
                dir == "back" -> backKey()
                live.browser.isOpen -> browserKey(dir)
                live.youtubeActive -> webKey(dir)
                else -> videoKey(dir)
            }
        }.getOrDefault(false)
        if (handled) knobDown += code
        return handled
    }

    /**
     * Liste/Übersicht offen. Im geteilten Bildschirm kommen nur hoch/runter/Drücken zuverlässig an (links/rechts
     * wechselt Android Auto zusätzlich in den Nachbarbereich) – deshalb geht hoch/runter der Reihe nach durch
     * Kopfzeile, Kacheln bzw. Zeilen; Drücken öffnet; Zurück-Taste = eine Seite zurück.
     */
    private fun browserKey(dir: String): Boolean {
        val focused = root.findFocus()
        if (!live.browser.contains(focused)) {
            if (dir == "ok") return false
            return live.browser.focusContent()
        }
        val list = focused as? android.widget.ListView
        if (dir == "ok") {
            if (list != null) {
                val pos = list.selectedItemPosition
                if (pos >= 0) list.performItemClick(list.selectedView, pos, list.getItemIdAtPosition(pos))
            } else {
                focused?.performClick()
            }
            root.post { live.browser.focusContent() }
            return true
        }
        val step = when (dir) {
            "down", "right" -> 1
            else -> -1
        }
        if (list != null) {
            val next = list.selectedItemPosition.coerceAtLeast(0) + step
            if (next in 0 until list.count) {
                list.setSelection(next)
                return true
            }
            if (step > 0) return true
        }
        // Reihenfolge wie gelesen: zeilenweise von oben nach unten, links nach rechts
        val all = ArrayList<View>()
        live.browser.focusables(all)
        if (all.isEmpty()) return true
        val loc = IntArray(2)
        val sorted = all.sortedWith(compareBy({ v -> v.getLocationInWindow(loc); loc[1] / 24 }, { v -> v.getLocationInWindow(loc); loc[0] }))
        val i = sorted.indexOf(focused)
        val target = sorted.getOrNull(if (i < 0) 0 else i + step)
        if (target != null) {
            target.requestFocusFromTouch()
            (target as? android.widget.ListView)?.let { lv -> if (lv.count > 0) lv.setSelection(if (step > 0) 0 else lv.count - 1) }
        }
        return true
    }

    /** Zurück-Taste (Drehknopf/Lenkrad): Liste eine Seite zurück bzw. schließen, YouTube eine Seite zurück. */
    private fun backKey(): Boolean {
        if (live.browser.isOpen) {
            if (live.browser.canGoBack) {
                live.browser.back()
                root.post { live.browser.focusContent() }
            } else if (live.stopped) {
                return false
            } else {
                live.browser.close()
            }
            return true
        }
        if (live.youtubeActive) {
            if (!live.youtube.back()) live.closeYouTube()
            return true
        }
        return false
    }

    /**
     * Lenkradtasten bei TV-Sendern: Mitte öffnet die Senderliste (laufender Sender markiert), Rollen blättert darin,
     * nochmal Mitte wählt den markierten Sender. Ohne offene Liste schaltet Rollen wie gewohnt den Sender um.
     */
    // per Lenkrad geöffnete Senderliste schließt nach kurzer Zeit ohne Eingabe (Zurück gibt Android Auto nicht weiter)
    private val closeSteeringList = Runnable { if (live.browser.isOpen && !live.stopped) live.browser.close() }

    private fun steeringKey(key: String): Boolean {
        if (live.youtubeActive || live.mediaActive || live.stopped) return false
        handler.removeCallbacks(closeSteeringList)
        if (!live.browser.isOpen) {
            if (key != "ok") return false
            live.browser.showChannels()
            // Liste kann noch laden: Markierung setzen, sobald Einträge da sind
            fun mark(tries: Int) {
                if (!live.browser.isOpen) return
                live.browser.steerStart()
                if (live.browser.steerIndex == null && tries > 0) handler.postDelayed({ mark(tries - 1) }, 300)
            }
            root.post { mark(20) }
            handler.postDelayed(closeSteeringList, STEERING_LIST_MS)
            return true
        }
        when (key) {
            "ok" -> {
                if (live.browser.steerIndex == null) {
                    live.browser.steerStart()
                    handler.postDelayed(closeSteeringList, STEERING_LIST_MS)
                } else {
                    live.browser.steerSelect()
                    // Gruppe/Unterliste geöffnet: dort weiter mit dem Lenkrad
                    root.postDelayed({ if (live.browser.isOpen && live.browser.steerIndex == null) live.browser.steerStart() }, 400)
                    handler.postDelayed(closeSteeringList, STEERING_LIST_MS)
                }
            }
            "next" -> { live.browser.steerMove(1); handler.postDelayed(closeSteeringList, STEERING_LIST_MS) }
            else -> { live.browser.steerMove(-1); handler.postDelayed(closeSteeringList, STEERING_LIST_MS) }
        }
        return true
    }

    /** YouTube, Prime Video, Disney+: Markierung in der Seite bewegen, Drücken klickt. */
    private fun webKey(dir: String): Boolean {
        showYtBar()
        when (dir) {
            "ok" -> live.youtube.activate()
            "down", "right" -> live.youtube.navigate("next")
            else -> live.youtube.navigate("prev")
        }
        return true
    }

    /** Sender bzw. Film läuft (Liste zu): hoch/runter = Sender ±1 (Film: ±30 s), Drücken = Senderliste (Film: Pause). */
    private fun videoKey(dir: String): Boolean {
        if (live.stopped) {
            if (dir == "left") return false
            live.browser.showHome()
            root.post { live.browser.focusContent() }
            return true
        }
        when (dir) {
            "ok", "right" -> {
                if (live.mediaActive) {
                    live.togglePause()
                    showControls()
                } else {
                    // Senderliste der laufenden Liste (Live TV, TV-Liste, Pluto …), aktueller Sender markiert
                    live.browser.showChannels()
                    root.post { live.browser.focusContent() }
                }
            }
            "up" -> if (live.mediaActive) live.seek(30_000) else live.zap(1)
            "down" -> if (live.mediaActive) live.seek(-30_000) else live.zap(-1)
            else -> return false
        }
        return true
    }

    // ---------- Bedienleiste ----------

    private fun toggleControls() {
        if (controls.visibility == View.VISIBLE) {
            hideControls.run()
            live.renderer.toggleInfo(null, null, null)
        } else {
            showControls()
            live.toggleInfo()
        }
    }

    private fun radioControls(): Boolean = ::live.isInitialized && live.radioActive && !live.browser.isOpen

    private fun showControls() {
        updatePause()
        controls.visibility = View.VISIBLE
        placeControls()
        // Infoleiste wird gerade erst eingeblendet: nach dem Layout nochmal anpassen
        controls.post { placeControls() }
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, CONTROLS_MS)
    }

    /** Bedienleiste unten direkt über der Infoleiste (oben überdeckt Android Auto im geteilten Bildschirm einen Streifen). */
    private fun placeControls() {
        val lp = controls.layoutParams as? FrameLayout.LayoutParams ?: return
        val bottom = live.renderer.infoSpace().takeIf { it > 0 }?.plus(dp(8)) ?: dp(16)
        if (lp.bottomMargin != bottom) {
            lp.bottomMargin = bottom
            controls.requestLayout()
        }
    }

    /** YouTube: Leiste einblenden, nach kurzer Zeit wieder aus (Seite dann ganz frei). */
    private fun showYtBar() {
        ytBar.visibility = View.VISIBLE
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, CONTROLS_MS)
    }

    // Stopp-Knopf hat ein festes Symbol (früher wechselte hier Pause/Wiedergabe)
    private fun updatePause() = Unit

    /** Schloss-Knopf: zu = Fahrt-Sperre an, offen = Bild auch während der Fahrt. */
    private fun updateLock() {
        if (!::lockButton.isInitialized) return
        lockButton.setImageResource(if (live.driveLock) R.drawable.ic_tt_lock else R.drawable.ic_tt_lock_open)
        lockButton.contentDescription = if (live.driveLock) "Fahrt-Sperre an" else "Fahrt-Sperre aus"
    }

    private fun button(@DrawableRes icon: Int, where: String, onClick: () -> Unit) = ImageButton(this).apply {
        tag = where
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(17), dp(17), dp(17), dp(17))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(0xF2, 0x1F, 0x29, 0x37))
            setStroke(dp(2), Color.argb(0xAA, 0xFF, 0xFF, 0xFF))
        }
        contentDescription = where
        setOnClickListener {
            live.safe(where) {
                onClick()
                when {
                    live.youtubeActive -> showYtBar()
                    live.browser.isOpen -> hideControls.run()
                    else -> showControls()
                }
            }
        }
    }

    // ---------- YouTube ----------

    private fun updateMode() {
        if (!::ytBar.isInitialized) return
        val yt = live.youtubeActive
        if (yt) {
            hideControls.run()
            showYtBar()
            live.browser.close()
        } else {
            ytBar.visibility = View.GONE
            if (!live.browser.inLibrary) closeSearch()
        }
        // Bedienleiste: Fernsehen oder Mediathek (Film/Folge/Musik)
        val media = live.mediaActive
        tvButtons.forEach { it.visibility = if (media) View.GONE else View.VISIBLE }
        mediaButtons.forEach { it.visibility = if (media) View.VISIBLE else View.GONE }
        val audio = live.mediaIsAudio
        prevButton.setImageResource(if (audio) R.drawable.ic_tt_prev else R.drawable.ic_tt_rewind)
        nextButton.setImageResource(if (audio) R.drawable.ic_tt_next else R.drawable.ic_tt_forward)
        if (live.browser.isOpen) hideControls.run()
        // Radio: Leiste immer da, Bildformat ohne Sinn; OSD rückt über die Leiste
        val radio = radioControls()
        if (::aspectButton.isInitialized) aspectButton.visibility = if (live.radioActive) View.GONE else View.VISIBLE
        if (radio && controls.visibility != View.VISIBLE) showControls()
        live.renderer.setRadioReserve(if (radio) dp(76 + 16 + 24) else 0)
    }

    /** Suche: Textfeld oben, Eingabe über die Tastatur von Android Auto (nur im Stand). */
    private fun openSearch(library: Boolean = false) {
        searchLibrary = library
        searchText.hint = if (library) live.browser.searchHint else live.youtube.searchHint
        searchBar.visibility = View.VISIBLE
        searchText.setText("")
        // Fokus vorher setzen: die Auto-Tastatur schreibt ins fokussierte Feld
        searchText.isFocusableInTouchMode = true
        searchText.requestFocus()
        runCatching { a().startInput(searchText) }.onFailure { live.renderer.setMessage("Tastatur nicht verfügbar") }
    }

    private fun closeSearch() {
        if (!::searchBar.isInitialized || searchBar.visibility != View.VISIBLE) return
        runCatching { a().stopInput() }
        searchBar.visibility = View.GONE
    }

    private fun submitSearch() {
        val q = searchText.text?.toString().orEmpty().trim()
        closeSearch()
        if (q.isEmpty()) return
        if (searchLibrary) live.browser.search(q) else live.youtube.search(q)
    }

    // ---------- Aufbau ----------

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun text(size: Float, color: Int) = TextView(this).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun buildViews(context: Context): View {
        // bei YouTube: jede Berührung der Seite blendet die Leiste ein (die Berührung geht trotzdem an die Seite)
        root = object : FrameLayout(context) {
            override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
                if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && live.youtubeActive) showYtBar()
                if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) live.browser.knobOff()
                // jede Berührung hält die Bedienleiste offen (Zeit läuft neu)
                if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && ::controls.isInitialized && controls.visibility == View.VISIBLE) {
                    handler.removeCallbacks(hideControls)
                    handler.postDelayed(hideControls, CONTROLS_MS)
                }
                return super.dispatchTouchEvent(ev)
            }

            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
                knobKey(event) || super.dispatchKeyEvent(event)
        }.apply { setBackgroundColor(Color.BLACK) }
        root.addView(live.renderer.attachView(context), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Tippen irgendwo ins Bild: Bedienleiste + Infoleiste
        root.getChildAt(0).setOnClickListener { live.renderer.onTap() }

        // Stopp statt Pause: beendet Stream und Ton und zeigt die Übersicht (Senderliste, Mediathek, YouTube)
        pauseButton = button(R.drawable.ic_tt_stop, "Stopp") { live.stopToHome() }
        mediaPauseButton = button(R.drawable.ic_tt_stop, "Stopp") { live.stopToHome() }
        prevButton = button(R.drawable.ic_tt_rewind, "Zurück") { if (live.mediaIsAudio) live.skipMedia(-1) else live.seek(-TtLiveController.BACK_MS) }
        nextButton = button(R.drawable.ic_tt_forward, "Vor") { if (live.mediaIsAudio) live.skipMedia(1) else live.seek(TtLiveController.FORWARD_MS) }
        tvButtons = listOf(
            button(R.drawable.ic_tt_list, "Senderliste") { live.browser.showChannels() },
            button(R.drawable.ic_tt_down, "Kanal −") { live.zap(-1) },
            button(R.drawable.ic_tt_up, "Kanal +") { live.zap(1) },
            button(R.drawable.ic_tt_history, "Letzter Sender") { live.previous() },
            pauseButton,
        )
        mediaButtons = listOf(
            prevButton,
            mediaPauseButton,
            nextButton,
            button(R.drawable.ic_tt_tv, "Live-TV") { live.backToTv() },
        )
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            // große runde Knöpfe – im Auto gut zu treffen
            val size = dp(76)
            fun add(v: View) = addView(v, LinearLayout.LayoutParams(size, size).apply { setMargins(dp(5), 0, dp(5), 0) })
            tvButtons.forEach(::add)
            mediaButtons.forEach(::add)
            // Mediathek, YouTube usw. über Stopp -> Übersicht; Fahrt-Sperre wird am Handy eingestellt
            aspectButton = button(R.drawable.ic_tt_aspect, "Bildformat") { live.cycleScale() }
            add(aspectButton)
        }
        updateLock()
        mediaButtons.forEach { it.visibility = View.GONE }
        // schmaler geteilter Bildschirm: Leiste lässt sich seitlich schieben
        row.setPadding(dp(8), dp(8), dp(8), dp(8))
        controls = android.widget.HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            // gut sichtbare Leiste statt einzelner, fast durchsichtiger Kreise
            background = GradientDrawable().apply {
                cornerRadius = dp(48).toFloat()
                setColor(Color.argb(0xD9, 0x0B, 0x12, 0x20))
                setStroke(dp(2), Color.rgb(0xFB, 0x92, 0x3C))
            }
            addView(row)
            visibility = View.GONE
        }
        root.addView(controls, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(12), 0, dp(12), dp(16)) })
        // kleiner Abstand oben (der graue Balken von Android Auto ist durch den Vollbild-Modus weg)
        live.browser.setMargins(0, dp(SAFE_TOP_DP), 0, 0)

        // YouTube: Leiste am linken Rand mit großen runden Knöpfen wie bei Live-TV (die Seite selbst wird direkt per Touch bedient)
        ytBar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val size = dp(76)
            fun add(v: View) = addView(v, LinearLayout.LayoutParams(size, size).apply { setMargins(0, dp(5), 0, dp(5)) })
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(48).toFloat()
                setColor(Color.argb(0xD9, 0x0B, 0x12, 0x20))
                setStroke(dp(2), Color.rgb(0xFB, 0x92, 0x3C))
            }
            add(button(R.drawable.ic_tt_tv, "Live-TV") { live.closeYouTube() })
            add(button(R.drawable.ic_tt_search, "Suche") { openSearch(library = false) })
            add(button(R.drawable.ic_tt_back, "Zurück") { if (!live.youtube.back()) live.youtube.home() })
            add(button(R.drawable.ic_tt_pause, "Abspielen/Pause") { live.youtube.togglePlay() })
            add(button(R.drawable.ic_tt_stop, "Stopp") { live.stopToHome() })
            visibility = View.GONE
        }
        root.addView(ytBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(6) })

        searchText = TtCarEditText(context).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(0x9C, 0xA3, 0xAF))
            hint = "YouTube durchsuchen"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            onSubmit = { submitSearch() }
        }
        searchBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(Color.argb(0xF2, 0x0B, 0x12, 0x20)) }
            addView(searchText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(button(R.drawable.ic_tt_search, "Suchen") { submitSearch() }, LinearLayout.LayoutParams(dp(44), dp(44)))
            visibility = View.GONE
        }
        root.addView(searchBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { setMargins(dp(112), dp(SAFE_TOP_DP), dp(16), 0) })
        updateMode()
        return root
    }

    private companion object {
        const val CONTROLS_MS = 10_000L
        const val SAFE_TOP_DP = 8
        private const val STEERING_LIST_MS = 8_000L
    }
}

/** Textfeld, in das die Tastatur von Android Auto schreibt (altes Projektions-SDK). */
class TtCarEditText(context: Context) :
    android.support.car.input.CarRestrictedEditText(context, null),
    com.google.android.gms.car.input.CarEditable {
    var onSubmit: () -> Unit = {}

    override fun setCarEditableListener(listener: com.google.android.gms.car.input.CarEditableListener?) {
        super.setCarEditableListener(
            android.support.car.input.CarEditableListener { a, b, c, d -> listener?.onUpdateSelection(a, b, c, d) },
        )
    }

    override fun onEditorAction(actionCode: Int) {
        when (actionCode) {
            EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_SEND -> onSubmit()
            else -> super.onEditorAction(actionCode)
        }
    }
}
