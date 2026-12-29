package rattleoff.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import kotlin.concurrent.thread
import org.json.JSONObject
import rattleoff.GameServer

/** Runs the game server on the TV and shows its TV page full-screen. */
class MainActivity : Activity() {
    private lateinit var screen: FrameLayout
    private lateinit var loading: LoadingScreen
    private lateinit var updater: Updater
    private lateinit var starting: Thread
    private var server: GameServer? = null
    private var page: WebView? = null
    private var newer: Updater.Release? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updater = Updater(this)
        loading = LoadingScreen(this)
        screen = FrameLayout(this).apply { addView(loading) }
        setContentView(screen)
        starting = thread {
            val failure = runCatching { startGame() }.exceptionOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (failure == null) showGame() else showFailure(failure)
            }
        }
        // The page is slow to make and freezes the screen meanwhile, so the loading screen is drawn first.
        screen.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                screen.viewTreeObserver.removeOnPreDrawListener(this)
                screen.post { if (!isDestroyed) openPage() }
                return true
            }
        })
    }

    private fun startGame() {
        val game = GameServer(dataDir = filesDir)
        // Whoever opened it may have left while the quizzes loaded.
        if (isDestroyed) return
        server = game
        game.start()
    }

    private fun openPage(): WebView = page ?: makePage().also {
        page = it
        screen.addView(it, 0)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun makePage() = WebView(this).apply {
        setBackgroundColor(loading.ground)
        // Players can start the round from a phone before touching the TV remote.
        settings.mediaPlaybackRequiresUserGesture = false
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) = showVersion()
        }
        addJavascriptInterface(PageRequests(), "tvApp")
    }

    private fun showGame() {
        val page = openPage()
        page.loadUrl("http://127.0.0.1:${GameServer.DEFAULT_PORT}/tv")
        page.requestFocus()
    }

    private fun showFailure(failure: Throwable) {
        val message = "Rattle Off couldn't start. Close any other app using port ${GameServer.DEFAULT_PORT}, or restart the TV. (${failure.message})"
        openPage().loadData("<body style='background:#11241f;color:#f7f0df;font:24px sans-serif;padding:3em'>$message", "text/html", "utf-8")
        screen.removeView(loading)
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
        page?.evaluateJavascript("window.showVersion?.($versions)", null)
    }

    /** What the TV page can ask of the app. */
    private inner class PageRequests {
        @JavascriptInterface
        fun setLauncher(theme: String) = runOnUiThread {
            Launcher.select(this@MainActivity, theme)
        }

        /** The game is on screen. Its look is kept for the loading screen next time. */
        @JavascriptInterface
        fun showing(theme: String, ground: String, colour: String) = runOnUiThread {
            loading.remember(theme, ground, colour)
            screen.removeView(loading)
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
        val page = page
        if (event.keyCode != KeyEvent.KEYCODE_BACK || page == null) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) {
            page.evaluateJavascript("window.goBack ? window.goBack() : false") { handled -> if (handled != "true") finish() }
        }
        return true
    }

    override fun onDestroy() {
        page?.destroy()
        thread {
            starting.join()
            server?.stop()
        }
        super.onDestroy()
    }
}
