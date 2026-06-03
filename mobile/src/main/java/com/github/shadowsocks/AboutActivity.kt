package com.github.shadowsocks

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar

class AboutActivity : AppCompatActivity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_about)
        configureToolbar(findViewById<Toolbar>(R.id.toolbar), R.string.about, showHomeAsUp = true)
        val webView = findViewById<WebView>(R.id.aboutWebView)
        webView.settings.javaScriptEnabled = true
        webView.loadUrl("file:///android_asset/pages/about.html")
    }
}
