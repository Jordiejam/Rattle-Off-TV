package rattleoff.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import kotlin.concurrent.thread
import org.json.JSONObject
import rattleoff.GameServer

/** Runs the game server on the TV and shows its TV page full-screen. */
class MainActivity : Activity() {
    private lateinit var server: GameServer
    private lateinit var page: WebView
    private lateinit var updater: Updater
    private var newer: Updater.Release? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updater = Updater(this)
        page = WebView(this).apply {
            setBackgroundColor(getColor(R.color.ground))
            // Players can start the round from a phone before touching the TV remote.
            settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) = showVersion()
            }
            addJavascriptInterface(PageRequests(), "tvApp")
        }
        setContentView(page)
        server = GameServer(dataDir = filesDir)
        thread {
            val failure = runCatching { server.start() }.exceptionOrNull()
            runOnUiThread { if (failure == null) showGame() else showFailure(failure) }
        }
    }

    private fun showGame() {
        page.loadUrl("http://127.0.0.1:${GameServer.DEFAULT_PORT}/tv")
        page.requestFocus()
    }

    private fun showFailure(failure: Throwable) {
        val message = "Rattle Off couldn't start. Close any other app using port ${GameServer.DEFAULT_PORT}, or restart the TV. (${failure.message})"
        page.loadData("<body style='background:#11241f;color:#f7f0df;font:24px sans-serif;padding:3em'>$message", "text/html", "utf-8")
    }

    /** Also runs after Android's own update screen closes, which makes the button ready to press again. */
    override fun onResume() {
        super.onResume()
        showVersion()
        thread {
            // Being offline is fine: there's just no update to offer.
            val found = runCatching { updater.findNewer() }.getOrNull()
            runOnUiThread {
                newer = found
                showVersion()
            }
        }
    }

    private fun showVersion() {
        if (isDestroyed) return
        val versions = listOf(updater.installed, newer?.version).joinToString { it?.let(JSONObject::quote) ?: "null" }
        page.evaluateJavascript("window.showVersion?.($versions)", null)
    }

    /** What the TV page can ask of the app. */
    private inner class PageRequests {
        @JavascriptInterface
        fun setLauncher(theme: String) = runOnUiThread {
            Launcher.select(this@MainActivity, theme)
        }

        @JavascriptInterface
        fun update() {
            val release = newer ?: return
            thread {
                runCatching { updater.install(release) }.onFailure {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "Couldn't download the update. Check the internet and try again.", Toast.LENGTH_LONG).show()
                        showVersion()
                    }
                }
            }
        }
    }

    /** Back is for the game first, and only leaves the app from the lobby. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) {
            page.evaluateJavascript("window.goBack ? window.goBack() : false") { handled -> if (handled != "true") finish() }
        }
        return true
    }

    override fun onDestroy() {
        page.destroy()
        thread { server.stop() }
        super.onDestroy()
    }
}
