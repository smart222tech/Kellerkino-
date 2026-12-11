package de.kellerkino.tv

import android.app.Activity
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.os.SystemClock
import android.net.Uri

/**
 * Opens directly addressable, non-DRM HTML5 video streams in the native Media3 player.
 * Blob URLs and encrypted/opaque players remain inside the website's WebView.
 */
class VideoBridge(
    private val host: Activity,
    private val webView: WebView
) {
    @Volatile private var lastLaunchMs = 0L

    @JavascriptInterface
    fun play(url: String?, mimeType: String?, title: String?, pageUrl: String?) {
        val raw = url?.trim().orEmpty()
        if (raw.isBlank() || raw.startsWith("blob:", true) || raw.startsWith("data:", true)) return
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return
        if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return
        // The JavaScript bridge is visible to page frames; accept calls only while the
        // top-level browser is on Kellerkino, never on arbitrary user-entered websites.
        val topHost = runCatching { Uri.parse(webView.url.orEmpty()).host?.lowercase() }.getOrNull() ?: return
        if (topHost != "kellerkino.com" && !topHost.endsWith(".kellerkino.com")) return

        val path = uri.path.orEmpty().lowercase()
        val mime = mimeType?.lowercase().orEmpty()
        val supported = path.endsWith(".mp4") || path.endsWith(".m3u8") ||
            path.endsWith(".mpd") || path.endsWith(".webm") || path.endsWith(".m4v") ||
            mime.startsWith("video/") || mime.contains("mpegurl") ||
            mime.contains("dash+xml")
        if (!supported) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunchMs < 1800) return
        lastLaunchMs = now

        val referer = pageUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: webView.url.orEmpty()
        val cookie = runCatching { CookieManager.getInstance().getCookie(raw) }.getOrNull().orEmpty()
        val userAgent = runCatching { webView.settings.userAgentString }.getOrNull().orEmpty()

        host.runOnUiThread {
            host.startActivity(android.content.Intent(host, NativePlayerActivity::class.java).apply {
                putExtra(NativePlayerActivity.EXTRA_URL, raw)
                putExtra(NativePlayerActivity.EXTRA_MIME, mimeType.orEmpty())
                putExtra(NativePlayerActivity.EXTRA_TITLE, title?.take(160).orEmpty())
                putExtra(NativePlayerActivity.EXTRA_REFERER, referer)
                putExtra(NativePlayerActivity.EXTRA_COOKIE, cookie)
                putExtra(NativePlayerActivity.EXTRA_USER_AGENT, userAgent)
            })
        }
    }

    companion object {
        val INSTALL_SCRIPT = """
            (function () {
              if (window.__kellerkinoNativePlayerInstalled) return;
              window.__kellerkinoNativePlayerInstalled = true;
              function attach(video) {
                if (!video || video.__kellerkinoNativeHooked) return;
                video.__kellerkinoNativeHooked = true;
                video.addEventListener('play', function () {
                  try {
                    var src = video.currentSrc || video.src || '';
                    if (!src || /^(blob:|data:)/i.test(src)) return;
                    var type = video.currentType || video.getAttribute('type') || '';
                    var path = new URL(src, location.href).pathname.toLowerCase();
                    var direct = /\.(mp4|m3u8|mpd|webm|m4v)(?:$)/i.test(path) ||
                      /^video\//i.test(type) || /mpegurl|dash\+xml/i.test(type);
                    if (direct && window.KellerkinoPlayer && window.KellerkinoPlayer.play) {
                      window.KellerkinoPlayer.play(src, type, document.title, location.href);
                    } else if (video.requestFullscreen) {
                      var request = video.requestFullscreen();
                      if (request && request.catch) request.catch(function () {});
                    } else if (video.webkitEnterFullscreen) {
                      video.webkitEnterFullscreen();
                    }
                  } catch (_) {}
                }, true);
              }
              function scan(root) {
                if (!root || !root.querySelectorAll) return;
                root.querySelectorAll('video').forEach(attach);
                if (root.tagName === 'VIDEO') attach(root);
              }
              scan(document);
              new MutationObserver(function (records) {
                records.forEach(function (record) {
                  record.addedNodes.forEach(function (node) { scan(node); });
                });
              }).observe(document.documentElement || document, { childList: true, subtree: true });
            })();
        """.trimIndent()
    }
}
