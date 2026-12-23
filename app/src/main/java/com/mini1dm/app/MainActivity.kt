package com.mini1dm.app

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var urlInput: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var badgeText: TextView

    private val capturedLinks = LinkedHashSet<String>()
    private var snifferEnabled = true
    private val mainHandler = Handler(Looper.getMainLooper())

    private val mediaExtensions = listOf(
        ".mp4", ".m3u8", ".mpd", ".webm", ".mkv", ".mov", ".avi", ".flv", ".ts",
        ".mp3", ".m4a", ".aac", ".ogg", ".wav"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }

        // Üst Çubuk (1DM stili)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(Color.parseColor("#FFFFFF"))
            elevation = dp(2).toFloat()
        }

        // [1] Sekme Kutusu
        val tabBox = TextView(this).apply {
            text = "1"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#444444"))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(dp(1.5f), Color.parseColor("#666666"))
                cornerRadius = dp(4).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply {
                marginEnd = dp(8)
            }
            setOnClickListener {
                loadHomePage()
            }
        }

        // Yuvarlak Arama / URL Çubuğu
        val searchContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F1F3F4"))
                cornerRadius = dp(22).toFloat()
            }
            setPadding(dp(14), dp(2), dp(8), dp(2))
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
        }

        urlInput = EditText(this).apply {
            hint = "Arama"
            textSize = 15f
            setTextColor(Color.parseColor("#202124"))
            setHintTextColor(Color.parseColor("#5F6368"))
            background = null
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER)
                ) {
                    loadInputUrlOrSearch()
                    true
                } else false
            }
        }

        val btnRefresh = TextView(this).apply {
            text = "↻"
            textSize = 20f
            setTextColor(Color.parseColor("#444444"))
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(6), dp(2))
            setOnClickListener {
                if (webView.url.isNullOrEmpty() || webView.url?.startsWith("data:") == true) {
                    loadHomePage()
                } else {
                    webView.reload()
                }
            }
        }

        searchContainer.addView(urlInput)
        searchContainer.addView(btnRefresh)

        // Yakalanan Linkler İkonu + Kırmızı Sayı Rozeti
        val snifferBtnContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                marginStart = dp(4)
            }
            setOnClickListener { showCapturedLinksDialog() }
        }

        val snifferIcon = TextView(this).apply {
            text = "⬇"
            textSize = 19f
            setTextColor(Color.parseColor("#333333"))
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        badgeText = TextView(this).apply {
            text = "0"
            textSize = 10f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#D32F2F"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(18), dp(18)).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(2)
                marginEnd = dp(2)
            }
        }

        snifferBtnContainer.addView(snifferIcon)
        snifferBtnContainer.addView(badgeText)

        // 3 Nokta Menü Butonu
        val btnMenu = TextView(this).apply {
            text = "⋮"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#333333"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(40))
            setOnClickListener { showMainMenu(it) }
        }

        topBar.addView(tabBox)
        topBar.addView(searchContainer)
        topBar.addView(snifferBtnContainer)
        topBar.addView(btnMenu)

        // İlerleme çubuğu
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2))
        }

        // WebView
        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (url != null && !url.startsWith("data:")) {
                        urlInput.setText(url)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    progressBar.progress = 0
                    if (url != null && !url.startsWith("data:")) {
                        urlInput.setText(url)
                        injectVideoDomScanner(view)
                    }
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString()
                    if (snifferEnabled && reqUrl != null && isMediaUrl(reqUrl)) {
                        addCapturedLink(reqUrl)
                    }
                    return super.shouldInterceptRequest(view, request)
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar.progress = if (newProgress == 100) 0 else newProgress
                }
            }

            // İndirme tetiklendiğinde de linki yakalayıcıya ekle (indirmeyi zorlamaz)
            setDownloadListener { url, _, _, _, _ ->
                if (snifferEnabled && url.isNotEmpty()) {
                    addCapturedLink(url)
                    mainHandler.post {
                        Toast.makeText(this@MainActivity, "Link yakalandı! Sağ üstteki oka dokun.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        root.addView(topBar)
        root.addView(progressBar)
        root.addView(webView)
        setContentView(root)

        loadHomePage()
    }

    private fun loadHomePage() {
        urlInput.setText("")
        val homeHtml = """
            <!DOCTYPE html>
            <html lang="tr">
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <style>
                body { font-family: sans-serif; margin: 0; padding: 48px 20px; background: #ffffff; text-align: center; }
                .logo { font-size: 46px; font-weight: 700; letter-spacing: -1px; margin: 40px 0 28px; }
                .g1 { color: #4285F4; } .g2 { color: #EA4335; } .g3 { color: #FBBC05; } .g4 { color: #34A853; }
                form { display: flex; max-width: 420px; margin: 0 auto 36px; box-shadow: 0 2px 8px rgba(0,0,0,0.12); border-radius: 28px; padding: 6px 6px 6px 18px; border: 1px solid #e0e0e0; }
                input { flex: 1; border: none; outline: none; font-size: 16px; }
                button { background: #6b4e16; color: #fff; border: none; border-radius: 22px; padding: 10px 18px; font-size: 16px; }
                .hint { color: #666; font-size: 13px; margin-top: 24px; }
              </style>
            </head>
            <body>
              <div class="logo">
                <span class="g1">G</span><span class="g2">o</span><span class="g3">o</span><span class="g1">g</span><span class="g4">l</span><span class="g2">e</span>
              </div>
              <form action="https://www.google.com/search" method="GET">
                <input type="text" name="q" placeholder="Keywords" />
                <button type="submit">→</button>
              </form>
              <div class="hint">Mini 1DM • Video linkleri gezinirken otomatik yakalanır</div>
            </body>
            </html>
        """.trimIndent()
        webView.loadDataWithBaseURL("https://www.google.com", homeHtml, "text/html", "UTF-8", null)
    }

    private fun loadInputUrlOrSearch() {
        val raw = urlInput.text.toString().trim()
        if (raw.isEmpty()) return
        val target = when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.contains(".") && !raw.contains(" ") -> "https://$raw"
            else -> "https://www.google.com/search?q=${Uri.encode(raw)}"
        }
        webView.loadUrl(target)
    }

    private fun isMediaUrl(url: String): Boolean {
        val clean = url.lowercase().substringBefore("?").substringBefore("#")
        if (clean.endsWith(".js") || clean.endsWith(".css") || clean.endsWith(".png") ||
            clean.endsWith(".jpg") || clean.endsWith(".jpeg") || clean.endsWith(".webp") ||
            clean.endsWith(".svg") || clean.endsWith(".woff2")
        ) {
            return false
        }
        return mediaExtensions.any { clean.endsWith(it) } ||
                url.lowercase().contains("video-preview") ||
                url.lowercase().contains(".m3u8") ||
                url.lowercase().contains(".mp4")
    }

    private fun injectVideoDomScanner(view: WebView?) {
        if (!snifferEnabled || view == null) return
        val js = """
            (function() {
              try {
                var urls = [];
                document.querySelectorAll('video, video source, audio, audio source').forEach(function(el) {
                  if (el.src && el.src.startsWith('http')) urls.push(el.src);
                });
                return urls.join('|');
              } catch(e) { return ''; }
            })();
        """.trimIndent()
        view.evaluateJavascript(js) { result ->
            val cleaned = result?.trim()?.removeSurrounding("\"") ?: ""
            if (cleaned.isNotEmpty() && cleaned != "null") {
                cleaned.split("|").forEach { link ->
                    if (link.startsWith("http")) addCapturedLink(link)
                }
            }
        }
    }

    private fun addCapturedLink(url: String) {
        mainHandler.post {
            if (capturedLinks.add(url)) {
                updateBadge()
            }
        }
    }

    private fun updateBadge() {
        val count = capturedLinks.size
        if (count > 0) {
            badgeText.text = if (count > 99) "99+" else count.toString()
            badgeText.visibility = View.VISIBLE
        } else {
            badgeText.visibility = View.GONE
        }
    }

    private fun showMainMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, "← Geri")
        popup.menu.add(0, 2, 1, "→ İleri")
        popup.menu.add(0, 3, 2, "Ana Sayfa")
        popup.menu.add(0, 4, 3, "Yenile")
        val sniffLabel = if (snifferEnabled) "✓ Ses/Video Yakala (Açık)" else "Ses/Video Yakala (Kapalı)"
        popup.menu.add(0, 5, 4, sniffLabel)
        popup.menu.add(0, 6, 5, "Yakalayıcı (${capturedLinks.size})")

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> if (webView.canGoBack()) webView.goBack()
                2 -> if (webView.canGoForward()) webView.goForward()
                3 -> loadHomePage()
                4 -> webView.reload()
                5 -> {
                    snifferEnabled = !snifferEnabled
                    Toast.makeText(
                        this,
                        if (snifferEnabled) "Video yakalama açıldı" else "Video yakalama kapatıldı",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                6 -> showCapturedLinksDialog()
            }
            true
        }
        popup.show()
    }

    private fun showCapturedLinksDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }

        if (capturedLinks.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "Henüz yakalanan video veya ses linki yok.\nBir sitede video açtığında burada görünecek."
                textSize = 14f
                setTextColor(Color.parseColor("#555555"))
                setPadding(0, dp(12), 0, dp(12))
            }
            container.addView(emptyTv)
        } else {
            val scroll = ScrollView(this)
            val listLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }

            capturedLinks.reversed().forEach { url ->
                val fileName = guessShortName(url)
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#F7F7FA"))
                        cornerRadius = dp(8).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    setOnClickListener {
                        copyToClipboard(url)
                    }
                }

                val nameTv = TextView(this).apply {
                    text = fileName
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#202124"))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }

                val urlTv = TextView(this).apply {
                    text = url
                    textSize = 11f
                    setTextColor(Color.parseColor("#666666"))
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                    setPadding(0, dp(2), 0, dp(4))
                }

                val actionTv = TextView(this).apply {
                    text = "Kopyalamak için dokun"
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#673AB7"))
                }

                card.addView(nameTv)
                card.addView(urlTv)
                card.addView(actionTv)
                listLayout.addView(card)
            }
            scroll.addView(listLayout)
            container.addView(scroll)
        }

        AlertDialog.Builder(this)
            .setTitle("Dosya(lar) tespit edildi! (${capturedLinks.size})")
            .setView(container)
            .setNegativeButton("TÜMÜNÜ KALDIR") { _, _ ->
                capturedLinks.clear()
                updateBadge()
            }
            .setPositiveButton("KAPAT", null)
            .show()
    }

    private fun guessShortName(url: String): String {
        val clean = url.substringBefore("?").substringBefore("#")
        val last = clean.substringAfterLast("/")
        return if (last.isNotEmpty() && last.length < 60) last else "video_linki"
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Mini1DM Link", text))
        Toast.makeText(this, "Link panoya kopyalandı!", Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Number): Int {
        return (value.toFloat() * resources.displayMetrics.density).toInt()
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }
}
