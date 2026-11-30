package com.dannycom888.mydictionary

import android.app.Activity
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLDecoder
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Results page: one WebView stacking every enabled dictionary's entry for
 * the word, in management order, each under its dictionary's name.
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
    private var word: String = ""
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var player: MediaPlayer? = null
    private var dictsInOrder: List<DictHandle> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        word = intent.getStringExtra(EXTRA_WORD)?.trim() ?: ""
        title = word
        tts = TextToSpeech(this, this)

        val root = verticalLayout()
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(textView(word, 20f, bold = true))
        bar.addView(button("🔊 朗读") { speakWord() })
        bar.addView(button("发音") { playWordAudio() })
        root.addView(bar)

        statusText = textView("正在查词…", 14f)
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
        tts?.shutdown()
        player?.release()
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
    }

    private fun loadEntries() {
        thread {
            dictsInOrder = Library.enabledHandles(this)
            val sections = StringBuilder()
            var found = 0
            dictsInOrder.forEachIndexed { idx, handle ->
                val html = try {
                    handle.reader?.lookup(word)
                } catch (e: Exception) {
                    null
                }
                if (html != null) {
                    found++
                    sections.append("<div class=\"dictname\">")
                        .append(escapeHtml(handle.name))
                        .append("</div><div class=\"entry\">")
                        .append(rewriteRefs(html, idx))
                        .append("</div>")
                }
            }
            val page = buildPage(sections.toString())
            handler.post {
                statusText.text = when {
                    dictsInOrder.isEmpty() -> "没有启用的词典，请先在「词典管理」里启用。"
                    found == 0 -> "「$word」在已启用的词典里都没有查到。"
                    else -> "在 $found 本词典里查到「$word」"
                }
                webView.loadDataWithBaseURL(RES_HOST, page, "text/html", "utf-8", null)
            }
        }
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
            Toast.makeText(this, "朗读还没准备好", Toast.LENGTH_SHORT).show()
            return
        }
        val isChinese = word.any { it.code in 0x4E00..0x9FFF }
        engine.language = if (isChinese) Locale.SIMPLIFIED_CHINESE else Locale.US
        engine.speak(word, TextToSpeech.QUEUE_FLUSH, null, "word")
    }

    private fun playWordAudio() {
        thread {
            val bytes = Library.findAudio(word, dictsInOrder)
            handler.post {
                if (bytes == null) {
                    Toast.makeText(this, "发音库里没有这个词的音频，用「朗读」试试", Toast.LENGTH_SHORT).show()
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
        } catch (e: Exception) {
            Toast.makeText(this, "音频播放失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private inner class DictWebViewClient : WebViewClient() {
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
                    val target = URLDecoder.decode(raw.substringBefore('#'), "UTF-8").trim()
                    if (target.isNotEmpty() && !target.startsWith("#")) {
                        Library.addHistory(this@EntryActivity, target)
                        startActivity(Intent(this@EntryActivity, EntryActivity::class.java).apply {
                            putExtra(EXTRA_WORD, target)
                        })
                    }
                    true
                }
                "sound" -> {
                    val raw = url.toString().substringAfter("://", "")
                    val name = URLDecoder.decode(raw.substringBefore('#'), "UTF-8").trim()
                    thread {
                        val bytes = Library.findAudio(name, dictsInOrder)
                        handler.post {
                            if (bytes != null) {
                                val ext = name.substringAfterLast('.', "mp3").lowercase()
                                    .takeIf { it in setOf("mp3", "wav", "ogg", "m4a", "spx", "amr") } ?: "mp3"
                                playBytes(bytes, ext)
                            } else {
                                Toast.makeText(this@EntryActivity, "没有找到这个发音", Toast.LENGTH_SHORT).show()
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
            val url = request?.url?.toString() ?: return null
            if (!url.startsWith(RES_HOST)) return null
            val rest = url.removePrefix(RES_HOST).substringBefore('?').substringBefore('#')
            val idx = rest.substringBefore('/').toIntOrNull() ?: return notFound()
            val name = URLDecoder.decode(rest.substringAfter('/', ""), "UTF-8")
            val handle = dictsInOrder.getOrNull(idx) ?: return notFound()
            val bytes = try { handle.resource(name) } catch (e: Exception) { null }
                ?: return notFound()
            return WebResourceResponse(mimeFor(name), null, ByteArrayInputStream(bytes))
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
