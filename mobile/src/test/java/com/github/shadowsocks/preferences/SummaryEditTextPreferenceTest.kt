package com.github.shadowsocks.preferences

import android.app.Application
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SummaryEditTextPreferenceTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun fallbackIsSummaryAndHintWithoutBecomingStoredText() {
        val preference = SummaryEditTextPreference(application, null).apply {
            text = ""
            fallbackText = "9.9.9.12:53"
        }
        val editText = EditText(application)

        preference.bindEditText(editText)

        assertEquals("", preference.text)
        assertEquals("9.9.9.12:53", preference.summary)
        assertEquals("9.9.9.12:53", editText.hint)
        assertTrue(editText.text.isEmpty())
    }

    @Test
    fun storedTextOverridesFallbackSummary() {
        val preference = SummaryEditTextPreference(application, null).apply {
            fallbackText = "9.9.9.12:53"
            text = "1.1.1.1:53"
        }

        assertEquals("1.1.1.1:53", preference.summary)
    }
}
