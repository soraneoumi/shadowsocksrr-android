package com.github.shadowsocks.core.route
enum class RouteMode(val value: String) {
    ALL_PROXY("all_proxy"),
    BYPASS_PRIVATE("bypass_private"),
    BYPASS_CN("bypass_cn"),
    PROXY_GFW("gfwlist"),
    CUSTOM("custom");
    companion object {
        fun fromValue(value: String?): RouteMode {
            return when (value?.trim()?.lowercase()) {
                ALL_PROXY.value,
                "all",
                "proxy_all",
                -> ALL_PROXY
                BYPASS_PRIVATE.value,
                "bypass_private",
                "bypass-lan",
                -> BYPASS_PRIVATE
                BYPASS_CN.value,
                "bypass-china",
                "bypass-lan-china",
                "proxy_china",
                "proxy_non_cn",
                "china-list",
                -> BYPASS_CN
                PROXY_GFW.value,
                "proxy_gfw",
                -> PROXY_GFW
                CUSTOM.value,
                "self",
                "acl",
                -> CUSTOM
                else -> BYPASS_CN
            }
        }
    }
}
