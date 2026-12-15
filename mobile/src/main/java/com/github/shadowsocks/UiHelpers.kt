package com.github.shadowsocks

import android.graphics.Typeface
import android.view.View
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.google.android.material.snackbar.Snackbar

internal fun AppCompatActivity.configureToolbar(
    toolbar: Toolbar,
    @StringRes titleRes: Int,
    showHomeAsUp: Boolean = false,
) {
    setSupportActionBar(toolbar)
    supportActionBar?.setDisplayHomeAsUpEnabled(showHomeAsUp)
    supportActionBar?.setDisplayShowTitleEnabled(false)
    val titleView = TextView(toolbar.context).apply {
        setText(titleRes)
        textSize = 24f
        setTextColor(ResourcesCompat.getColor(resources, android.R.color.white, theme))
        typeface = runCatching {
            Typeface.createFromAsset(assets, "fonts/Iceland.ttf")
        }.getOrNull()
    }
    toolbar.removeAllViews()
    toolbar.addView(titleView)
    if (showHomeAsUp) {
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
    }
    fitToSystemBars(toolbar)
}

/**
 * Android 15 lays out apps that target API 35 or later edge to edge, behind
 * the status and navigation bars, and from Android 16 an app that targets
 * API 36 cannot opt out. So every screen fits its content to the bars here.
 * The toolbar grows by the status bar height, keeping its own content below
 * the bar, so that its colour fills the status bar area. The rest of the
 * content stays clear of the navigation bar and of side cutouts.
 *
 * On earlier versions, AppCompat's window layout fits the bars itself and
 * passes the insets on consumed, so nothing moves there. The insets are
 * consumed here too, so that a Snackbar inside the content does not lift
 * itself above the navigation bar a second time. Keyboard insets are left
 * out: no screen has a text field of its own, and the text input dialogs are
 * windows of their own.
 */
private fun AppCompatActivity.fitToSystemBars(toolbar: Toolbar) {
    val content = findViewById<View>(android.R.id.content)
    val toolbarHeight = toolbar.layoutParams.height
    val toolbarPaddingTop = toolbar.paddingTop
    ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        view.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom)
        toolbar.updatePadding(top = toolbarPaddingTop + bars.top)
        toolbar.updateLayoutParams { height = toolbarHeight + bars.top }
        WindowInsetsCompat.CONSUMED
    }
}

internal fun AppCompatActivity.showTransientMessage(anchor: View, message: String) {
    Snackbar.make(anchor, message, Snackbar.LENGTH_SHORT).show()
}
