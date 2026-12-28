package com.concerto.app

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val text = TextView(this).apply {
            text = intent.getStringExtra("trace")
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(pad, pad * 3, pad, pad * 3)
        }
        setContentView(ScrollView(this).apply { addView(text) })
    }
}
