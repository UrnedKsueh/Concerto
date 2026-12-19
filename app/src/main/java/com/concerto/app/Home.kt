package com.concerto.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import kotlin.math.max

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class RecentProject(val uri: String, val name: String, val time: Long)

/** Marks the card for the project that is open right now, which is not one of the saved recents. */
private const val CURRENT = "\u0000current"

/** Marks the card that opens a project from anywhere on the device. */
private const val OPEN = "\u0000open"

object Recents {
    private const val PREFS = "recents"
    private const val KEY = "list"
    private const val MAX = 30

    fun list(ctx: Context): List<RecentProject> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                RecentProject(o.getString("uri"), o.optString("name", "Untitled project"), o.optLong("time", 0L))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(ctx: Context, items: List<RecentProject>) {
        val a = JSONArray()
        for (r in items) a.put(JSONObject().put("uri", r.uri).put("name", r.name).put("time", r.time))
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply()
    }

    fun add(ctx: Context, uri: Uri, name: String) {
        val s = uri.toString()
        val next = ArrayList<RecentProject>()
        next.add(RecentProject(s, name, System.currentTimeMillis()))
        for (r in list(ctx)) if (r.uri != s) next.add(r)
        save(ctx, next.take(MAX))
    }

    fun remove(ctx: Context, uri: String) {
        save(ctx, list(ctx).filter { it.uri != uri })
    }
}

/**
 * The Projects page. The wide layout has a side list and a grid, and the [compact] layout is a single column for phones,
 * with the New and Open buttons along the bottom.
 */
class HomeView(ctx: Context, private val compact: Boolean = false) : LinearLayout(ctx) {
    var onResume: (() -> Unit)? = null
    var onNew: (() -> Unit)? = null
    var onOpenOther: (() -> Unit)? = null
    var onOpen: ((RecentProject) -> Unit)? = null
    var onForget: ((RecentProject) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val gridBtn = ImageView(ctx)
    private val listBtn = ImageView(ctx)
    private val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
    private var items: List<RecentProject> = emptyList()
    private var grid = true
    private var query = ""
    private var cols = 0
    private var current: String? = null
    private var currentUri: String? = null

    init {
        setBackgroundColor(C.BG)
        if (compact) {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            addView(main(), lp(MATCH, MATCH))
            // The page draws under the system bars, so it pads for them itself.
            setOnApplyWindowInsetsListener { v, ins ->
                val l: Int
                val t: Int
                val r: Int
                val b: Int
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val i = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                    l = i.left; t = i.top; r = i.right; b = i.bottom
                } else {
                    @Suppress("DEPRECATION")
                    l = ins.systemWindowInsetLeft
                    @Suppress("DEPRECATION")
                    t = ins.systemWindowInsetTop
                    @Suppress("DEPRECATION")
                    r = ins.systemWindowInsetRight
                    @Suppress("DEPRECATION")
                    b = ins.systemWindowInsetBottom
                }
                v.setPadding(l, t, r, b)
                post { render() }
                ins
            }
        } else {
            orientation = LinearLayout.HORIZONTAL
            addView(sidebar(), lp(dp(236), MATCH))
            addView(View(ctx).apply { setBackgroundColor(C.LINE) }, lp(1, MATCH))
            addView(main(), lp(0, MATCH, 1f))
        }
    }

    /** The project that is open right now, shown first so it is easy to go back to. Pass null when there is none. */
    fun setCurrent(name: String?, uri: String?) {
        current = name
        currentUri = uri
        render()
    }

    fun setItems(next: List<RecentProject>) {
        items = next
        render()
    }

    private fun dp(v: Int) = (v * d).toInt()

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun round(color: Int, r: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = r * d
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun ripple(base: Drawable?) =
        RippleDrawable(ColorStateList.valueOf(if (C.light) 0x22000000 else 0x33FFFFFF), base, ColorDrawable(Color.WHITE))

    private fun icon(res: Int, color: Int) = ImageView(context).apply {
        setImageDrawable(context.getDrawable(res)!!.mutate().also { it.setTint(color) })
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    private fun button(label: String, onClick: () -> Unit) = text(label, 14f, C.TEXT).apply {
        gravity = Gravity.CENTER
        background = ripple(round(C.m(0xFF3A424F.toInt()), 6))
        setOnClickListener { onClick() }
    }

    private fun sidebar(): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.PANEL)
            setPadding(0, dp(24), 0, 0)
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(C.LINE)
        }
        row.addView(View(context).apply { setBackgroundColor(C.ACC) }, lp(dp(3), MATCH))
        row.addView(icon(R.drawable.ic_file, C.TEXT), lp(dp(20), dp(20)).apply { marginStart = dp(21) })
        row.addView(text("Project", 15f, C.TEXT, true), lp(WRAP, WRAP).apply { marginStart = dp(16) })
        col.addView(row, lp(MATCH, dp(52)))
        return col
    }

    private fun main(): View {
        val pad = dp(if (compact) 20 else 40)
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val head = LinearLayout(context).apply {
            orientation = if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            if (!compact) gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, dp(if (compact) 20 else 28), pad, 0)
        }
        val title = text("Projects", if (compact) 30f else 34f, C.TEXT, true)
        val search = EditText(context).apply {
            hint = "Search"
            setHintTextColor(C.DIM)
            setTextColor(C.TEXT)
            textSize = 14f
            setSingleLine()
            background = round(C.BG, 6, C.LINE)
            setPadding(dp(12), 0, dp(12), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}

                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}

                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString()?.trim() ?: ""
                    render()
                }
            })
        }
        if (compact) {
            head.addView(title, lp(MATCH, WRAP))
            head.addView(search, lp(MATCH, dp(44)).apply { topMargin = dp(14) })
        } else {
            head.addView(title, lp(0, WRAP, 1f))
            head.addView(search, lp(dp(260), dp(40)))
        }
        col.addView(head)

        val tabWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(if (compact) 16 else 24), pad, 0)
        }
        val tab = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        tab.addView(text("New & recent", 15f, C.TEXT, true))
        tab.addView(View(context).apply { setBackgroundColor(C.ACC) }, lp(MATCH, dp(2)).apply { topMargin = dp(6) })
        tabWrap.addView(tab, lp(WRAP, WRAP))
        col.addView(tabWrap)

        val toggles = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(pad, dp(12), pad, 0)
        }
        gridBtn.setImageResource(R.drawable.ic_grid)
        listBtn.setImageResource(R.drawable.ic_list)
        for (b in listOf(gridBtn, listBtn)) {
            b.setPadding(dp(10), dp(8), dp(10), dp(8))
            b.scaleType = ImageView.ScaleType.FIT_CENTER
            b.pressAnim()
            toggles.addView(b, lp(dp(40), dp(36)).apply { marginStart = dp(6) })
        }
        gridBtn.setOnClickListener { grid = true; styleToggles(); render() }
        listBtn.setOnClickListener { grid = false; styleToggles(); render() }
        styleToggles()
        col.addView(toggles)

        val scroll = ScrollView(context).apply {
            setPadding(pad, dp(16), pad, dp(16))
            clipToPadding = false
            isVerticalScrollBarEnabled = false
        }
        scroll.addView(list, ViewGroup.LayoutParams(MATCH, WRAP))
        col.addView(scroll, lp(MATCH, 0, 1f))

        // On a phone the New project and Open other cards sit in the list, so there is no button bar.
        if (!compact) {
            col.addView(View(context).apply { setBackgroundColor(C.LINE) }, lp(MATCH, 1))
            val foot = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(pad, dp(12), pad, dp(12))
            }
            foot.addView(button("New") { onNew?.invoke() }, lp(dp(120), dp(40)))
            foot.addView(button("Open other...") { onOpenOther?.invoke() }, lp(dp(150), dp(40)).apply { marginStart = dp(16) })
            col.addView(foot)
        }
        return col
    }

    private fun styleToggles() {
        gridBtn.background = if (grid) round(C.m(0xFF3A424F.toInt()), 6) else null
        listBtn.background = if (grid) null else round(C.m(0xFF3A424F.toInt()), 6)
        gridBtn.setColorFilter(if (grid) C.TEXT else C.DIM)
        listBtn.setColorFilter(if (grid) C.DIM else C.TEXT)
    }

    private fun gap() = dp(if (compact) 16 else 24)

    /** The width the cards share. */
    private fun availW(): Int =
        if (compact) (if (width > 0) width - paddingLeft - paddingRight else dp(400)) - dp(40)
        else (if (width > 0) width else dp(1000)) - dp(236) - 1 - dp(80)

    private fun calcCols(): Int {
        val cardW = dp(200)
        val gap = gap()
        return max(if (compact) 2 else 1, (availW() + gap) / (cardW + gap))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (compact) {
            if (w != ow) post { render() }
        } else if (grid && calcCols() != cols) post { render() }
    }

    private fun render() {
        list.removeAllViews()
        val q = query.lowercase()
        val cur = current
        // The open project is shown on its own, so it is left out of the saved list.
        val base = if (compact && cur != null && currentUri != null) items.filter { it.uri != currentUri } else items
        val matching = if (q.isEmpty()) base else base.filter { it.name.lowercase().contains(q) }
        val shown = ArrayList<RecentProject>()
        if (compact && cur != null && (q.isEmpty() || cur.lowercase().contains(q))) shown.add(RecentProject(CURRENT, cur, 0L))
        shown.addAll(matching)
        if (grid) renderGrid(shown, q.isEmpty()) else renderList(shown, q.isEmpty())
    }

    private fun renderGrid(shown: List<RecentProject>, withNew: Boolean) {
        val gap = gap()
        cols = calcCols()
        val cellW = if (compact) (availW() - gap * cols) / cols else dp(200)
        val cells = ArrayList<RecentProject?>()
        if (withNew) cells.add(null)
        if (withNew && compact) cells.add(RecentProject(OPEN, "Open other...", 0L))
        cells.addAll(shown)
        if (cells.isEmpty()) {
            list.addView(empty())
            return
        }
        for (chunk in cells.chunked(cols)) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (r in chunk) row.addView(card(r), lp(cellW, WRAP).apply { marginEnd = gap })
            list.addView(row, lp(MATCH, WRAP).apply { bottomMargin = gap })
        }
    }

    /** A plain row for the list view, used for the New project and Open other actions on a phone. */
    private fun actionRow(label: String, res: Int, onClick: () -> Unit) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            background = ripple(null)
            setOnClickListener { onClick() }
        }
        row.addView(icon(res, C.TEXT), lp(dp(22), dp(22)))
        row.addView(text(label, 15f, C.TEXT, true), lp(0, WRAP, 1f).apply { marginStart = dp(16) })
        list.addView(row, lp(MATCH, dp(56)))
        list.addView(View(context).apply { setBackgroundColor(C.LINE) }, lp(MATCH, 1))
    }

    private fun renderList(shown: List<RecentProject>, withNew: Boolean) {
        if (withNew && compact) {
            actionRow("New project", R.drawable.ic_plus) { onNew?.invoke() }
            actionRow("Open other...", R.drawable.ic_folder) { onOpenOther?.invoke() }
        }
        if (shown.isEmpty()) {
            if (!(withNew && compact)) list.addView(empty())
            return
        }
        for (r in shown) {
            val isCurrent = r.uri == CURRENT
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                background = ripple(null)
                setOnClickListener { if (isCurrent) onResume?.invoke() else onOpen?.invoke(r) }
                if (!isCurrent) setOnLongClickListener { confirmForget(r); true }
            }
            row.addView(icon(R.drawable.ic_file, if (isCurrent) C.ACC else C.DIM), lp(dp(22), dp(22)))
            row.addView(
                text(r.name, 15f, C.TEXT).apply {
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                },
                lp(0, WRAP, 1f).apply { marginStart = dp(16) }
            )
            row.addView(text(if (isCurrent) "Open now" else dates.format(Date(r.time)), 13f, if (isCurrent) C.ACC else C.DIM))
            list.addView(row, lp(MATCH, dp(56)))
            list.addView(View(context).apply { setBackgroundColor(C.LINE) }, lp(MATCH, 1))
        }
    }

    private fun card(r: RecentProject?): View {
        val isCurrent = r != null && r.uri == CURRENT
        val isOpen = r != null && r.uri == OPEN
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ripple(null)
            setOnClickListener {
                if (r == null) onNew?.invoke()
                else if (isOpen) onOpenOther?.invoke()
                else if (isCurrent) onResume?.invoke()
                else onOpen?.invoke(r)
            }
            if (r != null && !isCurrent && !isOpen) setOnLongClickListener { confirmForget(r); true }
        }
        val thumb = FrameLayout(context).apply {
            background = if (r == null) round(0xFFE8EBEB.toInt(), 4) else round(C.PANEL, 4, if (isCurrent) C.ACC else C.LINE)
        }
        val ic = icon(
            if (r == null) R.drawable.ic_plus else if (isOpen) R.drawable.ic_folder else R.drawable.ic_file,
            if (r == null) 0xFF14171F.toInt() else if (isCurrent) C.ACC else if (isOpen) C.TEXT else C.DIM
        )
        thumb.addView(ic, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
        col.addView(thumb, lp(MATCH, dp(120)))
        col.addView(
            text(r?.name ?: "New project", 14f, C.TEXT).apply {
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            },
            lp(MATCH, WRAP).apply { topMargin = dp(10) }
        )
        if (r != null && !isOpen) {
            col.addView(
                text(if (isCurrent) "Open now" else dates.format(Date(r.time)), 12f, if (isCurrent) C.ACC else C.DIM).apply { gravity = Gravity.CENTER },
                lp(MATCH, WRAP)
            )
        }
        return col
    }

    private fun empty() = text(
        if (items.isEmpty()) "No recent projects yet. Projects you save or open show up here."
        else "No projects match your search.",
        14f, C.DIM
    )

    private fun confirmForget(r: RecentProject) {
        dlgBuilder(context)
            .setTitle(r.name)
            .setMessage("Remove this project from the recent list? The file itself is not deleted.")
            .setPositiveButton("Remove") { _, _ -> onForget?.invoke(r) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
