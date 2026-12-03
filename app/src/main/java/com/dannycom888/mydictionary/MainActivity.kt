package com.dannycom888.mydictionary

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * 我的字典 — home screen: search box with merged as-you-type suggestions
 * from all enabled dictionaries, lookup history, and entry points to
 * dictionary management / folder access.
 */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var searchBox: EditText
    private lateinit var statusText: TextView
    private lateinit var accessBox: LinearLayout
    private lateinit var suggestionList: ListView
    private lateinit var historyList: ListView
    private lateinit var historyTitle: TextView
    private var suggestionAdapter: ArrayAdapter<String>? = null
    private var historyAdapter: ArrayAdapter<String>? = null
    private var suggestSeq = 0
    private lateinit var strings: UiStrings.S

    /** External lookup (from LookupActivity) waiting for the dictionary scan. */
    private var pendingLookup: String? = null
    private var scanCompleted = false

    companion object {
        private const val REQ_PICK_TREE = 1001

        /** Query handed over by LookupActivity (PROCESS_TEXT entry). */
        const val EXTRA_LOOKUP_QUERY = "lookup_query"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        strings = UiStrings.s(this)
        title = strings.appTitle

        val root = verticalLayout()

        // Title row + 中/EN toggle (two small buttons, selected = gold,
        // the convention from his other apps).
        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        titleRow.addView(textView(strings.appTitle, 22f, bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val currentLang = UiStrings.lang(this)
        for ((label, lang) in listOf("中" to UiStrings.Lang.ZH, "EN" to UiStrings.Lang.EN)) {
            val b = button(label) {
                if (UiStrings.lang(this) != lang) {
                    UiStrings.setLang(this, lang)
                    recreate()
                }
            }
            if (lang == currentLang) {
                b.setBackgroundColor(android.graphics.Color.rgb(212, 175, 55))
                b.setTextColor(android.graphics.Color.BLACK)
                b.typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            titleRow.addView(b)
        }
        titleRow.addView(button(strings.about) {
            startActivity(Intent(this, AboutActivity::class.java))
        })
        root.addView(titleRow)

        // v1.0.4: the search bar is the star of this screen — move it
        // down with clear breathing room above it.
        root.addView(View(this), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(30)))

        searchBox = EditText(this).apply {
            hint = "🔍 " + strings.searchHint
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            textSize = 20f
            minHeight = dp(56)
            setHintTextColor(android.graphics.Color.rgb(85, 85, 85))
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(android.graphics.Color.rgb(255, 252, 240))
                setStroke(dp(2), android.graphics.Color.rgb(212, 175, 55))
            }
            elevation = dp(4).toFloat()
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    val w = text.toString().trim()
                    if (w.isNotEmpty()) openWord(w)
                    true
                } else false
            }
        }
        root.addView(searchBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Comfortable space between the search bar and the action row.
        root.addView(View(this), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(14)))

        val buttonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val lookupButton = button(strings.lookup) {
            val w = searchBox.text.toString().trim()
            if (w.isNotEmpty()) openWord(w)
        }
        // Primary action: same gold accent as the search-bar frame.
        lookupButton.setBackgroundColor(android.graphics.Color.rgb(212, 175, 55))
        lookupButton.setTextColor(android.graphics.Color.BLACK)
        lookupButton.typeface = android.graphics.Typeface.DEFAULT_BOLD
        buttonRow.addView(lookupButton)
        buttonRow.addView(button(strings.manage) {
            startActivity(Intent(this, ManageActivity::class.java))
        })
        buttonRow.addView(button(strings.rescan) {
            rescan(showToast = true)
        })
        root.addView(buttonRow)

        statusText = textView("", 13f)
        root.addView(statusText)

        accessBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(accessBox)

        suggestionList = ListView(this)
        suggestionList.setOnItemClickListener { _, _, position, _ ->
            suggestionAdapter?.getItem(position)?.let { openWord(it) }
        }
        root.addView(suggestionList, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        historyTitle = textView(strings.history, 15f, bold = true)
        root.addView(historyTitle)
        historyList = ListView(this)
        historyList.setOnItemClickListener { _, _, position, _ ->
            historyAdapter?.getItem(position)?.let { openWord(it) }
        }
        root.addView(historyList, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(button(strings.clearHistory) {
            Library.clearHistory(this)
            refreshHistory()
        })

        setContentView(root)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                scheduleSuggestions(s?.toString()?.trim() ?: "")
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        // Cold start via the external lookup entry: remember the query;
        // the rescan completion below runs it once dictionaries are in.
        pendingLookup = intent.getStringExtra(EXTRA_LOOKUP_QUERY)
        rescan(showToast = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val query = intent.getStringExtra(EXTRA_LOOKUP_QUERY) ?: return
        if (scanCompleted) {
            performLookup(query)
        } else {
            // A scan is still running; its completion will pick this up.
            pendingLookup = query
        }
    }

    /** Run an external lookup exactly like a submitted in-app query. */
    private fun performLookup(query: String) {
        searchBox.setText(query)
        searchBox.setSelection(query.length)
        openWord(query)
    }

    override fun onResume() {
        super.onResume()
        refreshAccessBox()
        refreshStatus()
        refreshHistory()
    }

    private fun rescan(showToast: Boolean) {
        statusText.text = strings.scanning
        thread {
            Library.rescan(this)
            handler.post {
                refreshStatus()
                refreshAccessBox()
                refreshHistory()
                if (showToast) {
                    Toast.makeText(this, strings.foundToast(Library.handles.size), Toast.LENGTH_SHORT).show()
                }
                scheduleSuggestions(searchBox.text.toString().trim())
                scanCompleted = true
                // v1.0.3 perf: pre-parse enabled dictionaries' key indexes
                // in the background so the first lookup is not the one
                // paying for all of them, one after another.
                Library.warmUp(this@MainActivity)
                pendingLookup?.let { query ->
                    pendingLookup = null
                    performLookup(query)
                }
            }
        }
    }

    private fun refreshStatus() {
        val n = Library.handles.size
        val audio = Library.audioLibNames()
        statusText.text = when {
            n == 0 -> strings.noDicts(Storage.rootDir().absolutePath)
            else -> strings.loaded(
                n, audio.size,
                UiStrings.backendDisplay(this, Library.backendDescription))
        }
    }

    private fun refreshAccessBox() {
        accessBox.removeAllViews()
        val needAccess = !Storage.hasAllFilesAccess(this) && Library.getSafTreeUri(this) == null
        if (!needAccess) return
        accessBox.addView(textView(strings.accessHint, 13f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (Build.VERSION.SDK_INT >= 30) {
            row.addView(button(strings.grantAllFiles) {
                try {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName"),
                    )
                    startActivity(intent)
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            })
        } else {
            row.addView(button(strings.grantStorage) {
                requestPermissions(
                    arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 7)
            })
        }
        row.addView(button(strings.pickFolder) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            startActivityForResult(intent, REQ_PICK_TREE)
        })
        accessBox.addView(row)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_TREE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (e: Exception) {
                // best effort
            }
            Library.setSafTreeUri(this, uri)
            rescan(showToast = true)
        }
    }

    private fun scheduleSuggestions(prefix: String) {
        val seq = ++suggestSeq
        if (prefix.isEmpty()) {
            suggestionAdapter = null
            suggestionList.adapter = null
            suggestionList.visibility = View.GONE
            setHistoryVisible(true)
            return
        }
        handler.postDelayed({
            if (seq != suggestSeq) return@postDelayed
            thread {
                val merged = LinkedHashSet<String>()
                for (h in Library.enabledHandles(this)) {
                    try {
                        // Peek only: suggestions must NEVER trigger key-index
                        // construction (v1.0.8 OOM fix) — dictionaries whose
                        // reader is not built yet are simply skipped.
                        h.peekReader()?.suggestions(prefix, 30)?.let { merged.addAll(it) }
                    } catch (e: Exception) {
                        // skip broken dictionary
                    }
                    if (merged.size >= 40) break
                }
                val list = merged.take(40)
                handler.post {
                    if (seq != suggestSeq) return@post
                    if (list.isEmpty()) {
                        suggestionList.visibility = View.GONE
                        setHistoryVisible(true)
                    } else {
                        suggestionAdapter = ArrayAdapter(
                            this, android.R.layout.simple_list_item_1, list)
                        suggestionList.adapter = suggestionAdapter
                        suggestionList.visibility = View.VISIBLE
                        setHistoryVisible(false)
                    }
                }
            }
        }, 200)
    }

    private fun setHistoryVisible(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        historyTitle.visibility = v
        historyList.visibility = v
    }

    private fun refreshHistory() {
        val items = Library.history(this)
        historyAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
        historyList.adapter = historyAdapter
        historyTitle.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        historyList.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun openWord(word: String) {
        Library.addHistory(this, word)
        startActivity(Intent(this, EntryActivity::class.java).apply {
            putExtra(EntryActivity.EXTRA_WORD, word)
        })
    }
}
