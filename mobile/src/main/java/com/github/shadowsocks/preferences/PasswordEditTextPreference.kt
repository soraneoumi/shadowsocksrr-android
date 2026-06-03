package com.github.shadowsocks.preferences

import android.content.Context
import android.text.InputType
import android.util.AttributeSet
import androidx.preference.EditTextPreference

class PasswordEditTextPreference(
    context: Context,
    attrs: AttributeSet?,
) : EditTextPreference(context, attrs) {
    init {
        setOnBindEditTextListener {
            it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        summaryProvider = SummaryProvider<EditTextPreference> { preference ->
            if (preference.text.isNullOrBlank()) "" else "••••••"
        }
    }
}
