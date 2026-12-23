package com.mediatech.gallery

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView

/**
 * עמוד רשימה אחד: סרגל עליון + רשת + סרגל פעולות בבחירה.
 * משמש את לשונית הסרטונים, אלבומים, מועדפים וסל המחזור.
 */
class VideoPage(private val a: BaseActivity, private val title: String, private val trash: Boolean = false) : LinearLayout(a) {
    val grid = VideoGrid(a).apply { trashMode = trash }
    private val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(a, 6), Ui.dp(a, 8), Ui.dp(a, 6), Ui.dp(a, 4)) }
    private val selBar = LinearLayout(a).apply {
        gravity = Gravity.CENTER; visibility = View.GONE
        setBackgroundColor(Ui.surface(a))
    }
    /** אזור הרשימה: הרשת, ידית הגלילה והודעת "אין פריטים". */
    val listFrame = FastScrollFrame(a, grid)
    private var empty: View? = null
    var topContent: View? = null           // תוכן מותאם לסרגל העליון כשלא בבחירה
    var onMenu: ((View) -> Unit)? = null
    var onDone: () -> Unit = {}            // אחרי פעולה: רענון
    var albumName: String? = null          // אם זה אלבום מותאם: אפשר "הסר מהאלבום"

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.bg(a))
        addView(top, Ui.lp(-1, -2))
        addView(listFrame, Ui.lp(-1, 0, 1f))
        addView(selBar, Ui.lp(-1, Ui.dp(a, 64)))
        grid.onSelection = { n -> updateBars(n) }
        updateBars(0)
    }

    fun setEmpty(icon: Int, title: String, sub: String?) {
        empty = Ui.emptyView(a, icon, title, sub).also { listFrame.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1)) }
    }

    fun show(list: List<Video>) {
        grid.videos = list
        // "אין פריטים" רק כשבאמת אין: לא בזמן שהסריקה עוד רצה ברקע
        empty?.visibility = if (list.isEmpty() && Repo.settled) View.VISIBLE else View.GONE
    }

    private var barsFor = -1
    private fun updateBars(n: Int) {
        // באמצע בחירה משתנה רק המספר
        if (grid.selecting && barsFor >= 0) { barsFor = n; countView?.text = "נבחרו $n"; return }
        barsFor = if (grid.selecting) n else -1
        top.removeAllViews()
        if (grid.selecting) {
            top.addView(Ui.iconBtn(a, R.drawable.ic_close) { grid.clearSelection() })
            countView = Ui.text(a, "נבחרו $n", 18f, Ui.fg(a), true)
            top.addView(countView, Ui.lp(0, -2, 1f))
            top.addView(Ui.iconBtn(a, R.drawable.ic_done_all) { grid.selectedVideos().let { if (it.size < grid.videos.size) { grid.selected.addAll(grid.videos.map { v -> v.id }); grid.startSelecting() } else grid.clearSelection() } })
            selBar.visibility = View.VISIBLE
            buildSelBar()
        } else {
            selBar.visibility = View.GONE
            topContent?.let { top.addView(it, Ui.lp(0, -2, 1f)) }
            if (topContent == null) {
                top.addView(Ui.iconBtn(a, R.drawable.ic_arrow_back) { a.finish() })
                top.addView(Ui.text(a, title, 19f, Ui.fg(a), true), Ui.lp(0, -2, 1f))
            }
            onMenu?.let { m -> top.addView(Ui.iconBtn(a, R.drawable.ic_more_vert) { v -> m(v) }) }
        }
    }

    fun refreshTop() = updateBars(grid.selected.size)

    /** מוסיף שורה (צ'יפים/באנר) מתחת לסרגל העליון */
    fun insertBelowTop(v: View) { addView(v, 1) }

    private var countView: TextView? = null

    private fun act(label: String, icon: Int, danger: Boolean = false, onClick: () -> Unit): View = LinearLayout(a).apply {
        orientation = VERTICAL; gravity = Gravity.CENTER
        addView(Ui.icon(a, icon, 24, if (danger) 0xFFC5221F.toInt() else Ui.fg(a)))
        addView(TextView(a).apply { text = label; textSize = 11f; gravity = Gravity.CENTER; setTextColor(Ui.muted(a)); setPadding(0, Ui.dp(a, 2), 0, 0) })
        setOnClickListener { if (grid.selected.isEmpty()) a.toast("לא נבחרו פריטים") else onClick() }
    }

    private fun buildSelBar() {
        selBar.removeAllViews()
        val sel = { grid.selectedVideos() }
        val w = Ui.lp(0, -1, 1f)
        if (trash) {
            selBar.addView(act("שחזר", R.drawable.ic_restore_from_trash) { Actions.restore(a, sel()) { grid.clearSelection(); onDone() } }, w)
            selBar.addView(act("מחק לצמיתות", R.drawable.ic_delete, true) { Actions.deleteForever(a, sel()) { grid.clearSelection(); onDone() } }, Ui.lp(0, -1, 1f))
        } else {
            selBar.addView(act("שתף", R.drawable.ic_share) { Actions.share(a, sel()) }, w)
            selBar.addView(act("מועדף", R.drawable.ic_favorite_border) { Store.get(a).setFavorite(sel().map { it.id }, true); a.toast("נוסף למועדפים"); grid.clearSelection(); onDone() }, Ui.lp(0, -1, 1f))
            selBar.addView(act("מחק", R.drawable.ic_delete) { Actions.confirmTrash(a, sel()) { grid.clearSelection(); onDone() } }, Ui.lp(0, -1, 1f))
            selBar.addView(act("הוסף", R.drawable.ic_add) { Actions.addToAlbum(a, sel()) { grid.clearSelection(); onDone() } }, Ui.lp(0, -1, 1f))
            albumName?.let { n -> selBar.addView(act("הסר", R.drawable.ic_remove) { Store.get(a).removeFromAlbum(n, sel().map { it.id }); grid.clearSelection(); onDone() }, Ui.lp(0, -1, 1f)) }
        }
    }

    /** מחזיר true אם טיפל (סגר מצב בחירה). */
    fun handleBack(): Boolean { if (grid.selecting) { grid.clearSelection(); return true }; return false }
}
