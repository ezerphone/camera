package com.mediatech.gallery

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import java.util.Calendar

/** מסך אלבום: Camera / מועדפים / אלבום מותאם. */
class AlbumActivity : BaseActivity() {
    private lateinit var page: VideoPage
    private var kind = "camera"
    private var name: String? = null
    private var filter = 0
    private var newestFirst = true
    private var chipRow: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        filter = savedInstanceState?.getInt("filter") ?: 0
        newestFirst = savedInstanceState?.getBoolean("newest") ?: true
        kind = intent.getStringExtra("kind") ?: "camera"
        name = intent.getStringExtra("name")
        val title = when (kind) { "camera" -> "הכל"; "fav" -> "מועדפים"; "videos" -> "סרטונים"; "photos" -> "תמונות"; "folder" -> folderName(name ?: ""); else -> name ?: "" }
        page = VideoPage(this, title).apply {
            albumName = if (kind == "custom") name else null
            grid.onOpen = { v, list, from -> openPlayer(this@AlbumActivity, v, list, from) }
            onDone = { reload() }
            onMenu = { anchor -> showMenu(anchor) }
            refreshTop()
            setEmpty(R.drawable.ic_photo_library, "אין פריטים להצגה", null)
        }
        chipRow = LinearLayout(this).apply { setPadding(Ui.dp(this@AlbumActivity, 12), 0, Ui.dp(this@AlbumActivity, 12), Ui.dp(this@AlbumActivity, 6)) }
        page.insertBelowTop(chipRow!!)
        setContentView(page)
        drawChips()
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("filter", filter); out.putBoolean("newest", newestFirst) }

    override fun onResume() { super.onResume(); page.grid.reloadColumns(); show(); Repo.refresh(this) { show() } }

    override fun onMediaChanged() = show()

    @Deprecated("back")
    override fun onBackPressed() { if (!page.handleBack()) super.onBackPressed() }

    private fun reload() = Repo.refresh(this) { show() }

    private fun drawChips() {
        val row = chipRow ?: return
        row.removeAllViews()
        listOf("הכל", "היום", "החודש").forEachIndexed { i, l ->
            row.addView(Ui.chipView(this, l, filter == i) { filter = i; drawChips(); show() },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = Ui.dp(this@AlbumActivity, 4); marginEnd = Ui.dp(this@AlbumActivity, 4) })
        }
    }

    private fun show() {
        val store = Store.get(this)
        var list = when (kind) {
            "fav" -> store.favorites().let { f -> Repo.videos.filter { it.id in f } }
            "custom" -> store.albumIds(name ?: "").let { f -> Repo.videos.filter { it.id in f } }
            "videos" -> Repo.videos.filter { it.isVideo }
            "photos" -> Repo.videos.filter { !it.isVideo }
            "folder" -> Repo.videos.filter { it.folder == name }
            else -> Repo.videos
        }
        val now = Calendar.getInstance()
        val sod = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        list = when (filter) {
            1 -> list.filter { it.taken >= sod }
            2 -> list.filter { Calendar.getInstance().apply { timeInMillis = it.taken }.let { c -> c.get(Calendar.YEAR) == now.get(Calendar.YEAR) && c.get(Calendar.MONTH) == now.get(Calendar.MONTH) } }
            else -> list
        }
        if (!newestFirst) list = list.reversed()
        page.show(list)
    }

    private fun showMenu(anchor: View) {
        val m = PopupMenu(this, anchor, Gravity.START)
        m.menu.add(0, 1, 0, "בחירה")
        m.menu.add(0, 2, 1, if (newestFirst) "מיון: הישנים קודם" else "מיון: החדשים קודם")
        if (kind == "custom") m.menu.add(0, 3, 2, "שנה שם אלבום")
        m.menu.add(0, 4, 3, "סל המחזור")
        m.menu.add(0, 5, 4, "הגדרות")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> page.grid.startSelecting()
                2 -> { newestFirst = !newestFirst; show() }
                3 -> Actions.renameAlbum(this, name ?: "") { n -> name = n; intent.putExtra("name", n); recreate() }
                4 -> startActivity(Intent(this, TrashActivity::class.java))
                5 -> startActivity(Intent(this, SettingsActivity::class.java))
            }
            true
        }
        m.show()
    }
}
