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

fun openPlayer(ctx: Context, v: Video, list: List<Video>, from: View? = null) {
    val same = list.filter { it.isVideo == v.isVideo }
    val i = Intent(ctx, if (v.isVideo) PlayerActivity::class.java else ViewerActivity::class.java)
        .putExtra("ids", same.map { it.id }.toLongArray())
        .putExtra("index", same.indexOfFirst { it.id == v.id }.coerceAtLeast(0))
    val act = ctx as? android.app.Activity
    if (from != null && act != null && from.isAttachedToWindow && from.transitionName != null) {
        // מעבר "גדילה" מהתמונה הממוזערת למסך מלא
        ctx.startActivity(i.putExtra("tn", from.transitionName),
            android.app.ActivityOptions.makeSceneTransitionAnimation(act, from, from.transitionName).toBundle())
    } else ctx.startActivity(i)
}

class MainActivity : BaseActivity() {
    private lateinit var content: FrameLayout
    private lateinit var state: FrameLayout
    private lateinit var videosPage: VideoPage
    private lateinit var albums: AlbumsView
    private lateinit var search: SearchView
    private lateinit var navRow: LinearLayout
    private var tab = 0

    private val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    private var askedAt = 0L
    private val askPerm = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // סירוב מיידי, בלי שהוצג חלון: אנדרואיד כבר לא שואל, ולכן פותחים את הגדרות האפליקציה
        if (!hasPerm() && android.os.SystemClock.elapsedRealtime() - askedAt < 400) startActivity(
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
        reload()
    }
    private fun ask() {
        askedAt = android.os.SystemClock.elapsedRealtime()
        askPerm.launch(if (Build.VERSION.SDK_INT >= 34) perms + Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED else perms)
    }
    private lateinit var partialBar: TextView

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.bg(this@MainActivity)) }
        content = FrameLayout(this)
        state = FrameLayout(this).apply { setBackgroundColor(Ui.bg(this@MainActivity)); visibility = View.GONE; isClickable = true }

        videosPage = VideoPage(this, "").apply {
            topContent = LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.iconBtn(this@MainActivity, R.drawable.ic_settings, 22, Ui.muted(this@MainActivity)) { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) })
                addView(TextView(this@MainActivity).apply {
                    text = "חיפוש בגלריה"; textSize = 14f; setTextColor(Ui.muted(this@MainActivity))
                    Ui.withIcon(this@MainActivity, this, R.drawable.ic_search)
                    background = Ui.round(Ui.chip(this@MainActivity), 22, this@MainActivity)
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    setPadding(Ui.dp(this@MainActivity, 16), 0, Ui.dp(this@MainActivity, 16), 0)
                    setOnClickListener { selectTab(2, true) }
                }, Ui.lp(0, Ui.dp(this@MainActivity, 42), 1f).apply { marginStart = Ui.dp(this@MainActivity, 6) })
            }
            grid.onOpen = { v, list, from -> openPlayer(this@MainActivity, v, list, from) }
            onDone = { reloadQuiet() }
            refreshTop()
            setEmpty(R.drawable.ic_video_library, "אין פריטים עדיין", "תמונות וסרטונים שתצלם יופיעו כאן")
        }
        // אנדרואיד 14+: ניתנה גישה רק לחלק מהפריטים
        partialBar = Ui.text(this, "יש גישה רק לחלק מהתמונות והסרטונים. לחץ לשינוי", 13f, Ui.accent).apply {
            background = Ui.round(Ui.chip(context), 12, context); visibility = View.GONE
            setPadding(Ui.dp(context, 14), Ui.dp(context, 10), Ui.dp(context, 14), Ui.dp(context, 10)); setOnClickListener { ask() }
        }
        videosPage.insertBelowTop(partialBar)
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
        savedInstanceState?.let { search.restore(it) }
        selectTab(savedInstanceState?.getInt("tab") ?: 0, false)
    }

    override fun onSaveInstanceState(out: android.os.Bundle) { super.onSaveInstanceState(out); out.putInt("tab", tab); search.save(out) }

    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); if (tab == 1) albums.refresh() }

    override fun onMediaChanged() { if (hasPerm()) render() }

    override fun onResume() {
        super.onResume()
        videosPage.grid.reloadColumns()
        search.grid.reloadColumns()
        reload()
    }

    @Deprecated("back")
    override fun onBackPressed() {
        if (tab == 0 && videosPage.handleBack() || tab == 2 && search.page.handleBack()) return
        if (tab != 0) { selectTab(0, false); return }
        super.onBackPressed()
    }

    private fun selectTab(i: Int, focus: Boolean) {
        tab = i
        videosPage.visibility = if (i == 0) View.VISIBLE else View.GONE
        albums.visibility = if (i == 1) View.VISIBLE else View.GONE
        search.visibility = if (i == 2) View.VISIBLE else View.GONE
        navRow.removeAllViews()
        listOf("גלריה" to R.drawable.ic_view_module, "אלבומים" to R.drawable.ic_photo_library, "חיפוש" to R.drawable.ic_search).forEachIndexed { idx, (label, glyph) ->
            val on = idx == i
            navRow.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                addView(android.widget.ImageView(context).apply {
                    setImageResource(glyph); scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                    setColorFilter(if (on) Ui.accent else Ui.muted(context))
                    setPadding(Ui.dp(context, 14), Ui.dp(context, 4), Ui.dp(context, 14), Ui.dp(context, 4))
                    background = if (on) Ui.round(if (Ui.night(context)) 0xFF243B66.toInt() else 0xFFDBE6FF.toInt(), 16, context) else null
                }, LinearLayout.LayoutParams(Ui.dp(context, 56), Ui.dp(context, 30)))
                addView(TextView(context).apply {
                    text = label; textSize = 11f; gravity = Gravity.CENTER
                    setTextColor(if (on) Ui.accent else Ui.muted(context))
                    if (on) setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                setOnClickListener { selectTab(idx, false) }
            }, Ui.lp(0, -1, 1f))
        }
        videosPage.grid.reloadColumns(); search.grid.reloadColumns()
        if (i == 2) search.refresh()
        if (i == 2 && focus) search.focusInput()
        if (i == 1) albums.refresh()
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
    private fun fullPerm() = perms.all { granted(it) }
    private fun hasPerm() = fullPerm() || Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

    private fun reloadQuiet() = Repo.refresh(this) { render() }

    private fun reload() {
        if (!hasPerm()) { showPermission(); return }
        state.visibility = View.GONE
        partialBar.visibility = if (fullPerm()) View.GONE else View.VISIBLE
        render()                          // מה שכבר ידוע מוצג מיד; השאר מצטרף ברקע
        Repo.refresh(this) { render() }
    }

    private fun render() {
        videosPage.show(Repo.videos)
        if (tab == 1) albums.refresh()
        if (tab == 2) search.refresh()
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
        addView(android.widget.ImageView(context).apply { setImageResource(R.drawable.ic_play_arrow); setColorFilter(Ui.accent)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE; setPadding(Ui.dp(context, 26), Ui.dp(context, 26), Ui.dp(context, 26), Ui.dp(context, 26))
            background = Ui.round(0xFFDBE6FF.toInt(), 28, context) }, LinearLayout.LayoutParams(Ui.dp(context, 96), Ui.dp(context, 96)))
        addView(Ui.text(context, "ברוכים הבאים", 19f, Ui.fg(context), true).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(context, 16), 0, Ui.dp(context, 8)) })
        addView(Ui.text(context, "כדי להציג את התמונות והסרטונים שלך, האפליקציה צריכה גישה למדיה במכשיר.", 14f, Ui.muted(context)).apply { gravity = Gravity.CENTER })
        addView(TextView(context).apply {
            text = "אפשר גישה"; textSize = 14f; setTextColor(android.graphics.Color.WHITE); gravity = Gravity.CENTER
            background = Ui.round(Ui.accent, 24, context); setPadding(Ui.dp(context, 28), Ui.dp(context, 12), Ui.dp(context, 28), Ui.dp(context, 12))
            setOnClickListener { ask() }
        }, Ui.lp(-2, -2).apply { topMargin = Ui.dp(context, 22) })
    }
}

/** לשונית אלבומים: קיצורים (מועדפים, סרטונים, סל מחזור), תיקיות במכשיר, ואלבומים שנוצרו בגלריה. */
class AlbumsView(private val a: BaseActivity) : LinearLayout(a) {
    private val body = LinearLayout(a).apply { orientation = VERTICAL; setPadding(0, 0, 0, Ui.dp(a, 16)) }

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.bg(a))
        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 4)) }
        top.addView(Ui.text(a, "אלבומים", 22f, Ui.fg(a), true), Ui.lp(0, -2, 1f))
        top.addView(Ui.iconBtn(a, R.drawable.ic_add) { Actions.newAlbum(a) { refresh() } })
        addView(top, Ui.lp(-1, -2))
        addView(ScrollView(a).apply { addView(body) }, Ui.lp(-1, 0, 1f))
    }

    private fun open(kind: String, name: String?) =
        a.startActivity(Intent(a, AlbumActivity::class.java).putExtra("kind", kind).putExtra("name", name))

    private fun shortcut(label: String, icon: Int, click: () -> Unit) = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 10), 0)
        background = Ui.round(Ui.chip(a), 16, a)
        addView(Ui.icon(a, icon, 22, Ui.accent))
        addView(Ui.text(a, label, 14f, Ui.fg(a)).apply { setPaddingRelative(Ui.dp(a, 10), 0, 0, 0); maxLines = 1 })
        setOnClickListener { click() }
    }

    private fun section(title: String) = body.addView(Ui.text(a, title, 16f, Ui.fg(a), true).apply {
        setPadding(Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 4)) })

    private var shown: Any? = null

    fun refresh() {
        val store = Store.get(a)
        val vids = Repo.videos
        val mine = store.albums().map { it to store.albumIds(it) }
        // שום דבר לא השתנה: לא בונים מחדש (שומר על מיקום הגלילה)
        val key = Triple(vids, mine, resources.displayMetrics.widthPixels)
        if (key == shown) return
        shown = key
        body.removeAllViews()
        // קיצורים קבועים, כמו בגוגל תמונות
        val row1 = LinearLayout(a).apply { setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), 0) }
        val row2 = LinearLayout(a).apply { setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), 0) }
        fun lpS() = LinearLayout.LayoutParams(0, Ui.dp(a, 52), 1f).apply { marginStart = Ui.dp(a, 4); marginEnd = Ui.dp(a, 4) }
        row1.addView(shortcut("מועדפים", R.drawable.ic_favorite_border) { open("fav", null) }, lpS())
        row1.addView(shortcut("סרטונים", R.drawable.ic_videocam) { open("videos", null) }, lpS())
        row2.addView(shortcut("תמונות", R.drawable.ic_photo_library) { open("photos", null) }, lpS())
        row2.addView(shortcut("סל המחזור", R.drawable.ic_delete) { a.startActivity(Intent(a, TrashActivity::class.java)) }, lpS())
        body.addView(row1); body.addView(row2)

        // תיקיות במכשיר
        val folders = vids.filter { it.path.trimEnd('/').isNotEmpty() }.groupBy { it.folder }
            .toList().sortedWith(compareBy<Pair<String, List<Video>>> { if (it.first.endsWith("Camera")) 0 else 1 }.thenByDescending { it.second.size })
        if (folders.isNotEmpty()) {
            section("במכשיר")
            grid(folders.map { (path, list) -> Triple(folderName(path), list) { open("folder", path) } }, false)
        }
        section("האלבומים שלי")
        if (mine.isEmpty()) body.addView(Ui.text(a, "אין עדיין אלבומים. לחץ על + כדי ליצור.", 14f, Ui.muted(a)).apply { setPadding(Ui.dp(a, 18), Ui.dp(a, 6), Ui.dp(a, 18), 0) })
        else grid(mine.map { (n, ids) -> Triple(n, vids.filter { it.id in ids }) { open("custom", n) } }, true)
    }

    private fun grid(items: List<Triple<String, List<Video>, () -> Unit>>, custom: Boolean) {
        val g = GridLayout(a).apply { columnCount = 2; setPadding(Ui.dp(a, 12), Ui.dp(a, 4), Ui.dp(a, 12), 0) }
        val w = (resources.displayMetrics.widthPixels - Ui.dp(a, 24)) / 2
        for ((title, list, click) in items) {
            val tile = LinearLayout(a).apply { orientation = VERTICAL; setPadding(Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 10)) }
            val img = com.google.android.material.imageview.ShapeableImageView(a).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                shapeAppearanceModel = com.google.android.material.shape.ShapeAppearanceModel.builder().setAllCornerSizes(Ui.dp(a, 14).toFloat()).build()
                setBackgroundColor(Ui.chip(a))
            }
            list.firstOrNull()?.let { Thumbs.load(a, it, 400, img) }
            tile.addView(img, Ui.lp(w - Ui.dp(a, 12), w - Ui.dp(a, 12)))
            tile.addView(Ui.text(a, title, 14f, Ui.fg(a), true).apply { setPadding(0, Ui.dp(a, 6), 0, 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            tile.addView(Ui.text(a, Ui.items(list.size), 12f, Ui.muted(a)))
            tile.setOnClickListener { click() }
            if (custom) tile.setOnLongClickListener {
                androidx.appcompat.app.AlertDialog.Builder(a).setTitle(title).setItems(arrayOf("שנה שם", "מחק אלבום")) { _, i ->
                    if (i == 0) Actions.renameAlbum(a, title) { refresh() }
                    else { Store.get(a).deleteAlbum(title); refresh() }
                }.show(); true
            }
            g.addView(tile, GridLayout.LayoutParams().apply { width = w; height = GridLayout.LayoutParams.WRAP_CONTENT })
        }
        body.addView(g)
    }
}

/** שם תצוגה לתיקייה, לפי Video.folder. */
fun folderName(folder: String): String {
    val vol = folder.substringBefore('|', "")
    val last = folder.substringAfter('|').trimEnd('/').substringAfterLast('/')
    val card = if (vol.isEmpty() || vol == "external_primary") "" else " (כרטיס זיכרון)"
    return when (last.lowercase()) { "camera" -> "מצלמה"; "screenshots" -> "צילומי מסך"; "download" -> "הורדות"; "pictures" -> "תמונות"; else -> last } + card
}

/** לשונית חיפוש: לפי שם, תאריך ומשך. */
class SearchView(private val a: BaseActivity) : LinearLayout(a) {
    val page = VideoPage(a, "")
    val grid get() = page.grid
    private val input = EditText(a)
    private val filters = LinearLayout(a).apply { orientation = VERTICAL }
    private var date = 0
    private var dur = 0

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.bg(a))
        input.apply {
            hint = "חיפוש"; textSize = 14f; Ui.withIcon(a, this, R.drawable.ic_search); gravity = Gravity.CENTER_VERTICAL; setSingleLine(); setTextColor(Ui.fg(a)); setHintTextColor(Ui.muted(a))
            background = Ui.round(Ui.chip(a), 22, a); setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) = refresh()
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
            setOnEditorActionListener { _, _, _ ->
                Store.get(a).addRecent(text.toString())
                (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0); clearFocus(); true
            }
        }
        val top = LinearLayout(a).apply { setPadding(Ui.dp(a, 8), Ui.dp(a, 2), Ui.dp(a, 8), Ui.dp(a, 2)) }
        top.addView(input, Ui.lp(-1, Ui.dp(a, 42)))
        page.topContent = top
        page.insertBelowTop(filters)
        page.setEmpty(R.drawable.ic_search, "לא נמצאו פריטים", null)
        page.onDone = { a.onMediaChanged() }
        page.refreshTop()
        grid.onOpen = { v, list, from -> Store.get(a).addRecent(input.text.toString()); openPlayer(a, v, list, from) }
        addView(page, Ui.lp(-1, -1))
    }

    fun save(b: android.os.Bundle) { b.putString("q", input.text.toString()); b.putInt("qd", date); b.putInt("ql", dur) }
    fun restore(b: android.os.Bundle) { date = b.getInt("qd"); dur = b.getInt("ql"); input.setText(b.getString("q") ?: "") }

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
                rec.forEach { r -> filters.addView(Ui.withIcon(a, Ui.text(a, r, 15f), R.drawable.ic_history, Ui.muted(a), 22, 16).apply {
                    setPadding(Ui.dp(a, 18), Ui.dp(a, 10), Ui.dp(a, 18), Ui.dp(a, 10)); setOnClickListener { input.setText(r); input.setSelection(r.length) } }) }
            }
            if (grid.selecting) grid.clearSelection()
            page.listFrame.visibility = View.GONE
            return
        }
        page.listFrame.visibility = View.VISIBLE
        val now = Calendar.getInstance()
        val startOfDay = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val day = 86_400_000L
        page.show(vids.filter { v ->
            (q.isEmpty() || v.name.contains(q, true)) &&
                when (date) {
                    1 -> v.taken >= startOfDay
                    2 -> v.taken in (startOfDay - day) until startOfDay
                    3 -> v.taken >= startOfDay - 6 * day
                    4 -> Calendar.getInstance().apply { timeInMillis = v.taken }.let { it.get(Calendar.YEAR) == now.get(Calendar.YEAR) && it.get(Calendar.MONTH) == now.get(Calendar.MONTH) }
                    else -> true
                } &&
                when (dur) { 1 -> v.isVideo && v.durMs <= 60_000; 2 -> v.isVideo && v.durMs in 60_000..300_000; 3 -> v.isVideo && v.durMs > 300_000; else -> true }
        })
    }
}
