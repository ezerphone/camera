package com.mediatech.gallery

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Calendar

private class Square(c: Context) : FrameLayout(c) {
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}

/** רשת סרטונים מחולקת לפי ימים, עם מצב בחירה. */
class VideoGrid(ctx: Context) : RecyclerView(ctx) {
    private sealed class Row { class Head(val label: CharSequence) : Row(); class Item(val v: Video) : Row() }

    var videos: List<Video> = emptyList()
        set(v) { field = v; rebuild() }
    val selected = LinkedHashSet<Long>()
    var selecting = false
        private set
    var trashMode = false
    var onOpen: (Video, List<Video>) -> Unit = { _, _ -> }
    var onSelection: (Int) -> Unit = {}
    private var rows: List<Row> = emptyList()
    private val cols get() = Prefs.cols(context)
    private val lm = GridLayoutManager(ctx, Prefs.cols(ctx))

    init {
        layoutManager = lm
        lm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(p: Int) = if (rows.getOrNull(p) is Row.Head) lm.spanCount else 1
        }
        adapter = Ad()
        itemAnimator = null
        clipToPadding = false
    }

    fun reloadColumns() { lm.spanCount = Prefs.cols(context); adapter?.notifyDataSetChanged() }

    fun startSelecting() { selecting = true; onSelection(selected.size); adapter?.notifyDataSetChanged() }
    fun clearSelection() { selecting = false; selected.clear(); onSelection(0); adapter?.notifyDataSetChanged() }
    fun selectedVideos(): List<Video> = videos.filter { it.id in selected }

    private fun rebuild() {
        val out = ArrayList<Row>()
        var lastKey = ""
        val cal = Calendar.getInstance()
        for (v in videos) {
            cal.timeInMillis = v.taken
            val key = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
            if (!trashMode && key != lastKey) { out.add(Row.Head(Ui.dayLabel(v.taken))); lastKey = key }
            out.add(Row.Item(v))
        }
        rows = out
        selected.retainAll(videos.map { it.id }.toSet())
        adapter?.notifyDataSetChanged()
    }

    private inner class Ad : Adapter<VH>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(p: Int) = if (rows[p] is Row.Head) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, t: Int): VH {
            val c = parent.context
            if (t == 0) {
                val tv = Ui.text(c, "", 15f, Ui.fg(c), true).apply {
                    setPadding(Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 8))
                    layoutParams = LayoutParams(-1, -2)
                }
                return VH(tv)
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
            cell.addView(dur, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT).apply { setMargins(Ui.dp(c, 6), Ui.dp(c, 5), 0, 0) })
            cell.addView(left, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, Ui.dp(c, 6), Ui.dp(c, 5)) })
            cell.addView(ring, FrameLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22), Gravity.TOP or Gravity.END).apply { setMargins(0, Ui.dp(c, 6), Ui.dp(c, 6), 0) })
            cell.layoutParams = LayoutParams(-1, -2)
            cell.setPadding(1, 1, 1, 1)
            return VH(cell)
        }

        override fun onBindViewHolder(h: VH, p: Int) {
            val row = rows[p]
            if (row is Row.Head) { (h.itemView as TextView).text = row.label; return }
            val v = (row as Row.Item).v
            val cell = h.itemView as FrameLayout
            val img = cell.findViewById<ImageView>(1)
            val dur = cell.findViewById<TextView>(2)
            val left = cell.findViewById<TextView>(3)
            val ring = cell.findViewById<ImageView>(4)
            Thumbs.load(context, v, 360, img)
            dur.visibility = if (v.isVideo && Prefs.showDuration(context)) View.VISIBLE else View.GONE
            dur.text = Ui.duration(v.durMs)
            if (trashMode && v.expires > 0) {
                val days = ((v.expires - System.currentTimeMillis() / 1000) / 86400).coerceAtLeast(0)
                left.visibility = View.VISIBLE; left.text = "$days ימים"
            } else left.visibility = View.GONE
            val on = v.id in selected
            cell.setBackgroundColor(if (on) 0xFFE8F0FE.toInt() else Color.TRANSPARENT)
            img.scaleX = if (on) 0.86f else 1f; img.scaleY = img.scaleX
            if (selecting) {
                ring.visibility = View.VISIBLE
                ring.setImageResource(if (on) R.drawable.ic_check else 0)
                ring.background = Ui.round(if (on) Ui.accent else 0x55000000, 11, context).also {
                    it.setStroke(Ui.dp(context, 2), Color.WHITE)
                }
            } else ring.visibility = View.GONE
            cell.setOnClickListener {
                if (selecting) toggle(v) else onOpen(v, videos)
            }
            cell.setOnLongClickListener {
                if (!selecting) { selecting = true; selected.add(v.id); onSelection(selected.size); notifyDataSetChanged() }
                else toggle(v)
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
