package com.mediatech.gallery

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.PopupMenu
import android.widget.TextView

class TrashActivity : BaseActivity() {
    private lateinit var page: VideoPage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = VideoPage(this, "סל המחזור", trash = true).apply {
            onDone = { show() }
            onMenu = { anchor ->
                PopupMenu(this@TrashActivity, anchor, Gravity.START).apply {
                    menu.add(0, 1, 0, "בחירה"); menu.add(0, 2, 1, "שחזר הכל"); menu.add(0, 3, 2, "רוקן סל")
                    setOnMenuItemClickListener {
                        when (it.itemId) {
                            1 -> grid.startSelecting()
                            2 -> Actions.restore(this@TrashActivity, Repo.trashed) { show() }
                            3 -> Actions.deleteForever(this@TrashActivity, Repo.trashed) { show() }
                        }
                        true
                    }
                }.show()
            }
            insertBelowTop(TextView(this@TrashActivity).apply {
                text = "פריטים נמחקים לצמיתות אחרי 30 יום"; textSize = 12.5f; setTextColor(Ui.muted(context))
                background = Ui.round(Ui.chip(context), 12, context)
                setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10))
            })
            grid.onOpen = { v, _, _ -> toast("שחזר את הפריט כדי לצפות בו") }
            refreshTop()
            setEmpty(R.drawable.ic_delete, "סל המחזור ריק", null)
        }
        setContentView(page)
    }

    override fun onResume() { super.onResume(); page.grid.reloadColumns(); show(); Repo.refresh(this) { show() } }
    @Deprecated("back") override fun onBackPressed() { if (!page.handleBack()) super.onBackPressed() }
    private fun show() { page.show(Repo.trashed) }
    override fun onMediaChanged() = show()
}
