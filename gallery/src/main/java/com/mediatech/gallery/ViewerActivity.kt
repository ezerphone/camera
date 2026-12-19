package com.mediatech.gallery

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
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
        } else {
            ids = intent.getLongArrayExtra("ids") ?: LongArray(0)
            list = Repo.byIds(ids).filter { !it.isVideo }
            index = intent.getIntExtra("index", 0).coerceIn(0, (list.size - 1).coerceAtLeast(0))
        }
        if (list.isEmpty()) { finish(); return }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(img, FrameLayout.LayoutParams(-1, -1))
        touch = View(this)
        root.addView(touch, FrameLayout.LayoutParams(-1, -1))

        topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 8), Ui.dp(context, 24), Ui.dp(context, 8), Ui.dp(context, 8))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xAA000000.toInt(), 0))
        }
        topBar.addView(Ui.iconBtn(this, R.drawable.ic_arrow_back, 24, Color.WHITE) { finish() })
        topBar.addView(View(this), Ui.lp(0, 1, 1f))
        if (!external) topBar.addView(Ui.iconBtn(this, R.drawable.ic_more_vert, 24, Color.WHITE) { showMenu(it) })
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0))
            setPadding(0, Ui.dp(context, 12), 0, Ui.dp(context, 10))
        }
        favBtn = Ui.iconBtn(this, R.drawable.ic_favorite_border, 24, Color.WHITE) { toggleFav() }
        if (!external) actions.addView(favBtn, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_share, 24, Color.WHITE) { cur?.let { Actions.share(this, listOf(it)) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_info_outline, 24, Color.WHITE) { cur?.let { Details.show(this, it) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        if (!external) actions.addView(Ui.iconBtn(this, R.drawable.ic_delete, 24, Color.WHITE) { deleteCurrent() }, Ui.lp(0, Ui.dp(this, 48), 1f))
        root.addView(actions, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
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
            runOnUiThread { if (my == index && !isDestroyed) { if (bmp != null) img.setImageBitmap(bmp) else toast("לא ניתן להציג את התמונה") } }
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
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (scale <= 1f && e1 != null && abs(vx) > 900 && abs(vx) > abs(vy) * 1.5f && !external) {
                    val next = if (vx < 0) index + 1 else index - 1      // החלקה שמאלה = הבאה
                    if (next in list.indices) { index = next; load() }
                    return true
                }
                return false
            }
        })
        touch.setOnTouchListener { _, ev -> sg.onTouchEvent(ev); if (!sg.isInProgress) gd.onTouchEvent(ev); true }
    }

    private fun apply() {
        val maxX = (scale - 1f) * img.width / 2f; val maxY = (scale - 1f) * img.height / 2f
        tx = tx.coerceIn(-maxX, maxX); ty = ty.coerceIn(-maxY, maxY)
        if (scale == 1f) { tx = 0f; ty = 0f }
        img.scaleX = scale; img.scaleY = scale; img.translationX = tx; img.translationY = ty
    }

    private fun toggleControls() {
        controlsOn = !controlsOn
        val vis = if (controlsOn) View.VISIBLE else View.GONE
        topBar.visibility = vis; actions.visibility = vis
    }

    private fun toggleFav() {
        val v = cur ?: return
        val on = v.id !in Store.get(this).favorites()
        Store.get(this).setFavorite(listOf(v.id), on)
        favBtn.setImageResource(if (on) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
    }

    private fun showMenu(anchor: View) {
        PopupMenu(this, anchor, Gravity.START).apply {
            menu.add(0, 1, 0, "שנה שם"); menu.add(0, 2, 1, "הוסף לאלבום"); menu.add(0, 3, 2, "פתח באפליקציה אחרת")
            setOnMenuItemClickListener {
                val v = cur
                if (v != null) when (it.itemId) {
                    1 -> Actions.rename(this@ViewerActivity, v) { list = Repo.byIds(ids).filter { x -> !x.isVideo }; if (index >= list.size) index = list.size - 1 }
                    2 -> Actions.addToAlbum(this@ViewerActivity, listOf(v)) { toast("נוסף לאלבום") }
                    3 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(v.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                }
                true
            }
        }.show()
    }

    private fun deleteCurrent() {
        val v = cur ?: return
        Actions.confirmTrash(this, listOf(v)) {
            list = Repo.byIds(ids).filter { !it.isVideo }
            if (list.isEmpty()) finish() else { index = index.coerceAtMost(list.size - 1); load() }
        }
    }
}
