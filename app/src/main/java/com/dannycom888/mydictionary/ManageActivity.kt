package com.dannycom888.mydictionary

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView

/**
 * 词典管理 — list dictionaries with total size, enable/disable switch and
 * up/down reorder. Order + enabled state persist (Library prefs) and drive
 * both suggestion merging and the results page section order.
 */
class ManageActivity : Activity() {

    private lateinit var listView: ListView
    private lateinit var adapter: DictAdapter
    private lateinit var strings: UiStrings.S

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        strings = UiStrings.s(this)
        title = strings.manage
        val root = verticalLayout()
        root.addView(textView(strings.manage, 20f, bold = true))
        root.addView(textView(
            strings.manageIntro(Storage.rootDir().absolutePath), 13f))
        listView = ListView(this)
        adapter = DictAdapter()
        listView.adapter = adapter
        root.addView(listView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(button(strings.rescan) {
            Thread { Library.rescan(this) }.start()
            // give the scan a moment, then refresh
            listView.postDelayed({ adapter.notifyDataSetChanged() }, 600)
        })
        setContentView(root)
    }

    private inner class DictAdapter : BaseAdapter() {
        override fun getCount(): Int = Library.handles.size
        override fun getItem(position: Int): DictHandle = Library.handles[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val handle = getItem(position)
            val row = LinearLayout(this@ManageActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            val texts = LinearLayout(this@ManageActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            texts.addView(TextView(this@ManageActivity).apply {
                text = handle.name
                textSize = 17f
            })
            texts.addView(TextView(this@ManageActivity).apply {
                text = formatSize(handle.size) +
                    (handle.loadError?.let { " · ${strings.loadFailed}: $it" } ?: "")
                textSize = 13f
            })
            row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val enabledSwitch = Switch(this@ManageActivity).apply {
                isChecked = Library.isEnabled(this@ManageActivity, handle.id)
                setOnCheckedChangeListener { _, checked ->
                    Library.setEnabled(this@ManageActivity, handle.id, checked)
                }
            }
            row.addView(enabledSwitch)
            row.addView(button("↑") {
                Library.move(this@ManageActivity, position, -1)
                notifyDataSetChanged()
            })
            row.addView(button("↓") {
                Library.move(this@ManageActivity, position, +1)
                notifyDataSetChanged()
            })
            return row
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format("%.2f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format("%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
