package com.inkreader.app.reader

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.inkreader.app.InkApp
import com.inkreader.app.data.db.BookEntity
import com.inkreader.app.data.db.BookmarkEntity
import com.inkreader.app.tts.ChapterUnits
import com.inkreader.app.tts.ReadAloudManager
import com.inkreader.app.tts.ReadAloudService
import com.inkreader.app.tts.ReadingUnit
import com.inkreader.app.tts.ViewStart
import com.inkreader.app.data.repo.AppThemeMode
import com.inkreader.app.data.repo.ReaderSettings
import com.inkreader.app.data.repo.ReaderThemes
import com.inkreader.app.reader.ui.ReaderRoot
import com.inkreader.app.reader.ui.TocEntry
import com.inkreader.app.txt.TxtStore
import com.inkreader.app.ui.theme.InkTheme
import com.inkreader.app.ui.theme.Paper
import com.inkreader.app.ui.theme.resolveDarkTheme
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class ReaderActivity : ComponentActivity() {

    private val app: InkApp get() = application as InkApp
    private val container get() = app.container

    private var webView: WebView? = null

    // ---------- Compose 状态 ----------
    internal var bookState by mutableStateOf<BookEntity?>(null)
    internal var settingsState by mutableStateOf(ReaderSettings())
    internal var menuVisible by mutableStateOf(false)
    internal var panel by mutableStateOf(ReaderPanel.None)
    internal var showTtsSettings by mutableStateOf(false)
    internal var percentState by mutableStateOf(0f)
    internal var chapterState by mutableStateOf("")
    internal var pageState by mutableStateOf("")
    internal var tocState by mutableStateOf<List<TocEntry>>(emptyList())
    internal var readyState by mutableStateOf(false)
    internal var brightness by mutableStateOf(0.5f)
    internal var bookmarks by mutableStateOf<List<BookmarkEntity>>(emptyList())
    internal var loadingState by mutableStateOf(true)

    /** 朗读管理器（应用级单例）。 */
    private val readAloud: ReadAloudManager get() = ReadAloudManager.get(this)

    /** 朗读悬浮控制条是否显示。 */
    internal var readAloudVisible by mutableStateOf(false)

    /** 阅读页的界面明暗：深色纸张强制深色；浅色纸张跟随「应用外观」。 */
    internal var darkUi by mutableStateOf(false)

    /** 系统是否深色。给非组合代码（applyStyleToEngine）用，组合内以 isSystemInDarkTheme 为准。 */
    @Volatile
    private var systemDark = false

    // ---------- 运行时 ----------
    private var bookId: String = ""
    @Volatile
    private var currentBook: BookEntity? = null

    /** 阅读引擎（JS）是否就绪 */
    @Volatile
    private var engineReady = false

    /** 书籍数据（含进度）是否加载完成 */
    @Volatile
    private var bookLoaded = false

    /** 是否已经派发过一次 open，防止重复打开 */
    private var openDispatched = false

    private var pendingLocator: String = ""
    private var pendingPercent = 0f
    private var pendingChapter = ""
    private var saveJob: Job? = null
    private var lastTapAt = 0L

    private val scope = CoroutineScope(Dispatchers.Main + Job())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        bookId = intent.getStringExtra(EXTRA_BOOK_ID).orEmpty()
        if (bookId.isEmpty()) {
            finish()
            return
        }

        settingsState = container.settings.settings.value
        brightness = currentBrightness()
        systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        applyPaperWindowBackground(settingsState.theme.bg)

        setContent {
            val sysDark = isSystemInDarkTheme()
            val effective = effectiveSettings(sysDark)
            // 深色纸张（夜间/纯黑）一律深色界面；浅色纸张再交给「应用外观」决定菜单深浅。
            val dark = !Paper.isLight(effective.theme.bg) || resolveDarkTheme(effective.appTheme)
            LaunchedEffect(dark, effective.themeIndex) {
                systemDark = sysDark
                darkUi = dark
                applyImmersive(!menuVisible && panel == ReaderPanel.None)
                // 手机切夜间模式时纸张会被临时换成夜间，需要把新配色推给 WebView
                if (openDispatched) {
                    applyPaperWindowBackground(effective.theme.bg)
                    applyStyleToEngine()
                }
            }
            InkTheme(darkTheme = dark) {
                ReaderRoot(
                    activity = this@ReaderActivity,
                    darkUi = dark,
                    paper = effective.theme,
                    autoNight = effective.themeIndex != settingsState.themeIndex
                )
            }
        }

        applyImmersive(true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    showTtsSettings -> showTtsSettings = false
                    panel != ReaderPanel.None -> panel = ReaderPanel.None
                    menuVisible -> menuVisible = false
                    else -> finish()
                }
            }
        })

        scope.launch {
            val book = runCatching { container.library.findBook(bookId) }.getOrNull()
            if (book == null) {
                Toast.makeText(this@ReaderActivity, "书籍不存在或已被移除", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            currentBook = book
            bookState = book
            chapterState = book.progressLabel
            percentState = book.progressPercent

            val progress = runCatching { container.library.progressOf(book.id) }.getOrNull()
            pendingLocator = progress?.locator ?: ""
            pendingPercent = progress?.percent ?: 0f
            pendingChapter = progress?.chapter ?: ""

            if (book.format == "txt") {
                val parsed = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    runCatching {
                        TxtStore.load(book.id, container.library.bookFile(book))
                    }.getOrNull()
                }
                if (parsed != null) {
                    val total = parsed.text.length.coerceAtLeast(1)
                    tocState = parsed.chapters.mapIndexed { i, ch ->
                        TocEntry(
                            label = ch.title,
                            href = "",
                            level = 0,
                            index = i,
                            percent = ch.start.toFloat() / total
                        )
                    }
                }
            }

            loadBookmarks()
            bookLoaded = true
            tryDispatchOpen()
        }

        // 兜底：长时间没有进入阅读态时给出提示，避免一直卡在「正在打开」
        scope.launch {
            delay(15_000)
            if (!readyState && !isFinishing) {
                loadingState = false
                Toast.makeText(
                    this@ReaderActivity,
                    "打开超时，请返回书架重试",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * 书籍数据与 JS 引擎谁先就绪都可以，两者都完成时再真正打开。
     * 之前的实现里，如果 JS 先就绪（本地资源加载远快于数据库查询），
     * 就会因为 currentBook 还是 null 而直接返回，之后再也没人触发打开。
     */
    private fun tryDispatchOpen() {
        if (openDispatched) return
        if (!engineReady || !bookLoaded) return
        if (currentBook == null) return
        openDispatched = true
        settingsState = container.settings.settings.value
        applyStyleToEngine()
        jsOpenBook()
    }

    override fun onResume() {
        super.onResume()
        // onPause 里调了 WebView.onPause()，这里必须配对恢复，
        // 否则切后台再回来整个页面是空白的，只能退出重进。
        webView?.onResume()
        applyImmersive(!menuVisible && panel == ReaderPanel.None)
        if (settingsState.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onPause() {
        super.onPause()
        flushProgress()
        webView?.onPause()
    }

    override fun onDestroy() {
        flushProgress()
        scope.cancel()
        readAloud.clearHost()
        webView?.let {
            it.removeJavascriptInterface("InkNative")
            it.loadUrl("about:blank")
            it.destroy()
        }
        webView = null
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (settingsState.volumeKeyTurn) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    js("window.InkReader.nextPage()")
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    js("window.InkReader.prevPage()")
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------------- WebView ----------------

    @SuppressLint("SetJavaScriptEnabled")
    internal fun attachWebView(view: WebView) {
        webView = view
        view.setBackgroundColor(AndroidColor.TRANSPARENT)
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        view.overScrollMode = WebView.OVER_SCROLL_NEVER

        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }

        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        view.addJavascriptInterface(JsBridge(), "InkNative")
        // 绑定朗读宿主：取章节文本、按段落锚点绝对定位屏幕、按锚点高亮段落
        bindReadAloudHost()

        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                return intercept(uri)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (view == null || url == null) return
                if (!url.startsWith("https://$ASSET_HOST/reader/")) return
                // 双保险：onEngineReady 通过 JS 桥回调，这里再确认一次引擎是否存在，
                // 避免桥注入时机问题导致一直卡在「正在打开」。
                view.evaluateJavascript("typeof window.InkReader") { result ->
                    if (result != null && result.contains("object")) {
                        engineReady = true
                        tryDispatchOpen()
                    } else if (!readyState) {
                        loadingState = false
                        Toast.makeText(
                            this@ReaderActivity,
                            "阅读引擎加载失败，请重新打开书籍",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                val url = request?.url?.toString().orEmpty()
                if (url.startsWith("https://$ASSET_HOST/reader/") && !readyState) {
                    loadingState = false
                }
            }
        }

        view.loadUrl(HOME_URL)
    }

    private fun intercept(uri: Uri): WebResourceResponse? {
        if (uri.host != ASSET_HOST) return null
        val path = uri.path ?: return null
        return when {
            path.startsWith("/reader/") -> serveAsset(path.removePrefix("/reader/"))
            path.startsWith("/book/") -> serveBook(path.removePrefix("/book/"))
            else -> null
        }
    }

    private fun cors(): Map<String, String> = mapOf(
        "Access-Control-Allow-Origin" to "*",
        "Cache-Control" to "no-store"
    )

    private fun serveAsset(rel: String): WebResourceResponse {
        return try {
            val stream = assets.open("reader/$rel")
            WebResourceResponse(mimeOf(rel), null, 200, "OK", cors(), stream)
        } catch (e: Exception) {
            emptyResponse(404, "Not Found")
        }
    }

    private fun serveBook(raw: String): WebResourceResponse {
        val id = raw.removeSuffix(".epub").removeSuffix(".txt")
        val book = currentBook
        if (book == null || book.id != id) return emptyResponse(404, "Not Found")
        val file = container.library.bookFile(book)
        if (!file.exists()) return emptyResponse(404, "Not Found")
        val mime = if (book.format == "epub") "application/epub+zip" else "text/plain"
        return WebResourceResponse(mime, null, 200, "OK", cors(), FileInputStream(file))
    }

    private fun emptyResponse(code: Int, reason: String): WebResourceResponse =
        WebResourceResponse(
            "text/plain", "utf-8", code, reason, cors(),
            ByteArrayInputStream(ByteArray(0))
        )

    private fun mimeOf(name: String): String = when {
        name.endsWith(".html") -> "text/html"
        name.endsWith(".js") -> "application/javascript"
        name.endsWith(".css") -> "text/css"
        name.endsWith(".json") -> "application/json"
        name.endsWith(".png") -> "image/png"
        name.endsWith(".jpg") || name.endsWith(".jpeg") -> "image/jpeg"
        name.endsWith(".svg") -> "image/svg+xml"
        name.endsWith(".woff2") -> "font/woff2"
        name.endsWith(".ttf") -> "font/ttf"
        else -> "application/octet-stream"
    }

    // ---------------- JS 调用 ----------------

    internal fun js(code: String) {
        runOnUiThread {
            webView?.evaluateJavascript(code, null)
        }
    }

    private fun jsOpenBook() {
        val book = currentBook ?: return
        val locator = pendingLocator

        if (book.format == "epub") {
            // 必须带 .epub 后缀：epub.js 的 determineType 靠扩展名判定类型，
            // 没有后缀会走 DIRECTORY 分支去请求 META-INF/container.xml 并永远挂起。
            val url = "https://$ASSET_HOST/book/${book.id}.epub"
            js(
                "window.InkReader.openEpub(${JSONObject.quote(url)}, " +
                    "${JSONObject.quote(pendingLocator)})"
            )
        } else {
            val meta = JSONObject().apply {
                put("bookId", book.id)
                put("title", book.title)
                put("totalChars", book.totalChars)
                put("chunkCount", book.chunkCount)
            }.toString()
            js(
                "window.InkReader.openTxt(${JSONObject.quote(meta)}, " +
                    "${JSONObject.quote(pendingLocator)})"
            )
        }
    }

    private fun applyStyleToEngine() {
        val json = JSONObject(effectiveSettings(systemDark).toJson()).apply {
            put("safeTop", safeTopPx())
            put("safeBottom", safeBottomPx())
        }.toString()
        js("window.InkReader.applyStyle(${JSONObject.quote(json)})")
    }

    /**
     * 实际生效的阅读设置。
     *
     * 「应用外观 = 跟随系统」且系统处于深色时，浅色纸张临时换成夜间纸张 ——
     * 这样手机切夜间模式，阅读器会跟着变暗；切回浅色即恢复用户原来选的纸张。
     * 已经选了深色纸张（夜间 / 纯黑）的人不受影响。
     */
    internal fun effectiveSettings(systemDark: Boolean): ReaderSettings {
        val s = settingsState
        if (!systemDark || s.appTheme != AppThemeMode.System) return s
        if (!Paper.isLight(s.theme.bg)) return s
        val night = ReaderThemes.indexOfFirst { !Paper.isLight(it.bg) }
        if (night < 0) return s
        return s.copy(themeIndex = night)
    }

    private fun safeTopPx(): Int {
        val info = androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)
        return info?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
    }

    private fun safeBottomPx(): Int {
        val info = androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)
        return info?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
    }

    // ---------------- 桥 ----------------

    internal inner class JsBridge {

        @JavascriptInterface
        fun onEngineReady() {
            runOnUiThread {
                engineReady = true
                tryDispatchOpen()
            }
        }

        @JavascriptInterface
        fun onReady(json: String) {
            runOnUiThread {
                readyState = true
                loadingState = false
                runCatching {
                    val o = JSONObject(json)
                    val p = o.optDouble("percent", 0.0).toFloat()
                    if (p > 0f) percentState = p
                    val ch = o.optString("chapter", "")
                    if (ch.isNotBlank()) chapterState = ch
                    val page = o.optInt("page", 0)
                    val pages = o.optInt("pages", 0)
                    pageState = if (pages > 0) "$page/$pages" else ""
                }
            }
        }

        @JavascriptInterface
        fun onProgress(json: String) {
            runOnUiThread {
                runCatching {
                    val o = JSONObject(json)
                    pendingLocator = json
                    pendingPercent = o.optDouble("percent", 0.0).toFloat()
                    pendingChapter = o.optString("chapter", "")
                    percentState = pendingPercent
                    if (pendingChapter.isNotBlank()) chapterState = pendingChapter
                    val page = o.optInt("page", 0)
                    val pages = o.optInt("pages", 0)
                    pageState = if (pages > 0) "$page/$pages" else ""
                }
                scheduleSave()
            }
        }

        @JavascriptInterface
        fun onToc(json: String) {
            runOnUiThread {
                tocState = parseToc(json)
            }
        }

        @JavascriptInterface
        fun onChapter(title: String) {
            runOnUiThread { if (title.isNotBlank()) chapterState = title }
        }

        @JavascriptInterface
        fun onTap(zone: String) {
            runOnUiThread {
                val now = System.currentTimeMillis()
                if (now - lastTapAt < 180) return@runOnUiThread
                lastTapAt = now
                when (zone) {
                    "left" -> js("window.InkReader.prevPage()")
                    "right" -> js("window.InkReader.nextPage()")
                    else -> {
                        menuVisible = !menuVisible
                        if (menuVisible) {
                            panel = ReaderPanel.None
                            applyImmersive(false)
                        } else {
                            panel = ReaderPanel.None
                            applyImmersive(true)
                        }
                    }
                }
            }
        }

        @JavascriptInterface
        fun onEdge(where: String) {
            runOnUiThread {
                val msg = if (where == "end") "已经是最后一页" else "已经是第一页"
                Toast.makeText(this@ReaderActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun onError(message: String) {
            runOnUiThread {
                loadingState = false
                Toast.makeText(this@ReaderActivity, message, Toast.LENGTH_LONG).show()
            }
        }

        @JavascriptInterface
        fun getTxtChunk(index: Int): String? {
            val book = currentBook ?: return null
            return TxtStore.chunkJson(book.id, index)
        }

        /** 章节朗读单元加载完成。 */
        @JavascriptInterface
        fun onChapterUnits(json: String) {
            runOnUiThread {
                val o = runCatching { JSONObject(json) }.getOrNull() ?: return@runOnUiThread
                resolveJs(o.optInt("id", -1), json)
            }
        }

        /** 锚点定位 / 锚点可见性查询结果。 */
        @JavascriptInterface
        fun onAnchorShown(json: String) {
            runOnUiThread {
                val o = runCatching { JSONObject(json) }.getOrNull() ?: return@runOnUiThread
                resolveJs(o.optInt("id", -1), json)
            }
        }

        /** 当前屏幕位置对应的朗读起点。 */
        @JavascriptInterface
        fun onViewStart(json: String) {
            runOnUiThread {
                val o = runCatching { JSONObject(json) }.getOrNull() ?: return@runOnUiThread
                resolveJs(o.optInt("id", -1), json)
            }
        }

        /** 阅读页可见内容变化（用户翻页/跳转，或引擎自动翻屏）。 */
        @JavascriptInterface
        fun onViewChanged() {
            runOnUiThread {
                readAloud.onViewChanged()
            }
        }
    }

    private fun parseToc(json: String): List<TocEntry> {
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val label = o.optString("label").trim()
                    if (label.isEmpty()) continue
                    add(
                        TocEntry(
                            label = label,
                            href = o.optString("href"),
                            level = o.optInt("level", 0),
                            index = size
                        )
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    // ---------------- 交互入口（供 Compose 调用）----------------

    internal fun toggleMenu() {
        menuVisible = !menuVisible
        if (!menuVisible) panel = ReaderPanel.None
        applyImmersive(!menuVisible)
    }

    internal fun closeMenu() {
        menuVisible = false
        panel = ReaderPanel.None
        applyImmersive(true)
    }

    internal fun nextPage() = js("window.InkReader.nextPage()")

    internal fun prevPage() = js("window.InkReader.prevPage()")

    internal fun seekTo(percent: Float) {
        percentState = percent
        js("window.InkReader.goToPercent(${percent.toDouble()})")
    }

    internal fun openTocEntry(entry: TocEntry) {
        panel = ReaderPanel.None
        menuVisible = false
        applyImmersive(true)
        val book = currentBook ?: return
        if (book.format == "epub") {
            js("window.InkReader.goToHref(${JSONObject.quote(entry.href)})")
        } else {
            // TXT 目录：按章节标题在块里定位
            js("window.InkReader.goToPercent(${entry.percent.toDouble()})")
        }
    }

    internal fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        settingsState = container.settings.update(transform)
        applyStyleToEngine()
        applyPaperWindowBackground(effectiveSettings(systemDark).theme.bg)
        if (settingsState.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    internal fun applyBrightness(value: Float) {
        brightness = value.coerceIn(0.05f, 1f)
        window.attributes = window.attributes.apply {
            screenBrightness = brightness
        }
    }

    private fun currentBrightness(): Float {
        val v = window.attributes.screenBrightness
        return if (v < 0f) 0.6f else v
    }

    internal fun addBookmark() {
        val book = currentBook ?: return
        if (pendingLocator.isEmpty()) return
        val bookmark = BookmarkEntity(
            id = UUID.randomUUID().toString(),
            bookId = book.id,
            locator = pendingLocator,
            label = chapterState.ifBlank { "书签" },
            percent = pendingPercent
        )
        scope.launch(Dispatchers.IO) {
            container.db.bookmarks().put(bookmark)
            loadBookmarks()
        }
        Toast.makeText(this, "已添加书签", Toast.LENGTH_SHORT).show()
    }

    internal fun removeBookmark(id: String) {
        scope.launch(Dispatchers.IO) {
            container.db.bookmarks().delete(id)
            loadBookmarks()
        }
    }

    internal fun openBookmark(bookmark: BookmarkEntity) {
        panel = ReaderPanel.None
        menuVisible = false
        applyImmersive(true)
        js("window.InkReader.goTo(${JSONObject.quote(bookmark.locator)})")
    }

    private fun loadBookmarks() {
        val book = currentBook ?: return
        scope.launch(Dispatchers.IO) {
            val list = runCatching { container.db.bookmarks().list(book.id) }.getOrDefault(emptyList())
            launch(Dispatchers.Main) { bookmarks = list }
        }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1200)
            flushProgress()
        }
    }

    private fun flushProgress() {
        val id = bookId
        if (id.isEmpty() || pendingLocator.isEmpty()) return
        val locator = pendingLocator
        val pct = pendingPercent
        val chapter = pendingChapter
        pendingLocator = ""
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { container.library.saveProgress(id, locator, pct, chapter) }
        }
    }

    internal fun applyImmersive(hideBars: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        // 状态栏 / 导航栏图标跟着纸张明暗走，浅色纸张下不能再用白色图标
        controller.isAppearanceLightStatusBars = !darkUi
        controller.isAppearanceLightNavigationBars = !darkUi
        if (hideBars) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** 窗口底色跟随纸张：浅色纸张下进书不再闪一下黑，夜间也不会闪白。 */
    private fun applyPaperWindowBackground(bg: Long) {
        window.setBackgroundDrawable(ColorDrawable(bg.toInt()))
    }

    internal fun readingBg(): Color = Color(settingsState.theme.bg)
    internal fun readingFg(): Color = Color(settingsState.theme.fg)
    internal fun readingAccent(): Color = Color(settingsState.theme.accent)

    internal fun openPanel(next: ReaderPanel) {
        panel = next
        if (next != ReaderPanel.None) {
            menuVisible = true
            applyImmersive(false)
        }
    }

    // ---------------- 语音朗读 ----------------

    /** 朗读当前页：从当前可见页的第一个自然段开始朗读。 */
    internal fun readCurrentPage() {
        readAloudVisible = true
        ReadAloudService.start(this)
        readAloud.startFromView()
    }

    /**
     * 点击「朗读」按钮：正在朗读（含暂停）时只调出控件面板，不打断；
     * 没在朗读才从当前页开始朗读。
     */
    internal fun onReadAloudButton() {
        openPanel(ReaderPanel.ReadAloud)
        if (!readAloud.isActive) readCurrentPage()
    }

    /** 屏幕已离开朗读位置时，跳回正在朗读的那一段。 */
    internal fun followReadAloud() {
        readAloud.followCurrent()
    }

    /** 把朗读位置重设到当前屏幕这一页，从本页第一段开始读。 */
    internal fun readFromThisPage() {
        readCurrentPage()
    }

    /** 把阅读引擎的能力绑定给朗读管理器（供其加载章节文本、定位屏幕、高亮段落）。 */
    private fun bindReadAloudHost() {
        readAloud.bindHost(
            loadChapter = { chapterIndex -> loadChapterUnits(chapterIndex) },
            ensureVisible = { anchor -> ensureAnchorVisible(anchor) },
            isVisible = { anchor -> queryAnchorVisible(anchor) },
            viewStart = { requestViewStart() },
            onHighlight = { anchor, text ->
                if (anchor == null) {
                    js(
                        "window.InkReader && window.InkReader.clearSpeakingAnchor && " +
                            "window.InkReader.clearSpeakingAnchor()"
                    )
                } else {
                    js(
                        "window.InkReader && window.InkReader.setSpeakingAnchor && " +
                            "window.InkReader.setSpeakingAnchor(" +
                            "${JSONObject.quote(anchor)}, ${JSONObject.quote(text.orEmpty())})"
                    )
                }
            },
        )
    }

    /* ---------- 与阅读引擎的异步请求（JS 完成后经 InkNative 回调） ---------- */

    private val pendingJs = ConcurrentHashMap<Int, CancellableContinuation<JSONObject?>>()
    private val jsReqId = AtomicInteger(0)

    /**
     * 发起一次 JS 异步请求：JS 拿到结果后调用对应的 InkNative 回调，回调里按 id 唤醒。
     * 超时 / 页面不可用返回 null。
     */
    private suspend fun jsRequest(build: (Int) -> String, timeoutMs: Long = 8000): JSONObject? {
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<JSONObject?> { cont ->
                runOnUiThread {
                    val wv = webView
                    if (wv == null || !readyState) {
                        if (cont.isActive) cont.resume(null)
                        return@runOnUiThread
                    }
                    val id = jsReqId.incrementAndGet()
                    pendingJs[id] = cont
                    cont.invokeOnCancellation { pendingJs.remove(id) }
                    wv.evaluateJavascript(build(id), null)
                }
            }
        }
    }

    private fun resolveJs(id: Int, json: String) {
        val cont = pendingJs.remove(id) ?: return
        val o = runCatching { JSONObject(json) }.getOrNull()
        if (cont.isActive) cont.resume(o)
    }

    /** 读取某一章的朗读单元（自然段 + 锚点）。返回 null 表示没有这一章（书尾）。 */
    private suspend fun loadChapterUnits(chapterIndex: Int): ChapterUnits? {
        val o = jsRequest({ id ->
            "window.InkReader && window.InkReader.requestChapterUnits ? " +
                "window.InkReader.requestChapterUnits($id, $chapterIndex) : " +
                "window.InkNative.onChapterUnits(JSON.stringify({id:$id,ok:false}))"
        }) ?: return null
        if (!o.optBoolean("ok", false)) return null
        val arr = o.optJSONArray("units") ?: JSONArray()
        val units = ArrayList<ReadingUnit>(arr.length())
        for (i in 0 until arr.length()) {
            val u = arr.optJSONObject(i) ?: continue
            val t = u.optString("text", "")
            if (t.isNotBlank()) units.add(ReadingUnit(t, u.optString("anchor", "")))
        }
        return ChapterUnits(chapterIndex, o.optString("title", ""), units)
    }

    /** 绝对定位到锚点：已在当前页立即返回 true；跨页/跨章时导航并等落位。 */
    private suspend fun ensureAnchorVisible(anchor: String): Boolean {
        val o = jsRequest({ id ->
            "window.InkReader && window.InkReader.ensureAnchorVisible ? " +
                "window.InkReader.ensureAnchorVisible($id, ${JSONObject.quote(anchor)}) : " +
                "window.InkNative.onAnchorShown(JSON.stringify({id:$id,ok:false}))"
        }, 12000) ?: return false
        return o.optBoolean("ok", false)
    }

    /** 查询锚点是否在当前可见页。 */
    private suspend fun queryAnchorVisible(anchor: String): Boolean {
        val o = jsRequest({ id ->
            "window.InkReader && window.InkReader.requestIsAnchorVisible ? " +
                "window.InkReader.requestIsAnchorVisible($id, ${JSONObject.quote(anchor)}) : " +
                "window.InkNative.onAnchorShown(JSON.stringify({id:$id,ok:false}))"
        }, 4000) ?: return false
        return o.optBoolean("ok", false)
    }

    /** 取当前屏幕位置对应的朗读起点（本章第几段）。 */
    private suspend fun requestViewStart(): ViewStart? {
        val o = jsRequest({ id ->
            "window.InkReader && window.InkReader.requestViewStart ? " +
                "window.InkReader.requestViewStart($id) : " +
                "window.InkNative.onViewStart(JSON.stringify({id:$id,ok:false}))"
        }) ?: return null
        if (!o.optBoolean("ok", false)) return null
        return ViewStart(
            chapterIndex = o.optInt("chapterIndex", 0),
            unitIndex = o.optInt("unitIndex", 0),
            title = o.optString("title", ""),
        )
    }

    internal fun toggleReadAloud() = readAloud.togglePlayPause()

    internal fun readAloudNext() = readAloud.next()

    internal fun readAloudPrev() = readAloud.prev()

    internal fun stopReadAloud() {
        readAloud.stop()
        readAloudVisible = false
        ReadAloudService.stop(this)
    }

    companion object {
        private const val EXTRA_BOOK_ID = "book_id"
        private const val ASSET_HOST = "inkreader.local"
        private const val HOME_URL = "https://inkreader.local/reader/index.html"

        fun intent(context: Context, bookId: String): Intent =
            Intent(context, ReaderActivity::class.java).putExtra(EXTRA_BOOK_ID, bookId)
    }
}

enum class ReaderPanel { None, Toc, Settings, Bookmarks, Brightness, ReadAloud }
