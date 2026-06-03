package com.github.shadowsocks.core.route

import org.junit.Assert.assertEquals
import org.junit.Test

class RouteModeTest {
    @Test
    fun `accepts legacy route aliases`() {
        assertEquals(RouteMode.ALL_PROXY, RouteMode.fromValue("all"))
        assertEquals(RouteMode.BYPASS_PRIVATE, RouteMode.fromValue("bypass-lan"))
        assertEquals(RouteMode.BYPASS_PRIVATE, RouteMode.fromValue("bypass_private"))
        assertEquals(RouteMode.BYPASS_CN, RouteMode.fromValue("bypass-china"))
        assertEquals(RouteMode.BYPASS_CN, RouteMode.fromValue("proxy_non_cn"))
        assertEquals(RouteMode.BYPASS_CN, RouteMode.fromValue("china-list"))
        assertEquals(RouteMode.PROXY_GFW, RouteMode.fromValue("proxy_gfw"))
        assertEquals(RouteMode.PROXY_GFW, RouteMode.fromValue("gfwlist"))
        assertEquals(RouteMode.CUSTOM, RouteMode.fromValue("self"))
    }
}
