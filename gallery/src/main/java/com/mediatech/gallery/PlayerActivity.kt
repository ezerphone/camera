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
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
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
    private var list: List<Video> = emptyList()
    private var index = 0
    private lateinit var player: ExoPlayer
    private lateinit var pv: PlayerView
    private lateinit var touch: View
    private lateinit var topBar: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var playBtn: ImageView
    private lateinit var seek: SeekBar
    private lateinit var tPos: TextView
    private lateinit var tDur: TextView
    private lateinit var favBtn: ImageView
    private lateinit var muteBtn: ImageView
    private lateinit var skipLabel: TextView
    private val h = Handler(Looper.getMainLooper())
    private var external = false
    private var verifying = true
    private lateinit var spinner: android.widget.ProgressBar
    private var dragging = false
    private var controlsOn = true
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f
    private lateinit var stage: FrameLayout
    private lateinit var poster: ImageView
    private val bg = android.graphics.drawable.ColorDrawable(Color.BLACK)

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
        val ids = intent.getLongArrayExtra("ids") ?: LongArray(0)
        val want = savedInstanceState?.getLong("id") ?: ids.getOrNull(intent.getIntExtra("index", 0)) ?: -1L
        savedInstanceState?.let { resumeAt = it.getLong("pos"); resumePlay = it.getBoolean("play") }
        val data = intent.data
        if (intent.action == Intent.ACTION_VIEW && data != null) {
            // "פתח באמצעות": קובץ מבחוץ. ייפתח רק אם עבר אימות (בדיקה ב-load)
            external = true
            list = listOf(Video(-1, "סרטון", 0, 0, 0, 0, 0, "", 0, 0, true, data))
        } else {
            list = Repo.byIds(ids).filter { it.isVideo }
            // אחרי שהמערכת סגרה את האפליקציה: טוענים את הפריט עצמו (הוא עדיין יעבור אימות ב-load)
            if (list.isEmpty()) Repo.lookup(this, want, true)?.let { list = listOf(it) }
            index = list.indexOfFirst { it.id == want }.coerceAtLeast(0)
        }
        if (list.isEmpty()) { finish(); return }

        player = ExoPlayer.Builder(this)
            // עוצר מוזיקה אחרת בזמן הפעלה, ומשהה כשמנתקים אוזניות
            .setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
        savedInstanceState?.let { player.setPlaybackSpeed(it.getFloat("speed", 1f)) }
        if (Prefs.rememberVolume(this)) player.volume = Prefs.volume(this)

        val root = FrameLayout(this).apply { background = bg }
        stage = FrameLayout(this)
        pv = PlayerView(this).apply {
            useController = false; player = this@PlayerActivity.player
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShutterBackgroundColor(Color.TRANSPARENT)
        }
        stage.addView(pv, FrameLayout.LayoutParams(-1, -1))
        // תמונת פתיחה: רק לפריט מהגלריה (שכבר מוצג ברשת). סרטון מבחוץ לא מקבל שום תצוגה לפני אימות
        poster = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE }
        stage.addView(poster, FrameLayout.LayoutParams(-1, -1))
        root.addView(stage, FrameLayout.LayoutParams(-1, -1))
        startId = cur?.id ?: -1
        val tn = intent.getStringExtra("tn").takeIf { savedInstanceState == null }
        if (tn != null && !external) {
            poster.transitionName = tn
            Thumbs.cached(list[index].id)?.let { poster.setImageBitmap(it); poster.visibility = View.VISIBLE }
            postponeEnterTransition()
            poster.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean { poster.viewTreeObserver.removeOnPreDrawListener(this); startPostponedEnterTransition(); return true }
            })
        }
        touch = View(this)
        root.addView(touch, FrameLayout.LayoutParams(-1, -1))

        // סרגל עליון
        topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 8), Ui.dp(context, 4), Ui.dp(context, 8), Ui.dp(context, 8))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xAA000000.toInt(), 0))
        }
        topBar.addView(Ui.iconBtn(this, R.drawable.ic_arrow_back, 24, Color.WHITE) { close() })
        topBar.addView(View(this), Ui.lp(0, 1, 1f))
        if (!external) topBar.addView(Ui.iconBtn(this, R.drawable.ic_more_vert, 24, Color.WHITE) { showMenu(it) })
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // כפתור הפעלה במרכז
        playBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_play_arrow); setColorFilter(Color.WHITE); scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(Ui.dp(context, 20), Ui.dp(context, 20), Ui.dp(context, 20), Ui.dp(context, 20))
            background = Ui.round(0x73000000, 40, context); setOnClickListener { togglePlay() }
        }
        root.addView(playBtn, FrameLayout.LayoutParams(Ui.dp(this, 80), Ui.dp(this, 80), Gravity.CENTER))
        spinner = android.widget.ProgressBar(this)
        root.addView(spinner, FrameLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48), Gravity.CENTER))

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
        muteBtn = Ui.iconBtn(this, R.drawable.ic_volume_up, 20, Color.WHITE) { toggleMute() }
        times.addView(tPos, Ui.lp(0, -2, 1f)); times.addView(muteBtn); times.addView(tDur)
        bottom.addView(seek, Ui.lp(-1, -2)); bottom.addView(times, Ui.lp(-1, -2))

        actions = LinearLayout(this).apply { gravity = Gravity.CENTER }
        favBtn = Ui.iconBtn(this, R.drawable.ic_favorite_border, 24, Color.WHITE) { toggleFav() }
        if (!external) actions.addView(favBtn, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_share, 24, Color.WHITE) { if (!verifying) cur?.let { Actions.share(this, listOf(it)) } }, Ui.lp(0, Ui.dp(this, 48), 1f))
        actions.addView(Ui.iconBtn(this, R.drawable.ic_info_outline, 24, Color.WHITE) { showDetails() }, Ui.lp(0, Ui.dp(this, 48), 1f))
        if (!external) actions.addView(Ui.iconBtn(this, R.drawable.ic_delete, 24, Color.WHITE) { deleteCurrent() }, Ui.lp(0, Ui.dp(this, 48), 1f))
        bottom.addView(actions, Ui.lp(-1, -2))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
        edgeToEdge(root, topBar, bottom)
        barIcons(false)

        setupGestures()
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { poster.visibility = View.GONE }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayUi(); pv.keepScreenOn = isPlaying          // סרטון מושהה: המסך יכול להיכבות
                if (isPlaying) scheduleHide() else if (!player.playWhenReady && !isFinishing) showControls(true)
            }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) { toast("לא ניתן להפעיל את הסרטון"); finish() }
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
        // אימות בכל פתיחה: הנגן לא מקבל את הקובץ לפני שהחתימה אומתה, גם אם הוא הופיע ברשימה
        player.stop(); player.clearMediaItems()
        verifying = true; spinner.visibility = View.VISIBLE; playBtn.visibility = View.GONE
        val my = ++token
        io.execute {
            if (my != token) return@execute
            if (external) readMeta(v)
            val ok = Repo.verify(this, v) { my != token }
            runOnUiThread {
                if (isDestroyed || isFinishing || my != token) return@runOnUiThread
                verifying = false; spinner.visibility = View.GONE
                if (!ok) { toast("לא ניתן להציג את הקובץ"); finish(); return@runOnUiThread }
                player.setMediaItem(MediaItem.fromUri(v.uri), resumeAt); player.prepare()
                // לא מתחילים לנגן אם בינתיים יצאו מהמסך
                player.playWhenReady = (resumePlay ?: Prefs.autoplay(this)) && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                resumeAt = 0; resumePlay = null
                updatePlayUi()
            }
        }
        tDur.text = Ui.duration(v.durMs); seek.max = v.durMs.toInt().coerceAtLeast(1); seek.progress = 0
        favBtn.setImageResource(if (v.id in Store.get(this).favorites()) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        muteBtn.setImageResource(if (player.volume == 0f) R.drawable.ic_volume_off else R.drawable.ic_volume_up)
        updatePlayUi(); showControls(true)
    }

    private var resumeAt = 0L
    private var resumePlay: Boolean? = null
    private var startId = -1L
    @Volatile private var token = 0
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (!::player.isInitialized) return
        cur?.let { out.putLong("id", it.id) }
        out.putLong("pos", if (verifying) resumeAt else player.currentPosition); out.putBoolean("play", false)
        out.putFloat("speed", player.playbackParameters.speed)
    }

    /** שם וגודל של קובץ מבחוץ, לפרטים. נקרא ברקע כי האפליקציה השולחת יכולה להיות איטית. */
    private fun readMeta(v: Video) = try {
        contentResolver.query(v.uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it) } ?: v.name
                val size = c.getColumnIndex(android.provider.OpenableColumns.SIZE).takeIf { it >= 0 }?.let { c.getLong(it) } ?: 0L
                runOnUiThread { list = listOf(v.copy(name = name, size = size)) }
            }
        }
    } catch (_: Throwable) {}

    private fun updatePlayUi() {
        val ended = player.playbackState == Player.STATE_ENDED
        playBtn.setImageResource(if (ended) R.drawable.ic_replay else if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow)
        playBtn.visibility = if (controlsOn && !verifying) View.VISIBLE else View.GONE
    }

    private fun togglePlay() {
        if (verifying) return
        if (player.playbackState == Player.STATE_ENDED) { player.seekTo(0); player.play() }
        else if (player.isPlaying) player.pause() else player.play()
    }

    private fun toggleMute() {
        player.volume = if (player.volume == 0f) 1f else 0f
        muteBtn.setImageResource(if (player.volume == 0f) R.drawable.ic_volume_off else R.drawable.ic_volume_up)
        if (Prefs.rememberVolume(this)) Prefs.setVolume(this, player.volume)
    }

    private fun toggleFav() {
        val v = cur ?: return
        val on = v.id !in Store.get(this).favorites()
        Store.get(this).setFavorite(listOf(v.id), on)
        favBtn.setImageResource(if (on) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
    }

    private fun showControls(on: Boolean) {
        controlsOn = on
        val vis = if (on) View.VISIBLE else View.GONE
        topBar.visibility = vis; bottom.visibility = vis
        playBtn.visibility = if (on && !verifying) View.VISIBLE else View.GONE
        // הסרטון עד קצה המסך; פסי המערכת מופיעים רק עם הכפתורים (ובמצב רוחב לא מופיעים)
        immersive(!on || resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        if (on) scheduleHide()
    }

    private fun scheduleHide() { h.removeCallbacks(hideControls); if (player.isPlaying) h.postDelayed(hideControls, 3000) }

    // ---- מחוות: צביטה לזום, גרירה בזום, לחיצה כפולה לדילוג 30 שניות
    private fun setupGestures() {
        val sg = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { zoomTo(scale * d.scaleFactor, d.focusX, d.focusY); return true }
        }).apply { isQuickScaleEnabled = false }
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
        // החלקה למטה סוגרת את הנגן וחוזרת לגלריה
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var sx = 0f; var sy = 0f; var dismiss = false; var multi = false
        touch.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = ev.x; sy = ev.y; dismiss = false; multi = false; resetStage() }
                // אצבע שנייה: המחווה היא זום בלבד, עד שכל האצבעות עולות
                MotionEvent.ACTION_POINTER_DOWN -> { multi = true; if (dismiss) { dismiss = false; resetStage(); showControls(true) } }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - sx; val dy = ev.y - sy
                    if (!dismiss && !multi && scale <= 1f && dy > slop * 2 && dy > kotlin.math.abs(dx) * 1.5f) {
                        dismiss = true; showControls(false); setTranslucent(true)
                    }
                    if (dismiss) {
                        val f = (dy / stage.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        stage.translationX = dx * 0.5f; stage.translationY = dy.coerceAtLeast(0f)
                        stage.scaleX = 1f - f * 0.35f; stage.scaleY = stage.scaleX
                        bg.alpha = (255 * (1f - (f * 1.8f).coerceAtMost(1f))).toInt()
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dismiss) {
                    dismiss = false
                    if (ev.actionMasked == MotionEvent.ACTION_UP && ev.y - sy > Ui.dp(this, 110)) close()
                    else {
                        stage.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(200).withEndAction { setTranslucent(false) }.start()
                        bgAnim = android.animation.ValueAnimator.ofInt(bg.alpha, 255).apply { duration = 200; addUpdateListener { bg.alpha = it.animatedValue as Int }; start() }
                        showControls(true)
                    }
                    return@setOnTouchListener true
                }
            }
            sg.onTouchEvent(ev); if (!sg.isInProgress) gd.onTouchEvent(ev); true
        }
    }

    private var bgAnim: android.animation.ValueAnimator? = null
    private fun resetStage() {
        stage.animate().cancel(); bgAnim?.cancel(); bgAnim = null
        stage.translationX = 0f; stage.translationY = 0f; stage.scaleX = 1f; stage.scaleY = 1f; bg.alpha = 255
    }

    private fun zoomTo(s: Float, fx: Float, fy: Float) {
        val n = s.coerceIn(1f, 5f)
        val cx = fx - pv.width / 2f; val cy = fy - pv.height / 2f
        tx = cx - (cx - tx) * n / scale; ty = cy - (cy - ty) * n / scale
        scale = n; applyZoom()
    }

    /** סגירה עם חזרה לתמונה הממוזערת ברשת. */
    private fun close() {
        val v = cur
        if (!external && v != null && v.id == startId && intent.getStringExtra("tn") != null) {
            player.pause()
            resetZoom()
            Thumbs.cached(v.id)?.let { poster.setImageBitmap(it); poster.visibility = View.VISIBLE }
            poster.transitionName = "media_${v.id}"
            supportFinishAfterTransition()
        } else finish()
    }

    @Deprecated("back")
    override fun onBackPressed() { close() }

    private fun applyZoom() {
        val maxX = (scale - 1f) * pv.width / 2f; val maxY = (scale - 1f) * pv.height / 2f
        tx = tx.coerceIn(-maxX, maxX); ty = ty.coerceIn(-maxY, maxY)
        if (scale == 1f) { tx = 0f; ty = 0f }
        pv.scaleX = scale; pv.scaleY = scale; pv.translationX = tx; pv.translationY = ty
    }

    private fun resetZoom() { scale = 1f; tx = 0f; ty = 0f; if (::pv.isInitialized) applyZoom() }

    private fun skip(deltaMs: Long, back: Boolean) {
        if (verifying) return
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
                    1 -> Actions.rename(this@PlayerActivity, v) { n -> list = list.map { x -> if (x.id == v.id) x.copy(name = n) else x } }
                    2 -> { player.pause(); startActivity(Intent(this@PlayerActivity, TrimActivity::class.java).putExtra("id", v.id)) }
                    3 -> Actions.addToAlbum(this@PlayerActivity, listOf(v)) { toast("נוסף לאלבום") }
                    4 -> speedDialog()
                    5 -> try { startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(v.uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) } catch (_: Throwable) { toast("לא ניתן לפתוח את הקובץ") }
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

    private fun showDetails() { if (!verifying) cur?.let { Details.show(this, it) } }

    private fun deleteCurrent() {
        val v = cur ?: return
        Actions.confirmTrash(this, listOf(v)) {
            list = list.filter { it.id != v.id }
            if (list.isEmpty()) finish() else load(index.coerceAtMost(list.size - 1))
        }
    }

    // ---- כיוון מסך
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); if (::player.isInitialized) applyOrientation() }

    private fun applyOrientation() {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        immersive(land || !controlsOn)
        actions.visibility = if (land) View.GONE else View.VISIBLE
        window.decorView.post { applyZoom() }
    }

    override fun onStop() { super.onStop(); if (::player.isInitialized) player.pause() }
    override fun onDestroy() { token++; io.shutdown(); h.removeCallbacksAndMessages(null); if (::player.isInitialized) player.release(); super.onDestroy() }
}
