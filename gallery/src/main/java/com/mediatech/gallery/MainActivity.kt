package com.mediatech.gallery

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.Calendar

fun openPlayer(ctx: Context, v: Video, list: List<Video>) {
    ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
        .putExtra("ids", list.map { it.id }.toLongArray())
        .putExtra("index", list.indexOfFirst { it.id == v.id }.coerceAtLeast(0)))
}

class MainActivity : BaseActivity() {
    private lateinit var content: FrameLayout
    private lateinit var state: FrameLayout
    private lateinit var videosPage: VideoPage
    private lateinit var albums: AlbumsView
    private lateinit var search: SearchView
    private lateinit var navRow: LinearLayout
    private var tab = 0
    private var loadingText: TextView? = null

    private val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
    private val askPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { reload() }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.bg(this@MainActivity)) }
        content = FrameLayout(this)
        state = FrameLayout(this).apply { setBackgroundColor(Ui.bg(this@MainActivity)); visibility = View.GONE; isClickable = true }

        videosPage = VideoPage(this, "").apply {
            topContent = LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.iconBtn(this@MainActivity, "⚙", 20f, Ui.muted(this@MainActivity)) { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) })
                addView(TextView(this@MainActivity).apply {
                    text = "⌕  חיפוש בסרטונים"; textSize = 14f; setTextColor(Ui.muted(this@MainActivity))
                    background = Ui.round(Ui.chip(this@MainActivity), 22, this@MainActivity)
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    setPadding(Ui.dp(this@MainActivity, 16), 0, Ui.dp(this@MainActivity, 16), 0)
                    setOnClickListener { selectTab(2, true) }
                }, Ui.lp(0, Ui.dp(this@MainActivity, 42), 1f).apply { marginStart = Ui.dp(this@MainActivity, 6) })
            }
            grid.onOpen = { v, list -> openPlayer(this@MainActivity, v, list) }
            onDone = { reloadQuiet() }
            refreshTop()
        }
        albums = AlbumsView(this)
        search = SearchView(this)
        content.addView(videosPage, FrameLayout.LayoutParams(-1, -1))
        content.addView(albums, FrameLayout.LayoutParams(-1, -1))
        content.addView(search, FrameLayout.LayoutParams(-1, -1))
        content.addView(state, FrameLayout.LayoutParams(-1, -1))

        navRow = LinearLayout(this).apply { gravity = Gravity.CENTER; setBackgroundColor(Ui.surface(this@MainActivity)) }
        root.addView(content, Ui.lp(-1, 0, 1f))
        root.addView(View(this).apply { setBackgroundColor(Ui.chip(this@MainActivity)) }, Ui.lp(-1, 1))
        root.addView(navRow, Ui.lp(-1, Ui.dp(this, 64)))
        setContentView(root)
        selectTab(0, false)
    }

    override fun onResume() {
        super.onResume()
        videosPage.grid.reloadColumns()
        search.grid.reloadColumns()
        reload()
    }

    @Deprecated("back")
    override fun onBackPressed() {
        if (tab == 0 && videosPage.handleBack()) return
        if (tab != 0) { selectTab(0, false); return }
        super.onBackPressed()
    }

    private fun selectTab(i: Int, focus: Boolean) {
        tab = i
        videosPage.visibility = if (i == 0) View.VISIBLE else View.GONE
        albums.visibility = if (i == 1) View.VISIBLE else View.GONE
        search.visibility = if (i == 2) View.VISIBLE else View.GONE
        navRow.removeAllViews()
        listOf("סרטונים" to "▦", "אלבומים" to "◫", "חיפוש" to "⌕").forEachIndexed { idx, (label, glyph) ->
            val on = idx == i
            navRow.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                addView(TextView(context).apply {
                    text = glyph; textSize = 16f; gravity = Gravity.CENTER
                    setTextColor(if (on) Ui.accent else Ui.muted(context))
                    if (on) background = Ui.round(0xFFDBE6FF.toInt(), 13, context)
                    minWidth = Ui.dp(context, 46); minHeight = Ui.dp(context, 26)
                })
                addView(TextView(context).apply {
                    text = label; textSize = 11f; gravity = Gravity.CENTER
                    setTextColor(if (on) Ui.accent else Ui.muted(context))
                    if (on) setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                setOnClickListener { selectTab(idx, false) }
            }, Ui.lp(0, -1, 1f))
        }
        if (i == 2) search.refresh()
        if (i == 2 && focus) search.focusInput()
        if (i == 1) albums.refresh()
    }

    private fun hasPerm() = ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

    private fun reloadQuiet() = Repo.refresh(this) { render() }

    private fun reload() {
        if (!hasPerm()) { showPermission(); return }
        if (!Repo.loaded) showLoading() else render()
        Repo.refresh(this, { i, n -> loadingText?.text = "בודק $i מתוך $n" }) { render() }
    }

    private fun render() {
        videosPage.grid.videos = Repo.videos
        albums.refresh(); search.refresh()
        if (Repo.videos.isEmpty()) showEmpty() else state.visibility = View.GONE
    }

    private fun centered(build: LinearLayout.() -> Unit) {
        state.removeAllViews()
        state.visibility = View.VISIBLE
        state.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(Ui.dp(context, 32), 0, Ui.dp(context, 32), Ui.dp(context, 60)); build()
        }, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showPermission() = centered {
        addView(TextView(context).apply { text = "▶"; textSize = 40f; gravity = Gravity.CENTER; setTextColor(Ui.accent)
            background = Ui.round(0xFFDBE6FF.toInt(), 28, context); minWidth = Ui.dp(context, 96); minHeight = Ui.dp(context, 96) })
        addView(Ui.text(context, "ברוכים הבאים", 19f, Ui.fg(context), true).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(context, 16), 0, Ui.dp(context, 8)) })
        addView(Ui.text(context, "כדי להציג את הסרטונים שלך, האפליקציה צריכה גישה לסרטונים במכשיר.", 14f, Ui.muted(context)).apply { gravity = Gravity.CENTER })
        addView(TextView(context).apply {
            text = "אפשר גישה"; textSize = 14f; setTextColor(android.graphics.Color.WHITE); gravity = Gravity.CENTER
            background = Ui.round(Ui.accent, 24, context); setPadding(Ui.dp(context, 28), Ui.dp(context, 12), Ui.dp(context, 28), Ui.dp(context, 12))
            setOnClickListener { askPerm.launch(perm) }
        }, Ui.lp(-2, -2).apply { topMargin = Ui.dp(context, 22) })
    }

    private fun showLoading() = centered {
        addView(android.widget.ProgressBar(context))
        addView(Ui.text(context, "טוען סרטונים…", 18f, Ui.fg(context), true).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(context, 16), 0, Ui.dp(context, 6)) })
        loadingText = Ui.text(context, "זה יקרה רק בפעם הראשונה", 13f, Ui.muted(context)).apply { gravity = Gravity.CENTER }
        addView(loadingText)
    }

    private fun showEmpty() = centered {
        addView(Ui.text(context, "🎞", 40f).apply { gravity = Gravity.CENTER })
        addView(Ui.text(context, "אין סרטונים עדיין", 19f, Ui.fg(context), true).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(context, 14), 0, Ui.dp(context, 6)) })
        addView(Ui.text(context, "סרטונים שתצלם יופיעו כאן", 14f, Ui.muted(context)).apply { gravity = Gravity.CENTER })
    }
}

/** לשונית אלבומים: Camera (כל הסרטונים), מועדפים, ואלבומים שנוצרו בגלריה. */
class AlbumsView(private val a: BaseActivity) : LinearLayout(a) {
    private val grid = GridLayout(a).apply { columnCount = 2; setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 12)) }

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.bg(a))
        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 4)) }
        top.addView(Ui.text(a, "אלבומים", 22f, Ui.fg(a), true), Ui.lp(0, -2, 1f))
        top.addView(Ui.iconBtn(a, "＋") { Actions.promptName(a, "אלבום חדש") { n -> Store.get(a).createAlbum(n); refresh() } })
        addView(top, Ui.lp(-1, -2))
        addView(ScrollView(a).apply { addView(grid) }, Ui.lp(-1, 0, 1f))
    }

    fun refresh() {
        grid.removeAllViews()
        val store = Store.get(a)
        val fav = store.favorites()
        val vids = Repo.videos
        add("Camera", vids, "camera", null)
        add("מועדפים", vids.filter { it.id in fav }, "fav", null)
        for (n in store.albums()) { val ids = store.albumIds(n); add(n, vids.filter { it.id in ids }, "custom", n) }
    }

    private fun add(title: String, list: List<Video>, kind: String, name: String?) {
        val w = (resources.displayMetrics.widthPixels - Ui.dp(a, 24)) / 2
        val tile = LinearLayout(a).apply { orientation = VERTICAL; setPadding(Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 10)) }
        val img = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = Ui.round(Ui.chip(a), 14, a); clipToOutline = true }
        list.firstOrNull()?.let { Thumbs.load(a, it, 400, img) }
        tile.addView(img, Ui.lp(w - Ui.dp(a, 12), w - Ui.dp(a, 12)))
        tile.addView(Ui.text(a, title, 14f, Ui.fg(a), true).apply { setPadding(0, Ui.dp(a, 6), 0, 0) })
        tile.addView(Ui.text(a, "${list.size} פריטים", 12f, Ui.muted(a)))
        tile.setOnClickListener { a.startActivity(Intent(a, AlbumActivity::class.java).putExtra("kind", kind).putExtra("name", name)) }
        if (kind == "custom") tile.setOnLongClickListener {
            androidx.appcompat.app.AlertDialog.Builder(a).setTitle(title).setItems(arrayOf("שנה שם", "מחק אלבום")) { _, i ->
                if (i == 0) Actions.promptName(a, "שנה שם אלבום", title) { n -> Store.get(a).renameAlbum(title, n); refresh() }
                else { Store.get(a).deleteAlbum(title); refresh() }
            }.show(); true
        }
        grid.addView(tile, GridLayout.LayoutParams().apply { width = w; height = GridLayout.LayoutParams.WRAP_CONTENT })
    }
}

/** לשונית חיפוש: לפי שם, תאריך ומשך. */
class SearchView(private val a: BaseActivity) : LinearLayout(a) {
    val grid = VideoGrid(a)
    private val input = EditText(a)
    private val filters = LinearLayout(a).apply { orientation = VERTICAL }
    private var date = 0
    private var dur = 0

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.bg(a))
        input.apply {
            hint = "⌕  חיפוש"; textSize = 14f; setSingleLine(); setTextColor(Ui.fg(a)); setHintTextColor(Ui.muted(a))
            background = Ui.round(Ui.chip(a), 22, a); setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) = refresh()
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
            setOnEditorActionListener { _, _, _ -> Store.get(a).addRecent(text.toString()); true }
        }
        val top = LinearLayout(a).apply { setPadding(Ui.dp(a, 14), Ui.dp(a, 10), Ui.dp(a, 14), Ui.dp(a, 6)) }
        top.addView(input, Ui.lp(-1, Ui.dp(a, 42)))
        addView(top, Ui.lp(-1, -2))
        addView(filters, Ui.lp(-1, -2))
        grid.onOpen = { v, list -> Store.get(a).addRecent(input.text.toString()); openPlayer(a, v, list) }
        addView(grid, Ui.lp(-1, 0, 1f))
    }

    fun focusInput() {
        input.requestFocus()
        (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0)
    }

    private fun chips(title: String, labels: List<String>, cur: Int, set: (Int) -> Unit): View = LinearLayout(a).apply {
        orientation = VERTICAL
        addView(Ui.text(a, title, 15f, Ui.fg(a), true).apply { setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 6)) })
        addView(HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(a).apply {
                setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
                labels.forEachIndexed { i, l ->
                    addView(Ui.chipView(a, l, cur == i + 1) { set(if (cur == i + 1) 0 else i + 1); refresh() },
                        Ui.lp(-2, -2).apply { marginStart = Ui.dp(a, 4); marginEnd = Ui.dp(a, 4) })
                }
            })
        })
    }

    fun refresh() {
        val q = input.text.toString().trim()
        val vids = Repo.videos
        val none = q.isEmpty() && date == 0 && dur == 0
        filters.removeAllViews()
        filters.addView(chips("לפי תאריך", listOf("היום", "אתמול", "השבוע", "החודש"), date) { date = it })
        filters.addView(chips("לפי משך", listOf("עד דקה", "1–5 דקות", "מעל 5 דקות"), dur) { dur = it })
        if (none) {
            val rec = Store.get(a).recent()
            if (rec.isNotEmpty()) {
                filters.addView(Ui.text(a, "חיפושים אחרונים", 15f, Ui.fg(a), true).apply { setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 4)) })
                rec.forEach { r -> filters.addView(Ui.text(a, "↺   $r", 15f).apply {
                    setPadding(Ui.dp(a, 18), Ui.dp(a, 10), Ui.dp(a, 18), Ui.dp(a, 10)); setOnClickListener { input.setText(r); input.setSelection(r.length) } }) }
            }
            grid.visibility = View.GONE
            return
        }
        grid.visibility = View.VISIBLE
        val now = Calendar.getInstance()
        val startOfDay = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val day = 86_400_000L
        grid.videos = vids.filter { v ->
            (q.isEmpty() || v.name.contains(q, true)) &&
                when (date) {
                    1 -> v.taken >= startOfDay
                    2 -> v.taken in (startOfDay - day) until startOfDay
                    3 -> v.taken >= startOfDay - 6 * day
                    4 -> Calendar.getInstance().apply { timeInMillis = v.taken }.let { it.get(Calendar.YEAR) == now.get(Calendar.YEAR) && it.get(Calendar.MONTH) == now.get(Calendar.MONTH) }
                    else -> true
                } &&
                when (dur) { 1 -> v.durMs <= 60_000; 2 -> v.durMs in 60_000..300_000; 3 -> v.durMs > 300_000; else -> true }
        }
    }
}
