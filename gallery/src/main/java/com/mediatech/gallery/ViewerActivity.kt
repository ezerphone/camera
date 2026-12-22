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
    private lateinit var ids: LongArray
    private var list: List<Video> = emptyList()
    private var index = 0
    private var external = false
    private lateinit var img: ImageView
    private lateinit var touch: View
    private lateinit var topBar: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var favBtn: ImageView
    private val io = Executors.newSingleThreadExecutor()
    private var controlsOn = true
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f
    private val cur get() = list.getOrNull(index)
    private lateinit var root: FrameLayout
    private val bg = android.graphics.drawable.ColorDrawable(Color.BLACK)
    private var startIndex = 0
    private var entering = false
    private var pending: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.data
        if (intent.action == Intent.ACTION_VIEW && data != null) {
            external = true
            var name = "תמונה"; var size = 0L
            try { contentResolver.query(data, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            } } catch (_: Throwable) {}
            list = listOf(Video(-1, name, System.currentTimeMillis(), 0, size, 0, 0, "", 0, 0, false, data))
            // תמונה שנפתחה מאפליקציה אחרת: אם היא תמונה במכשיר, אפשר להחליק בין התמונות שבאותה תיקייה
            try {
                val id = if (data.authority == MediaStore.AUTHORITY) android.content.ContentUris.parseId(data)
                else contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID),
                    "${MediaStore.Images.Media.DISPLAY_NAME}=? AND ${MediaStore.Images.Media.SIZE}=?", arrayOf(name, size.toString()), null)
                    ?.use { c -> if (c.moveToFirst()) c.getLong(0) else -1L } ?: -1L
                if (id >= 0) {
                    val all = Repo.photos(this)
                    val me = all.firstOrNull { it.id == id }
                    if (me != null) {
                        list = all.filter { it.path == me.path }
                        index = list.indexOfFirst { it.id == id }.coerceAtLeast(0)
                        external = false
                    }
                }
            } catch (_: Throwable) {}
        } else {
            ids = intent.getLongArrayExtra("ids") ?: LongArray(0)
            list = Repo.byIds(ids).filter { !it.isVideo }
            index = intent.getIntExtra("index", 0).coerceIn(0, (list.size - 1).coerceAtLeast(0))
        }
        if (list.isEmpty()) { finish(); return }
        startIndex = index

        root = FrameLayout(this).apply { background = bg }
        img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        // מעבר "גדילה" מהרשת: התמונה הממוזערת מוצגת מיד, והמלאה מחליפה אותה אחרי האנימציה
        val tn = intent.getStringExtra("tn")
        if (tn != null && !external) {
            img.transitionName = tn
            cur?.let { v -> Thumbs.cached(v.id)?.let { img.setImageBitmap(it) } }
            entering = true
            postponeEnterTransition()
            window.sharedElementEnterTransition?.addListener(object : android.transition.Transition.TransitionListener {
                override fun onTransitionEnd(t: android.transition.Transition) { entering = false; pending?.let { img.setImageBitmap(it) }; pending = null }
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
        if (!external) actions.addView(favBtn, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_share, 24, Color.WHITE) { cur?.let { Actions.share(this, listOf(it)) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_document_scanner, 24, Color.WHITE) { cur?.let { Ocr.show(this, it.uri) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_info_outline, 24, Color.WHITE) { cur?.let { Details.show(this, it) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        if (!external) actions.addView(Ui.iconBtn(this, R.drawable.ic_delete, 24, Color.WHITE) { deleteCurrent() }, Ui.lp(0, Ui.dp(this, 48), 1f))
        root.addView(actions, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
        edgeToEdge(root, topBar, actions)
        applyMode()
        setupGestures()
        load()
    }

    private fun load() {
        val v = cur ?: return
        scale = 1f; tx = 0f; ty = 0f; apply()
        favBtn.setImageResource(if (v.id in Store.get(this).favorites()) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        val my = index
        io.execute {
            val bmp: Bitmap? = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, v.uri)) { dec, info, _ ->
                    val s = max(1, max(info.size.width, info.size.height) / 2400)
                    dec.setTargetSampleSize(s)
                }
            } catch (_: Throwable) { null }
            runOnUiThread {
                if (my != index || isDestroyed) return@runOnUiThread
                when { bmp == null -> toast("לא ניתן להציג את התמונה"); entering -> pending = bmp; else -> img.setImageBitmap(bmp) }
            }
        }
    }

    private fun setupGestures() {
        val sg = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { scale = (scale * d.scaleFactor).coerceIn(1f, 6f); apply(); return true }
        })
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { toggleControls(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { scale = if (scale > 1.05f) 1f else 2.5f; apply(); return true }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (scale > 1f && e2.pointerCount == 1) { tx -= dx; ty -= dy; apply() }
                return true
            }
        })
        // החלקה למטה סוגרת: התמונה זזה עם האצבע והרקע מתבהר
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var sx = 0f; var sy = 0f; var dismiss = false; var hdrag = false
        var vt: android.view.VelocityTracker? = null
        // מעבר בין תמונות: התמונה זזה עם האצבע. בעברית, גרירה ימינה = התמונה הבאה (הישנה יותר), כמו סדר הרשת
        fun target(dx: Float) = if (dx > 0) index + 1 else index - 1
        touch.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) { vt?.recycle(); vt = android.view.VelocityTracker.obtain() }
            vt?.addMovement(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = ev.x; sy = ev.y; dismiss = false; hdrag = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - sx; val dy = ev.y - sy
                    if (!dismiss && !hdrag && scale <= 1f && ev.pointerCount == 1 && list.size > 1 && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.3f) hdrag = true
                    if (hdrag) { img.translationX = if (target(dx) in list.indices) dx else dx * 0.25f; return@setOnTouchListener true }
                    if (!dismiss && scale <= 1f && ev.pointerCount == 1 && dy > slop * 2 && dy > abs(dx) * 1.5f) { dismiss = true; if (controlsOn) toggleControls() }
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
                    if (ev.y - sy > Ui.dp(this, 110)) close() else settle()
                    return@setOnTouchListener true
                }
            }
            sg.onTouchEvent(ev); if (!sg.isInProgress) gd.onTouchEvent(ev); true
        }
    }

    /** אנימציית מעבר: הנוכחית יוצאת לצד אחד, הבאה נכנסת מהצד השני. */
    private fun pageTo(t: Int, toRight: Boolean) {
        val w = root.width.toFloat()
        img.animate().translationX(if (toRight) w else -w).setDuration(150).withEndAction {
            index = t
            img.setImageBitmap(cur?.let { Thumbs.cached(it.id) })
            load()
            img.translationX = if (toRight) -w else w
            img.animate().translationX(0f).setDuration(170).start()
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
        android.animation.ValueAnimator.ofInt(bg.alpha, 255).apply { duration = 200; addUpdateListener { bg.alpha = it.animatedValue as Int } }.start()
    }

    /** סגירה עם חזרה לתמונה הממוזערת שלה ברשת (אם היא מוצגת שם). */
    private fun close() {
        if (!external && intent.getStringExtra("tn") != null) {
            img.transitionName = cur?.let { "media_${it.id}" }
            supportFinishAfterTransition()
        } else finish()
    }

    @Deprecated("back")
    override fun onBackPressed() { close() }

    private fun apply() {
        val maxX = (scale - 1f) * img.width / 2f; val maxY = (scale - 1f) * img.height / 2f
        tx = tx.coerceIn(-maxX, maxX); ty = ty.coerceIn(-maxY, maxY)
        if (scale == 1f) { tx = 0f; ty = 0f }
        img.scaleX = scale; img.scaleY = scale; img.translationX = tx; img.translationY = ty
    }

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
                    1 -> Actions.rename(this@ViewerActivity, v) { list = Repo.byIds(ids).filter { x -> !x.isVideo }; if (index >= list.size) index = list.size - 1 }
                    2 -> Actions.addToAlbum(this@ViewerActivity, listOf(v)) { toast("נוסף לאלבום") }
                    4 -> setAs(v)
                    5 -> Ocr.show(this@ViewerActivity, v.uri)
                    3 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(v.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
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
            list = Repo.byIds(ids).filter { !it.isVideo }
            if (list.isEmpty()) finish() else { index = index.coerceAtMost(list.size - 1); load() }
        }
    }
}
