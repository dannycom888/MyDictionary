package com.dannycom888.mydictionary

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

fun Activity.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Activity.textView(text: String, sizeSp: Float = 16f, bold: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        textSize = sizeSp
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }

fun Activity.button(text: String, onClick: (View) -> Unit): Button =
    Button(this).apply {
        this.text = text
        setOnClickListener(onClick)
    }

fun Activity.verticalLayout(): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
    }

fun headerRow(activity: Activity, title: String): LinearLayout =
    LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(activity.textView(title, 20f, bold = true))
    }
