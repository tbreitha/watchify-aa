package org.jellyfin.mobile.tt.auto

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Tuner-Tags: YouTube im Auto – die normale mobile YouTube-Webseite (m.youtube.com) in einer WebView, angemeldet
 * mit dem Google-Konto aus der App (Anmeldung am Handy, Cookies gelten app-weit; mit Premium ohne Werbung).
 * Kein Herunterladen, kein Nachbau: es ist die offizielle Seite. Bild nur im Stand (Abdeckung macht der Renderer).
 */
class TtYouTube {
    private var webView: WebView? = null
    private var fullscreen: View? = null
    private var container: FrameLayout? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    /** Zuletzt geöffnete Seite (Fläche kann neu erzeugt werden). */
    var lastUrl: String = HOME
        private set

    /** WebView in [parent] erzeugen und die zuletzt offene Seite laden. */
    fun attach(context: Context, parent: FrameLayout) {
        detach()
        container = parent
        val wv = create(context)
        webView = wv
        parent.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applyUserAgent(wv, lastUrl)
        wv.loadUrl(lastUrl)
    }

    /** WebView freigeben (Seite wird gemerkt). */
    fun detach() {
        webView?.let { wv ->
            wv.url?.let { lastUrl = it }
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        exitFullscreen()
        webView = null
        container = null
    }

    /** Gerade ein Streaming-Angebot (Prime Video, Disney+) statt YouTube (gleiche Fläche)? */
    val site: WebSite? get() = siteOf(lastUrl)

    val prime: Boolean get() = site == WebSite.PRIME

    /** Hinweis im Suchfeld passend zur offenen Seite. */
    val searchHint: String get() = "${site?.title ?: "YouTube"} durchsuchen"

    fun search(query: String) {
        if (query.isBlank()) return
        val q = Uri.encode(query.trim())
        load(site?.let { it.search + q } ?: "https://m.youtube.com/results?search_query=$q")
    }

    /** Startseite der gerade offenen Seite (YouTube bzw. Streaming-Angebot). */
    fun home() = load(site?.home ?: HOME)

    fun load(url: String) {
        lastUrl = url
        webView?.let { applyUserAgent(it, url) }
        webView?.loadUrl(url)
    }

    /** Seite zurück; false = es gibt keine vorige Seite. */
    fun back(): Boolean {
        if (fullscreen != null) {
            exitFullscreen()
            return true
        }
        val wv = webView ?: return false
        if (!wv.canGoBack()) return false
        wv.goBack()
        return true
    }

    fun togglePlay() = js("$FIND_VIDEO if(v){ if(v.paused) v.play(); else v.pause(); }")

    fun pause() = setPlaying(false)

    fun play() = setPlaying(true)

    /**
     * Abspielen/Anhalten wie mit der Leertaste einer Tastatur: viele Player (Disney+) steuern ihr Video selbst und
     * halten es sofort wieder an bzw. starten es neu, wenn man es direkt anfasst. Hat die Leertaste nach kurzer Zeit
     * nichts bewirkt (Seite ohne Tastatursteuerung, z. B. YouTube mobil), wird das Video direkt gesteuert.
     */
    private fun setPlaying(play: Boolean) = js(
        "$FIND_VIDEO if(v && v.paused === $play){" +
            "var o={key:' ',code:'Space',keyCode:32,which:32,bubbles:true,composed:true,cancelable:true};" +
            "var t=document.activeElement||document.body;" +
            "t.dispatchEvent(new KeyboardEvent('keydown',o));t.dispatchEvent(new KeyboardEvent('keyup',o));" +
            "setTimeout(function(){ if(v.paused === $play){ if($play) v.play(); else v.pause(); } }, 600);}",
    )

    /**
     * Drehknopf/Richtungstasten in der Webseite: markiert das nächste anklickbare Element in Richtung [dir]
     * ("up", "down", "left", "right"); gibt es dort keins, wird geblättert.
     */
    fun navigate(dir: String) = js("$NAV_JS window.__ttNav.move('$dir');")

    /** Markiertes Element anklicken (ohne Markierung: Video Abspielen/Pause). */
    fun activate() = js("$NAV_JS if(!window.__ttNav.click()){ $FIND_VIDEO if(v){ if(v.paused) v.play(); else v.pause(); } }")

    /** Markierung entfernen. */
    fun clearNav() = js("if(window.__ttNav) window.__ttNav.clear();")

    /** Im laufenden Video springen (Sekunden, + = vor) – Lenkradtasten. */
    fun seekBy(seconds: Int) = js("$FIND_VIDEO if(v && isFinite(v.currentTime)) { v.currentTime = Math.max(0, v.currentTime + ($seconds)); }")

    /** Blättern (Pixel der Fläche, + = nach unten). */
    fun scroll(dy: Int) {
        val wv = webView ?: return
        wv.evaluateJavascript("window.scrollBy({top: ${(dy / wv.resources.displayMetrics.density).toInt()}, behavior: 'smooth'});", null)
    }

    /** Antippen an Flächen-Koordinaten (Vollbild-Variante: Android Auto meldet nur Tipp-Positionen). */
    fun tap(x: Float, y: Float) {
        val target = fullscreen ?: webView ?: return
        val loc = IntArray(2)
        target.getLocationInWindow(loc)
        val lx = x - loc[0]
        val ly = y - loc[1]
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, lx, ly, 0)
        val up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, lx, ly, 0)
        target.dispatchTouchEvent(down)
        target.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun js(code: String) {
        webView?.evaluateJavascript(code, null)
    }

    private fun exitFullscreen() {
        fullscreen?.let { (it.parent as? ViewGroup)?.removeView(it) }
        fullscreen = null
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        webView?.visibility = View.VISIBLE
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(context: Context): WebView = WebView(context).apply {
        setBackgroundColor(Color.BLACK)
        configure(this)
        if (adFilterEnabled(context)) addAdFilter(this)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // nur YouTube/Google im Fenster; Fremdlinks (z. B. Werbung, App-Store) nicht öffnen
                val host = request.url.host.orEmpty()
                if (siteOfHost(host) != null) return false
                return !(host.endsWith("youtube.com") || host.endsWith("google.com") || host.endsWith("youtu.be") ||
                    host.endsWith("gstatic.com") || host.endsWith("googleusercontent.com") || host.endsWith("google.de"))
            }

            override fun onPageFinished(view: WebView, url: String) {
                lastUrl = url
            }
        }
        webChromeClient = object : WebChromeClient() {
            // Vollbild-Knopf im Video: Video über die ganze Fläche
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                val parent = container ?: return callback.onCustomViewHidden()
                exitFullscreen()
                fullscreen = view
                fullscreenCallback = callback
                parent.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                this@apply.visibility = View.INVISIBLE
            }

            override fun onHideCustomView() = exitFullscreen()

            // Streaming-Angebote: Kopierschutz-Modul von Android (Widevine) nur für diese freigeben
            override fun onPermissionRequest(request: PermissionRequest) = grantProtectedMedia(request)
        }
    }

    enum class WebSite(
        val title: String,
        val home: String,
        val search: String,
        val hosts: List<String>,
        val cookieSites: List<String>,
        /** Betriebssystem in der Desktop-Kennung. */
        val platform: String = WINDOWS,
    ) {
        PRIME(
            "Prime Video", "https://www.primevideo.com/", "https://www.primevideo.com/search?phrase=",
            listOf(
                "primevideo.com", "amazon.de", "amazon.com", "amazon.co.uk", "amazonvideo.com", "media-amazon.com",
                "ssl-images-amazon.com", "a2z.com", "aiv-cdn.net", "aiv-delivery.net", "amazon-adsystem.com",
            ),
            listOf("primevideo.com", "amazon.de", "amazon.com"),
        ),
        DISNEY(
            "Disney+", "https://www.disneyplus.com/", "https://www.disneyplus.com/search?q=",
            listOf(
                "disneyplus.com", "disney-plus.net", "bamgrid.com", "dssott.com", "disneystreaming.com", "dssedge.com",
                "go.com", "disney.com", "disneynow.com",
            ),
            listOf("disneyplus.com", "disney.com", "go.com"),
        ),
    }

    companion object {
        /**
         * Sucht das eigentliche Video der Seite (auch in Shadow-DOM, z. B. Disney+): bevorzugt ein laufendes,
         * sonst das größte sichtbare – Vorschau-Clips im Hintergrund (Prime) sind kleiner bzw. stumm. Ergebnis in `v`.
         */
        private const val FIND_VIDEO = "var v=(function(){var all=[];(function walk(r){r.querySelectorAll('video').forEach(function(x){all.push(x)});" +
            "r.querySelectorAll('*').forEach(function(e){if(e.shadowRoot)walk(e.shadowRoot)})})(document);" +
            "var vis=all.filter(function(x){var b=x.getBoundingClientRect();return b.width>0&&b.height>0});" +
            "var run=vis.filter(function(x){return !x.paused&&!x.muted});if(run.length)return run[0];" +
            "vis.sort(function(a,b){var p=a.getBoundingClientRect(),q=b.getBoundingClientRect();return q.width*q.height-p.width*p.height});" +
            "return vis[0]||all[0]||null})();"

        /**
         * Räumliche Navigation für Webseiten (Drehknopf/Richtungstasten): sucht sichtbare anklickbare Elemente
         * (auch in Shadow-DOM, z. B. Disney+) und wählt das nächstgelegene in der gewünschten Richtung.
         */
        private val NAV_JS = """
            if(!window.__ttNav){window.__ttNav=(function(){
              var cur=null, SEL='a[href],button,[role=button],[role=link],[role=tab],[role=menuitem],input,[tabindex]:not([tabindex="-1"])';
              function all(){var out=[];(function walk(r){try{r.querySelectorAll(SEL).forEach(function(e){out.push(e)});
                r.querySelectorAll('*').forEach(function(e){if(e.shadowRoot)walk(e.shadowRoot)})}catch(x){}})(document);
                var W=innerWidth,H=innerHeight;
                return out.filter(function(e){var b=e.getBoundingClientRect();if(b.width<12||b.height<12)return false;
                  if(b.bottom<0||b.top>H||b.right<0||b.left>W)return false;var s=getComputedStyle(e);
                  return s.visibility!=='hidden'&&s.display!=='none'&&s.opacity!=='0'&&!e.disabled;});}
              function mark(e){clear();cur=e;if(!e)return;e.__ttOld=[e.style.outline,e.style.outlineOffset];
                e.style.outline='4px solid #F97316';e.style.outlineOffset='-4px';
                try{e.scrollIntoView({block:'nearest',inline:'nearest'})}catch(x){}}
              function clear(){if(cur&&cur.__ttOld){cur.style.outline=cur.__ttOld[0];cur.style.outlineOffset=cur.__ttOld[1];}cur=null;}
              function center(b){return {x:b.left+b.width/2,y:b.top+b.height/2};}
              function pick(dir){var c=all();if(!c.length)return null;
                if(!cur||!cur.isConnected||c.indexOf(cur)<0){
                  c.sort(function(a,b){var p=a.getBoundingClientRect(),q=b.getBoundingClientRect();return (p.top-q.top)||(p.left-q.left)});
                  if(dir==='up'){return c[c.length-1];} return c[0];}
                var o=center(cur.getBoundingClientRect()),best=null,bd=1e9;
                c.forEach(function(e){if(e===cur||cur.contains(e)||e.contains(cur))return;var p=center(e.getBoundingClientRect());
                  var dx=p.x-o.x,dy=p.y-o.y,main,side;
                  if(dir==='down'){main=dy;side=Math.abs(dx)}else if(dir==='up'){main=-dy;side=Math.abs(dx)}
                  else if(dir==='right'){main=dx;side=Math.abs(dy)}else{main=-dx;side=Math.abs(dy)}
                  if(main<=4)return;var d=main+side*2.5;if(d<bd){bd=d;best=e}});
                return best;}
              function order(){return all().sort(function(a,b){var p=a.getBoundingClientRect(),q=b.getBoundingClientRect();
                var r=Math.round(p.top/24)-Math.round(q.top/24);return r||(p.left-q.left)});}
              function step(n){var c=order();if(!c.length)return null;var i=cur&&cur.isConnected?c.indexOf(cur):-1;
                if(i<0)return n>0?c[0]:c[c.length-1];return c[i+n]||null;}
              return {
                move:function(dir){if(dir==='next'||dir==='prev'){var n=dir==='next'?1:-1;var s=step(n);if(s){mark(s);return true;}
                    window.scrollBy({top:n*innerHeight*0.6,behavior:'smooth'});setTimeout(function(){var f=step(n);if(f)mark(f)},450);return false;}
                  var e=pick(dir);if(e){mark(e);return true;}
                  if(dir==='down'||dir==='up'){window.scrollBy({top:(dir==='down'?1:-1)*innerHeight*0.6,behavior:'smooth'});
                    setTimeout(function(){var f=pick(dir);if(f)mark(f)},450);}
                  return false;},
                click:function(){if(!cur||!cur.isConnected)return false;var e=cur;try{e.focus()}catch(x){}e.click();return true;},
                clear:clear};})();}
        """.trimIndent().replace("\n", " ")

        const val HOME = "https://m.youtube.com"
        const val LOGIN = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F"

        /**
         * Streaming-Angebote über ihren offiziellen Web-Player, angemeldet mit dem eigenen Abo (Anmeldung am Handy).
         * Entschlüsselung macht Android selbst (Widevine) – nichts wird umgangen; Bild wie YouTube nur im Stand.
         * Netflix geht so nicht: der Lizenzserver lehnt das Kopierschutz-Modul von Android im Browser ab (M7111-1957-205064).
         */
        const val PRIME_HOME = "https://www.primevideo.com/"

        fun siteOfHost(host: String): WebSite? =
            WebSite.entries.firstOrNull { site -> site.hosts.any { host == it || host.endsWith(".$it") } }

        fun siteOf(url: String?): WebSite? = siteOfHost(url?.let { Uri.parse(it).host }.orEmpty())

        fun isPrime(url: String?): Boolean = siteOf(url) == WebSite.PRIME

        /** Anmeldung bei einem Angebot entfernen (nur dessen Cookies, YouTube und die anderen bleiben angemeldet). */
        fun removeCookies(site: WebSite, done: () -> Unit = {}) {
            val cm = CookieManager.getInstance()
            for (domain in site.cookieSites) {
                for (url in listOf("https://www.$domain", "https://$domain")) {
                    cm.getCookie(url)?.split(";")?.map { it.substringBefore("=").trim() }?.filter { it.isNotEmpty() }?.forEach { name ->
                        cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                        cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.$domain")
                    }
                }
            }
            cm.flush()
            done()
        }

        /** Widevine-Freigabe nur für die Streaming-Angebote, alles andere ablehnen. */
        fun grantProtectedMedia(request: PermissionRequest) {
            val wanted = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
            if (wanted.isNotEmpty() && siteOfHost(request.origin.host.orEmpty()) != null) request.grant(wanted.toTypedArray())
            else request.deny()
        }

        /** Die Angebote leiten Handy-Browser auf ihre App um – dort als Desktop-Chrome melden. */
        fun applyUserAgent(wv: WebView, url: String) {
            val default = WebSettings.getDefaultUserAgent(wv.context)
            val site = siteOf(url)
            wv.settings.userAgentString = if (site != null) desktopUserAgent(default, site.platform) else chromeUserAgent(default)
        }

        const val WINDOWS = "Windows NT 10.0; Win64; x64"
        const val LINUX = "X11; Linux x86_64"

        fun desktopUserAgent(default: String, platform: String = WINDOWS): String {
            val chrome = Regex("Chrome/([\\d.]+)").find(default)?.groupValues?.get(1) ?: "131.0.0.0"
            return "Mozilla/5.0 ($platform) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
        }

        /** Gemeinsame Einstellungen (auch für die Anmeldung am Handy). */
        @SuppressLint("SetJavaScriptEnabled")
        fun configure(wv: WebView) {
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                // wie Chrome melden: Google lässt die Anmeldung in eingebetteten Browsern („wv“) sonst nicht zu
                userAgentString = chromeUserAgent(WebSettings.getDefaultUserAgent(wv.context))
            }
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(wv, true)
            }
        }

        /** Schalter „YouTube: Werbung ausblenden (experimentell)“ (App-Einstellungen, Standard aus). */
        const val PREF_AD_FILTER = "pref_tt_youtube_ad_filter"

        fun adFilterEnabled(context: Context): Boolean =
            context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE).getBoolean(PREF_AD_FILTER, false)

        /**
         * Werbefilter nur für YouTube (Prime Video/Disney+ nicht): läuft VOR den Skripten der Seite.
         * Entfernt die Werbe-Angaben aus den Player-Daten (ytInitialPlayerResponse und Antworten von
         * /youtubei/v1/player|next) und blendet Werbeflächen per CSS aus. Es werden keine Anfragen gesperrt
         * und keine Clips übersprungen. Greift beim nächsten Erzeugen der WebView.
         */
        private fun addAdFilter(wv: WebView) {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(wv, AD_FILTER_JS, setOf("https://m.youtube.com", "https://www.youtube.com", "https://youtube.com"))
            }
        }

        private val AD_FILTER_JS = """
            (() => {
              if (window.__ttAdFilter) return;
              window.__ttAdFilter = true;
              const KEYS = ['adPlacements', 'playerAds', 'adSlots', 'adBreakHeartbeatParams'];
              const prune = (o) => {
                try {
                  if (o && typeof o === 'object') {
                    for (const k of KEYS) if (k in o) delete o[k];
                    if (o.playerResponse && typeof o.playerResponse === 'object') prune(o.playerResponse);
                  }
                } catch (e) {}
                return o;
              };
              // 1) Player-Daten beim Seitenaufruf
              try {
                let ipr;
                Object.defineProperty(window, 'ytInitialPlayerResponse', {
                  configurable: true,
                  get: () => ipr,
                  set: (v) => { ipr = prune(v); },
                });
              } catch (e) {}
              // 2) Player-Daten beim Wechsel innerhalb der Seite (fetch auf /youtubei/v1/player bzw. /next)
              const PLAYER = /\/youtubei\/v1\/(player|next)(\?|$)/;
              const origFetch = window.fetch;
              if (origFetch) {
                window.fetch = async function (...args) {
                  const res = await origFetch.apply(this, args);
                  try {
                    const req = args[0];
                    const url = String((req && req.url) || req || '');
                    if (!PLAYER.test(url) || !res.ok) return res;
                    const data = prune(await res.clone().json());
                    const headers = new Headers(res.headers);
                    headers.delete('content-length');
                    headers.delete('content-encoding');
                    return new Response(JSON.stringify(data), { status: res.status, statusText: res.statusText, headers });
                  } catch (e) {
                    return res;
                  }
                };
              }
              // 3) Werbeflächen ausblenden
              const css = [
                'ytm-promoted-sparkles-web-renderer', 'ytm-promoted-video-renderer', 'ytm-companion-slot',
                'ytm-ad-slot-renderer', 'ad-slot-renderer', 'ytm-statement-banner-renderer',
                'ytm-rich-item-renderer:has(ytm-ad-slot-renderer)', 'ytm-item-section-renderer:has(ytm-ad-slot-renderer)',
                '.ytp-ad-overlay-container', '.ytp-ad-module', '#player-ads',
              ].join(',') + '{display:none!important}';
              const addStyle = () => {
                const s = document.createElement('style');
                s.id = 'tt-ad-filter';
                s.textContent = css;
                (document.head || document.documentElement).appendChild(s);
              };
              if (document.documentElement) addStyle();
              else document.addEventListener('DOMContentLoaded', addStyle, { once: true });
            })();
        """.trimIndent()

        fun chromeUserAgent(default: String): String =
            default.replace("; wv)", ")").replace(Regex(" Version/\\d+(\\.\\d+)*"), "")
    }
}
