#!/usr/bin/env python3
from pathlib import Path
import shutil
import sys
import re

project = Path(sys.argv[1]).resolve()
main = project / "app/src/main/java/de/kellerkino/tv/MainActivity.kt"
source = Path("patch/AdBlock.kt")
ui_source = Path("patch/TVBrowserUi.kt")
if not main.is_file():
    raise SystemExit(f"MainActivity.kt not found: {main}")
if not source.is_file():
    raise SystemExit("patch/AdBlock.kt not found")

text = main.read_text(encoding="utf-8")
def install_tv_ui():
    if not ui_source.is_file():
        raise SystemExit("patch/TVBrowserUi.kt not found")
    shutil.copy2(ui_source, main.parent / "TVBrowserUi.kt")
    current = main.read_text(encoding="utf-8")
    if "TVBrowserUi.attach(this, webView)" not in current:
        pattern = re.compile(r"(?m)^(\s*)setContentView\([^\n]+\)\s*$")
        matches = list(pattern.finditer(current))
        if len(matches) != 1:
            raise SystemExit(f"Expected one setContentView call for TV UI, found {len(matches)}")
        match = matches[0]
        indent = match.group(1)
        current = current[:match.end()] + "\n" + indent + "TVBrowserUi.attach(this, webView)" + current[match.end():]
    if "TVBrowserUi.recordPage(url)" not in current:
        anchor = "            override fun onReceivedError("
        if current.count(anchor) != 1:
            raise SystemExit("Could not locate WebViewClient onReceivedError for history tracking")
        current = current.replace(anchor,
            "            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {\n" +
            "                TVBrowserUi.recordPage(url)\n" +
            "            }\n\n" + anchor, 1)
    main.write_text(current, encoding="utf-8")

def install_native_player():
    bridge_source = Path("patch/VideoBridge.kt")
    player_source = Path("patch/NativePlayerActivity.kt")
    if not bridge_source.is_file() or not player_source.is_file():
        raise SystemExit("Native video player source files are missing")
    shutil.copy2(bridge_source, main.parent / "VideoBridge.kt")
    shutil.copy2(player_source, main.parent / "NativePlayerActivity.kt")

    current = main.read_text(encoding="utf-8")
    if "TVBrowserUi.onPageFinished(view)" not in current:
        anchor = "            override fun onReceivedError("
        if current.count(anchor) != 1:
            raise SystemExit("Could not locate WebViewClient onReceivedError for video hook")
        current = current.replace(anchor,
            "            override fun onPageFinished(view: WebView, url: String) {\n" +
            "                TVBrowserUi.onPageFinished(view)\n" +
            "            }\n\n" + anchor, 1)
        main.write_text(current, encoding="utf-8")

    gradle_file = project / "app/build.gradle.kts"
    if not gradle_file.is_file():
        raise SystemExit(f"app/build.gradle.kts not found: {gradle_file}")
    gradle_text = gradle_file.read_text(encoding="utf-8")
    if "androidx.media3:media3-exoplayer" not in gradle_text:
        dependency_anchor = re.search(r"(?m)^dependencies\s*\{", gradle_text)
        if not dependency_anchor:
            raise SystemExit("Could not locate dependencies block in app/build.gradle.kts")
        insert_at = dependency_anchor.end()
        gradle_text = (gradle_text[:insert_at] +
            '\n    implementation("androidx.media3:media3-exoplayer:1.5.1")' +
            '\n    implementation("androidx.media3:media3-ui:1.5.1")' +
            gradle_text[insert_at:])
        gradle_file.write_text(gradle_text, encoding="utf-8")

    manifest = project / "app/src/main/AndroidManifest.xml"
    if not manifest.is_file():
        raise SystemExit(f"AndroidManifest.xml not found: {manifest}")
    manifest_text = manifest.read_text(encoding="utf-8")
    if ".NativePlayerActivity" not in manifest_text:
        if manifest_text.count("</application>") != 1:
            raise SystemExit("Could not locate AndroidManifest application closing tag")
        manifest_text = manifest_text.replace("</application>",
            '        <activity android:name=".NativePlayerActivity" android:configChanges="orientation|screenSize|keyboardHidden" android:exported="false" android:screenOrientation="sensorLandscape" />\n    </application>', 1)
        manifest.write_text(manifest_text, encoding="utf-8")

if "KELLERKINO_ADBLOCK_PATCH" in text:
    print("AdBlock patch already applied; installing TV controls")
    shutil.copy2(source, main.parent / "AdBlock.kt")
    install_tv_ui()
    install_native_player()
    raise SystemExit(0)

def replace_once(old, new, label):
    global text
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"Expected exactly one {label} anchor, found {count}")
    text = text.replace(old, new, 1)

replace_once(
    "import android.graphics.Color\n",
    "import android.graphics.Color\nimport android.net.Uri\n",
    "Uri import"
)
replace_once(
    "import android.webkit.WebResourceRequest\n",
    "import android.webkit.WebResourceRequest\nimport android.webkit.WebResourceResponse\n",
    "WebResourceResponse import"
)
replace_once(
    "import android.webkit.WebViewClient\n",
    "import android.webkit.WebViewClient\nimport android.os.Message\nimport java.io.ByteArrayInputStream\n",
    "popup imports"
)

replace_once(
    "            cacheMode = WebSettings.LOAD_DEFAULT\n",
    "            cacheMode = WebSettings.LOAD_DEFAULT\n"
    "            javaScriptCanOpenWindowsAutomatically = false\n"
    "            setSupportMultipleWindows(true)\n",
    "WebSettings popup configuration"
)

old_client = """        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) showErrorPage(view)
            }
        }
"""
new_client = """        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") {
                    val host = uri.host ?: return true
                    return !isFirstParty(host) && AdBlock.isBlocked(host)
                }
                return scheme != "about" && scheme != "data" && scheme != "blob"
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val host = request.url.host ?: return null
                if (!isFirstParty(host) && AdBlock.isBlocked(host)) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) showErrorPage(view)
            }
        }
"""
replace_once(old_client, new_client, "WebViewClient")

replace_once(
    "            override fun onHideCustomView() = hideCustomView()\n        }\n",
    """            override fun onHideCustomView() = hideCustomView()

            override fun onCreateWindow(
                view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message
            ): Boolean = handlePopup(view, isUserGesture, resultMsg)
        }
""",
    "WebChromeClient popup callback"
)

replace_once(
    "        if (savedInstanceState != null) webView.restoreState(savedInstanceState)\n",
    "        AdBlock.initialize(applicationContext)\n\n"
    "        if (savedInstanceState != null) webView.restoreState(savedInstanceState)\n",
    "AdBlock initialization"
)

helper = """    // KELLERKINO_ADBLOCK_PATCH
    private fun isFirstParty(host: String): Boolean {
        val base = Uri.parse(START_URL).host?.lowercase() ?: return false
        val candidate = host.lowercase()
        return candidate == base || candidate.endsWith(".$base") || base.endsWith(".$candidate")
    }

    /** Inspect a requested new window before deciding whether it is a real same-site player page. */
    private fun handlePopup(opener: WebView, userGesture: Boolean, resultMsg: Message): Boolean {
        if (!userGesture) {
            toast("Werbe-Popup blockiert")
            return false
        }

        val probe = WebView(this)
        probe.settings.javaScriptEnabled = true
        probe.settings.domStorageEnabled = true
        var decided = false

        fun decide(target: String?) {
            if (decided || target == null || target == "about:blank") return
            decided = true
            handler.post {
                probe.stopLoading()
                (probe.parent as? ViewGroup)?.removeView(probe)
                probe.destroy()

                val uri = runCatching { Uri.parse(target) }.getOrNull()
                val host = uri?.host
                val validScheme = uri?.scheme == "https" || uri?.scheme == "http"
                if (validScheme && host != null && isFirstParty(host) && !AdBlock.isBlocked(host)) {
                    opener.loadUrl(target)
                } else {
                    toast("Werbe-Popup blockiert")
                }
            }
        }

        probe.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.isForMainFrame) decide(request.url.toString())
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if (url != "about:blank") decide(url)
                if (decided) view.stopLoading()
            }
        }

        val transport = resultMsg.obj as? WebView.WebViewTransport
        if (transport == null) {
            probe.destroy()
            return false
        }
        transport.webView = probe
        resultMsg.sendToTarget()
        handler.postDelayed({ decide(null) }, 3500)
        return true
    }

"""
replace_once(
    "    // ---------------------------------------------------------------- Cursor\n",
    helper + "    // ---------------------------------------------------------------- Cursor\n",
    "popup helper insertion"
)

main.write_text(text, encoding="utf-8")
shutil.copy2(source, main.parent / "AdBlock.kt")
install_tv_ui()
install_native_player()
print("Applied Kellerkino AdBlock, TV controls and native Media3 player")
