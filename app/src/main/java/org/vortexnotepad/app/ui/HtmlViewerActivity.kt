package org.vortexnotepad.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import org.vortexnotepad.app.R
import org.vortexnotepad.theme.VortexTheme

/** Shows plugin output (Markdown preview, JSON tree) in a script-free WebView. */
class HtmlViewerActivity : AppCompatActivity() {

    companion object {
        // HTML can exceed the Binder transaction limit, so it is handed over in memory.
        private var pendingTitle: String = ""
        private var pendingHtml: String? = null

        fun show(context: Context, title: String, html: String) {
            pendingTitle = title
            pendingHtml = html
            context.startActivity(Intent(context, HtmlViewerActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        VortexTheme.applyBeforeCreate(this)
        super.onCreate(savedInstanceState)
        val html = pendingHtml ?: run { finish(); return }
        setContentView(R.layout.activity_html_viewer)
        applyVortexInsets(findViewById(R.id.root), findViewById(R.id.top_bar))
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = pendingTitle
            setNavigationOnClickListener { finish() }
        }
        findViewById<WebView>(R.id.web).apply {
            settings.javaScriptEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    if (url.scheme == "http" || url.scheme == "https" || url.scheme == "mailto") {
                        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString()))) } catch (_: ActivityNotFoundException) {}
                    }
                    return true
                }
            }
            loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }
    }
}
