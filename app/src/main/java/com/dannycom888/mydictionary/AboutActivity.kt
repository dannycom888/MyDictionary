package com.dannycom888.mydictionary

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast

/**
 * 关于 / About — same pattern as his other apps (My Notepad, MyLRC Auto):
 * app name, version, WeChat ID (tap to copy) and the shared WeChat QR.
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
        setContentView(root)
    }

    companion object {
        const val WECHAT_ID = "danny441882"
    }
}
