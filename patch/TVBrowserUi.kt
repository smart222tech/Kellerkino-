package de.kellerkino.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebStorage
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Remote-friendly TV controls. Only attaches on Android/Google TV and Fire TV;
 * the existing phone layout remains unchanged.
 */
internal object TVBrowserUi {
    private const val PREFS = "kellerkino_tv_browser"
    private const val KEY_HOME = "home_url"
    private const val KEY_FAVORITES = "favorites"
    private const val KEY_HISTORY = "history"
    private const val MAX_HISTORY = 40
    private var activity: Activity? = null
    private var browser: WebView? = null
    private var privateMode = false
    private var fullscreen = false

    fun attach(host: Activity, webView: WebView) {
        val television = (host.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION ||
            host.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        if (!television) return
        activity = host
        browser = webView
        webView.addJavascriptInterface(VideoBridge(host, webView), "KellerkinoPlayer")
        val bar = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(host, 10), dp(host, 6), dp(host, 10), dp(host, 6))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 18, 22, 30))
                cornerRadius = dp(host, 12).toFloat()
                setStroke(dp(host, 1), Color.rgb(75, 88, 108))
            }
        }
        val scroller = HorizontalScrollView(host).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            addView(bar, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        addButton(bar, "‹ Zurück") { browser?.let { if (it.canGoBack()) it.goBack() else toast("Keine vorherige Seite") } }
        addButton(bar, "⌂ Start") { openHome() }
        addButton(bar, "＋ URL") { askForUrl() }
        addButton(bar, "★ Favoriten") { showFavorites() }
        addButton(bar, "◷ Verlauf") { showHistory() }
        addButton(bar, "☰ Menü") { showMenu() }
        host.addContentView(scroller, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ).apply { setMargins(dp(host, 18), 0, dp(host, 18), dp(host, 16)) })
        scroller.isFocusable = false
        bar.isFocusable = false
        bar.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    fun onPageFinished(view: WebView) {
        view.evaluateJavascript(VideoBridge.INSTALL_SCRIPT, null)
    }

    fun recordPage(url: String?) {
        val host = activity ?: return
        if (privateMode || url.isNullOrBlank()) return
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        if (uri.scheme != "http" && uri.scheme != "https") return
        val prefs = host.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = prefs.getString(KEY_HISTORY, "")?.lines()?.filter { it.isNotBlank() }?.toMutableList() ?: mutableListOf()
        items.remove(url)
        items.add(0, url)
        prefs.edit().putString(KEY_HISTORY, items.take(MAX_HISTORY).joinToString("\n")).apply()
    }

    private fun openHome() {
        val host = activity ?: return
        val home = host.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_HOME, "https://kellerkino.com") ?: "https://kellerkino.com"
        browser?.loadUrl(normalize(home))
    }

    private fun askForUrl() {
        val host = activity ?: return
        val input = EditText(host).apply {
            hint = "https://example.com"
            setSingleLine(true)
            setText(browser?.url ?: "")
            selectAll()
        }
        AlertDialog.Builder(host).setTitle("Webseite öffnen").setView(input)
            .setPositiveButton("Öffnen") { _, _ ->
                val url = normalize(input.text.toString())
                if (url.isNotBlank()) browser?.loadUrl(url)
            }.setNegativeButton("Abbrechen", null).show()
    }

    private fun showFavorites() {
        val host = activity ?: return
        val prefs = host.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = prefs.getStringSet(KEY_FAVORITES, emptySet())?.toMutableList()?.sorted() ?: emptyList()
        val choices = (items + "＋ Aktuelle Seite als Favorit speichern").toTypedArray()
        AlertDialog.Builder(host).setTitle("Favoriten").setItems(choices) { _, which ->
            if (which == items.size) {
                val url = browser?.url
                if (!url.isNullOrBlank()) {
                    val updated = items.toMutableSet().apply { add(url) }
                    prefs.edit().putStringSet(KEY_FAVORITES, updated).apply()
                    toast("Favorit gespeichert")
                }
            } else browser?.loadUrl(items[which])
        }.setNegativeButton("Schließen", null).show()
    }

    private fun showHistory() {
        val host = activity ?: return
        val prefs = host.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = prefs.getString(KEY_HISTORY, "")?.lines()?.filter { it.isNotBlank() } ?: emptyList()
        if (items.isEmpty()) {
            toast("Noch kein Verlauf vorhanden")
            return
        }
        AlertDialog.Builder(host).setTitle("Verlauf").setItems(items.toTypedArray()) { _, which ->
            browser?.loadUrl(items[which])
        }.setNeutralButton("Verlauf löschen") { _, _ ->
            prefs.edit().remove(KEY_HISTORY).apply()
            toast("Verlauf gelöscht")
        }.setNegativeButton("Schließen", null).show()
    }

    private fun showMenu() {
        val host = activity ?: return
        val entries = arrayOf(
            "Einstellungen",
            if (privateMode) "Privatmodus ausschalten" else "Privatmodus einschalten",
            if (fullscreen) "Vollbild verlassen" else "Vollbild aktivieren",
            "Zoom vergrößern",
            "Zoom verkleinern",
            "Aktuelle Seite als Startseite festlegen"
        )
        AlertDialog.Builder(host).setTitle("Kellerkino – Menü").setItems(entries) { _, which ->
            when (which) {
                0 -> showSettings()
                1 -> {
                    privateMode = !privateMode
                    if (privateMode) {
                        browser?.clearHistory()
                        browser?.clearCache(true)
                        CookieManager.getInstance().removeAllCookies(null)
                        WebStorage.getInstance().deleteAllData()
                        CookieManager.getInstance().setAcceptCookie(false)
                    } else {
                        CookieManager.getInstance().setAcceptCookie(true)
                    }
                    toast(if (privateMode) "Privatmodus aktiv – Cookies, Website-Daten und Verlauf werden nicht gespeichert" else "Privatmodus aus")
                }
                2 -> toggleFullscreen()
                3 -> browser?.settings?.let { it.textZoom = (it.textZoom + 10).coerceAtMost(180) }
                4 -> browser?.settings?.let { it.textZoom = (it.textZoom - 10).coerceAtLeast(70) }
                5 -> {
                    val url = browser?.url
                    if (!url.isNullOrBlank()) {
                        host.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_HOME, url).apply()
                        toast("Startseite gespeichert")
                    }
                }
            }
        }.setNegativeButton("Schließen", null).show()
    }

    private fun showSettings() {
        val host = activity ?: return
        val options = arrayOf("Werbeschutz aktivieren/deaktivieren", "Werbeschutz-Ausnahme hinzufügen", "Startseite auf Kellerkino zurücksetzen")
        AlertDialog.Builder(host).setTitle("Einstellungen").setItems(options) { _, which ->
            when (which) {
                0 -> {
                    val enabled = !AdBlock.isEnabled()
                    AdBlock.setEnabled(host, enabled)
                    toast(if (enabled) "Werbeschutz aktiviert" else "Werbeschutz deaktiviert")
                    browser?.reload()
                }
                1 -> {
                    val input = EditText(host).apply { hint = "z. B. player.example.com"; setSingleLine(true) }
                    AlertDialog.Builder(host).setTitle("Domain-Ausnahme").setView(input)
                        .setPositiveButton("Speichern") { _, _ ->
                            val domain = input.text.toString().trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/')
                            if (domain.contains('.') && domain.matches(Regex("[a-z0-9.-]+"))) {
                                AdBlock.addAllowedDomain(host, domain)
                                toast("Ausnahme gespeichert: $domain")
                                browser?.reload()
                            } else toast("Bitte eine gültige Domain eingeben")
                        }.setNegativeButton("Abbrechen", null).show()
                }
                2 -> {
                    host.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_HOME, "https://kellerkino.com").apply()
                    toast("Kellerkino ist wieder die Startseite")
                }
            }
        }.setNegativeButton("Schließen", null).show()
    }

    private fun toggleFullscreen() {
        val host = activity ?: return
        fullscreen = !fullscreen
        if (fullscreen) {
            host.window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } else {
            host.window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val host = activity ?: return
        val button = Button(host).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(dp(host, 12), dp(host, 4), dp(host, 12), dp(host, 4))
            background = GradientDrawable().apply {
                setColor(Color.rgb(38, 48, 64))
                cornerRadius = dp(host, 8).toFloat()
                setStroke(dp(host, 1), Color.rgb(100, 120, 148))
            }
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { action() }
            setOnFocusChangeListener { view, focused ->
                view.scaleX = if (focused) 1.06f else 1f
                view.scaleY = if (focused) 1.06f else 1f
                view.alpha = if (focused) 1f else 0.88f
            }
        }
        parent.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(host, 48)).apply {
            marginEnd = dp(host, 7)
        })
    }

    private fun normalize(raw: String): String {
        val value = raw.trim()
        if (value.isBlank()) return ""
        val candidate = if (value.contains("://")) value else "https://$value"
        val uri = runCatching { Uri.parse(candidate) }.getOrNull()
        return if (uri?.host != null && (uri.scheme == "https" || uri.scheme == "http")) candidate else ""
    }

    private fun toast(message: String) {
        val host = activity ?: return
        Toast.makeText(host, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
