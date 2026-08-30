package com.github.shadowsocks

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class CoreDnsDefaultsProviderTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun loadsAndCachesDefaultsReportedByCore() = runTest {
        var queries = 0
        val provider = CoreDnsDefaultsProvider(
            context = application,
            executableFinder = { File("/tmp/ssrr-local") },
            query = {
                queries += 1
                """{"remote":"9.9.9.12:53","china":"120.53.53.1:53"}"""
            },
        )

        val expected = CoreDnsDefaults(
            remote = "9.9.9.12:53",
            china = "120.53.53.1:53",
        )
        assertEquals(expected, provider.load().getOrThrow())
        assertEquals(expected, provider.load().getOrThrow())
        assertEquals(1, queries)
    }

    @Test
    fun rejectsIncompleteCoreOutputWithoutCachingFailure() = runTest {
        var queries = 0
        val provider = CoreDnsDefaultsProvider(
            context = application,
            executableFinder = { File("/tmp/ssrr-local") },
            query = {
                queries += 1
                """{"remote":"9.9.9.12:53"}"""
            },
        )

        assertTrue(provider.load().isFailure)
        assertTrue(provider.load().isFailure)
        assertEquals(2, queries)
    }
}
