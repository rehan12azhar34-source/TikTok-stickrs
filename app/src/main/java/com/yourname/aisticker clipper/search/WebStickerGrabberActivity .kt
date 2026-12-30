package com.yourname.aistickerclipper.search

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.yourname.aistickerclipper.converter.BulkStickerWorker
import org.json.JSONArray
import org.json.JSONTokener

class WebStickerGrabberActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initialQuery = intent.getStringExtra("QUERY") ?: "funny reaction sticker gif"

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val topBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val searchBox = EditText(this).apply {
            setText(initialQuery)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val goBtn = Button(this).apply { text = "Search" }
        val grabAllBtn = Button(this).apply { text = "Grab All" }

        topBar.addView(searchBox)
        topBar.addView(goBtn)
        topBar.addView(grabAllBtn)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        root.addView(topBar)
        root.addView(webView)
        setContentView(root)

        fun loadSearch(q: String) {
            val encoded = Uri.encode(q)
            webView.loadUrl("https://tenor.com/search/$encoded-stickers")
        }

        goBtn.setOnClickListener { loadSearch(searchBox.text.toString()) }
        grabAllBtn.setOnClickListener { grabAllFromCurrentPage() }

        loadSearch(initialQuery)
    }

    private fun grabAllFromCurrentPage() {
        val js = """
            (function() {
                var urls = new Set();
                document.querySelectorAll('img, source, video').forEach(function(el) {
                    var src = el.currentSrc || el.src || el.getAttribute('data-src');
                    if (src && src.startsWith('http')) {
                        if (src.match(/\.(webp|gif|png|jpg|jpeg|mp4)(\?|$)/i) || src.includes('tenor') || src.includes('giphy')) {
                            urls.add(src);
                        }
                    }
                });
                return JSON.stringify(Array.from(urls));
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            runCatching {
                val parsed = JSONTokener(raw).nextValue().toString()
                val arr = JSONArray(parsed)
                val urls = (0 until arr.length()).map { arr.getString(it) }
                if (urls.isNotEmpty()) {
                    BulkStickerWorker.enqueueUrls(this, urls)
                    Toast.makeText(this, "Queued ${urls.size} stickers for WhatsApp!", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "Scroll down first so stickers load, then tap Grab All.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
