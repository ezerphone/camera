package com.mediatech.gallery

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** מסך פרטים: תאריך, שם, משך/גודל/רזולוציה, מיקום. */
object Details {
    fun show(a: BaseActivity, v: Video) {
        val loc = Locale("he")
        val dt = Date(v.taken)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(a, 22), Ui.dp(a, 18), Ui.dp(a, 22), Ui.dp(a, 30)); setBackgroundColor(Ui.surface(a))
        }
        box.addView(Ui.text(a, "פרטים", 18f, Ui.fg(a), true).apply { setPadding(0, 0, 0, Ui.dp(a, 8)) })
        fun row(icon: Int, main: String, sub: String) {
            val r = LinearLayout(a).apply { setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10)); gravity = Gravity.CENTER_VERTICAL }
            r.addView(Ui.icon(a, icon, 22, Ui.muted(a)).apply { layoutParams = LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 24)) })
            val c = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            c.addView(Ui.text(a, main, 14f).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
            c.addView(Ui.text(a, sub, 12f, Ui.muted(a)).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
            r.addView(c); box.addView(r)
        }
        if (v.taken > 0) row(R.drawable.ic_schedule, SimpleDateFormat("d בMMMM yyyy, HH:mm", loc).format(dt), SimpleDateFormat("EEEE", loc).format(dt))
        val meta = buildList {
            if (v.isVideo && v.durMs > 0) add(Ui.duration(v.durMs))
            if (v.size > 0) add(Ui.sizeText(v.size))
            if (v.w > 0) add("${v.w}×${v.h}")
        }.joinToString(" · ")
        row(if (v.isVideo) R.drawable.ic_videocam else R.drawable.ic_photo_library, v.name, meta)
        if (v.path.isNotEmpty()) row(R.drawable.ic_folder, folderName(v.folder), v.path.trimEnd('/'))
        BottomSheetDialog(a).apply { setContentView(box) }.show()
    }
}
