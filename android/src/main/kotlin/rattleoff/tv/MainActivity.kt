package rattleoff.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.concurrent.thread
import rattleoff.GameServer

/** Runs the game server on the TV and shows its TV page full-screen. */
class MainActivity : Activity() {
    private lateinit var server: GameServer
    private lateinit var page: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        page = WebView(this).apply {
            setBackgroundColor(getColor(R.color.ground))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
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
