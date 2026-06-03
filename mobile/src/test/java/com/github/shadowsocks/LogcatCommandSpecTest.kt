package com.github.shadowsocks

import org.junit.Assert.assertEquals
import org.junit.Test

class LogcatCommandSpecTest {
    @Test
    fun dumpCommandReadsRelevantBuffersWithThreadtimeAndTailLimit() {
        assertEquals(
            listOf(
                "logcat",
                "-b", "main",
                "-b", "system",
                "-b", "crash",
                "-d",
                "-v", "threadtime",
                "-t", "42",
            ),
            LogcatCommandSpec.dumpCommand(lineLimit = 42),
        )
    }

    @Test
    fun clearCommandClearsSameBuffersShownByDump() {
        assertEquals(
            listOf(
                "logcat",
                "-b", "main",
                "-b", "system",
                "-b", "crash",
                "-c",
            ),
            LogcatCommandSpec.clearCommand(),
        )
    }
}
