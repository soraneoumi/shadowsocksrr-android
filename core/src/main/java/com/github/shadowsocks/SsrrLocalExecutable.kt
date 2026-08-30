package com.github.shadowsocks

import android.content.Context
import java.io.File

internal object SsrrLocalExecutable {
    fun find(context: Context): File? {
        val libDir = File(context.applicationInfo.nativeLibraryDir)
        return listOf(
            File(libDir, "libssrr-local.so"),
            File(libDir, "ssrr-local"),
        ).firstOrNull { it.canExecute() || it.setExecutable(true, false) }
    }
}
