package com.mediatech.gallery

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Composition
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import com.google.android.material.slider.RangeSlider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

@UnstableApi
class TrimActivity : BaseActivity() {
    private lateinit var video: Video
    private lateinit var player: ExoPlayer
    private lateinit var slider: RangeSlider
    private lateinit var label: TextView
    private lateinit var saveBtn: TextView
    private val h = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra("id", -1)
        video = Repo.videos.firstOrNull { it.id == id } ?: run { finish(); return }
        val dur = video.durMs.coerceAtLeast(1000)

        player = ExoPlayer.Builder(this).build().apply { setMediaItem(MediaItem.fromUri(video.uri)); prepare() }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(context, 10), Ui.dp(context, 24), Ui.dp(context, 14), Ui.dp(context, 8)) }
        top.addView(Ui.iconBtn(this, R.drawable.ic_close, 24, Color.WHITE) { finish() })
        top.addView(Ui.text(this, "חיתוך", 17f, Color.WHITE, true).apply { gravity = Gravity.CENTER }, Ui.lp(0, -2, 1f))
        saveBtn = Ui.text(this, "שמור", 16f, 0xFF8FB4FF.toInt(), true).apply { setOnClickListener { save() } }
        top.addView(saveBtn)
        root.addView(top, Ui.lp(-1, -2))
        root.addView(PlayerView(this).apply { useController = false; player = this@TrimActivity.player }, Ui.lp(-1, 0, 1f))

        // פס תמונות ממוזערות מאחורי המחוון
        val strip = LinearLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        val frame = android.widget.FrameLayout(this)
        frame.addView(strip, android.widget.FrameLayout.LayoutParams(-1, Ui.dp(this, 56), Gravity.CENTER_VERTICAL))
        slider = RangeSlider(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            valueFrom = 0f; valueTo = dur.toFloat(); setValues(0f, dur.toFloat()); stepSize = 0f
            labelBehavior = com.google.android.material.slider.LabelFormatter.LABEL_GONE
            addOnChangeListener { s, _, fromUser ->
                if (fromUser) { player.seekTo(s.values[0].toLong()); updateLabel() }
            }
        }
        frame.addView(slider, android.widget.FrameLayout.LayoutParams(-1, Ui.dp(this, 56), Gravity.CENTER_VERTICAL))
        root.addView(frame, Ui.lp(-1, -2).apply { setMargins(Ui.dp(this@TrimActivity, 16), Ui.dp(this@TrimActivity, 12), Ui.dp(this@TrimActivity, 16), 0) })
        label = Ui.text(this, "", 13f, 0xFFDDDDDD.toInt()).apply { gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_LTR; setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 8)) }
        root.addView(label, Ui.lp(-1, -2))
        root.addView(Ui.withIcon(this, Ui.text(this, "תצוגה מקדימה", 14f, Color.WHITE).apply { gravity = Gravity.CENTER }, R.drawable.ic_play_arrow, Color.WHITE, 20, 6).apply { setOnClickListener {
            val s = slider.values[0].toLong(); player.seekTo(s); player.play()
            h.postDelayed({ player.pause() }, (slider.values[1] - slider.values[0]).toLong())
        } }, Ui.lp(-1, Ui.dp(this, 48)).apply { bottomMargin = Ui.dp(this@TrimActivity, 24) })
        setContentView(root)
        updateLabel()

        val n = 8
        val frames = ArrayList<ImageView>()
        for (i in 0 until n) { val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF222222.toInt()) }; strip.addView(iv, Ui.lp(0, -1, 1f)); frames.add(iv) }
        Executors.newSingleThreadExecutor().execute {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(this, video.uri)
                for (i in 0 until n) {
                    val bmp: Bitmap? = r.getFrameAtTime(dur * 1000L * i / n, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp != null) h.post { frames[i].setImageBitmap(bmp) }
                }
            } catch (_: Throwable) {} finally { r.release() }
        }
    }

    private fun updateLabel() {
        val a = slider.values[0].toLong(); val b = slider.values[1].toLong()
        label.text = "${Ui.duration(a)} – ${Ui.duration(b)} · ${Ui.duration(b - a)}"
        saveBtn.alpha = if (b - a >= 1000) 1f else 0.4f
    }

    private fun save() {
        val a = slider.values[0].toLong(); val b = slider.values[1].toLong()
        if (b - a < 1000) { toast("הקטע קצר מדי"); return }
        player.pause()
        dialog = AlertDialog.Builder(this).setMessage("שומר…").setCancelable(false).show()
        val tmp = File(cacheDir, "trim_${System.currentTimeMillis()}.mp4")
        val item = MediaItem.Builder().setUri(video.uri)
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(a).setEndPositionMs(b).build()).build()
        val t = Transformer.Builder(this).addListener(object : Transformer.Listener {
            override fun onCompleted(c: Composition, r: ExportResult) { finishSave(tmp) }
            override fun onError(c: Composition, r: ExportResult, e: ExportException) { dialog?.dismiss(); tmp.delete(); toast("החיתוך נכשל") }
        }).build()
        t.start(EditedMediaItem.Builder(item).build(), tmp.absolutePath)
    }

    private fun finishSave(tmp: File) {
        Executors.newSingleThreadExecutor().execute {
            var ok = false
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val cv = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "VID_${stamp}_cut.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/Camera")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)!!
                contentResolver.openOutputStream(uri)!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                val (hash, len) = Repo.fingerprint(this, uri)
                ok = Repo.registerWithCamera(this, hash, len)
            } catch (_: Throwable) {}
            tmp.delete()
            h.post { dialog?.dismiss(); toast(if (ok) "נשמר" else "נשמר, אבל ללא רישום"); finish() }
        }
    }

    override fun onDestroy() { h.removeCallbacksAndMessages(null); player.release(); super.onDestroy() }
}
