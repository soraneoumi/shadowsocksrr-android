package com.github.shadowsocks.preferences

import android.content.Context
import android.util.AttributeSet
import android.widget.EditText
import androidx.preference.EditTextPreference

class SummaryEditTextPreference(
    context: Context,
    attrs: AttributeSet?,
) : EditTextPreference(context, attrs) {
    var fallbackText: CharSequence? = null
        set(value) {
            field = value
            notifyChanged()
        }

    init {
        summaryProvider = SummaryProvider<EditTextPreference> { preference ->
            preference.text?.takeIf(String::isNotBlank) ?: fallbackText ?: ""
        }
        setOnBindEditTextListener(::bindEditText)
    }

    internal fun bindEditText(editText: EditText) {
        editText.hint = fallbackText
    }
}
