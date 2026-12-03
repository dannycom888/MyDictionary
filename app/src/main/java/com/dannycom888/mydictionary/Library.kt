package com.dannycom888.mydictionary

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.dannycom888.mydictionary.mdict.MDictReader

/** One loaded dictionary: file set + lazily opened readers. */
class DictHandle(val set: DictFileSet) {
    val id: String get() = set.id
    val name: String get() = set.displayName
    val size: Long get() = set.totalSize

    @Volatile
    var loadError: String? = null
        private set

    private val readerDelegate = lazy {
        try {
            MDictReader(set.openMdx(), isMdd = false)
        } catch (e: Exception) {
            loadError = e.message ?: e.toString()
            null
        }
    }

    /** The MDX reader, building its full key index on first access. */
    val reader: MDictReader? get() = readerDelegate.value

    /**
     * Non-initializing peek: the reader if it has ALREADY been built,
     * else null — never triggers construction. Ambient features like
     * typing suggestions must use this: building a key index can cost
     * tens of MB, and doing it on a background thread while the heap
     * is nearly full is exactly how the v1.0.7 OOM crashes happened.
     */
    fun peekReader(): MDictReader? =
        if (readerDelegate.isInitialized()) readerDelegate.value else null

    private val mddReadersDelegate = lazy {
        try {
            set.openMdds().mapNotNull { src ->
                try {
                    MDictReader(src, isMdd = true)
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Readers for ALL of this dictionary's .mdd data volumes, in
     * volume order (base first, then .1, .2, …). Lazily opened as one
     * list; each volume that fails to open is skipped, so a folder
     * with a single .mdd behaves exactly as before.
     */
    val mddReaders: List<MDictReader> get() = mddReadersDelegate.value

    /** Non-initializing peek, same contract as [peekReader]. */
    fun peekMddReaders(): List<MDictReader>? =
        if (mddReadersDelegate.isInitialized()) mddReadersDelegate.value else null

    /** Search the .mdd volumes in order; first hit wins. */
    fun mddResource(name: String): ByteArray? {
        for (r in mddReaders) {
            try {
                r.resource(name)?.let { return it }
            } catch (e: Exception) {
                // keep looking in the next volume
            }
        }
        return null
    }

    fun resource(name: String): ByteArray? {
        // loose file first (BlueDict folders carry .css/.js/.png loose),
        // then the paired .mdd volumes.
        set.looseFile(name)?.let { return it }
        return mddResource(name)
    }
}

/**
 * App-wide dictionary state: scanned handles in user order, enabled set,
 * shared AudioLib pronunciation libraries, lookup history.
 */
object Library {
    private const val PREFS = "library"
    private const val KEY_ORDER = "order"
    private const val KEY_DISABLED = "disabled"
    private const val KEY_SAF_URI = "saf_uri"
    private const val KEY_HISTORY = "history"
    private const val HISTORY_SEP = ""
    private const val HISTORY_MAX = 100

    @Volatile
    var handles: List<DictHandle> = emptyList()
        private set

    @Volatile
    private var audioSources: List<MddSource> = emptyList()

    @Volatile
    private var audioReaders: List<MDictReader>? = null

    @Volatile
    var backendDescription: String = ""
        private set

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getSafTreeUri(context: Context): Uri? =
        prefs(context).getString(KEY_SAF_URI, null)?.let { Uri.parse(it) }

    fun setSafTreeUri(context: Context, uri: Uri?) {
        prefs(context).edit()
            .putString(KEY_SAF_URI, uri?.toString())
            .apply()
        audioReaders = null
    }

    fun isEnabled(context: Context, id: String): Boolean =
        id !in (prefs(context).getStringSet(KEY_DISABLED, emptySet()) ?: emptySet())

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        val p = prefs(context)
        val disabled = HashSet(p.getStringSet(KEY_DISABLED, emptySet()) ?: emptySet())
        if (enabled) disabled.remove(id) else disabled.add(id)
        p.edit().putStringSet(KEY_DISABLED, disabled).apply()
    }

    fun enabledHandles(context: Context): List<DictHandle> =
        handles.filter { isEnabled(context, it.id) }

    /** Rescan storage; applies the persisted user order to the result. */
    @Synchronized
    fun rescan(context: Context) {
        // _.keep placeholders exist only to conjure the folder tree via
        // MediaStore before the app can read storage at all. Once All
        // Files Access or a SAF grant exists they serve no purpose —
        // and on some devices the existence check misses, so every
        // rescan used to drop yet another copy (_ (2).keep, _ (3).keep…).
        if (!Storage.hasAllFilesAccess(context) && getSafTreeUri(context) == null) {
            Storage.ensureFoldersMediaStore(context)
        }
        var sets: List<DictFileSet> = emptyList()
        var audio: List<MddSource> = emptyList()
        var backend = ""
        if (Storage.hasAllFilesAccess(context)) {
            Storage.ensureFoldersDirect()
            // Direct access exists: clean up the _.keep placeholders
            // the MediaStore path created in earlier versions (they
            // multiplied on some devices). SAF path never deletes.
            Storage.deleteStrayKeepPlaceholders()
            val (d, a) = Storage.scanFileBackend()
            sets = d
            audio = a
            backend = "全部文件访问"
        }
        if (sets.isEmpty()) {
            val uri = getSafTreeUri(context)
            if (uri != null) {
                try {
                    val (d, a) = Storage.scanSafBackend(context, uri)
                    if (d.isNotEmpty()) {
                        sets = d
                        audio = a
                        backend = "已选择的文件夹"
                    }
                } catch (e: Exception) {
                    // fall through
                }
            }
        }
        if (sets.isEmpty() && backend.isEmpty()) {
            // Last try: direct files may still be readable on old Android.
            try {
                val (d, a) = Storage.scanFileBackend()
                if (d.isNotEmpty()) {
                    sets = d
                    audio = a
                    backend = "直接读取"
                }
            } catch (e: Exception) {
                // ignored
            }
        }
        backendDescription = backend
        audioSources = audio
        audioReaders = null
        warmUpStarted = false // new handle objects — allow warming again

        val p = prefs(context)
        val savedOrder = (p.getString(KEY_ORDER, "") ?: "")
            .split("\n").filter { it.isNotBlank() }
        val byId = sets.associateBy { it.id }
        val ordered = ArrayList<DictHandle>()
        for (id in savedOrder) {
            byId[id]?.let { ordered.add(DictHandle(it)) }
        }
        for (s in sets) {
            if (ordered.none { it.id == s.id }) ordered.add(DictHandle(s))
        }
        handles = ordered
    }

    @Volatile
    private var warmUpStarted = false

    /**
     * Pre-open the enabled dictionaries' MDX readers on a background
     * thread (v1.0.3 perf): the first lookup used to pay the full
     * key-index parse of every dictionary one after another. Warm-up
     * pays it once at startup instead. Never blocks the UI; failures
     * are recorded on the handle (loadError) exactly as a lazy first
     * open would do.
     *
     * v1.0.8 diet: MDD volumes and the AudioLib libraries are NOT
     * pre-opened anymore — every resident key index eats heap for the
     * whole session, and with a 256 MB heap the full set (12 MDX +
     * all MDD volumes + both audio libraries) left ~15 MB free and
     * the app OOM-crashed on ambient allocations. The first tap that
     * actually needs a volume pays its one-time index build instead.
     */
    fun warmUp(context: Context) {
        if (warmUpStarted) return
        warmUpStarted = true
        val appContext = context.applicationContext
        kotlin.concurrent.thread(name = "dict-warmup", isDaemon = true) {
            for (h in enabledHandles(appContext)) {
                try {
                    h.reader // lazy init = full key-index parse, cached after
                } catch (t: Throwable) {
                    // a broken dictionary must not stop warming the rest
                }
            }
        }
    }

    /** Persist the current handle order (after reorder in management UI). */
    fun saveOrder(context: Context) {
        prefs(context).edit()
            .putString(KEY_ORDER, handles.joinToString("\n") { it.id })
            .apply()
    }

    fun move(context: Context, index: Int, delta: Int) {
        val list = handles.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        handles = list
        saveOrder(context)
    }

    // ---- pronunciation libraries (AudioLib/*.mdd) ----

    @Synchronized
    fun audioReaderList(): List<MDictReader> {
        audioReaders?.let { return it }
        val out = ArrayList<MDictReader>()
        for (src in audioSources) {
            try {
                out.add(MDictReader(src.open(), isMdd = true))
            } catch (e: Exception) {
                // skip unreadable audio library
            }
        }
        audioReaders = out
        return out
    }

    fun audioLibNames(): List<String> = audioSources.map { it.name }

    /** Find pronunciation audio bytes in AudioLib, then in each dict's .mdd volumes. */
    fun findAudio(name: String, dictsInOrder: List<DictHandle>): ByteArray? {
        for (r in audioReaderList()) {
            try {
                r.resource(name)?.let { return it }
            } catch (e: Exception) {
                // keep looking
            }
        }
        for (h in dictsInOrder) {
            try {
                h.mddResource(name)?.let { return it }
            } catch (e: Exception) {
                // keep looking
            }
        }
        return null
    }

    // ---- history ----

    fun history(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_HISTORY, "") ?: ""
        return raw.split(HISTORY_SEP).filter { it.isNotBlank() }
    }

    fun addHistory(context: Context, word: String) {
        val w = word.trim()
        if (w.isEmpty()) return
        val list = history(context).toMutableList()
        list.removeAll { it.equals(w, true) }
        list.add(0, w)
        val trimmed = list.take(HISTORY_MAX)
        prefs(context).edit()
            .putString(KEY_HISTORY, trimmed.joinToString(HISTORY_SEP))
            .apply()
    }

    fun clearHistory(context: Context) {
        prefs(context).edit().remove(KEY_HISTORY).apply()
    }
}
