package com.github.shadowsocks

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.github.shadowsocks.core.route.RouteMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ChinaRouteDataTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    @After
    fun tearDown() {
        File(application.noBackupFilesDir, "china.txt").delete()
        File(application.noBackupFilesDir, "china6.txt").delete()
        File(application.noBackupFilesDir, "gfwlist.acl").delete()
        File(application.noBackupFilesDir, "bypass-cn.acl").delete()
    }

    @Test
    fun sourcesUseCustomHttpUrlsWhenPresent() {
        val sources = ChinaRouteData.sources(
            ipv4Url = "https://example.com/china.txt",
            ipv6Url = "https://example.com/china6.txt",
        )

        assertEquals("https://example.com/china.txt", sources.ipv4Url)
        assertEquals("https://example.com/china6.txt", sources.ipv6Url)
    }

    @Test
    fun sourcesFallBackToBuiltInUrlsWhenCustomUrlsAreInvalid() {
        val sources = ChinaRouteData.sources(
            ipv4Url = "file:///tmp/china.txt",
            ipv6Url = "not a url",
        )

        assertEquals(ChinaRouteData.CHINA_IPV4_URL, sources.ipv4Url)
        assertEquals(ChinaRouteData.CHINA_IPV6_URL, sources.ipv6Url)
    }

    @Test
    fun loadRoutesAcceptsTxtCidrsAndFiltersOtherLines() {
        File(application.noBackupFilesDir, "china.txt").writeText(
            """
            # comment
            1.2.3.0/24
            240e::/20
            invalid
            """.trimIndent(),
            Charsets.UTF_8,
        )
        File(application.noBackupFilesDir, "china6.txt").writeText(
            """
            # comment
            240e::/20
            1.2.3.0/24
            invalid
            """.trimIndent(),
            Charsets.UTF_8,
        )

        assertEquals(listOf("1.2.3.0/24"), ChinaRouteData.loadChinaIpv4Routes(application))
        assertEquals(listOf("240e::/20"), ChinaRouteData.loadChinaIpv6Routes(application))
    }

    @Test
    fun sourcesIncludeGfwListDefaultUrl() {
        val sources = ChinaRouteData.sources()

        assertEquals(ChinaRouteData.GFWLIST_URL, sources.gfwListUrl)
    }

    @Test
    fun writeGfwListAclFallsBackToBundledAsset() {
        val destination = File(application.noBackupFilesDir, "gfwlist.acl")

        ChinaRouteData.writeGfwListAcl(application, destination)

        val text = destination.readText(Charsets.UTF_8)
        assertTrue(text.length > 1024)
        assertEquals("[bypass_all]", text.lineSequence().first())
        assertTrue(text.lines().contains("[proxy_list]"))
        assertTrue(text.lineSequence().any { it.startsWith("||") })
    }

    @Test
    fun writeBypassCnRouteAclIncludesChinaIpv4AndIpv6Cidrs() {
        File(application.noBackupFilesDir, "china.txt").writeText(
            """
            1.2.3.0/24
            invalid
            """.trimIndent(),
            Charsets.UTF_8,
        )
        File(application.noBackupFilesDir, "china6.txt").writeText(
            """
            240e::/20
            invalid
            """.trimIndent(),
            Charsets.UTF_8,
        )
        val destination = File(application.noBackupFilesDir, "bypass-cn.acl")

        ChinaRouteData.writeRouteAcl(application, destination, RouteMode.BYPASS_CN)

        val lines = destination.readLines(Charsets.UTF_8)
        assertEquals("[proxy_all]", lines[0])
        assertTrue(lines.contains("[bypass_list]"))
        assertTrue(lines.contains("10.0.0.0/8"))
        assertTrue(lines.contains("1.2.3.0/24"))
        assertTrue(lines.contains("240e::/20"))
    }

    @Test
    fun proxiedLanAddressesComeBeforeTheRulesOfEveryModeThatBypassesTheLan() {
        val destination = File(application.noBackupFilesDir, "bypass-cn.acl")
        File(application.noBackupFilesDir, "china.txt").writeText("1.2.3.0/24", Charsets.UTF_8)
        File(application.noBackupFilesDir, "china6.txt").writeText("240e::/20", Charsets.UTF_8)
        val settings = AppSettings(proxiedLanAddresses = "192.168.1.201,10.0.0.0/24")
        mapOf(
            RouteMode.BYPASS_PRIVATE to listOf("[proxy_all]", "[bypass_list]"),
            RouteMode.BYPASS_CN to listOf("[proxy_all]", "[bypass_list]"),
            RouteMode.PROXY_GFW to listOf("[bypass_all]", "[proxy_list]"),
        ).forEach { (mode, sections) ->
            ChinaRouteData.writeRouteAcl(application, destination, mode, settings)

            assertEquals(
                listOf(sections[0], "[proxy_list]", "192.168.1.201/32", "10.0.0.0/24", sections[1]),
                destination.readLines(Charsets.UTF_8).take(5),
            )
        }
    }
}
