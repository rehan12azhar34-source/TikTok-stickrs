package com.yourname.aistickerclipper.search
import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.yourname.aistickerclipper.converter.BulkStickerWorker
import org.json.JSONArray
import org.json.JSONTokener
class WebStickerGrabberActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val q0 = intent.getStringExtra("QUERY") ?: "funny reaction sticker gif"
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val box = EditText(this).apply { setText(q0); layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
        val go = Button(this).apply { text = "Search" }
        val grab = Button(this).apply { text = "Grab All" }
        bar.addView(box); bar.addView(go); bar.addView(grab)
        webView = WebView(this).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; webViewClient = WebViewClient(); layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f) }
        root.addView(bar); root.addView(webView); setContentView(root)
        fun load(s: String) { val t = s.trim(); webView.loadUrl(if (t.startsWith("http")) t else "https://tenor.com/search/${Uri.encode(t)}-stickers") }
        go.setOnClickListener { load(box.text.toString()) }
        grab.setOnClickListener {
            val js = "(function(){var u=new Set();document.querySelectorAll('img,source,video').forEach(function(e){var s=e.currentSrc||e.src||e.getAttribute('data-src');if(s&&s.startsWith('http')&&(s.match(/\\.(webp|gif|png|jpg|jpeg|mp4)(\\?|\$)/i)||s.includes('tenor')||s.includes('giphy')))u.add(s);});return JSON.stringify(Array.from(u));})();"
            webView.evaluateJavascript(js) { raw ->
                runCatching {
                    val arr = JSONArray(JSONTokener(raw).nextValue().toString())
                    val urls = (0 until arr.length()).map { arr.getString(it) }
                    if (urls.isNotEmpty()) { BulkStickerWorker.enqueueUrls(this, urls); Toast.makeText(this, "Queued ${urls.size} stickers!", Toast.LENGTH_LONG).show() }
                    else Toast.makeText(this, "Scroll down first so stickers load.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        load(q0)
    }
}
