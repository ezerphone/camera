package com.mediatech.gallery

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

/** מציג תמונות: זום בצביטה ולחיצה כפולה, החלקה לתמונה הבאה/הקודמת. גם יעד של "פתח באמצעות". */
class ViewerActivity : BaseActivity() {
    private var list: List<Video> = emptyList()
    private var index = 0
    private var external = false
    private lateinit var img: ImageView
    private lateinit var touch: View
    private lateinit var topBar: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var favBtn: ImageView
    private lateinit var delBtn: ImageView
    private val io = Executors.newSingleThreadExecutor()
    private var controlsOn = true
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f
    private val cur get() = list.getOrNull(index)
    private lateinit var root: FrameLayout
    private val bg = android.graphics.drawable.ColorDrawable(Color.BLACK)
    private var startId = -1L
    private var entering = false
    private var pending: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.data
        if (intent.action == Intent.ACTION_VIEW && data != null) {
            // התמונה עצמה מוצגת מיד; השם והתמונות השכנות נטענים ברקע
            external = true
            list = listOf(Video(-1, "תמונה", 0, 0, 0, 0, 0, "", 0, 0, false, data))
        } else {
            val ids = intent.getLongArrayExtra("ids") ?: LongArray(0)
            list = Repo.byIds(ids).filter { !it.isVideo }
            // לפי מזהה ולא לפי מיקום: הרשימה יכלה להשתנות מאז
            val want = savedInstanceState?.getLong("id") ?: ids.getOrNull(intent.getIntExtra("index", 0)) ?: -1L
            if (list.isEmpty()) Repo.lookup(this, want, false)?.let { list = listOf(it) }
            index = list.indexOfFirst { it.id == want }.coerceAtLeast(0)
        }
        if (list.isEmpty()) { finish(); return }
        startId = cur?.id ?: -1

        root = FrameLayout(this).apply { background = bg }
        img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        // מעבר "גדילה" מהרשת: התמונה הממוזערת מוצגת מיד, והמלאה מחליפה אותה אחרי האנימציה
        val tn = intent.getStringExtra("tn").takeIf { savedInstanceState == null }
        if (tn != null && !external) {
            img.transitionName = tn
            cur?.let { v -> Thumbs.cached(v.id)?.let { img.setImageBitmap(it) } }
            entering = true
            postponeEnterTransition()
            img.postDelayed({ endEnter() }, 900)          // גם אם המעבר לא רץ, התמונה המלאה תוצג
            window.sharedElementEnterTransition?.addListener(object : android.transition.Transition.TransitionListener {
                override fun onTransitionEnd(t: android.transition.Transition) { endEnter() }
                override fun onTransitionCancel(t: android.transition.Transition) = onTransitionEnd(t)
                override fun onTransitionStart(t: android.transition.Transition) {}
                override fun onTransitionPause(t: android.transition.Transition) {}
                override fun onTransitionResume(t: android.transition.Transition) {}
            })
            img.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean { img.viewTreeObserver.removeOnPreDrawListener(this); startPostponedEnterTransition(); return true }
            })
        }
        root.addView(img, FrameLayout.LayoutParams(-1, -1))
        touch = View(this)
        root.addView(touch, FrameLayout.LayoutParams(-1, -1))

        topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 8), Ui.dp(context, 4), Ui.dp(context, 8), Ui.dp(context, 4))
        }
        topBar.addView(Ui.iconBtn(this, R.drawable.ic_arrow_back, 24, Color.WHITE) { close() })
        topBar.addView(View(this), Ui.lp(0, 1, 1f))
        topBar.addView(Ui.iconBtn(this, R.drawable.ic_more_vert, 24, Color.WHITE) { showMenu(it) })
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 6))
        }
        favBtn = Ui.iconBtn(this, R.drawable.ic_favorite_border, 24, Color.WHITE) { toggleFav() }
        if (external) favBtn.visibility = View.GONE
        actions.addView(favBtn, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_share, 24, Color.WHITE) { cur?.let { Actions.share(this, listOf(it)) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_document_scanner, 24, Color.WHITE) { cur?.let { Ocr.show(this, it.uri) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_info_outline, 24, Color.WHITE) { cur?.let { Details.show(this, it) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        delBtn = Ui.iconBtn(this, R.drawable.ic_delete, 24, Color.WHITE) { deleteCurrent() }
        if (external) delBtn.visibility = View.GONE
        actions.addView(delBtn, Ui.lp(0, Ui.dp(this, 48), 1f))
        root.addView(actions, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
        edgeToEdge(root, topBar, actions)
        applyMode()
        setupGestures()
        load()
        if (external && data != null) findNeighbours(data)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); cur?.let { out.putLong("id", it.id) } }

    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); img.post { apply() } }

    /** תמונה שנפתחה מאפליקציה אחרת: אם היא תמונה במכשיר, אפשר להחליק בין התמונות שבאותה תיקייה, למחוק ולשנות שם. */
    private fun findNeighbours(data: Uri) = io.execute {
        try {
            var name = ""; var size = 0L
            contentResolver.query(data, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: "" }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            }
            if (name.isEmpty()) return@execute
            runOnUiThread { if (external) list = list.map { it.copy(name = name, size = size) } }
            val all = Repo.photos(this)
            val id = if (data.authority == MediaStore.AUTHORITY) data.lastPathSegment?.toLongOrNull() else null
            fun same(v: Video) = v.name == name && v.size == size
            val me = all.firstOrNull { it.id == id && same(it) } ?: all.firstOrNull { same(it) } ?: return@execute
            val near = all.filter { it.folder == me.folder }
            runOnUiThread {
                if (isDestroyed || !external) return@runOnUiThread
                list = near; index = near.indexOfFirst { it.id == me.id }; external = false
                favBtn.visibility = View.VISIBLE; delBtn.visibility = View.VISIBLE
                showFav(me)
            }
        } catch (_: Throwable) {}
    }

    private fun showFav(v: Video) = favBtn.setImageResource(if (v.id in Store.get(this).favorites()) R.drawable.ic_favorite else R.drawable.ic_favorite_border)

    @Volatile private var token = 0

    private fun load() {
        val v = cur ?: return
        val my = ++token
        scale = 1f; tx = 0f; ty = 0f; apply()
        pending = null
        // עד שהתמונה המלאה מוכנה מוצגת הממוזערת שלה (ולא התמונה הקודמת)
        if (!entering || img.drawable == null) img.setImageBitmap(if (v.id >= 0) Thumbs.cached(v.id) else null)
        showFav(v)
        io.execute {
            if (my != token) return@execute                 // כבר עברו הלאה: לא מפענחים לחינם
            val bmp: Bitmap? = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, v.uri)) { dec, info, _ ->
                    val s = max(1, max(info.size.width, info.size.height) / 2400)
                    dec.setTargetSampleSize(s)
                }
            } catch (_: Throwable) { null }
            runOnUiThread {
                if (my != token || isDestroyed) return@runOnUiThread
                when { bmp == null -> toast("לא ניתן להציג את התמונה"); entering -> pending = bmp; else -> { img.setImageBitmap(bmp); if (scale > 1f) apply() } }
            }
        }
    }

    private fun endEnter() {
        if (!entering) return
        entering = false
        pending?.let { img.setImageBitmap(it) }; pending = null
    }

    private var pagingTo = -1
    private var bgAnim: android.animation.ValueAnimator? = null

    /** מסיים מיד אנימציה שרצה, כדי שנגיעה חדשה תתחיל ממצב נקי (שתי החלקות מהירות = שתי תמונות). */
    private fun finishAnimations() {
        val t = pagingTo; pagingTo = -1
        img.animate().cancel(); bgAnim?.cancel(); bgAnim = null
        bg.alpha = 255
        if (t in list.indices && t != index) { index = t; load() } else apply()
    }

    /** זום סביב נקודה: מה שמתחת לאצבע נשאר מתחתיה. */
    private fun zoomTo(s: Float, fx: Float, fy: Float) {
        val n = s.coerceIn(1f, 6f)
        val cx = fx - img.width / 2f; val cy = fy - img.height / 2f
        tx = cx - (cx - tx) * n / scale; ty = cy - (cy - ty) * n / scale
        scale = n; apply()
    }

    private fun setupGestures() {
        val sg = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { zoomTo(scale * d.scaleFactor, d.focusX, d.focusY); return true }
        }).apply { isQuickScaleEnabled = false }
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { toggleControls(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { zoomTo(if (scale > 1.05f) 1f else 2.5f, e.x, e.y); return true }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (scale > 1f && e2.pointerCount == 1) { tx -= dx; ty -= dy; apply() }
                return true
            }
        })
        // החלקה למטה סוגרת: התמונה זזה עם האצבע והרקע מתבהר
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var sx = 0f; var sy = 0f; var dismiss = false; var hdrag = false; var hadControls = false
        var multi = false                                   // הייתה אצבע שנייה: המחווה הזו היא זום בלבד, עד שכל האצבעות עולות
        var vt: android.view.VelocityTracker? = null
        // מעבר בין תמונות: התמונה זזה עם האצבע. בעברית, גרירה ימינה = התמונה הבאה (הישנה יותר), כמו סדר הרשת
        fun target(dx: Float) = if (dx > 0) index + 1 else index - 1
        fun restoreControls() { if (hadControls && !controlsOn) toggleControls() }
        touch.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) { vt?.recycle(); vt = android.view.VelocityTracker.obtain() }
            vt?.addMovement(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = ev.x; sy = ev.y; dismiss = false; hdrag = false; multi = false
                    if (pagingTo >= 0 || scale <= 1f) finishAnimations()
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    multi = true
                    if (dismiss) restoreControls()
                    if (hdrag || dismiss) { hdrag = false; dismiss = false; finishAnimations() }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - sx; val dy = ev.y - sy
                    if (!multi && scale <= 1f && !dismiss && !hdrag) {
                        if (list.size > 1 && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.3f) hdrag = true
                        else if (dy > slop * 2 && dy > abs(dx) * 1.5f) { dismiss = true; hadControls = controlsOn; if (controlsOn) toggleControls() }
                    }
                    if (hdrag) { img.translationX = if (target(dx) in list.indices) dx else dx * 0.25f; return@setOnTouchListener true }
                    if (dismiss) { dragDismiss(dx, dy); return@setOnTouchListener true }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (hdrag) {
                    hdrag = false
                    val dx = ev.x - sx
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val t = target(dx)
                    val go = ev.actionMasked == MotionEvent.ACTION_UP && t in list.indices &&
                        (abs(dx) > root.width * 0.22f || (abs(vx) > 1000 && (vx > 0) == (dx > 0)))
                    if (go) pageTo(t, dx > 0) else img.animate().translationX(0f).setDuration(180).start()
                    return@setOnTouchListener true
                } else if (dismiss) {
                    dismiss = false
                    if (ev.actionMasked == MotionEvent.ACTION_UP && ev.y - sy > Ui.dp(this, 110)) close() else { settle(); restoreControls() }
                    return@setOnTouchListener true
                }
            }
            sg.onTouchEvent(ev); if (!sg.isInProgress) gd.onTouchEvent(ev); true
        }
    }

    /** אנימציית מעבר: הנוכחית יוצאת לצד אחד, הבאה נכנסת מהצד השני. */
    private fun pageTo(t: Int, toRight: Boolean) {
        val w = root.width.toFloat()
        pagingTo = t
        img.animate().translationX(if (toRight) w else -w).setDuration(150).withEndAction {
            if (pagingTo != t) return@withEndAction
            pagingTo = -1
            if (t !in list.indices) { apply(); return@withEndAction }
            index = t
            load()
            img.translationX = if (toRight) -w else w
            img.animate().translationX(0f).setDuration(170).withEndAction(null).start()
        }.start()
    }

    private fun dragDismiss(dx: Float, dy: Float) {
        val f = (dy / root.height.coerceAtLeast(1)).coerceIn(0f, 1f)
        img.translationX = dx * 0.5f; img.translationY = dy.coerceAtLeast(0f)
        img.scaleX = 1f - f * 0.35f; img.scaleY = img.scaleX
        bg.alpha = (255 * (1f - (f * 1.8f).coerceAtMost(1f))).toInt()
    }

    private fun settle() {
        img.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(200).start()
        bgAnim = android.animation.ValueAnimator.ofInt(bg.alpha, 255).apply { duration = 200; addUpdateListener { bg.alpha = it.animatedValue as Int }; start() }
    }

    /** סגירה עם חזרה לתמונה הממוזערת שלה ברשת (אם היא מוצגת שם). */
    private fun close() {
        if (!external && intent.getStringExtra("tn") != null) {
            // המעבר חזרה "מתכווץ" רק לתמונה שממנה פתחו; אחרי מעבר לתמונה אחרת נסגרים בהתפוגגות
            if (cur?.id == startId) supportFinishAfterTransition()
            else { finish(); @Suppress("DEPRECATION") overridePendingTransition(0, android.R.anim.fade_out) }
        } else finish()
    }

    @Deprecated("back")
    override fun onBackPressed() { close() }

    private fun apply() {
        // הגבלה לפי התמונה עצמה ולא לפי המסך, כדי שלא תיגרר החוצה
        val d = img.drawable
        val w = img.width.toFloat(); val h = img.height.toFloat()
        val fit = if (d == null || d.intrinsicWidth <= 0 || w == 0f) 0f else minOf(w / d.intrinsicWidth, h / d.intrinsicHeight)
        val dw = if (fit > 0) d.intrinsicWidth * fit else w; val dh = if (fit > 0) d.intrinsicHeight * fit else h
        val maxX = ((dw * scale - w) / 2f).coerceAtLeast(0f); val maxY = ((dh * scale - h) / 2f).coerceAtLeast(0f)
        tx = tx.coerceIn(-maxX, maxX); ty = ty.coerceIn(-maxY, maxY)
        if (scale == 1f) { tx = 0f; ty = 0f }
        img.scaleX = scale; img.scaleY = scale; img.translationX = tx; img.translationY = ty
    }

    override fun onDestroy() { token++; io.shutdown(); super.onDestroy() }

    private fun toggleControls() {
        controlsOn = !controlsOn
        applyMode()
    }

    /**
     * התמונה תמיד במסך מלא על רקע שחור, בלי להקטין אותה.
     * הסרגלים שקופים: רק אייקונים לבנים מעל התמונה, עם הצללה עדינה מאוד בקצוות כדי שיראו אותם גם על תמונה בהירה.
     * לחיצה על התמונה מעלימה את האייקונים ואת פסי המערכת.
     */
    private fun applyMode() {
        val vis = if (controlsOn) View.VISIBLE else View.GONE
        topBar.visibility = vis; actions.visibility = vis
        val a = bg.alpha
        bg.color = Color.BLACK; bg.alpha = a
        topBar.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x40000000, 0))
        actions.background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x40000000, 0))
        for (g in listOf(topBar, actions)) for (k in 0 until g.childCount) (g.getChildAt(k) as? ImageView)?.setColorFilter(Color.WHITE)
        immersive(!controlsOn)
        barIcons(false)
    }

    private fun toggleFav() {
        val v = cur ?: return
        val on = v.id !in Store.get(this).favorites()
        Store.get(this).setFavorite(listOf(v.id), on)
        favBtn.setImageResource(if (on) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
    }

    private fun showMenu(anchor: View) {
        PopupMenu(this, anchor, Gravity.START).apply {
            menu.add(0, 4, 0, "קבע כ…")
            menu.add(0, 5, 1, "חילוץ טקסט")
            if (!external) { menu.add(0, 1, 2, "שנה שם"); menu.add(0, 2, 3, "הוסף לאלבום") }
            menu.add(0, 3, 4, "פתח באפליקציה אחרת")
            setOnMenuItemClickListener {
                val v = cur
                if (v != null) when (it.itemId) {
                    1 -> Actions.rename(this@ViewerActivity, v) { n -> list = list.map { x -> if (x.id == v.id) x.copy(name = n) else x } }
                    2 -> Actions.addToAlbum(this@ViewerActivity, listOf(v)) { toast("נוסף לאלבום") }
                    4 -> setAs(v)
                    5 -> Ocr.show(this@ViewerActivity, v.uri)
                    3 -> try { startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(v.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) } catch (_: Throwable) { toast("לא ניתן לפתוח את הקובץ") }
                }
                true
            }
        }.show()
    }

    /** "קבע כ…": טפט, תמונת איש קשר וכו' - האפליקציות שהמכשיר מציע. */
    private fun setAs(v: Video) {
        val i = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(v.uri, contentResolver.getType(v.uri) ?: "image/*")
            .putExtra("mimeType", contentResolver.getType(v.uri) ?: "image/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(Intent.createChooser(i, "קבע כ…")) } catch (_: Throwable) { toast("אין אפליקציה מתאימה") }
    }

    private fun deleteCurrent() {
        val v = cur ?: return
        Actions.confirmTrash(this, listOf(v)) {
            list = list.filter { it.id != v.id }
            if (list.isEmpty()) finish() else { index = index.coerceAtMost(list.size - 1); load() }
        }
    }
}
