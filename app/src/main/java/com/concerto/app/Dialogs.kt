package com.concerto.app

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper

/** The system dialog theme that matches the current Concerto theme (the app theme itself is always dark). */
fun dialogTheme(): Int =
    if (C.light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
    else android.R.style.Theme_DeviceDefault_Dialog_Alert

/** An AlertDialog builder that is light in the light theme and dark in the dark theme. */
fun dlgBuilder(ctx: Context): AlertDialog.Builder = ConcertoAlertBuilder(textScaled(ctx), dialogTheme())

/** The context with its font scale multiplied by the Body text size preference, so dialogs follow it. The default size changes nothing. */
fun textScaled(ctx: Context): Context {
    val k = C.textScale.coerceIn(0.8f, 1.4f)
    if (k == 1f) return ctx
    val cfg = Configuration(ctx.resources.configuration)
    cfg.fontScale = cfg.fontScale * k
    return ctx.createConfigurationContext(cfg)
}

/** A context for views that go inside such a dialog, so their default text colors and tints match it. */
fun dialogContext(ctx: Context): Context = ContextThemeWrapper(textScaled(ctx), dialogTheme())

/** One row of [paramDialog]: a label plus either a number box or, when [choices] is set, a drop-down. */
class DField(val label: String, val default: String, val choices: List<String>? = null)

/** A small form with number boxes and drop-downs. onOk gets each field's text (the chosen item for a drop-down). */
fun paramDialog(ctx: Context, title: String, fields: List<DField>, ok: String = "OK", info: String? = null, onOk: (List<String>) -> Unit) {
    val dc = dialogContext(ctx)
    val d = ctx.resources.displayMetrics.density
    val col = android.widget.LinearLayout(ctx).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0)
    }
    val readers = ArrayList<() -> String>()
    if (info != null) {
        col.addView(android.widget.TextView(dc).apply {
            text = info
            textSize = 13f
            setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
        })
    }
    for (f in fields) {
        col.addView(android.widget.TextView(dc).apply {
            text = f.label
            textSize = 13f
            setPadding(0, (8 * d).toInt(), 0, 0)
        })
        val ch = f.choices
        if (ch != null) {
            val sp = android.widget.Spinner(dc)
            sp.adapter = android.widget.ArrayAdapter(dc, android.R.layout.simple_spinner_dropdown_item, ch)
            val at = ch.indexOf(f.default)
            if (at >= 0) sp.setSelection(at)
            col.addView(sp)
            readers.add { ch[sp.selectedItemPosition.coerceIn(0, ch.size - 1)] }
        } else {
            val et = android.widget.EditText(dc).apply {
                setText(f.default)
                setSingleLine()
                setSelectAllOnFocus(true)
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            col.addView(et)
            readers.add { et.text.toString().trim() }
        }
    }
    val scroll = android.widget.ScrollView(ctx).apply { addView(col) }
    dlgBuilder(ctx).setTitle(title).setView(scroll)
        .setPositiveButton(ok) { _, _ -> onOk(readers.map { it() }) }
        .setNegativeButton("Cancel", null)
        .show()
}

/** An AlertDialog builder whose dialogs are restyled to match the rest of Concerto: the panel colours, rounded corners, filled buttons, icons in lists and a spring-in animation. */
class ConcertoAlertBuilder(ctx: Context, theme: Int) : AlertDialog.Builder(ctx, theme) {
    override fun create(): AlertDialog {
        val d = super.create()
        DialogStyle.attach(d)
        return d
    }
}

object DialogStyle {
    private fun dp(d: AlertDialog, v: Int) = (v * d.context.resources.displayMetrics.density).toInt()

    fun attach(d: AlertDialog) {
        val win = d.window ?: return
        win.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
            setColor(C.PANEL)
            setStroke(dp(d, 1), C.LINE)
            cornerRadius = dp(d, 10).toFloat()
        })
        val decor = win.decorView
        decor.clipToOutline = true
        val styled = java.util.Collections.newSetFromMap(java.util.WeakHashMap<android.view.View, Boolean>())
        val relayout = android.view.ViewTreeObserver.OnGlobalLayoutListener { restyleFields(d, decor, styled) }
        decor.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {
                polish(d)
                restyleFields(d, decor, styled)
                v.viewTreeObserver.addOnGlobalLayoutListener(relayout)
                // The dialog springs open from slightly smaller.
                v.alpha = 0f
                v.scaleX = 0.9f
                v.scaleY = 0.9f
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.5f)).start()
            }

            override fun onViewDetachedFromWindow(v: android.view.View) {
                if (v.viewTreeObserver.isAlive) v.viewTreeObserver.removeOnGlobalLayoutListener(relayout)
            }
        })
    }

    private fun polish(d: AlertDialog) {
        fun id(n: String) = d.context.resources.getIdentifier(n, "id", "android")
        (d.findViewById<android.widget.TextView>(id("alertTitle")))?.apply {
            setTextColor(C.TEXT)
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        d.findViewById<android.widget.TextView>(android.R.id.message)?.apply {
            setTextColor(C.TEXT)
            textSize = 14f
        }
        val bar = d.findViewById<android.view.View>(id("buttonPanel"))
        bar?.setBackgroundColor(C.m(0xFF2B323F.toInt()))
        bar?.setPadding(dp(d, 14), dp(d, 10), dp(d, 14), dp(d, 10))
        val secondary = C.m(0xFF3B4352.toInt())
        for ((btnId, primary) in listOf(android.R.id.button1 to true, android.R.id.button2 to false, android.R.id.button3 to false)) {
            val b = d.getButton(when (btnId) {
                android.R.id.button1 -> AlertDialog.BUTTON_POSITIVE
                android.R.id.button2 -> AlertDialog.BUTTON_NEGATIVE
                else -> AlertDialog.BUTTON_NEUTRAL
            }) ?: continue
            val fill = if (primary) C.ACC else secondary
            b.setAllCaps(false)
            b.textSize = 14f
            b.minWidth = 0
            b.minHeight = 0
            b.minimumWidth = 0
            b.minimumHeight = 0
            b.setTextColor(C.onFill(fill))
            b.setPadding(dp(d, 20), dp(d, 10), dp(d, 20), dp(d, 10))
            b.background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF),
                android.graphics.drawable.GradientDrawable().apply { setColor(fill); cornerRadius = dp(d, 4).toFloat() },
                null
            )
            (b.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.apply {
                marginStart = dp(d, 8)
                marginEnd = 0
            }
            b.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(70).start()
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
                }
                false
            }
        }
        val lv = d.listView
        if (lv != null) {
            lv.divider = null
            lv.dividerHeight = 0
            val base = lv.adapter
            if (base != null && base !is StyledAdapter) lv.adapter = StyledAdapter(base, d)
        }
    }

    /** Text boxes and check boxes can appear after the dialog opens (a filtered list), so this runs after each layout. */
    private fun restyleFields(d: AlertDialog, v: android.view.View, done: MutableSet<android.view.View>) {
        if (v is android.widget.EditText && done.add(v)) {
            v.setTextColor(C.TEXT)
            v.setHintTextColor(C.DIM)
            v.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(C.m(0xFF3B4352.toInt()))
                setStroke(dp(d, 1), C.LINE)
                cornerRadius = dp(d, 4).toFloat()
            }
            v.setPadding(dp(d, 12), dp(d, 9), dp(d, 12), dp(d, 9))
        } else if (v is android.widget.CheckBox && done.add(v)) {
            v.buttonTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(C.ACC, C.DIM)
            )
        }
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) restyleFields(d, v.getChildAt(i), done)
    }

    /** Draws list rows like the app's menus: an accent icon picked from the label, then the text. */
    private class StyledAdapter(val base: android.widget.ListAdapter, val d: AlertDialog) : android.widget.BaseAdapter() {
        override fun getCount() = base.count
        override fun getItem(position: Int): Any? = base.getItem(position)
        override fun getItemId(position: Int) = base.getItemId(position)
        override fun hasStableIds() = base.hasStableIds()
        override fun getViewTypeCount() = base.viewTypeCount
        override fun getItemViewType(position: Int) = base.getItemViewType(position)
        override fun isEnabled(position: Int) = base.isEnabled(position)
        override fun areAllItemsEnabled() = base.areAllItemsEnabled()

        override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup?): android.view.View {
            val v = base.getView(position, convertView, parent)
            val t = v as? android.widget.TextView ?: return v
            t.setTextColor(C.TEXT)
            t.textSize = 14.5f
            t.gravity = android.view.Gravity.CENTER_VERTICAL
            t.minHeight = dp(d, 48)
            if (t !is android.widget.CheckedTextView) {
                t.setPadding(dp(d, 20), 0, dp(d, 20), 0)
                val label = t.text.toString()
                val ic = autoIcon(label)
                if (ic != 0) {
                    val dr = d.context.getDrawable(ic)?.mutate()
                    dr?.setTint(if (isDanger(label)) 0xFFFF6B6B.toInt() else C.ACC)
                    dr?.setBounds(0, 0, dp(d, 20), dp(d, 20))
                    t.setCompoundDrawablesRelative(dr, null, null, null)
                    t.compoundDrawablePadding = dp(d, 14)
                } else {
                    t.setCompoundDrawablesRelative(null, null, null, null)
                }
            }
            t.background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(if (C.light) 0x18000000 else 0x22FFFFFF), null,
                android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)
            )
            if (convertView == null) {
                t.alpha = 0f
                t.translationX = -dp(d, 10).toFloat()
                t.animate().alpha(1f).translationX(0f).setStartDelay(minOf(position, 10) * 30L + 60L).setDuration(210)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
            }
            return v
        }
    }
}
