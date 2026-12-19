package com.mediatech.gallery

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.GestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlayerActivity : BaseActivity() {
    private lateinit var ids: LongArray
    private var list: List<Video> = emptyList()
    private var index = 0
    private lateinit var player: ExoPlayer
    private lateinit var pv: PlayerView
    private lateinit var touch: View
    private lateinit var topBar: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var playBtn: TextView
    private lateinit var seek: SeekBar
    private lateinit var tPos: TextView
    private lateinit var tDur: TextView
    private lateinit var favBtn: TextView
    private lateinit var muteBtn: TextView
    private lateinit var skipLabel: TextView
    private val h = Handler(Looper.getMainLooper())
    private var dragging = false
    private var controlsOn = true
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f

    private val tick = object : Runnable {
        override fun run() {
            if (!dragging && player.duration > 0) { seek.max = player.duration.toInt(); seek.progress = player.currentPosition.toInt() }
            tPos.text = Ui.duration(player.currentPosition)
            h.postDelayed(this, 250)
        }
    }
    private val hideControls = Runnable { if (player.isPlaying) showControls(false) }

    private val cur get() = list.getOrNull(index)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ids = intent.getLongArrayExtra("ids") ?: LongArray(0)
        index = intent.getIntExtra("index", 0)
        list = Repo.byIds(ids)
        if (list.isEmpty()) { finish(); return }
        index = index.coerceIn(0, list.size - 1)

        player = ExoPlayer.Builder(this).build()
        if (Prefs.rememberVolume(this)) player.volume = Prefs.volume(this)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        pv = PlayerView(this).apply {
            useController = false; player = this@PlayerActivity.player
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShutterBackgroundColor(Color.TRANSPARENT)
        }
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))
        touch = View(this)
        root.addView(touch, FrameLayout.LayoutParams(-1, -1))

        // סרגל עליון
        topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 8), Ui.dp(context, 24), Ui.dp(context, 8), Ui.dp(context, 8))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xAA000000.toInt(), 0))
        }
        topBar.addView(Ui.iconBtn(this, "›", 26f, Color.WHITE) { finish() })
        topBar.addView(View(this), Ui.lp(0, 1, 1f))
        topBar.addView(Ui.iconBtn(this, "⋮", 22f, Color.WHITE) { showMenu(it) })
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // כפתור הפעלה במרכז
        playBtn = TextView(this).apply {
            text = "▶"; textSize = 32f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = Ui.round(0x73000000, 40, context); setOnClickListener { togglePlay() }
        }
        root.addView(playBtn, FrameLayout.LayoutParams(Ui.dp(this, 80), Ui.dp(this, 80), Gravity.CENTER))

        // אינדיקציית דילוג
        skipLabel = TextView(this).apply {
            textSize = 16f; setTextColor(Color.WHITE); visibility = View.GONE; gravity = Gravity.CENTER
            background = Ui.round(0x99000000.toInt(), 28, context)
            setPadding(Ui.dp(context, 18), Ui.dp(context, 10), Ui.dp(context, 18), Ui.dp(context, 10))
        }
        root.addView(skipLabel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        // סרגל תחתון: התקדמות + פעולות
        bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 16), Ui.dp(context, 8), Ui.dp(context, 16), Ui.dp(context, 8))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0))
        }
        seek = SeekBar(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) { player.seekTo(p.toLong()); tPos.text = Ui.duration(p.toLong()) } }
                override fun onStartTrackingTouch(s: SeekBar?) { dragging = true; h.removeCallbacks(hideControls) }
                override fun onStopTrackingTouch(s: SeekBar?) { dragging = false; scheduleHide() }
            })
        }
        val times = LinearLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        tPos = Ui.text(this, "0:00", 12f, 0xFFDDDDDD.toInt()); tDur = Ui.text(this, "0:00", 12f, 0xFFDDDDDD.toInt())
        muteBtn = Ui.iconBtn(this, "🔊", 14f, Color.WHITE) { toggleMute() }
        times.addView(tPos, Ui.lp(0, -2, 1f)); times.addView(muteBtn); times.addView(tDur)
        bottom.addView(seek, Ui.lp(-1, -2)); bottom.addView(times, Ui.lp(-1, -2))

        actions = LinearLayout(this).apply { gravity = Gravity.CENTER }
        favBtn = Ui.iconBtn(this, "♡", 22f, Color.WHITE) { toggleFav() }
        actions.addView(favBtn, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, "⇪", 22f, Color.WHITE) { cur?.let { Actions.share(this, listOf(it)) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, "ⓘ", 22f, Color.WHITE) { showDetails() }, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, "🗑", 22f, Color.WHITE) { deleteCurrent() }, Ui.lp(0, Ui.dp(this, 48), 1f))
        bottom.addView(actions, Ui.lp(-1, -2))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)

        setupGestures()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { updatePlayUi(); if (isPlaying) scheduleHide() else showControls(true) }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) { tDur.text = Ui.duration(player.duration); seek.max = player.duration.toInt() }
                if (state == Player.STATE_ENDED) { showControls(true); updatePlayUi() }
            }
        })
        load(index)
        applyOrientation()
        h.post(tick)
    }

    private fun load(i: Int) {
        index = i
        val v = cur ?: return
        resetZoom()
        player.setMediaItem(MediaItem.fromUri(v.uri))
        player.prepare()
        player.playWhenReady = Prefs.autoplay(this)
        tDur.text = Ui.duration(v.durMs); seek.max = v.durMs.toInt().coerceAtLeast(1); seek.progress = 0
        favBtn.text = if (v.id in Store.get(this).favorites()) "♥" else "♡"
        muteBtn.text = if (player.volume == 0f) "🔇" else "🔊"
        updatePlayUi(); showControls(true)
    }

    private fun updatePlayUi() {
        val ended = player.playbackState == Player.STATE_ENDED
        playBtn.text = if (ended) "↻" else if (player.isPlaying) "❚❚" else "▶"
        playBtn.visibility = if (controlsOn) View.VISIBLE else View.GONE
    }

    private fun togglePlay() {
        if (player.playbackState == Player.STATE_ENDED) { player.seekTo(0); player.play() }
        else if (player.isPlaying) player.pause() else player.play()
    }

    private fun toggleMute() {
        player.volume = if (player.volume == 0f) 1f else 0f
        muteBtn.text = if (player.volume == 0f) "🔇" else "🔊"
        if (Prefs.rememberVolume(this)) Prefs.setVolume(this, player.volume)
    }

    private fun toggleFav() {
        val v = cur ?: return
        val on = v.id !in Store.get(this).favorites()
        Store.get(this).setFavorite(listOf(v.id), on)
        favBtn.text = if (on) "♥" else "♡"
    }

    private fun showControls(on: Boolean) {
        controlsOn = on
        val vis = if (on) View.VISIBLE else View.GONE
        topBar.visibility = vis; bottom.visibility = vis
        playBtn.visibility = if (on) View.VISIBLE else View.GONE
        if (on) scheduleHide()
    }

    private fun scheduleHide() { h.removeCallbacks(hideControls); if (player.isPlaying) h.postDelayed(hideControls, 3000) }

    // ---- מחוות: צביטה לזום, גרירה בזום, לחיצה כפולה לדילוג 30 שניות
    private fun setupGestures() {
        val sg = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { scale = (scale * d.scaleFactor).coerceIn(1f, 5f); applyZoom(); return true }
        })
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { showControls(!controlsOn); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val back = e.x < touch.width / 2f          // שמאל פיזי = אחורה, ימין = קדימה
                skip(if (back) -30_000L else 30_000L, back); return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (scale > 1f && e2.pointerCount == 1) { tx -= dx; ty -= dy; applyZoom() }
                return true
            }
        })
        touch.setOnTouchListener { _, ev -> sg.onTouchEvent(ev); if (!sg.isInProgress) gd.onTouchEvent(ev); true }
    }

    private fun applyZoom() {
        val maxX = (scale - 1f) * pv.width / 2f; val maxY = (scale - 1f) * pv.height / 2f
        tx = tx.coerceIn(-maxX, maxX); ty = ty.coerceIn(-maxY, maxY)
        if (scale == 1f) { tx = 0f; ty = 0f }
        pv.scaleX = scale; pv.scaleY = scale; pv.translationX = tx; pv.translationY = ty
    }

    private fun resetZoom() { scale = 1f; tx = 0f; ty = 0f; if (::pv.isInitialized) applyZoom() }

    private fun skip(deltaMs: Long, back: Boolean) {
        val dur = if (player.duration > 0) player.duration else Long.MAX_VALUE
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, dur))
        skipLabel.text = if (back) "‹‹  30" else "30  ››"
        skipLabel.translationX = (if (back) -1 else 1) * touch.width / 4f
        skipLabel.visibility = View.VISIBLE; skipLabel.alpha = 1f
        skipLabel.animate().cancel()
        skipLabel.animate().alpha(0f).setStartDelay(500).setDuration(300).withEndAction { skipLabel.visibility = View.GONE }.start()
    }

    // ---- תפריטים ופעולות
    private fun showMenu(anchor: View) {
        PopupMenu(this, anchor, Gravity.START).apply {
            menu.add(0, 1, 0, "שנה שם"); menu.add(0, 2, 1, "חיתוך"); menu.add(0, 3, 2, "הוסף לאלבום")
            menu.add(0, 4, 3, "מהירות הפעלה"); menu.add(0, 5, 4, "פתח באפליקציה אחרת")
            setOnMenuItemClickListener {
                val v = cur
                if (v != null) when (it.itemId) {
                    1 -> Actions.rename(this@PlayerActivity, v) { list = Repo.byIds(ids); if (index >= list.size) index = list.size - 1 }
                    2 -> { player.pause(); startActivity(Intent(this@PlayerActivity, TrimActivity::class.java).putExtra("id", v.id)) }
                    3 -> Actions.addToAlbum(this@PlayerActivity, listOf(v)) { toast("נוסף לאלבום") }
                    4 -> speedDialog()
                    5 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(v.uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                }
                true
            }
        }.show()
    }

    private fun speedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        AlertDialog.Builder(this).setTitle("מהירות הפעלה")
            .setItems(speeds.map { "${it}x" }.toTypedArray()) { _, i -> player.setPlaybackSpeed(speeds[i]) }.show()
    }

    private fun showDetails() {
        val v = cur ?: return
        val loc = Locale("he")
        val dt = Date(v.taken)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(context, 22), Ui.dp(context, 18), Ui.dp(context, 22), Ui.dp(context, 30)); setBackgroundColor(Ui.surface(context)) }
        box.addView(Ui.text(this, "פרטים", 18f, Ui.fg(this), true).apply { setPadding(0, 0, 0, Ui.dp(context, 8)) })
        fun row(glyph: String, main: String, sub: String) {
            val r = LinearLayout(this).apply { setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 10)) }
            r.addView(Ui.text(this, glyph, 17f, Ui.muted(this)).apply { gravity = Gravity.CENTER; minWidth = Ui.dp(context, 34) })
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(Ui.text(this, main, 14f).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
            c.addView(Ui.text(this, sub, 12f, Ui.muted(this)).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
            r.addView(c); box.addView(r)
        }
        row("🕒", SimpleDateFormat("d בMMMM yyyy, HH:mm", loc).format(dt), SimpleDateFormat("EEEE", loc).format(dt))
        row("▶", v.name, "${Ui.duration(v.durMs)} · ${Ui.sizeText(v.size)} · ${v.w}×${v.h}")
        row("📁", "Camera", v.path.trimEnd('/'))
        BottomSheetDialog(this).apply { setContentView(box) }.show()
    }

    private fun deleteCurrent() {
        val v = cur ?: return
        Actions.confirmTrash(this, listOf(v)) {
            list = Repo.byIds(ids)
            if (list.isEmpty()) finish() else load(index.coerceAtMost(list.size - 1))
        }
    }

    // ---- כיוון מסך
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); applyOrientation() }

    private fun applyOrientation() {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        WindowCompat.setDecorFitsSystemWindows(window, !land)
        val ctl = WindowInsetsControllerCompat(window, window.decorView)
        if (land) { ctl.hide(WindowInsetsCompat.Type.systemBars()); ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        else ctl.show(WindowInsetsCompat.Type.systemBars())
        actions.visibility = if (land) View.GONE else View.VISIBLE
        window.decorView.post { applyZoom() }
    }

    override fun onStop() { super.onStop(); player.pause() }
    override fun onDestroy() { h.removeCallbacksAndMessages(null); if (::player.isInitialized) player.release(); super.onDestroy() }
}
