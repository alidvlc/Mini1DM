package com.mini1dm.app

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var webContainer: FrameLayout
    private lateinit var urlInput: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var badgeText: TextView
    private lateinit var tabBox: TextView

    private val tabs = ArrayList<WebView>()
    private var currentTabIndex = 0

    // Link -> Boyut (ör. "12.4 MB", "Boyut hesaplanıyor...", "Akış")
    private val capturedLinks = LinkedHashMap<String, String>()
    private val sizeExecutor = Executors.newFixedThreadPool(3)

    private var snifferEnabled = true
    private var adBlockEnabled = true
    private var blockedAdsCount = 0
    private val mainHandler = Handler(Looper.getMainLooper())

    private val prefsName = "mini1dm_prefs"
    private val bookmarksKey = "bookmarks_json"

    private val mediaExtensions = listOf(
        ".mp4", ".m3u8", ".mpd", ".webm", ".mkv", ".mov", ".avi", ".flv", ".ts",
        ".mp3", ".m4a", ".aac", ".ogg", ".wav"
    )

    private val adDomains = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "ads.yahoo.com",
        "adnxs.com",
        "advertising.com",
        "adsystem.com",
        "adform.net",
        "taboola.com",
        "outbrain.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "exoclick.com",
        "juicyads.com",
        "trafficjunky.net",
        "trafficfactory.biz",
        "clickadu.com",
        "hilltopads.com",
        "onclkds.com",
        "realsrv.com",
        "mgid.com",
        "yandex.ru/ads",
        "an.yandex.ru",
        "mc.yandex.ru"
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
            setPadding(dp(8), dp(8), dp(6), dp(8))
            setBackgroundColor(Color.parseColor("#FFFFFF"))
            elevation = dp(2).toFloat()
        }

        // [1] Sekme Sayısı Kutusu
        tabBox = TextView(this).apply {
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
                marginEnd = dp(6)
            }
            setOnClickListener { showTabsDialog() }
        }

        // Yuvarlak Arama / URL Çubuğu
        val searchContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F1F3F4"))
                cornerRadius = dp(22).toFloat()
            }
            setPadding(dp(12), dp(2), dp(6), dp(2))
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
            textSize = 19f
            setTextColor(Color.parseColor("#444444"))
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(2), dp(6), dp(2))
            setOnClickListener {
                val wv = currentWebView()
                if (wv.url.isNullOrEmpty() || wv.url?.startsWith("data:") == true) {
                    loadHomePage(wv)
                } else {
                    wv.reload()
                }
            }
        }

        searchContainer.addView(urlInput)
        searchContainer.addView(btnRefresh)

        // Doğrudan Üst Çubukta Yer İmi Ekle / Listele Yıldızı (★)
        val btnBookmark = TextView(this).apply {
            text = "★"
            textSize = 20f
            setTextColor(Color.parseColor("#F59E0B"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(40)).apply {
                marginStart = dp(2)
            }
            setOnClickListener { addCurrentPageToBookmarks() }
            setOnLongClickListener {
                showBookmarksDialog()
                true
            }
        }

        // Yakalanan Linkler İkonu + Kırmızı Sayı Rozeti
        val snifferBtnContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(40))
            setOnClickListener { showCapturedLinksDialog() }
        }

        val snifferIcon = TextView(this).apply {
            text = "⬇"
            textSize = 18f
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
                marginEnd = dp(1)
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
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(40))
            setOnClickListener { showMainMenu(it) }
        }

        topBar.addView(tabBox)
        topBar.addView(searchContainer)
        topBar.addView(btnBookmark)
        topBar.addView(snifferBtnContainer)
        topBar.addView(btnMenu)

        // İlerleme çubuğu
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2))
        }

        // Çoklu sekme konteyneri
        webContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        root.addView(topBar)
        root.addView(progressBar)
        root.addView(webContainer)
        setContentView(root)

        createNewTab(initialUrl = null, switchToTab = true)
    }

    private fun currentWebView(): WebView = tabs[currentTabIndex]

    private fun createNewTab(initialUrl: String?, switchToTab: Boolean): WebView {
        val wv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (view == currentWebView() && url != null && !url.startsWith("data:")) {
                        urlInput.setText(url)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (view == currentWebView()) {
                        progressBar.progress = 0
                        if (url != null && !url.startsWith("data:")) {
                            urlInput.setText(url)
                        }
                    }
                    if (url != null && !url.startsWith("data:")) {
                        injectVideoDomScanner(view)
                    }
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)

                    if (adBlockEnabled && isAdUrl(reqUrl)) {
                        blockedAdsCount++
                        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                    }

                    if (snifferEnabled && isMediaUrl(reqUrl)) {
                        addCapturedLink(reqUrl)
                    }

                    return super.shouldInterceptRequest(view, request)
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (view == currentWebView()) {
                        progressBar.progress = if (newProgress == 100) 0 else newProgress
                    }
                }
            }

            // Uzun basınca resim yerine gerçek <a> linkini yakalayıp menüyü aç
            setOnLongClickListener {
                val msg = mainHandler.obtainMessage()
                requestFocusNodeHref(msg)
                val anchorUrl = msg.data.getString("url")
                val imageUrl = msg.data.getString("src") ?: hitTestResult.extra

                val targetUrl = when {
                    !anchorUrl.isNullOrEmpty() -> anchorUrl
                    !imageUrl.isNullOrEmpty() -> imageUrl
                    else -> null
                }

                if (!targetUrl.isNullOrEmpty()) {
                    showLinkLongPressMenu(targetUrl)
                    true
                } else {
                    false
                }
            }

            setDownloadListener { url, _, _, _, contentLength ->
                if (snifferEnabled && url.isNotEmpty()) {
                    val initialSize = if (contentLength > 0) formatBytes(contentLength) else null
                    addCapturedLink(url, initialSize)
                    mainHandler.post {
                        Toast.makeText(this@MainActivity, "Link yakalandı! Sağ üstteki oka dokun.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        tabs.add(wv)
        webContainer.addView(wv)
        updateTabCounter()

        if (initialUrl.isNullOrEmpty()) {
            loadHomePage(wv)
        } else {
            wv.loadUrl(initialUrl)
        }

        if (switchToTab) {
            switchTab(tabs.size - 1)
        } else {
            wv.visibility = View.GONE
            Toast.makeText(this, "Arka planda yeni sekmede açıldı", Toast.LENGTH_SHORT).show()
        }

        return wv
    }

    private fun isAdUrl(url: String): Boolean {
        val lower = url.lowercase()
        val host = Uri.parse(lower).host ?: lower
        return adDomains.any { host.contains(it) || lower.contains(it) }
    }

    private fun switchTab(index: Int) {
        if (index !in tabs.indices) return
        currentTabIndex = index
        tabs.forEachIndexed { i, wv ->
            wv.visibility = if (i == index) View.VISIBLE else View.GONE
        }
        val url = tabs[index].url
        urlInput.setText(if (url.isNullOrEmpty() || url.startsWith("data:")) "" else url)
        progressBar.progress = 0
        updateTabCounter()
    }

    private fun closeTab(index: Int) {
        if (tabs.size <= 1) {
            loadHomePage(tabs[0])
            return
        }
        val removed = tabs.removeAt(index)
        webContainer.removeView(removed)
        removed.destroy()
        if (currentTabIndex >= tabs.size) {
            currentTabIndex = tabs.size - 1
        }
        switchTab(currentTabIndex)
    }

    private fun updateTabCounter() {
        tabBox.text = tabs.size.toString()
    }

    private fun showLinkLongPressMenu(url: String) {
        val options = arrayOf(
            "Arka planda yeni sekmede aç",
            "Yeni sekmede aç",
            "Bağlantıyı kopyala"
        )
        AlertDialog.Builder(this)
            .setTitle(url)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> createNewTab(initialUrl = url, switchToTab = false)
                    1 -> createNewTab(initialUrl = url, switchToTab = true)
                    2 -> copyToClipboard(url)
                }
            }
            .show()
    }

    private fun showTabsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val scroll = ScrollView(this)
        val listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        tabs.forEachIndexed { index, wv ->
            val isCurrent = index == currentTabIndex
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(8), dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (isCurrent) "#EDE7F6" else "#F5F5F5"))
                    cornerRadius = dp(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }

            val titleTv = TextView(this).apply {
                val rawTitle = wv.title?.takeIf { it.isNotBlank() } ?: "Yeni Sekme"
                text = if (isCurrent) "● $rawTitle" else rawTitle
                textSize = 14f
                setTypeface(null, if (isCurrent) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(Color.parseColor("#202124"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val closeBtn = TextView(this).apply {
                text = "✕"
                textSize = 16f
                setTextColor(Color.parseColor("#666666"))
                setPadding(dp(10), dp(4), dp(6), dp(4))
            }

            row.addView(titleTv)
            row.addView(closeBtn)
            listLayout.addView(row)
        }

        scroll.addView(listLayout)
        container.addView(scroll)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Sekmeler (${tabs.size})")
            .setView(container)
            .setPositiveButton("+ Yeni Sekme") { _, _ ->
                createNewTab(initialUrl = null, switchToTab = true)
            }
            .setNegativeButton("Kapat", null)
            .create()

        for (i in 0 until listLayout.childCount) {
            val row = listLayout.getChildAt(i) as LinearLayout
            row.getChildAt(0).setOnClickListener {
                switchTab(i)
                dialog.dismiss()
            }
            row.getChildAt(1).setOnClickListener {
                closeTab(i)
                dialog.dismiss()
                showTabsDialog()
            }
        }

        dialog.show()
    }

    // ---- YER İMLERİ (Kalıcı SharedPreferences) ----
    private fun getBookmarks(): MutableList<Pair<String, String>> {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val raw = prefs.getString(bookmarksKey, "[]") ?: "[]"
        val list = mutableListOf<Pair<String, String>>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(obj.getString("title") to obj.getString("url"))
            }
        } catch (_: Exception) {}
        return list
    }

    private fun saveBookmarks(list: List<Pair<String, String>>) {
        val arr = JSONArray()
        list.forEach { (title, url) ->
            arr.put(JSONObject().apply {
                put("title", title)
                put("url", url)
            })
        }
        getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(bookmarksKey, arr.toString())
            .apply()
    }

    private fun addCurrentPageToBookmarks() {
        val wv = currentWebView()
        val url = wv.url
        if (url.isNullOrEmpty() || url.startsWith("data:")) {
            Toast.makeText(this, "Ana sayfa yer imine eklenemez. Önce bir site aç.", Toast.LENGTH_SHORT).show()
            return
        }
        val title = wv.title?.takeIf { it.isNotBlank() } ?: url
        val list = getBookmarks()
        if (list.any { it.second == url }) {
            Toast.makeText(this, "Bu sayfa zaten yer imlerinde", Toast.LENGTH_SHORT).show()
            return
        }
        list.add(0, title to url)
        saveBookmarks(list)
        Toast.makeText(this, "Yer imine eklendi: $title", Toast.LENGTH_SHORT).show()
    }

    private fun showBookmarksDialog() {
        val list = getBookmarks()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        if (list.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "Henüz kayıtlı yer imi yok.\nÜst çubuktaki ★ yıldız simgesine dokunarak ekleyebilirsin."
                textSize = 14f
                setTextColor(Color.parseColor("#555555"))
                setPadding(dp(4), dp(12), dp(4), dp(12))
            }
            container.addView(emptyTv)
            AlertDialog.Builder(this)
                .setTitle("Yer İmleri (0)")
                .setView(container)
                .setPositiveButton("Kapat", null)
                .show()
            return
        }

        val scroll = ScrollView(this)
        val listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Yer İmleri (${list.size})")
            .setView(container)
            .setPositiveButton("Kapat", null)
            .create()

        list.forEachIndexed { index, (title, url) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(10), dp(6), dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F7F7FA"))
                    cornerRadius = dp(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    currentWebView().loadUrl(url)
                    dialog.dismiss()
                }
            }

            val titleTv = TextView(this).apply {
                text = "★ $title"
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
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

            val delBtn = TextView(this).apply {
                text = "✕"
                textSize = 16f
                setTextColor(Color.parseColor("#B71C1C"))
                setPadding(dp(10), dp(4), dp(6), dp(4))
                setOnClickListener {
                    val updated = getBookmarks().toMutableList()
                    if (index in updated.indices) {
                        updated.removeAt(index)
                        saveBookmarks(updated)
                    }
                    dialog.dismiss()
                    showBookmarksDialog()
                }
            }

            textCol.addView(titleTv)
            textCol.addView(urlTv)
            row.addView(textCol)
            row.addView(delBtn)
            listLayout.addView(row)
        }

        scroll.addView(listLayout)
        container.addView(scroll)
        dialog.show()
    }

    private fun loadHomePage(targetWebView: WebView) {
        if (targetWebView == currentWebView()) urlInput.setText("")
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
              <div class="hint">Mini 1DM • ★ ile yer imi ekle • Basılı tut: yer imleri</div>
            </body>
            </html>
        """.trimIndent()
        targetWebView.loadDataWithBaseURL("https://www.google.com", homeHtml, "text/html", "UTF-8", null)
    }

    private fun loadInputUrlOrSearch() {
        val raw = urlInput.text.toString().trim()
        if (raw.isEmpty()) return
        val target = when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.contains(".") && !raw.contains(" ") -> "https://$raw"
            else -> "https://www.google.com/search?q=${Uri.encode(raw)}"
        }
        currentWebView().loadUrl(target)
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

    private fun addCapturedLink(url: String, knownSize: String? = null) {
        mainHandler.post {
            if (!capturedLinks.containsKey(url)) {
                capturedLinks[url] = knownSize ?: when {
                    url.lowercase().contains(".m3u8") -> "Akış (HLS)"
                    url.lowercase().contains(".mpd") -> "Akış (DASH)"
                    else -> "Ölçülüyor..."
                }
                updateBadge()
                if (knownSize == null && !url.lowercase().contains(".m3u8") && !url.lowercase().contains(".mpd")) {
                    fetchRemoteFileSize(url)
                }
            } else if (knownSize != null) {
                capturedLinks[url] = knownSize
            }
        }
    }

    private fun fetchRemoteFileSize(urlStr: String) {
        sizeExecutor.execute {
            var sizeText = "Bilinmiyor"
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 5000
                    readTimeout = 5000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                val length = conn.contentLengthLong
                if (length > 0) {
                    sizeText = formatBytes(length)
                }
            } catch (_: Exception) {
                sizeText = "Bilinmiyor"
            } finally {
                conn?.disconnect()
            }
            mainHandler.post {
                if (capturedLinks.containsKey(urlStr)) {
                    capturedLinks[urlStr] = sizeText
                }
            }
        }
    }

    private fun formatBytes(bytes: Long): String {
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.2f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
            else -> "$bytes B"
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
        popup.menu.add(0, 1, 0, "★ Yer İmine Ekle")
        popup.menu.add(0, 2, 1, "Yer İmleri (${getBookmarks().size})")
        popup.menu.add(0, 3, 2, "+ Yeni Sekme")
        popup.menu.add(0, 4, 3, "← Geri")
        popup.menu.add(0, 5, 4, "→ İleri")
        popup.menu.add(0, 6, 5, "Ana Sayfa")
        popup.menu.add(0, 7, 6, "Yenile")
        val adLabel = if (adBlockEnabled) "✓ Reklamları Engelle ($blockedAdsCount)" else "Reklamları Engelle (Kapalı)"
        popup.menu.add(0, 8, 7, adLabel)
        val sniffLabel = if (snifferEnabled) "✓ Ses/Video Yakala (Açık)" else "Ses/Video Yakala (Kapalı)"
        popup.menu.add(0, 9, 8, sniffLabel)
        popup.menu.add(0, 10, 9, "Yakalayıcı (${capturedLinks.size})")

        popup.setOnMenuItemClickListener { item ->
            val wv = currentWebView()
            when (item.itemId) {
                1 -> addCurrentPageToBookmarks()
                2 -> showBookmarksDialog()
                3 -> createNewTab(initialUrl = null, switchToTab = true)
                4 -> if (wv.canGoBack()) wv.goBack()
                5 -> if (wv.canGoForward()) wv.goForward()
                6 -> loadHomePage(wv)
                7 -> wv.reload()
                8 -> {
                    adBlockEnabled = !adBlockEnabled
                    Toast.makeText(
                        this,
                        if (adBlockEnabled) "Reklam engelleyici açıldı" else "Reklam engelleyici kapatıldı",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                9 -> {
                    snifferEnabled = !snifferEnabled
                    Toast.makeText(
                        this,
                        if (snifferEnabled) "Video yakalama açıldı" else "Video yakalama kapatıldı",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                10 -> showCapturedLinksDialog()
            }
            true
        }
        popup.show()
    }

    private fun showCapturedLinksDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(6))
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

            capturedLinks.entries.toList().reversed().forEach { (url, sizeLabel) ->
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
                }

                // Dosya adı + yanında Boyut etiketi
                val titleRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                val nameTv = TextView(this).apply {
                    text = fileName
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#202124"))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }

                val sizeTv = TextView(this).apply {
                    text = sizeLabel
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#1565C0"))
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#E3F2FD"))
                        cornerRadius = dp(6).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginStart = dp(8) }
                }

                titleRow.addView(nameTv)
                titleRow.addView(sizeTv)

                val urlTv = TextView(this).apply {
                    text = url
                    textSize = 11f
                    setTextColor(Color.parseColor("#666666"))
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                    setPadding(0, dp(4), 0, dp(8))
                }

                val actionsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                }
                actionsRow.addView(createActionButton("📋 Kopyala") { copyToClipboard(url) })
                actionsRow.addView(createActionButton("▶ Oynat") { playLink(url) })
                actionsRow.addView(createActionButton("↗ Paylaş") { shareLink(url) })

                card.addView(titleRow)
                card.addView(urlTv)
                card.addView(actionsRow)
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

    private fun createActionButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#4A148C"))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EDE7F6"))
                cornerRadius = dp(6).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
            setOnClickListener { onClick() }
        }
    }

    private fun playLink(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Oynatıcı bulunamadı, link kopyalandı.", Toast.LENGTH_SHORT).show()
            copyToClipboard(url)
        }
    }

    private fun shareLink(url: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        startActivity(Intent.createChooser(intent, "Linki paylaş"))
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
        val wv = currentWebView()
        if (wv.canGoBack()) {
            wv.goBack()
        } else if (tabs.size > 1) {
            closeTab(currentTabIndex)
        } else {
            super.onBackPressed()
        }
    }
}
