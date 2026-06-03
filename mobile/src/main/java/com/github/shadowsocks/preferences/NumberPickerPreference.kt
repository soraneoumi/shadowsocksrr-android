package com.github.shadowsocks.preferences

import android.content.Context
import android.text.InputType
import android.util.AttributeSet
import androidx.preference.EditTextPreference
import com.github.shadowsocks.R

class NumberPickerPreference(
    context: Context,
    attrs: AttributeSet?,
) : EditTextPreference(context, attrs) {
    private val minValue: Int
    private val maxValue: Int

    init {
        val styledAttributes = context.obtainStyledAttributes(attrs, R.styleable.NumberPickerPreference)
        minValue = styledAttributes.getInt(R.styleable.NumberPickerPreference_min, Int.MIN_VALUE)
        maxValue = styledAttributes.getInt(R.styleable.NumberPickerPreference_max, Int.MAX_VALUE)
        styledAttributes.recycle()

        setOnBindEditTextListener {
            it.inputType = InputType.TYPE_CLASS_NUMBER
        }
        summaryProvider = SummaryProvider<EditTextPreference> { preference ->
            preference.text?.takeIf(String::isNotBlank).orEmpty()
        }
    }

    override fun persistString(value: String?): Boolean {
        val intValue = value?.toIntOrNull() ?: return false
        if (intValue !in minValue..maxValue) return false
        return super.persistString(intValue.toString())
    }

    fun isValidNumber(value: String?): Boolean {
        val intValue = value?.toIntOrNull() ?: return false
        return intValue in minValue..maxValue
    }
}
