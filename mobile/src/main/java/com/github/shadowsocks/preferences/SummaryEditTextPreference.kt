package com.github.shadowsocks.preferences

import android.content.Context
import android.util.AttributeSet
import androidx.preference.EditTextPreference

class SummaryEditTextPreference(
    context: Context,
    attrs: AttributeSet?,
) : EditTextPreference(context, attrs) {
    init {
        summaryProvider = SummaryProvider<EditTextPreference> { preference ->
            preference.text?.takeIf(String::isNotBlank).orEmpty()
        }
    }
}
