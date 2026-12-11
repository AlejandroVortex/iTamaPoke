package com.itamapoke.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.util.ArrayDeque

/** One process-wide WebView; the game and widget never open competing saves. */
object WidgetEngine {
    private const val URL = "https://appassets.androidplatform.net/assets/web/index.html"
    private val handler = Handler(Looper.getMainLooper())
    private var wrapper: MutableContextWrapper? = null
    private var view: WebView? = null
    private var ready = false
    private var foreground = false
    private var serial = 0L
    private data class Request(val id: Long, val action: String, val finish: () -> Unit)
    private val requests = ArrayDeque<Request>()
    private var active: Request? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun get(context: Context): WebView {
        view?.let { return it }
        val app = context.applicationContext
        val w = MutableContextWrapper(app)
        wrapper = w
        val v = WebView(w)
        view = v
        v.settings.javaScriptEnabled = true
        v.settings.domStorageEnabled = true
        v.settings.mediaPlaybackRequiresUserGesture = false
        v.settings.allowFileAccess = false
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(app)).build()
        v.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(r.url)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean =
                r.isForMainFrame && (r.url.scheme != "https" ||
                    r.url.host != "appassets.androidplatform.net" || !r.url.path.orEmpty().startsWith("/assets/web/"))
            override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                ready = false
            }
        }
        v.addJavascriptInterface(Bridge(app), "AndroidWidget")
        v.loadUrl(URL)
        return v
    }

    fun attach(context: Context): WebView {
        val v = get(context)
        wrapper?.baseContext = context
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        return v
    }

    fun detach(context: Context) {
        wrapper?.baseContext = context.applicationContext
    }

    fun setForeground(value: Boolean) {
        foreground = value
        if (ready) view?.evaluateJavascript("window.setWidgetForeground($value)", null)
    }

    fun enqueue(context: Context, action: String, finish: () -> Unit) {
        val req = Request(++serial, action, finish)
        requests.add(req)
        handler.postDelayed({
            if (active?.id == req.id) {
                active = null
                PetWidgetProvider.message(context, "No responde · abre la app")
                req.finish()
                pump()
            } else if (requests.remove(req)) {
                PetWidgetProvider.message(context, "Abre la app para iniciar")
                req.finish()
            }
        }, 8000)
        try { get(context); pump() } catch (e: Exception) {
            requests.remove(req)
            PetWidgetProvider.message(context, "Abre la app para iniciar")
            req.finish()
        }
    }

    private fun pump() {
        if (!ready || active != null || requests.isEmpty()) return
        val req = requests.remove()
        active = req
        view?.evaluateJavascript("window.runWidgetAction(${req.id},${JSONObject.quote(req.action)})", null)
    }

    private class Bridge(private val app: Context) {
        @JavascriptInterface fun ready() = handler.post {
            WidgetEngine.ready = true
            setForeground(foreground)
            pump()
        }
        @JavascriptInterface fun snapshot(json: String) = handler.post {
            PetWidgetProvider.updateState(app, json)
        }
        @JavascriptInterface fun result(id: Long, json: String) = handler.post {
            val request = active
            if (request?.id != id) return@post
            PetWidgetProvider.updateState(app, json)
            active = null
            request.finish()
            pump()
        }
        @JavascriptInterface fun error(id: Long, error: String) = handler.post {
            val request = active
            if (request?.id != id) return@post
            PetWidgetProvider.message(app, "No disponible · abre la app")
            active = null
            request.finish()
            pump()
        }
    }
}
