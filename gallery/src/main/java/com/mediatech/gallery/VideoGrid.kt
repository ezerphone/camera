package com.mediatech.gallery

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private class Square(c: Context) : FrameLayout(c) {
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}

/**
 * רשת מחולקת לפי ימים (או חודשים בתצוגה הצפופה), עם מצב בחירה.
 * צביטה מחליפה גודל, לחיצה על כותרת בוחרת את כל היום, ולחיצה ארוכה וגרירה בוחרת ברצף.
 */
class VideoGrid(ctx: Context) : RecyclerView(ctx) {
    private sealed class Row {
        class Head(val label: CharSequence, val ids: List<Long>) : Row()
        class Item(val v: Video) : Row()
    }

    var videos: List<Video> = emptyList()
        set(v) { field = v; rebuild() }
    val selected = LinkedHashSet<Long>()
    var selecting = false
        private set
    var trashMode = false
    var onOpen: (Video, List<Video>, View?) -> Unit = { _, _, _ -> }
    var onSelection: (Int) -> Unit = {}
    private var rows: List<Row> = emptyList()
    private val lm = GridLayoutManager(ctx, levelCols(Prefs.cols(ctx)))

    companion object {
        /** רמות הצביטה: מספר עמודות. ב-7 הקיבוץ לפי חודש. */
        val LEVELS = intArrayOf(2, 3, 4, 5, 7)
        fun levelCols(c: Int) = LEVELS.minByOrNull { kotlin.math.abs(it - c) } ?: 3
        private val monthFmt get() = SimpleDateFormat("MMMM yyyy", Locale("he"))
        fun monthLabel(ms: Long): String = monthFmt.format(Date(ms))
    }

    private val monthMode get() = lm.spanCount >= 7

    init {
        layoutManager = lm
        lm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(p: Int) = if (rows.getOrNull(p) is Row.Head) lm.spanCount else 1
        }
        adapter = Ad()
        itemAnimator = null
        clipToPadding = false
    }

    fun reloadColumns() {
        val c = levelCols(Prefs.cols(context))
        if (c != lm.spanCount) { lm.spanCount = c; rebuild() } else adapter?.notifyDataSetChanged()
    }

    fun startSelecting() { selecting = true; onSelection(selected.size); adapter?.notifyDataSetChanged() }
    fun clearSelection() { selecting = false; selected.clear(); onSelection(0); adapter?.notifyDataSetChanged() }
    fun selectedVideos(): List<Video> = videos.filter { it.id in selected }

    /** תווית חודש של המיקום (לבועת הגלילה המהירה). */
    fun labelAt(pos: Int): String {
        for (i in pos.coerceIn(0, rows.size - 1) downTo 0) { val r = rows[i]; if (r is Row.Item) return monthLabel(r.v.taken) }
        return (rows.firstOrNull { it is Row.Item } as? Row.Item)?.let { monthLabel(it.v.taken) } ?: ""
    }
    val rowCount get() = rows.size
    fun scrollToRow(p: Int) = lm.scrollToPositionWithOffset(p.coerceIn(0, (rows.size - 1).coerceAtLeast(0)), 0)

    private fun rebuild() {
        val out = ArrayList<Row>()
        val cal = Calendar.getInstance()
        var lastKey = ""
        var headAt = -1
        var ids = ArrayList<Long>()
        fun closeHead() { if (headAt >= 0) out[headAt] = Row.Head((out[headAt] as Row.Head).label, ids) }
        for (v in videos) {
            cal.timeInMillis = v.taken
            val key = if (monthMode) "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.MONTH)}" else "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
            if (!trashMode && key != lastKey) {
                closeHead()
                ids = ArrayList()
                out.add(Row.Head(if (monthMode) monthLabel(v.taken) else Ui.dayLabel(v.taken), ids))
                headAt = out.size - 1; lastKey = key
            }
            ids.add(v.id)
            out.add(Row.Item(v))
        }
        closeHead()
        rows = out
        selected.retainAll(videos.map { it.id }.toSet())
        adapter?.notifyDataSetChanged()
    }

    // ------------------------------------------------------------------ מחוות: צביטה וגרירת בחירה
    private var pinching = false
    private var pinchAcc = 1f
    private val scaleDet = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean { pinchAcc = 1f; return true }
        override fun onScale(d: ScaleGestureDetector): Boolean { pinchAcc *= d.scaleFactor; return true }
        override fun onScaleEnd(d: ScaleGestureDetector) {
            val i = LEVELS.indexOf(lm.spanCount).coerceAtLeast(0)
            val ni = when { pinchAcc > 1.2f -> i - 1; pinchAcc < 0.83f -> i + 1; else -> i }.coerceIn(0, LEVELS.size - 1)
            if (ni != i) setColsKeepingPosition(LEVELS[ni])
        }
    })

    private fun setColsKeepingPosition(c: Int) {
        val first = lm.findFirstVisibleItemPosition()
        val id = (rows.getOrNull(first) as? Row.Item)?.v?.id ?: (rows.getOrNull(first + 1) as? Row.Item)?.v?.id
        Prefs.setCols(context, c)
        lm.spanCount = c
        rebuild()
        val p = rows.indexOfFirst { it is Row.Item && it.v.id == id }
        if (p >= 0) scrollToRow((p - 1).coerceAtLeast(0))
    }

    private var dragAnchor = -1
    private var dragAdd = true
    private var dragBase: Set<Long> = emptySet()
    private var dragCancelled = false
    private var lastX = 0f
    private var lastY = 0f
    private val autoScroll = object : Runnable {
        override fun run() {
            if (dragAnchor < 0) return
            val edge = Ui.dp(context, 64)
            val dy = when { lastY < edge -> -Ui.dp(context, 14); lastY > height - edge -> Ui.dp(context, 14); else -> 0 }
            if (dy != 0) { scrollBy(0, dy); dragTo(lastX, lastY) }
            postOnAnimation(this)
        }
    }

    private fun cancelChildren(e: MotionEvent) {
        val c = MotionEvent.obtain(e); c.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(c); c.recycle()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        scaleDet.onTouchEvent(e)
        if (!pinching && dragAnchor < 0 && e.pointerCount > 1) { pinching = true; cancelChildren(e) }
        if (pinching) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) pinching = false
            return true
        }
        if (dragAnchor >= 0) {
            if (!dragCancelled) { cancelChildren(e); dragCancelled = true; removeCallbacks(autoScroll); postOnAnimation(autoScroll) }
            lastX = e.x; lastY = e.y
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> dragTo(e.x, e.y)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragAnchor = -1; removeCallbacks(autoScroll) }
            }
            return true
        }
        return super.dispatchTouchEvent(e)
    }

    private fun beginDrag(pos: Int, add: Boolean) {
        dragAnchor = pos; dragAdd = add; dragCancelled = false
        dragBase = HashSet(selected).apply { val r = rows[pos]; if (r is Row.Item) remove(r.v.id) }
    }

    private fun dragTo(x: Float, y: Float) {
        val child = findChildViewUnder(x, y) ?: return
        val p = getChildAdapterPosition(child)
        if (p == NO_POSITION) return
        val range = (minOf(dragAnchor, p)..maxOf(dragAnchor, p)).mapNotNull { (rows.getOrNull(it) as? Row.Item)?.v?.id }
        selected.clear(); selected.addAll(dragBase)
        if (dragAdd) selected.addAll(range) else selected.removeAll(range.toSet())
        onSelection(selected.size)
        adapter?.notifyDataSetChanged()
    }

    // ------------------------------------------------------------------ תצוגה
    private inner class Ad : Adapter<VH>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(p: Int) = if (rows[p] is Row.Head) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, t: Int): VH {
            val c = parent.context
            if (t == 0) {
                val head = LinearLayout(c).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 8))
                    layoutParams = LayoutParams(-1, -2)
                }
                val ring = ImageView(c).apply { id = 5; scaleType = ImageView.ScaleType.CENTER_INSIDE; setPadding(Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3)) }
                head.addView(ring, LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)).apply { marginEnd = Ui.dp(c, 10) })
                head.addView(Ui.text(c, "", 15f, Ui.fg(c), true).apply { id = 6 }, LinearLayout.LayoutParams(0, -2, 1f))
                return VH(head)
            }
            val cell = Square(c)
            val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; id = 1 }
            val dur = TextView(c).apply {
                id = 2; textSize = 11f; setTextColor(Color.WHITE); setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                Ui.withIcon(c, this, R.drawable.ic_play_arrow, Color.WHITE, 13, 2)
            }
            val left = TextView(c).apply {
                id = 3; textSize = 10f; setTextColor(Color.WHITE)
                background = Ui.round(0x99000000.toInt(), 8, c); setPadding(Ui.dp(c, 6), 1, Ui.dp(c, 6), 1)
            }
            val ring = ImageView(c).apply { id = 4; scaleType = ImageView.ScaleType.CENTER_INSIDE; setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4)); setColorFilter(Color.WHITE) }
            cell.addView(img, FrameLayout.LayoutParams(-1, -1))
            // משך הסרטון בפינה השמאלית העליונה, עיגול הבחירה בימנית: לא מכסים זה את זה
            cell.addView(dur, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT).apply { setMargins(Ui.dp(c, 6), Ui.dp(c, 5), 0, 0) })
            cell.addView(left, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.LEFT).apply { setMargins(Ui.dp(c, 6), 0, 0, Ui.dp(c, 5)) })
            cell.addView(ring, FrameLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22), Gravity.TOP or Gravity.RIGHT).apply { setMargins(0, Ui.dp(c, 6), Ui.dp(c, 6), 0) })
            cell.layoutParams = LayoutParams(-1, -2)
            val g = Ui.dp(c, 1)
            cell.setPadding(g, g, g, g)                    // רווח של 2dp בין תמונות
            return VH(cell)
        }

        private fun ringStyle(ring: ImageView, on: Boolean, light: Boolean) {
            ring.setImageResource(if (on) R.drawable.ic_check else 0)
            ring.setColorFilter(Color.WHITE)
            ring.background = Ui.round(if (on) Ui.accent else if (light) Color.TRANSPARENT else 0x55000000, 11, context).also {
                it.setStroke(Ui.dp(context, 2), if (on) Ui.accent else if (light) Ui.muted(context) else Color.WHITE)
            }
        }

        override fun onBindViewHolder(h: VH, p: Int) {
            val row = rows[p]
            if (row is Row.Head) {
                val head = h.itemView as LinearLayout
                val tv = head.findViewById<TextView>(6)
                tv.text = row.label
                tv.textSize = if (monthMode) 17f else 15f
                val ring = head.findViewById<ImageView>(5)
                val all = row.ids.isNotEmpty() && selected.containsAll(row.ids)
                if (selecting) { ring.visibility = View.VISIBLE; ringStyle(ring, all, true) } else ring.visibility = View.GONE
                val toggleDay = {
                    if (all) selected.removeAll(row.ids.toSet()) else selected.addAll(row.ids)
                    if (!selecting) selecting = true
                    onSelection(selected.size); notifyDataSetChanged()
                }
                head.setOnClickListener { if (selecting) toggleDay() }
                head.setOnLongClickListener { if (!trashMode) toggleDay(); true }
                return
            }
            val v = (row as Row.Item).v
            val cell = h.itemView as FrameLayout
            val img = cell.findViewById<ImageView>(1)
            val dur = cell.findViewById<TextView>(2)
            val left = cell.findViewById<TextView>(3)
            val ring = cell.findViewById<ImageView>(4)
            Thumbs.load(context, v, if (lm.spanCount <= 2) 540 else 360, img)
            img.transitionName = "media_${v.id}"
            val small = lm.spanCount >= 5
            dur.visibility = if (v.isVideo && Prefs.showDuration(context) && !small) View.VISIBLE else View.GONE
            dur.text = Ui.duration(v.durMs)
            if (trashMode && v.expires > 0) {
                val days = ((v.expires - System.currentTimeMillis() / 1000) / 86400).coerceAtLeast(0)
                left.visibility = View.VISIBLE; left.text = "$days ימים"
            } else left.visibility = View.GONE
            val on = v.id in selected
            cell.setBackgroundColor(if (on) 0xFFE8F0FE.toInt() else Color.TRANSPARENT)
            img.scaleX = if (on) 0.86f else 1f; img.scaleY = img.scaleX
            if (selecting && !small) { ring.visibility = View.VISIBLE; ringStyle(ring, on, false) }
            else if (selecting && on) { ring.visibility = View.VISIBLE; ringStyle(ring, true, false) }
            else ring.visibility = View.GONE
            cell.setOnClickListener {
                if (selecting) toggle(v) else onOpen(v, videos, img)
            }
            cell.setOnLongClickListener {
                val pos = h.bindingAdapterPosition
                if (!selecting) { selecting = true; selected.add(v.id); onSelection(selected.size); notifyDataSetChanged(); if (pos >= 0) beginDrag(pos, true) }
                else { toggle(v); if (pos >= 0) beginDrag(pos, v.id in selected) }
                true
            }
        }

        private fun toggle(v: Video) {
            if (!selected.add(v.id)) selected.remove(v.id)
            onSelection(selected.size)
            notifyDataSetChanged()
        }
    }

    private class VH(v: View) : ViewHolder(v)
}

/** עוטף רשת ומוסיף ידית גלילה מהירה בצד, עם בועת חודש בזמן גרירה. */
class FastScrollFrame(ctx: Context, val grid: VideoGrid) : FrameLayout(ctx) {
    private val thumbH = Ui.dp(ctx, 48)
    private val thumbW = Ui.dp(ctx, 28)
    private val thumb = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_unfold_more); setColorFilter(Ui.fg(ctx)); scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 12), Ui.dp(ctx, 4), Ui.dp(ctx, 12))
        background = Ui.round(Ui.surface(ctx), 14, ctx).also { it.setStroke(1, 0x22000000) }
        elevation = Ui.dp(ctx, 3).toFloat(); alpha = 0f
    }
    private val bubble = TextView(ctx).apply {
        textSize = 14f; setTextColor(Color.WHITE); alpha = 0f
        background = Ui.round(0xE6303134.toInt(), 18, ctx); setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        elevation = Ui.dp(ctx, 3).toFloat()
    }
    private var dragging = false
    private val hide = Runnable { if (!dragging) thumb.animate().alpha(0f).setDuration(250).start() }

    init {
        addView(grid, LayoutParams(-1, -1))
        // בעברית הידית בצד שמאל, כמו בגוגל תמונות
        addView(thumb, LayoutParams(thumbW, thumbH, Gravity.TOP or Gravity.LEFT).apply { leftMargin = Ui.dp(ctx, 2) })
        addView(bubble, LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT).apply { leftMargin = thumbW + Ui.dp(ctx, 10) })
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dragging) return
                if (!long()) { thumb.alpha = 0f; return }
                place(frac())
                if (dy != 0) { thumb.animate().cancel(); thumb.alpha = 1f; removeCallbacks(hide); postDelayed(hide, 1500) }
            }
        })
        thumb.setOnTouchListener { _, e ->
            if (thumb.alpha < 0.5f && e.actionMasked == MotionEvent.ACTION_DOWN) return@setOnTouchListener false
            val f = ((e.rawY - IntArray(2).also { getLocationOnScreen(it) }[1] - thumbH / 2f) / (height - thumbH).coerceAtLeast(1)).coerceIn(0f, 1f)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dragging = true; parent.requestDisallowInterceptTouchEvent(true); bubble.animate().cancel(); bubble.alpha = 1f; removeCallbacks(hide) }
                MotionEvent.ACTION_MOVE -> {
                    val p = (f * (grid.rowCount - 1)).toInt()
                    grid.scrollToRow(p); place(f); bubble.text = grid.labelAt(p)
                    bubble.translationY = (thumb.translationY + thumbH / 2f - bubble.height / 2f).coerceAtLeast(0f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; bubble.animate().alpha(0f).setDuration(200).start(); postDelayed(hide, 1500) }
            }
            true
        }
    }

    private fun long() = grid.computeVerticalScrollRange() > grid.computeVerticalScrollExtent() * 3
    private fun frac(): Float {
        val r = grid.computeVerticalScrollRange() - grid.computeVerticalScrollExtent()
        return if (r <= 0) 0f else (grid.computeVerticalScrollOffset().toFloat() / r).coerceIn(0f, 1f)
    }
    private fun place(f: Float) { thumb.translationY = f * (height - thumbH) }
}
