package com.concerto.app

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView

class WsRow(val name: String, val custom: Boolean)

private class WsScroll(ctx: android.content.Context, val maxH: Int) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
    }
}

/** The Workspaces window. Rows pick a workspace, Reset puts a layout back, and Select applies the pick. */
fun showWorkspacesDialog(
    act: Activity,
    rows: () -> List<WsRow>,
    current: String,
    onSaveNew: (String) -> Boolean,
    onDelete: (String) -> Unit,
    onReset: (String) -> Unit,
    onSelect: (String) -> Unit
) {
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val vc = dialogContext(act)
    val fg = if (C.light) 0xFF1B1F27.toInt() else 0xFFE8ECF4.toInt()
    val dim = if (C.light) 0xFF5C6577.toInt() else 0xFF9AA3B5.toInt()
    val card = if (C.light) 0x12000000 else 0x14FFFFFF
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val match = ViewGroup.LayoutParams.MATCH_PARENT
    var picked = current

    val root = LinearLayout(vc).apply { orientation = LinearLayout.VERTICAL }
    val dlg = dlgBuilder(act).setView(root).create()

    fun tinted(res: Int): android.graphics.drawable.Drawable? =
        act.getDrawable(res)?.mutate()?.also { it.setTint(fg) }

    val top = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(12), dp(8), dp(0))
    }
    top.addView(TextView(vc).apply { text = "Workspaces"; textSize = 20f; setTextColor(fg) }, LinearLayout.LayoutParams(0, wrap, 1f))
    top.addView(ImageButton(vc).apply {
        setImageResource(R.drawable.ic_x)
        setColorFilter(fg, PorterDuff.Mode.SRC_IN)
        background = null
        setOnClickListener { dlg.dismiss() }
    }, LinearLayout.LayoutParams(dp(40), dp(40)))
    root.addView(top)

    val bar = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(0))
    }
    val saveNew = Button(vc).apply {
        text = "Save layout as new workspace"
        isAllCaps = false
        textSize = 12f
        setTextColor(fg)
        background = GradientDrawable().apply { setColor(card); cornerRadius = dp(8).toFloat() }
        setCompoundDrawablesWithIntrinsicBounds(tinted(R.drawable.ic_save), null, null, null)
        compoundDrawablePadding = dp(6)
    }
    val trash = ImageButton(vc).apply {
        setImageResource(R.drawable.ic_trash)
        setColorFilter(fg, PorterDuff.Mode.SRC_IN)
        background = GradientDrawable().apply { setColor(card); cornerRadius = dp(8).toFloat() }
        contentDescription = "Delete workspace"
    }
    bar.addView(saveNew, LinearLayout.LayoutParams(0, dp(44), 1f))
    bar.addView(trash, LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(8) })
    root.addView(bar)

    root.addView(TextView(vc).apply {
        text = "Workspaces allow you to choose different configurations of the Concerto interface. You can also save your own unique configurations as new workspaces."
        textSize = 12f
        setTextColor(dim)
        setPadding(dp(18), dp(10), dp(18), dp(8))
    })

    val list = LinearLayout(vc).apply { orientation = LinearLayout.VERTICAL }
    root.addView(WsScroll(vc, (act.resources.displayMetrics.heightPixels * 0.4).toInt()).apply { addView(list) })

    fun render() {
        list.removeAllViews()
        val all = rows()
        if (all.none { it.name == picked }) picked = all.firstOrNull()?.name ?: ""
        for (r in all) {
            val on = r.name == picked
            val row = LinearLayout(vc).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(2), dp(12), dp(2))
                if (on) setBackgroundColor((C.ACC and 0x00FFFFFF) or 0x40000000)
                setOnClickListener { picked = r.name; render() }
            }
            row.addView(RadioButton(vc).apply {
                isChecked = on
                isClickable = false
                buttonTintList = ColorStateList.valueOf(C.ACC)
            }, LinearLayout.LayoutParams(wrap, wrap))
            row.addView(TextView(vc).apply { text = r.name; textSize = 15f; setTextColor(fg) }, LinearLayout.LayoutParams(0, wrap, 1f))
            row.addView(Button(vc).apply {
                text = "Reset"
                isAllCaps = false
                textSize = 12f
                setTextColor(fg)
                background = GradientDrawable().apply { setColor(card); cornerRadius = dp(6).toFloat() }
                setCompoundDrawablesWithIntrinsicBounds(tinted(R.drawable.ic_reset), null, null, null)
                compoundDrawablePadding = dp(4)
                setOnClickListener { onReset(r.name); android.widget.Toast.makeText(act, r.name + " is back to its default layout.", android.widget.Toast.LENGTH_SHORT).show() }
            }, LinearLayout.LayoutParams(wrap, dp(38)))
            list.addView(row, LinearLayout.LayoutParams(match, dp(52)))
        }
        val custom = all.firstOrNull { it.name == picked }?.custom == true
        trash.isEnabled = custom
        trash.alpha = if (custom) 1f else 0.35f
    }

    saveNew.setOnClickListener {
        showNewWorkspaceDialog(act) { n ->
            val ok = onSaveNew(n)
            if (ok) { picked = n; render() }
            ok
        }
    }
    trash.setOnClickListener {
        val n = picked
        if (rows().any { it.name == n && it.custom }) {
            dlgBuilder(act).setTitle("Delete workspace").setMessage("Delete \"" + n + "\"?")
                .setPositiveButton("Delete") { _, _ -> onDelete(n); render() }
                .setNegativeButton("Cancel", null).show()
        }
    }

    val buttons = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(12))
    }
    buttons.addView(Button(vc).apply {
        text = "Select"
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        backgroundTintList = ColorStateList.valueOf(C.ACC)
        setOnClickListener { dlg.dismiss(); onSelect(picked) }
    })
    buttons.addView(Button(vc, null, android.R.attr.borderlessButtonStyle).apply {
        text = "Cancel"
        isAllCaps = false
        setTextColor(fg)
        setOnClickListener { dlg.dismiss() }
    }, LinearLayout.LayoutParams(wrap, wrap).apply { leftMargin = dp(8) })
    root.addView(buttons)

    render()
    dlg.show()
}

/** The New workspace window. onCreate returns true when the name was accepted, and the window closes. */
fun showNewWorkspaceDialog(act: Activity, onCreate: (String) -> Boolean) {
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val vc = dialogContext(act)
    val fg = if (C.light) 0xFF1B1F27.toInt() else 0xFFE8ECF4.toInt()
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val root = LinearLayout(vc).apply { orientation = LinearLayout.VERTICAL }
    val dlg = dlgBuilder(act).setView(root).create()

    val top = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(12), dp(8), dp(0))
    }
    top.addView(TextView(vc).apply { text = "New workspace"; textSize = 18f; setTextColor(fg) }, LinearLayout.LayoutParams(0, wrap, 1f))
    top.addView(ImageButton(vc).apply {
        setImageResource(R.drawable.ic_x)
        setColorFilter(fg, PorterDuff.Mode.SRC_IN)
        background = null
        setOnClickListener { dlg.dismiss() }
    }, LinearLayout.LayoutParams(dp(40), dp(40)))
    root.addView(top)

    root.addView(TextView(vc).apply {
        text = "Workspace name:"
        textSize = 13f
        setTextColor(fg)
        setPadding(dp(18), dp(10), dp(18), dp(2))
    })
    val et = EditText(vc).apply {
        setText("New")
        setSingleLine()
        setTextColor(fg)
        inputType = InputType.TYPE_CLASS_TEXT
        setSelectAllOnFocus(true)
    }
    root.addView(et, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap).apply { setMargins(dp(18), 0, dp(18), 0) })

    val buttons = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
    }
    buttons.addView(Button(vc).apply {
        text = "Create"
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        backgroundTintList = ColorStateList.valueOf(C.ACC)
        setOnClickListener { if (onCreate(et.text.toString())) dlg.dismiss() }
    })
    buttons.addView(Button(vc, null, android.R.attr.borderlessButtonStyle).apply {
        text = "Cancel"
        isAllCaps = false
        setTextColor(fg)
        setOnClickListener { dlg.dismiss() }
    }, LinearLayout.LayoutParams(wrap, wrap).apply { leftMargin = dp(8) })
    root.addView(buttons)

    dlg.show()
    dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    et.requestFocus()
}
