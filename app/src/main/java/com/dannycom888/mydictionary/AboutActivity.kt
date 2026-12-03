package com.dannycom888.mydictionary

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * 关于 / About — same pattern as his other apps (My Notepad, MyLRC Auto):
 * app name, version, WeChat ID (tap to copy) and the shared WeChat QR.
 *
 * v1.0.7 (diagnostic): a 「崩溃日志」 button shows the mirrored crash
 * log from /MyDictionary/crash-last.txt (scrollable, shareable as
 * plain text); 「暂无记录」 when there is none.
 */
class AboutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val strings = UiStrings.s(this)
        title = strings.about

        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (t: Throwable) {
            ""
        }

        val root = verticalLayout()
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.addView(textView(strings.appTitle, 22f, bold = true).apply {
            gravity = Gravity.CENTER
        })
        root.addView(textView(strings.version(version), 15f).apply {
            gravity = Gravity.CENTER
        })

        val wechat = textView(strings.wechatLine(WECHAT_ID), 16f, bold = true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener {
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("WeChat", WECHAT_ID))
                    Toast.makeText(this@AboutActivity, strings.copied, Toast.LENGTH_SHORT).show()
                } catch (t: Throwable) {
                    // clipboard unavailable — the ID stays visible to copy by hand
                }
            }
        }
        root.addView(wechat)

        val qr = ImageView(this).apply {
            setImageResource(R.drawable.wechat_qr)
            adjustViewBounds = true
        }
        val qrSize = dp(220)
        root.addView(qr, LinearLayout.LayoutParams(qrSize, qrSize).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(12)
        })

        val crashBtn = button(strings.crashLog) { showCrashLog(strings) }
        root.addView(crashBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(16)
        })
        setContentView(root)
    }

    /** Show /MyDictionary/crash-last.txt in a scrollable dialog, or 暂无记录. */
    private fun showCrashLog(strings: UiStrings.S) {
        val content = try {
            val f = File(Storage.rootDir(), MyDictApp.CRASH_FILE)
            if (f.isFile && f.length() > 0) f.readText() else null
        } catch (t: Throwable) {
            null
        }
        if (content.isNullOrBlank()) {
            AlertDialog.Builder(this)
                .setTitle(strings.crashLog)
                .setMessage(strings.crashLogNone)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val text = TextView(this).apply {
            setText(content)
            textSize = 12f
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setTextIsSelectable(true)
        }
        AlertDialog.Builder(this)
            .setTitle(strings.crashLog)
            .setView(ScrollView(this).apply { addView(text) })
            .setPositiveButton(strings.share) { _, _ ->
                try {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, content)
                    }
                    startActivity(Intent.createChooser(send, strings.share))
                } catch (t: Throwable) {
                    // no share target — the log stays visible in the dialog
                }
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    companion object {
        const val WECHAT_ID = "danny441882"
    }
}
