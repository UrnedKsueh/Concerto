package com.concerto.app

import android.app.Activity
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** One effect in the finder. [run] opens the effect, the same as picking it from the Effect menu. */
class EffectEntry(val name: String, val run: () -> Unit)

/** The effects that match [query], names that start with it first and then names that contain it. An empty query keeps everything. */
fun filterEffects(entries: List<EffectEntry>, query: String): List<EffectEntry> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return entries
    return entries.filter { it.name.lowercase().startsWith(q) } +
        entries.filter { it.name.lowercase().contains(q) && !it.name.lowercase().startsWith(q) }
}

/** Puts [name] first in a recent list kept as one "|" separated string, without repeats, and keeps at most [max]. */
fun pushRecent(list: String, name: String, max: Int = 6): String =
    (listOf(name) + list.split("|").filter { it.isNotBlank() && it != name }).take(max).joinToString("|")

/**
 * A search box over every effect. Typing narrows the list, and with an empty box the effects used lately come first.
 * It is the quickest way to reach any effect, and on a phone it is the way to reach all of them.
 */
fun showEffectSearch(act: Activity, entries: List<EffectEntry>, recent: List<String>) {
    val dc = dialogContext(act)
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val list = LinearLayout(dc).apply { orientation = LinearLayout.VERTICAL }
    lateinit var dialog: android.app.AlertDialog

    fun row(e: EffectEntry): TextView = TextView(dc).apply {
        text = e.name
        textSize = 16f
        setPadding(dp(4), dp(12), dp(4), dp(12))
        setOnClickListener {
            dialog.dismiss()
            e.run()
        }
    }

    fun fill(query: String) {
        list.removeAllViews()
        val q = query.trim().lowercase()
        val shown: List<EffectEntry>
        if (q.isEmpty()) {
            val byName = entries.associateBy { it.name }
            val last = recent.mapNotNull { byName[it] }
            if (last.isNotEmpty()) {
                list.addView(TextView(dc).apply {
                    text = "Recent"
                    textSize = 12f
                    setTextColor(C.DIM)
                    setPadding(dp(4), dp(6), 0, dp(2))
                })
                for (e in last) list.addView(row(e))
                list.addView(TextView(dc).apply {
                    text = "All effects"
                    textSize = 12f
                    setTextColor(C.DIM)
                    setPadding(dp(4), dp(14), 0, dp(2))
                })
            }
            shown = entries
        } else {
            shown = filterEffects(entries, q)
        }
        for (e in shown) list.addView(row(e))
        if (shown.isEmpty()) {
            list.addView(TextView(dc).apply {
                text = "No effect matches that."
                textSize = 14f
                setTextColor(C.DIM)
                setPadding(dp(4), dp(12), 0, dp(12))
            })
        }
    }

    val box = EditText(dc).apply {
        hint = "Search effects"
        textSize = 16f
        setSingleLine(true)
        setTextColor(C.TEXT)
        setHintTextColor(C.DIM)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = fill(s?.toString() ?: "")
        })
    }
    fill("")
    val col = LinearLayout(dc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(4), dp(22), 0)
        addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(ScrollView(dc).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320)).apply { topMargin = dp(8) })
    }
    dialog = dlgBuilder(act).setTitle("Find effect").setView(col).setNegativeButton("Close", null).create()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    dialog.show()
    box.requestFocus()
}
