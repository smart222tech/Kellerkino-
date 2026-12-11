package de.kellerkino.tv

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lightweight domain-based blocker for advertising and pop-up domains.
 * A small built-in list works offline; the HaGeZi popup list is refreshed in the background.
 */
internal object AdBlock {
    private const val LIST_URL =
        "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/popupads-onlydomains.txt"

    private val builtIn = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google.com", "googletagmanager.com", "popads.net",
        "popcash.net", "propellerads.com", "exoclick.com", "trafficjunky.com",
        "adsterra.com", "hilltopads.net", "onclickads.net", "onclickalgo.com",
        "adf.ly", "ouo.io", "shorte.st", "juicyads.com", "plugrush.com",
        "adskeeper.co.uk", "taboola.com", "outbrain.com", "mgid.com"
    )

    @Volatile private var hosts: Set<String> = builtIn
    @Volatile private var enabled: Boolean = true
    @Volatile private var allowed: Set<String> = emptySet()

    fun isEnabled(): Boolean = enabled

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        context.getSharedPreferences("kellerkino_tv_browser", Context.MODE_PRIVATE)
            .edit().putBoolean("adblock_enabled", value).apply()
    }

    fun addAllowedDomain(context: Context, domain: String) {
        val prefs = context.getSharedPreferences("kellerkino_tv_browser", Context.MODE_PRIVATE)
        val updated = (allowed + domain.lowercase().trim('.')).toMutableSet()
        allowed = updated
        prefs.edit().putStringSet("adblock_allowed_domains", updated).apply()
    }

    fun initialize(context: Context) {
        val prefs = context.getSharedPreferences("kellerkino_tv_browser", Context.MODE_PRIVATE)
        enabled = prefs.getBoolean("adblock_enabled", true)
        allowed = prefs.getStringSet("adblock_allowed_domains", emptySet())?.toSet() ?: emptySet()
        val cache = File(context.filesDir, "kellerkino-adblock-domains.txt")
        if (cache.isFile) {
            runCatching { hosts = builtIn + parse(cache.readLines()) }
        }
        Thread {
            val connection = runCatching {
                (URL(LIST_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 7000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "KellerkinoTV-AdBlock/1.0")
                }
            }.getOrNull() ?: return@Thread
            try {
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val downloaded = parse(reader.readLines())
                    if (downloaded.size >= 1000) {
                        hosts = builtIn + downloaded
                        runCatching { cache.writeText(downloaded.joinToString("\n")) }
                    }
                }
            } catch (_: Exception) {
                // Keep the cached and built-in lists if the update is unavailable.
            } finally {
                connection.disconnect()
            }
        }.start()
    }

    fun isBlocked(host: String?): Boolean {
        if (!enabled) return false
        var current = host?.lowercase()?.trim('.') ?: return false
        if (allowed.any { current == it || current.endsWith(".$it") }) return false
        if (current.isBlank()) return false
        val snapshot = hosts
        while (true) {
            if (current in snapshot) return true
            val dot = current.indexOf('.')
            if (dot < 0) return false
            current = current.substring(dot + 1)
        }
    }

    private fun parse(lines: List<String>): Set<String> {
        val result = HashSet<String>(lines.size)
        for (raw in lines) {
            var line = raw.trim().lowercase()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue
            line = line.substringBefore('#').trim()
            if (line.startsWith("||")) line = line.removePrefix("||")
            line = line.removeSuffix("^").removePrefix("*.").trim()
            if (line.startsWith("0.0.0.0 ")) line = line.substringAfter(' ').trim()
            if (line.startsWith("127.0.0.1 ")) line = line.substringAfter(' ').trim()
            if (line.contains(' ')) line = line.substringAfterLast(' ').trim()
            if (line.matches(Regex("(?i)[a-z0-9.-]+\\.[a-z]{2,}"))) result.add(line.trim('.'))
        }
        return result
    }
}
