package org.jellyfin.mobile.tt.auto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.jellyfin.mobile.R

/**
 * Tuner-Tags: Radio-OSD auf dem Autodisplay – wie ein Autoradio-Display.
 *
 * Links großes Cover des laufenden Titels (iTunes) bzw. Senderlogo, rechts Liste und Uhr, Sendername, Titel und
 * Interpret (ICY), Pegelanzeige mit „LIVE“ und Qualität, darunter Genre und Land. Hintergrund: unscharfes Cover/Logo
 * über einem dunklen Verlauf. Wird schmal (geteilter Bildschirm), schrumpfen Cover und Schrift.
 */
class TtRadioOsd(private val context: Context) {
    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    private fun text(size: Float, color: Int, bold: Boolean = false, lines: Int = 1) = TextView(context).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    val root = FrameLayout(context).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(0x0B, 0x12, 0x20), Color.rgb(0x1E, 0x1B, 0x4B), Color.rgb(0x3B, 0x07, 0x64)))
        visibility = View.GONE
    }

    // unscharfes Cover als Hintergrund (Android 12+)
    private val backdrop = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        alpha = 0.35f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRenderEffect(RenderEffect.createBlurEffect(80f, 80f, Shader.TileMode.CLAMP))
    }
    private val shade = View(context).apply {
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.argb(0x99, 0, 0, 0), Color.argb(0x33, 0, 0, 0)))
    }

    private val art = ImageView(context)
    private val badge = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(Color.argb(0xE6, 0xFF, 0xFF, 0xFF)) }
        clipToOutline = true
        // über dem Cover (das hat Schatten/Elevation und läge sonst darüber)
        elevation = dp(16).toFloat()
    }
    private val artBox = FrameLayout(context).apply {
        background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(Color.argb(0x22, 0xFF, 0xFF, 0xFF)) }
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(22).toFloat())
        }
        clipToOutline = true
        elevation = dp(12).toFloat()
        addView(art, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    private val artFrame = FrameLayout(context).apply {
        clipChildren = false
        addView(artBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(badge, FrameLayout.LayoutParams(dp(56), dp(40), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(8), dp(8)) })
    }

    private val chip = text(13f, Color.WHITE, bold = true).apply {
        setPadding(dp(10), dp(3), dp(10), dp(3))
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(Color.argb(0x99, 0xEC, 0x48, 0x99)) }
    }
    private val fav = text(18f, Color.rgb(0xFA, 0xCC, 0x15), bold = true).apply { text = "★" }
    val clock = text(30f, Color.WHITE, bold = true)
    private val station = text(30f, Color.WHITE, bold = true)
    private val title = text(24f, Color.WHITE, lines = 2)
    private val artist = text(19f, Color.rgb(0xD1, 0xD5, 0xDB))
    private val live = text(12f, Color.WHITE, bold = true).apply {
        text = "LIVE"
        setPadding(dp(7), dp(1), dp(7), dp(1))
        background = GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(Color.rgb(0xDC, 0x26, 0x26)) }
    }
    private val quality = text(14f, Color.rgb(0x9C, 0xA3, 0xAF))
    private val details = text(15f, Color.rgb(0xA5, 0xB4, 0xFC))

    // Lyrics: vorige, aktuelle und nächste Zeile (getaktet bzw. geschätzt)
    private val lyricPrev = text(15f, Color.argb(0x80, 0xFF, 0xFF, 0xFF))
    private val lyricNow = text(19f, Color.WHITE, bold = true, lines = 2)
    private val lyricNext = text(15f, Color.argb(0x80, 0xFF, 0xFF, 0xFF))
    private val lyricBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.argb(0x33, 0x00, 0x00, 0x00)) }
        visibility = View.GONE
    }
    private var lyrics: TtRadio.Lyrics? = null
    private var lyricIndex = -2

    // Pegelanzeige: Balken, die beim Spielen auf und ab gehen
    private val bars = List(BAR_COUNT) { View(context).apply {
        background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(Color.rgb(0xEC, 0x48, 0x99), Color.rgb(0xF9, 0x73, 0x16)))
            .apply { cornerRadius = dp(2).toFloat() }
        pivotY = dp(BAR_DP).toFloat()
        scaleY = 0.25f
    } }

    /** Inhalt (Ränder = freier Bereich von Android Auto). */
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipToPadding = false
        clipChildren = false
    }

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    init {
        root.addView(backdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(shade, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f))
            addView(fav, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(clock)
        }
        val meter = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            bars.forEach { addView(it, LinearLayout.LayoutParams(dp(5), dp(BAR_DP)).apply { marginEnd = dp(3) }) }
        }
        val status = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(meter)
            addView(live, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) })
            addView(quality, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        }
        column.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(station, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        column.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        column.addView(artist, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        column.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        column.addView(details, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        lyricBox.addView(lyricPrev)
        lyricBox.addView(lyricNow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3); bottomMargin = dp(3) })
        lyricBox.addView(lyricNext)
        column.addView(lyricBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        content.addView(artFrame, LinearLayout.LayoutParams(dp(ART_DP), dp(ART_DP)))
        content.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(32) })
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Größe an die Fläche anpassen (geteilter Bildschirm / Vollbild)
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) root.post { fit(r - l, b - t) }
        }
    }

    private var fitted = 0
    private var area = intArrayOf(0, 0, 0, 0)
    private var gap = 0

    /** Freier Bereich (von Android Auto nicht überdeckt) als Ränder. */
    fun setArea(left: Int, top: Int, right: Int, bottom: Int) {
        area = intArrayOf(left, top, right, bottom)
        applyPadding()
    }

    private fun applyPadding() {
        content.setPadding(area[0] + gap, area[1] + gap / 2, area[2] + gap, area[3] + gap / 2)
    }

    private fun fit(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val d = context.resources.displayMetrics.density
        val wDp = w / d
        val hDp = h / d
        val compact = wDp < 620 || hDp < 300
        val key = (if (compact) 1 else 2) + (minOf(hDp.toInt(), 4000) shl 2) + (minOf(wDp.toInt(), 4000) shl 14)
        if (key == fitted) return
        fitted = key
        gap = dp(if (compact) 20 else 44)
        applyPadding()
        // Cover: bis 40 % der Breite, höchstens Höhe minus Rand; Schrift wächst mit
        val art = minOf(hDp - 64, wDp * 0.40f, 420f).coerceAtLeast(96f)
        val scale = (art / ART_DP).coerceIn(0.75f, 1.45f)
        artFrame.layoutParams = (artFrame.layoutParams as LinearLayout.LayoutParams).apply { width = dp(art.toInt()); height = dp(art.toInt()) }
        (column.layoutParams as LinearLayout.LayoutParams).marginStart = dp((if (compact) 18 else 36))
        station.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f * scale)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f * scale)
        artist.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f * scale)
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f * scale)
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * scale)
        quality.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * scale)
        details.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * scale)
        lyricPrev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * scale)
        lyricNow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f * scale)
        lyricNext.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * scale)
        // wenig Höhe: nur die aktuelle Zeile
        val roomy = hDp >= 330
        lyricPrev.visibility = if (roomy) View.VISIBLE else View.GONE
        lyricNext.visibility = if (roomy) View.VISIBLE else View.GONE
        root.requestLayout()
    }

    /** Anzeige füllen. */
    fun show(
        st: TtRadio.Station,
        list: String,
        nowPlaying: String?,
        playing: Boolean,
        favorite: Boolean,
        logo: Bitmap?,
        cover: Bitmap?,
        time: CharSequence,
    ) {
        chip.text = list.removePrefix("${TtRadio.LIST_NAME} · ").let { if (it == list || it.isBlank()) "RADIO" else "RADIO · $it" }
        fav.visibility = if (favorite) View.VISIBLE else View.GONE
        clock.text = time
        station.text = st.name
        // „Interpret - Titel“ -> Titel groß, Interpret darunter
        val (a, t) = nowPlaying?.split(" - ", limit = 2)?.takeIf { it.size == 2 && it[0].isNotBlank() && it[1].isNotBlank() }
            ?.let { it[0].trim() to it[1].trim() } ?: (null to nowPlaying)
        title.text = t ?: if (playing) "Live" else "Verbinde …"
        artist.text = a.orEmpty()
        artist.visibility = if (a == null) View.GONE else View.VISIBLE
        quality.text = st.quality.orEmpty()
        details.text = (st.tags.take(4).map { it.replaceFirstChar(Char::uppercase) } + listOfNotNull(st.country)).joinToString(" · ")
        details.visibility = if (details.text.isNullOrBlank()) View.GONE else View.VISIBLE
        live.alpha = if (playing) 1f else 0.4f
        if (cover != null) {
            art.scaleType = ImageView.ScaleType.CENTER_CROP
            art.setPadding(0, 0, 0, 0)
            art.setImageBitmap(cover)
            badge.setImageBitmap(logo)
            badge.visibility = if (logo != null) View.VISIBLE else View.GONE
            backdrop.setImageBitmap(cover)
        } else {
            // quadratisches Logo mit Hintergrund: randvoll; sonst mit Rand eingepasst
            val square = logo != null && logo.width.toFloat() / logo.height in 0.85f..1.18f && !logo.hasAlpha()
            art.scaleType = if (square) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            val pad = if (square) 0 else dp(18)
            art.setPadding(pad, pad, pad, pad)
            if (logo != null) art.setImageBitmap(logo) else art.setImageResource(R.drawable.ic_tt_radio).also { art.setColorFilter(Color.WHITE) }
            if (logo != null) art.clearColorFilter()
            badge.visibility = View.GONE
            backdrop.setImageBitmap(logo)
        }
    }

    /** Lyrics des laufenden Titels (null = keine). */
    fun setLyrics(l: TtRadio.Lyrics?) {
        if (l === lyrics) return
        lyrics = l
        lyricIndex = -2
        lyricBox.visibility = if (l == null) View.GONE else View.VISIBLE
    }

    /**
     * Zeile zur Zeit [elapsedMs] seit Titelbeginn: getaktete Lyrics nach Zeitstempel, sonst gleichmäßig über die
     * Dauer verteilt (ungefähr).
     */
    fun lyricsTick(elapsedMs: Long) {
        val l = lyrics ?: return
        val n = l.lines.size
        val index = l.times?.let { t -> t.indexOfLast { it <= elapsedMs } }
            ?: ((elapsedMs * n) / (l.durationMs.takeIf { it > 30_000 } ?: (n * 4_000L))).toInt().coerceAtMost(n - 1)
        if (index == lyricIndex) return
        lyricIndex = index
        lyricPrev.text = l.lines.getOrNull(index - 1).orEmpty()
        lyricNow.text = if (index < 0) "♪" else l.lines[index]
        lyricNext.text = l.lines.getOrNull(index + 1).orEmpty()
    }

    // Pegel: nur ca. 8 Bilder pro Sekunde (statt 60) – jedes Bild muss das Handy fürs Autodisplay kodieren und
    // übertragen; flüssige Animation machte den DHU/Funkadapter träge (Klicks kamen verspätet an)
    private val meterHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var meterOn = false
    private val meterTick = object : Runnable {
        override fun run() {
            if (!meterOn) return
            bars.forEach { it.scaleY = 0.2f + kotlin.random.Random.nextFloat() * 0.8f }
            meterHandler.postDelayed(this, METER_MS)
        }
    }

    /** Pegel bewegen (nur sichtbar + spielend). */
    fun animate(on: Boolean) {
        if (on == meterOn) return
        meterOn = on
        meterHandler.removeCallbacks(meterTick)
        if (on) meterHandler.post(meterTick) else bars.forEach { it.scaleY = 0.25f }
    }

    private companion object {
        const val BAR_COUNT = 7
        const val METER_MS = 125L
        const val BAR_DP = 22
        const val ART_DP = 240
    }
}
