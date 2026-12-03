package com.dannycom888.mydictionary

import android.app.Activity
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Results page: one WebView stacking every enabled dictionary's entry for
 * the word, in management order, each under its dictionary's name.
 *
 * v1.0.3: dictionaries are looked up IN PARALLEL (fixed pool) and each
 * section is filled into its pre-created placeholder as soon as THAT
 * dictionary finishes — the user sees the first results immediately
 * instead of waiting for the slowest dictionary. All background paths
 * catch Throwable (an OutOfMemoryError must degrade, not kill the
 * process), and the WebView is stopped + destroyed in onDestroy with
 * every UI post guarded by the destroyed flag.
 *
 * v1.0.5: no dead ends, silently — 「发音」 with no audio anywhere
 * speaks the headword with TTS (no toast, per user), and 「朗读选中」
 * with an empty selection reads the headword too. MDX "@@@LINK="
 * redirect stubs are followed inside MDictReader.lookup.
 *
 * v1.0.7 (diagnostic only): each lookup leaves breadcrumb markers in
 * /MyDictionary/lookup-trace.txt via [LookupTrace]; lookup and render
 * behavior are otherwise unchanged.
 *
 * Resource serving: relative references inside entry HTML are rewritten to
 * https://dict.local/<dictIndex>/<name> and intercepted here, resolved
 * from the dictionary's loose folder files first, then its paired .mdd.
 * sound:// links play audio from AudioLib .mdd libraries / the dict .mdd.
 * entry:// (and bword://) links start a fresh lookup of the linked word.
 */
class EntryActivity : Activity(), TextToSpeech.OnInitListener {

    companion object {
        const val EXTRA_WORD = "word"
        private const val RES_HOST = "https://dict.local/"
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var webView: WebView
    private lateinit var statusText: TextView
    private lateinit var strings: UiStrings.S
    private var word: String = ""
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var player: MediaPlayer? = null

    @Volatile
    private var dictsInOrder: List<DictHandle> = emptyList()

    @Volatile
    private var destroyed = false
    private var lookupPool: java.util.concurrent.ExecutorService? = null

    // Progressive rendering state — main thread only.
    private var pageReady = false
    private val pendingFills = ArrayList<Pair<Int, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        strings = UiStrings.s(this)
        word = intent.getStringExtra(EXTRA_WORD)?.trim() ?: ""
        title = word
        tts = TextToSpeech(this, this)

        val root = verticalLayout()
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(textView(word, 20f, bold = true))
        bar.addView(button(strings.speak) { speakWord() })
        bar.addView(button(strings.pronounce) { playWordAudio() })
        bar.addView(button(strings.readSelection) { speakSelection() })
        root.addView(bar)

        statusText = textView(strings.entryLoading, 14f)
        root.addView(statusText)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.loadWithOverviewMode = false
            webViewClient = DictWebViewClient()
        }
        root.addView(webView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        loadEntries()
    }

    override fun onDestroy() {
        destroyed = true
        try { lookupPool?.shutdownNow() } catch (t: Throwable) { /* ignore */ }
        try {
            webView.stopLoading()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        } catch (t: Throwable) { /* already gone */ }
        try { tts?.shutdown() } catch (t: Throwable) { /* ignore */ }
        try { player?.release() } catch (t: Throwable) { /* ignore */ }
        super.onDestroy()
    }

    private fun alive(): Boolean = !destroyed && !isFinishing && !isDestroyed

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
    }

    private fun loadEntries() {
        thread(name = "dict-lookup-setup") {
            val handles = try {
                Library.enabledHandles(this)
            } catch (t: Throwable) {
                emptyList()
            }
            dictsInOrder = handles
            // v1.0.7 diagnostic: fresh breadcrumb trace for this lookup.
            LookupTrace.begin(word, handles.size)
            handler.post {
                if (!alive()) return@post
                if (handles.isEmpty()) {
                    statusText.text = strings.noEnabled()
                    val emptyPage = buildPage("")
                    LookupTrace.append("RENDER chars=${emptyPage.length}")
                    webView.loadDataWithBaseURL(RES_HOST, emptyPage, "text/html", "utf-8", null)
                    LookupTrace.append("COMPLETE")
                    return@post
                }
                // Skeleton page first: ordered placeholders, filled as
                // each dictionary's lookup completes.
                val skeleton = buildSkeleton(handles)
                LookupTrace.append("RENDER chars=${skeleton.length}")
                webView.loadDataWithBaseURL(
                    RES_HOST, skeleton, "text/html", "utf-8", null)
                startParallelLookup(handles)
            }
        }
    }

    private fun startParallelLookup(handles: List<DictHandle>) {
        val total = handles.size
        val done = AtomicInteger(0)
        val found = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(minOf(4, total)) { r ->
            Thread(r, "dict-lookup").apply { isDaemon = true }
        }
        lookupPool = pool
        handles.forEachIndexed { idx, handle ->
            pool.execute {
                // v1.0.7 diagnostic breadcrumbs (never affect the lookup).
                LookupTrace.append("BEGIN ${handle.name}")
                val entry: String? = try {
                    handle.reader?.lookup(word)
                } catch (t: Throwable) {
                    null // one broken dictionary must not kill the page
                }
                LookupTrace.append("DONE ${handle.name} chars=${entry?.length ?: -1}")
                val filledHtml: String? = entry?.let {
                    try { rewriteRefs(it, idx) } catch (t: Throwable) { null }
                }
                if (filledHtml != null) found.incrementAndGet()
                val d = done.incrementAndGet()
                handler.post {
                    if (!alive()) return@post
                    if (filledHtml != null) fillSection(idx, filledHtml)
                    statusText.text = if (d >= total) {
                        if (found.get() == 0) strings.notFound(word)
                        else strings.foundStatus(found.get(), total, word)
                    } else {
                        strings.progress(d, total, found.get())
                    }
                    if (d >= total) LookupTrace.append("COMPLETE")
                }
            }
        }
        pool.shutdown()
    }

    /** Fill one dictionary's placeholder; queued until the page exists. */
    private fun fillSection(idx: Int, entryHtml: String) {
        if (!pageReady) {
            pendingFills.add(idx to entryHtml)
            return
        }
        // v1.0.7 diagnostic: mark each progressive section injection.
        LookupTrace.append(
            "RENDER ${dictsInOrder.getOrNull(idx)?.name ?: "?"} chars=${entryHtml.length}")
        try {
            webView.evaluateJavascript(
                "document.getElementById('sec-$idx').innerHTML = " +
                    JSONObject.quote(entryHtml) + ";", null)
        } catch (t: Throwable) { /* view going away */ }
    }

    private fun flushPendingFills() {
        pageReady = true
        val queued = pendingFills.toList()
        pendingFills.clear()
        for ((idx, html) in queued) fillSection(idx, html)
    }

    private fun buildSkeleton(handles: List<DictHandle>): String {
        val body = StringBuilder()
        handles.forEachIndexed { idx, handle ->
            body.append("<div class=\"dictname\">")
                .append(escapeHtml(handle.name))
                .append("</div><div class=\"entry\" id=\"sec-")
                .append(idx).append("\"></div>")
        }
        return buildPage(body.toString())
    }

    private fun buildPage(body: String): String = """
        <!DOCTYPE html><html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
          body { font-family: sans-serif; margin: 8px; word-wrap: break-word; }
          .dictname { background: #2f5d8a; color: #fff; padding: 6px 10px;
                       font-size: 17px; font-weight: bold; margin: 14px 0 6px 0;
                       border-radius: 4px; }
          .entry { font-size: 16px; line-height: 1.5; }
          img { max-width: 100%; height: auto; }
        </style></head><body>$body</body></html>
    """.trimIndent()

    /** Point relative src/href at this dictionary's intercepted namespace. */
    private fun rewriteRefs(html: String, dictIdx: Int): String {
        val re = Regex("""(src|href)\s*=\s*(["'])(.*?)\2""", RegexOption.IGNORE_CASE)
        return re.replace(html) { m ->
            val attr = m.groupValues[1]
            val quote = m.groupValues[2]
            val value = m.groupValues[3].trim()
            val lower = value.lowercase()
            val keep = value.isEmpty() || value.startsWith("#") ||
                lower.startsWith("data:") || lower.startsWith("javascript:") ||
                lower.contains("://")
            if (keep) {
                m.value
            } else {
                val path = value.replace('\\', '/').trimStart('/')
                "$attr=$quote$RES_HOST$dictIdx/$path$quote"
            }
        }
    }

    private fun speakWord() {
        val engine = tts
        if (engine == null || !ttsReady) {
            Toast.makeText(this, strings.ttsNotReady, Toast.LENGTH_SHORT).show()
            return
        }
        speakRuns(engine, TtsRuns.split(word))
    }

    /**
     * 「朗读选中」: read the whole current WebView selection aloud.
     * v1.0.5: with NO selection this is not a dead end — it reads the
     * headword itself, exactly like 「朗读」.
     */
    private fun speakSelection() {
        val engine = tts
        if (engine == null || !ttsReady) {
            Toast.makeText(this, strings.ttsNotReady, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            webView.evaluateJavascript("window.getSelection().toString()") { result ->
                if (!alive()) return@evaluateJavascript
                val selected = try {
                    if (result == null || result == "null") ""
                    else org.json.JSONArray("[$result]").getString(0)
                } catch (t: Throwable) {
                    ""
                }.trim()
                if (selected.isEmpty()) {
                    speakWord()
                } else {
                    speakRuns(engine, TtsRuns.split(selected))
                }
            }
        } catch (t: Throwable) {
            speakWord()
        }
    }

    /**
     * Speak language runs in order: first run flushes whatever is
     * playing, the rest queue. Each run gets its matching voice; if a
     * needed voice's language data is unavailable, say so instead of
     * failing silently.
     */
    private fun speakRuns(engine: TextToSpeech, runs: List<TtsRuns.Run>) {
        if (runs.isEmpty()) return
        try {
            engine.stop()
            var first = true
            for ((i, run) in runs.withIndex()) {
                val locale = if (run.cjk) Locale.SIMPLIFIED_CHINESE else Locale.US
                val avail = try { engine.isLanguageAvailable(locale) } catch (t: Throwable) { -1 }
                if (avail < TextToSpeech.LANG_AVAILABLE) {
                    Toast.makeText(this, strings.ttsLangUnavailable, Toast.LENGTH_LONG).show()
                    if (first) return
                    continue
                }
                engine.language = locale
                val mode = if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                engine.speak(run.text, mode, null, "run-$i")
                first = false
            }
        } catch (t: Throwable) {
            Toast.makeText(this, strings.ttsNotReady, Toast.LENGTH_SHORT).show()
        }
    }

    private fun playWordAudio() {
        thread(name = "dict-audio") {
            val bytes = try {
                Library.findAudio(word, dictsInOrder)
            } catch (t: Throwable) {
                null
            }
            handler.post {
                if (!alive()) return@post
                if (bytes == null) {
                    // v1.0.5: no dead end, and no toast (user: 「不用提示，
                    // 直接读出」) — when no pronunciation audio exists
                    // anywhere, just speak the headword with TTS.
                    speakWord()
                } else {
                    playBytes(bytes, "mp3")
                }
            }
        }
    }

    private fun playBytes(bytes: ByteArray, ext: String) {
        try {
            player?.release()
            val file = File(cacheDir, "pronunciation.$ext")
            file.writeBytes(bytes)
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                start()
            }
        } catch (t: Throwable) {
            if (alive()) {
                Toast.makeText(this, strings.audioFailed(t.message), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private inner class DictWebViewClient : WebViewClient() {
        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (alive()) flushPendingFills()
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val url = request?.url ?: return false
            return handleUrl(url)
        }

        @Deprecated("deprecated in API 24, kept for clarity")
        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
            val parsed = url?.let { Uri.parse(it) } ?: return false
            return handleUrl(parsed)
        }

        private fun handleUrl(url: Uri): Boolean {
            val scheme = url.scheme?.lowercase() ?: return false
            return when (scheme) {
                "entry", "bword", "mdict" -> {
                    val raw = url.toString().substringAfter("://", "")
                    val target = try {
                        URLDecoder.decode(raw.substringBefore('#'), "UTF-8").trim()
                    } catch (t: Throwable) { "" }
                    if (target.isNotEmpty() && !target.startsWith("#")) {
                        try { Library.addHistory(this@EntryActivity, target) } catch (t: Throwable) { /* ignore */ }
                        startActivity(Intent(this@EntryActivity, EntryActivity::class.java).apply {
                            putExtra(EXTRA_WORD, target)
                        })
                    }
                    true
                }
                "sound" -> {
                    val raw = url.toString().substringAfter("://", "")
                    val name = try {
                        URLDecoder.decode(raw.substringBefore('#'), "UTF-8").trim()
                    } catch (t: Throwable) { "" }
                    thread(name = "dict-sound") {
                        val bytes = try {
                            Library.findAudio(name, dictsInOrder)
                        } catch (t: Throwable) {
                            null
                        }
                        handler.post {
                            if (!alive()) return@post
                            if (bytes != null) {
                                val ext = name.substringAfterLast('.', "mp3").lowercase()
                                    .takeIf { it in setOf("mp3", "wav", "ogg", "m4a", "spx", "amr") } ?: "mp3"
                                playBytes(bytes, ext)
                            } else {
                                Toast.makeText(this@EntryActivity, strings.audioNotFound, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    true
                }
                "http", "https" -> url.host == "dict.local"
                else -> true // block everything else (file://, content://, intents…)
            }
        }

        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            return try {
                val url = request?.url?.toString() ?: return null
                if (!url.startsWith(RES_HOST)) return null
                val rest = url.removePrefix(RES_HOST).substringBefore('?').substringBefore('#')
                val idx = rest.substringBefore('/').toIntOrNull() ?: return notFound()
                val name = URLDecoder.decode(rest.substringAfter('/', ""), "UTF-8")
                val handle = dictsInOrder.getOrNull(idx) ?: return notFound()
                val bytes = try { handle.resource(name) } catch (t: Throwable) { null }
                    ?: return notFound()
                WebResourceResponse(mimeFor(name), null, ByteArrayInputStream(bytes))
            } catch (t: Throwable) {
                notFound()
            }
        }

        private fun notFound() =
            WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

        private fun mimeFor(name: String): String =
            when (name.substringAfterLast('.', "").lowercase()) {
                "css" -> "text/css"
                "js" -> "text/javascript"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "gif" -> "image/gif"
                "svg" -> "image/svg+xml"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "ogg", "spx" -> "audio/ogg"
                "m4a" -> "audio/mp4"
                "html", "htm" -> "text/html"
                else -> "application/octet-stream"
            }
    }

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
