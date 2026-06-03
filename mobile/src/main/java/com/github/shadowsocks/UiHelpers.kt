package com.github.shadowsocks

import android.graphics.Typeface
import android.view.View
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.res.ResourcesCompat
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
}

internal fun AppCompatActivity.showTransientMessage(anchor: View, message: String) {
    Snackbar.make(anchor, message, Snackbar.LENGTH_SHORT).show()
}
