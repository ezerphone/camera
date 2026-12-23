package com.mediatech.gallery

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

class SettingsActivity : BaseActivity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.bg(this@SettingsActivity)) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(this@SettingsActivity, 6), Ui.dp(this@SettingsActivity, 8), Ui.dp(this@SettingsActivity, 6), Ui.dp(this@SettingsActivity, 4)) }
        top.addView(Ui.iconBtn(this, R.drawable.ic_arrow_back) { finish() })
        top.addView(Ui.text(this, "הגדרות", 19f, Ui.fg(this), true))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(top, Ui.lp(-1, -2))
        root.addView(ScrollView(this).apply { addView(list) }, Ui.lp(-1, 0, 1f))
        setContentView(root)
        build()
    }

    private fun section(t: String) = list.addView(Ui.text(this, t, 12f, Ui.accent, true).apply { setPadding(Ui.dp(context, 18), Ui.dp(context, 16), Ui.dp(context, 18), Ui.dp(context, 4)) })

    private fun row(title: String, sub: String?, onClick: (() -> Unit)?, switch: Pair<Boolean, (Boolean) -> Unit>? = null) {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(context, 18), Ui.dp(context, 12), Ui.dp(context, 18), Ui.dp(context, 12)) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(this, title, 15f))
        if (sub != null) col.addView(Ui.text(this, sub, 12f, Ui.muted(this)))
        r.addView(col, Ui.lp(0, -2, 1f))
        if (switch != null) r.addView(com.google.android.material.materialswitch.MaterialSwitch(this).apply { isChecked = switch.first; setOnCheckedChangeListener { _, c -> switch.second(c) } })
        else if (onClick != null) r.setOnClickListener { onClick() }
        list.addView(r)
    }

    private fun build() {
        list.removeAllViews()
        section("תצוגה")
        row("ערכת נושא", listOf("לפי המערכת", "בהיר", "כהה")[Prefs.theme(this)], {
            AlertDialog.Builder(this).setItems(arrayOf("לפי המערכת", "בהיר", "כהה")) { _, i -> Prefs.setTheme(this, i); Ui.applyTheme(this); recreate() }.show()
        })
        val sizes = arrayOf("גדול מאוד", "גדול", "בינוני", "קטן", "חודשים")
        row("גודל תמונות ממוזערות", sizes[VideoGrid.LEVELS.indexOf(VideoGrid.levelCols(Prefs.cols(this))).coerceAtLeast(0)], {
            AlertDialog.Builder(this).setItems(sizes) { _, i -> Prefs.setCols(this, VideoGrid.LEVELS[i]); build() }.show()
        })
        row("הצג משך על הסרטון", null, null, Prefs.showDuration(this) to { Prefs.setShowDuration(this, it) })
        section("נגן")
        row("הפעלה אוטומטית", null, null, Prefs.autoplay(this) to { Prefs.setAutoplay(this, it) })
        row("זכור עוצמת קול", null, null, Prefs.rememberVolume(this) to { Prefs.setRememberVolume(this, it) })
        section("סל מחזור")
        row("סל המחזור", "הפריטים נמחקים אחרי 30 יום", { startActivity(Intent(this, TrashActivity::class.java)) })
        section("אודות")
        row("גרסה", packageManager.getPackageInfo(packageName, 0).versionName, null)
    }
}
