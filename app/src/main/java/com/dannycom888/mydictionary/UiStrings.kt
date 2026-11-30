package com.dannycom888.mydictionary

import android.content.Context

/**
 * Central UI strings for the 中 / EN chrome toggle (v1.0.3).
 * Only app chrome lives here — dictionary names, entry content,
 * headwords, user input and history words are never translated.
 * Default is 中文； the choice persists in SharedPreferences.
 */
object UiStrings {

    enum class Lang { ZH, EN }

    private const val PREFS = "ui"
    private const val KEY_LANG = "lang"

    fun parseLang(raw: String?): Lang = if (raw == "en") Lang.EN else Lang.ZH

    fun lang(context: Context): Lang =
        parseLang(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LANG, null))

    fun setLang(context: Context, lang: Lang) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LANG, if (lang == Lang.EN) "en" else "zh")
            .apply()
    }

    /** All chrome strings for one language. Pure data — unit-testable. */
    data class S(
        val appTitle: String,
        val searchHint: String,
        val lookup: String,
        val manage: String,
        val rescan: String,
        val scanning: String,
        val history: String,
        val clearHistory: String,
        val accessHint: String,
        val grantAllFiles: String,
        val grantStorage: String,
        val pickFolder: String,
        val manageIntroSuffix: String,
        val loadFailed: String,
        val about: String,
        val copied: String,
        val speak: String,
        val pronounce: String,
        val readSelection: String,
        val selectFirst: String,
        val ttsLangUnavailable: String,
        val entryLoading: String,
        val ttsNotReady: String,
        val noAudioUseSpeak: String,
        val audioNotFound: String,
    ) {
        fun noDicts(path: String): String = if (isZh)
            "还没有找到词典。\n请把词典文件夹拷进 $path/Dicts/，把发音库（.mdd）放进 AudioLib/，然后点「重新扫描」。"
        else
            "No dictionaries found yet.\nCopy dictionary folders into $path/Dicts/ and pronunciation libraries (.mdd) into AudioLib/, then tap Rescan."

        fun loaded(n: Int, audioCount: Int, backend: String): String {
            val base = if (isZh) "已加载 $n 本词典" else "$n dictionaries loaded"
            val audio = if (audioCount > 0)
                (if (isZh) "，发音库 $audioCount 个" else ", $audioCount pronunciation libraries") else ""
            val src = if (backend.isNotEmpty())
                (if (isZh) "（来源：$backend）" else " (source: $backend)") else ""
            return base + audio + src
        }

        fun foundToast(n: Int): String =
            if (isZh) "已找到 $n 本词典" else "Found $n dictionaries"

        fun manageIntro(path: String): String = if (isZh)
            "词典在 $path/Dicts/，发音库在 AudioLib/。顺序就是查词结果的显示顺序。"
        else
            "Dictionaries live in $path/Dicts/, pronunciation libraries in AudioLib/. This order is the order of lookup results."

        fun noEnabled(): String = if (isZh)
            "没有启用的词典，请先在「词典管理」里启用。"
        else
            "No dictionaries are enabled. Enable some in Dictionaries first."

        fun notFound(word: String): String = if (isZh)
            "「$word」在已启用的词典里都没有查到。"
        else
            "\"$word\" was not found in any enabled dictionary."

        fun progress(done: Int, total: Int, found: Int): String = if (isZh)
            "已查到 $found 本（$done/$total）…"
        else
            "Found in $found so far ($done/$total)…"

        fun foundStatus(found: Int, total: Int, word: String): String = if (isZh)
            "在 $found 本词典里查到「$word」"
        else
            "Found \"$word\" in $found of $total dictionaries"

        fun audioFailed(msg: String?): String = if (isZh)
            "音频播放失败：$msg"
        else
            "Audio playback failed: $msg"

        fun version(v: String): String = if (isZh) "版本 $v" else "Version $v"

        fun wechatLine(id: String): String = if (isZh) "微信：$id" else "WeChat: $id"

        val isZh: Boolean get() = appTitle == "我的字典"
    }

    fun stringsFor(lang: Lang): S = when (lang) {
        Lang.ZH -> S(
            appTitle = "我的字典",
            searchHint = "输入英文或中文查词",
            lookup = "查词",
            manage = "词典管理",
            rescan = "重新扫描",
            scanning = "正在扫描词典…",
            history = "历史记录",
            clearHistory = "清除历史",
            accessHint = "提示：要读取文件管理器拷进 MyDictionary 的词典，需要「全部文件访问」权限，或在下面选一次 MyDictionary 文件夹。",
            grantAllFiles = "授予全部文件访问",
            grantStorage = "授予存储权限",
            pickFolder = "选择 MyDictionary 文件夹",
            manageIntroSuffix = "",
            loadFailed = "读取失败",
            about = "关于",
            copied = "已复制",
            speak = "🔊 朗读",
            pronounce = "发音",
            readSelection = "朗读选中",
            selectFirst = "请先在词条里长按选中一段文字",
            ttsLangUnavailable = "这个语言的朗读语音不可用，请先在系统设置里安装语音数据",
            entryLoading = "正在查词…",
            ttsNotReady = "朗读还没准备好",
            noAudioUseSpeak = "发音库里没有这个词的音频，用「朗读」试试",
            audioNotFound = "没有找到这个发音",
        )
        Lang.EN -> S(
            appTitle = "My Dictionary",
            searchHint = "Type an English or Chinese word",
            lookup = "Look up",
            manage = "Dictionaries",
            rescan = "Rescan",
            scanning = "Scanning dictionaries…",
            history = "History",
            clearHistory = "Clear history",
            accessHint = "Tip: reading dictionaries copied into MyDictionary with a file manager needs All-files access, or pick the MyDictionary folder below once.",
            grantAllFiles = "Grant all-files access",
            grantStorage = "Grant storage permission",
            pickFolder = "Pick MyDictionary folder",
            manageIntroSuffix = "",
            loadFailed = "load failed",
            about = "About",
            copied = "Copied",
            speak = "🔊 Speak",
            pronounce = "Pronunciation",
            readSelection = "Read selection",
            selectFirst = "Long-press to select text in the entry first",
            ttsLangUnavailable = "TTS voice for this language is unavailable — install voice data in system settings first",
            entryLoading = "Looking up…",
            ttsNotReady = "Text-to-speech is not ready yet",
            noAudioUseSpeak = "No audio for this word in the pronunciation libraries — try Speak",
            audioNotFound = "No audio found for this sound",
        )
    }

    fun s(context: Context): S = stringsFor(lang(context))

    /** Translate the internal backend tag for display in EN mode. */
    fun backendDisplay(context: Context, backend: String): String {
        if (lang(context) == Lang.ZH) return backend
        return when (backend) {
            "全部文件访问" -> "All-files access"
            "已选择的文件夹" -> "Picked folder"
            "直接读取" -> "Direct read"
            else -> backend
        }
    }
}
