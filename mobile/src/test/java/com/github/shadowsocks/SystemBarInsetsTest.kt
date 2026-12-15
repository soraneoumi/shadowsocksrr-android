package com.github.shadowsocks

import android.app.Application
import android.util.TypedValue
import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// A plain Application keeps the app services, and the database behind them,
// out of a screen that does not use them.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SystemBarInsetsTest {
    @Test
    fun screenFitsToSystemBarsWithoutAddingUp() {
        val activity = Robolectric.buildActivity(AboutActivity::class.java).setup().get()
        val content = activity.findViewById<View>(android.R.id.content)
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        val actionBarSize = TypedValue().let { value ->
            activity.theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, value, true)
            TypedValue.complexToDimensionPixelSize(value.data, activity.resources.displayMetrics)
        }

        // Before Android 15 the window fits the bars itself and passes none on.
        ViewCompat.dispatchApplyWindowInsets(content, WindowInsetsCompat.Builder().build())
        assertEquals(actionBarSize, toolbar.layoutParams.height)
        assertEquals(0, toolbar.paddingTop)
        assertPadding(content, left = 0, top = 0, right = 0, bottom = 0)

        val edgeToEdge = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 60, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 30, 40))
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(20, 50, 0, 0))
            .build()
        // Insets arrive again on later layout passes; the space must not add up.
        repeat(2) { ViewCompat.dispatchApplyWindowInsets(content, edgeToEdge) }

        assertEquals(actionBarSize + 60, toolbar.layoutParams.height)
        assertEquals(60, toolbar.paddingTop)
        assertPadding(content, left = 20, top = 0, right = 30, bottom = 40)
    }

    private fun assertPadding(view: View, left: Int, top: Int, right: Int, bottom: Int) {
        assertEquals(listOf(left, top, right, bottom), listOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom))
    }
}
