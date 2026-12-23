package com.github.shadowsocks

import android.content.Context
import android.util.Log
import com.github.shadowsocks.core.route.RouteMode
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Base64

internal data class ChinaRouteSources(
    val ipv4Url: String,
    val ipv6Url: String,
    val gfwListUrl: String,
)

internal object ChinaRouteData {
    fun sources(
        ipv4Url: String? = null,
        ipv6Url: String? = null,
        gfwListUrl: String? = null,
    ): ChinaRouteSources {
        return ChinaRouteSources(
            ipv4Url = normalizeUrl(ipv4Url, CHINA_IPV4_URL),
            ipv6Url = normalizeUrl(ipv6Url, CHINA_IPV6_URL),
            gfwListUrl = normalizeUrl(gfwListUrl, GFWLIST_URL),
        )
    }

    fun sources(settings: AppSettings): ChinaRouteSources {
        return sources(
            ipv4Url = settings.chinaIpv4RouteUrl,
            ipv6Url = settings.chinaIpv6RouteUrl,
            gfwListUrl = settings.gfwListUrl,
        )
    }

    fun refreshIfStale(context: Context, sources: ChinaRouteSources = sources()) {
        refreshIfStale(
            context = context,
            fileName = cacheFileName(CHINA_IPV4_FILE, sources.ipv4Url, CHINA_IPV4_URL),
            url = sources.ipv4Url,
            parser = Ipv4Cidr::parse,
        )
        refreshIfStale(
            context = context,
            fileName = cacheFileName(CHINA_IPV6_FILE, sources.ipv6Url, CHINA_IPV6_URL),
            url = sources.ipv6Url,
            parser = Ipv6Cidr::parse,
        )
    }

    fun loadChinaIpv4Cidrs(context: Context, sources: ChinaRouteSources = sources()): List<Ipv4Cidr> {
        return loadChinaIpv4Routes(context, sources).mapNotNull(Ipv4Cidr::parse)
    }

    fun loadChinaIpv6Cidrs(context: Context, sources: ChinaRouteSources = sources()): List<Ipv6Cidr> {
        return loadChinaIpv6Routes(context, sources).mapNotNull(Ipv6Cidr::parse)
    }

    fun loadChinaIpv4Routes(context: Context, sources: ChinaRouteSources = sources()): List<String> {
        return loadTextRoutes(
            context = context,
            fileName = cacheFileName(CHINA_IPV4_FILE, sources.ipv4Url, CHINA_IPV4_URL),
            assetPaths = CHINA_IPV4_ASSET_PATHS,
            parser = Ipv4Cidr::parse,
        )
            .filter { Ipv4Cidr.parse(it) != null }
    }

    fun loadChinaIpv6Routes(context: Context, sources: ChinaRouteSources = sources()): List<String> {
        return loadTextRoutes(
            context = context,
            fileName = cacheFileName(CHINA_IPV6_FILE, sources.ipv6Url, CHINA_IPV6_URL),
            assetPaths = CHINA_IPV6_ASSET_PATHS,
            parser = Ipv6Cidr::parse,
        )
    }

    fun writeRouteAcl(
        context: Context,
        destination: File,
        routeMode: RouteMode,
        settings: AppSettings,
    ): Boolean {
        return writeRouteAcl(
            context = context,
            destination = destination,
            routeMode = routeMode,
            sources = sources(settings),
            customUrl = settings.customAclUrl,
            proxiedLan = ProxiedLan.parse(settings.proxiedLanAddresses),
        )
    }

    fun writeRouteAcl(
        context: Context,
        destination: File,
        routeMode: RouteMode,
        sources: ChinaRouteSources = sources(),
        customUrl: String? = null,
        proxiedLan: List<Ipv4Cidr> = emptyList(),
    ): Boolean {
        return when (routeMode) {
            RouteMode.ALL_PROXY -> false.also { destination.delete() }
            RouteMode.BYPASS_PRIVATE -> true.also { writeBypassPrivateAcl(destination, proxiedLan) }
            RouteMode.BYPASS_CN -> {
                refreshIfStale(context, sources)
                writeBypassCnAcl(context, destination, sources, proxiedLan)
                true
            }
            RouteMode.PROXY_GFW -> true.also { writeGfwListAcl(context, destination, sources, proxiedLan) }
            RouteMode.CUSTOM -> writeCustomAcl(context, destination, customUrl)
        }
    }

    private fun writeCustomAcl(context: Context, destination: File, customUrl: String?): Boolean {
        val url = normalizeOptionalUrl(customUrl)
        if (url == null) {
            destination.delete()
            return false
        }
        val rules = loadCachedOrRemoteText(
            context = context,
            fileName = cacheFileName(CUSTOM_ACL_FILE, url, ""),
            url = url,
        )
        if (rules.isEmpty()) {
            destination.delete()
            return false
        }
        writeAcl(destination, rules)
        return true
    }

    private fun writeBypassPrivateAcl(destination: File, proxiedLan: List<Ipv4Cidr>) {
        writeAcl(
            destination,
            buildList {
                add("[proxy_all]")
                add("[bypass_list]")
                addAll(PRIVATE_BYPASS_CIDRS)
            }.withProxiedLan(proxiedLan),
        )
    }

    fun writeBypassCnAcl(
        context: Context,
        destination: File,
        sources: ChinaRouteSources = sources(),
        proxiedLan: List<Ipv4Cidr> = emptyList(),
    ) {
        writeAcl(
            destination,
            buildList {
                add("[proxy_all]")
                add("[bypass_list]")
                addAll(PRIVATE_BYPASS_CIDRS)
                addAll(loadChinaIpv4Routes(context, sources))
                addAll(loadChinaIpv6Routes(context, sources))
            }.withProxiedLan(proxiedLan),
        )
    }

    fun writeGfwListAcl(
        context: Context,
        destination: File,
        sources: ChinaRouteSources = sources(),
        proxiedLan: List<Ipv4Cidr> = emptyList(),
    ) {
        val rules = loadCachedOrRemoteText(
            context = context,
            fileName = cacheFileName(GFWLIST_FILE, sources.gfwListUrl, GFWLIST_URL),
            url = sources.gfwListUrl,
            fallbackAssetPaths = GFWLIST_ASSET_PATHS,
        )
        writeAcl(destination, gfwListToAcl(rules).withProxiedLan(proxiedLan))
    }

    private fun refreshIfStale(
        context: Context,
        fileName: String,
        url: String,
        parser: (String) -> Any?,
    ) {
        val file = File(context.noBackupFilesDir, fileName)
        if (file.canRead() && System.currentTimeMillis() - file.lastModified() < REFRESH_INTERVAL_MILLIS) {
            return
        }
        runCatching {
            val tmp = File(context.noBackupFilesDir, "$fileName.tmp")
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MILLIS
                readTimeout = READ_TIMEOUT_MILLIS
                instanceFollowRedirects = true
            }
            try {
                connection.inputStream.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                val routes = tmp.readLines(Charsets.UTF_8).toRoutes(parser)
                check(routes.isNotEmpty()) { "downloaded route list is empty or invalid" }
                writeRoutes(tmp, routes)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            } finally {
                connection.disconnect()
            }
        }.onFailure { error ->
            Log.w(TAG, "Failed to refresh $fileName; falling back to bundled China routes.", error)
        }
    }

    private fun loadCachedOrRemoteText(
        context: Context,
        fileName: String,
        url: String,
        fallbackAssetPaths: List<String> = emptyList(),
    ): List<String> {
        val file = File(context.noBackupFilesDir, fileName)
        if (file.canRead() && System.currentTimeMillis() - file.lastModified() < REFRESH_INTERVAL_MILLIS) {
            return runCatching { file.readLines(Charsets.UTF_8).filter(String::isNotBlank) }
                .getOrDefault(emptyList())
        }
        return runCatching {
            val tmp = File(context.noBackupFilesDir, "$fileName.tmp")
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MILLIS
                readTimeout = READ_TIMEOUT_MILLIS
                instanceFollowRedirects = true
            }
            try {
                connection.inputStream.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                val lines = tmp.readLines(Charsets.UTF_8)
                    .map(String::trim)
                    .filter(String::isNotBlank)
                check(lines.isNotEmpty()) { "downloaded ACL is empty" }
                tmp.writeText(lines.joinToString(separator = "\n", postfix = "\n"), Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
                lines
            } finally {
                connection.disconnect()
            }
        }.getOrElse { error ->
            Log.w(TAG, "Failed to refresh $fileName; falling back to bundled ACL.", error)
            loadAssetText(context, fallbackAssetPaths)
        }
    }

    private fun loadAssetText(context: Context, assetPaths: List<String>): List<String> {
        assetPaths.forEach { path ->
            runCatching {
                context.assets.open(path).bufferedReader().useLines { lines ->
                    lines.map(String::trim).filter(String::isNotBlank).toList()
                }
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return emptyList()
    }

    private fun writeRoutes(file: File, routes: List<String>) {
        val text = routes
            .asSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .joinToString(separator = "\n", postfix = "\n")
        file.writeText(text, Charsets.UTF_8)
    }

    private fun loadTextRoutes(
        context: Context,
        fileName: String,
        assetPaths: List<String>,
        parser: (String) -> Any?,
    ): List<String> {
        val privateFile = File(context.noBackupFilesDir, fileName)
        if (privateFile.canRead()) {
            runCatching { privateFile.readLines(Charsets.UTF_8).toRoutes(parser) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
        }
        assetPaths.forEach { path ->
            runCatching { context.assets.open(path).bufferedReader().useLines { it.toList().toRoutes(parser) } }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
        }
        return emptyList()
    }

    /**
     * This ACL with [proxiedLan] in a proxy list after the default in the first
     * line. The core asks the proxy list before the bypass list, so the
     * addresses win over the private ranges there.
     */
    private fun List<String>.withProxiedLan(proxiedLan: List<Ipv4Cidr>): List<String> {
        if (proxiedLan.isEmpty()) return this
        return take(1) + "[proxy_list]" + proxiedLan.map(Ipv4Cidr::toCidrString) + drop(1)
    }

    private fun writeAcl(file: File, rules: List<String>) {
        val text = rules
            .asSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .joinToString(separator = "\n", postfix = "\n")
        file.writeText(text, Charsets.UTF_8)
    }

    private fun List<String>.toRoutes(parser: (String) -> Any?): List<String> {
        return asSequence()
            .map { line -> line.substringBefore('#').trim() }
            .filter(String::isNotBlank)
            .filter { parser(it) != null }
            .toList()
    }

    private fun gfwListToAcl(lines: List<String>): List<String> {
        val text = decodeBase64Text(lines.joinToString("\n")) ?: lines.joinToString("\n")
        val proxyRules = mutableListOf<String>()
        val bypassRules = mutableListOf<String>()
        text.lineSequence()
            .map(::normalizeGfwListLine)
            .filter(String::isNotBlank)
            .forEach { line ->
                val exception = line.startsWith("@@")
                val rule = parseGfwListRule(if (exception) line.removePrefix("@@") else line)
                    ?: return@forEach
                if (exception) {
                    bypassRules += rule.toAclLine()
                } else {
                    proxyRules += rule.toAclLine()
                }
            }
        val bypassSet = bypassRules.toSet()
        return buildList {
            add("[bypass_all]")
            if (proxyRules.isNotEmpty()) {
                add("[proxy_list]")
                addAll(proxyRules.distinct().filterNot(bypassSet::contains))
            }
            if (bypassRules.isNotEmpty()) {
                add("[bypass_list]")
                addAll(bypassRules.distinct())
            }
        }
    }

    private fun decodeBase64Text(text: String): String? {
        val compact = text.filterNot(Char::isWhitespace)
        if (compact.isEmpty()) return null
        return runCatching {
            String(Base64.getDecoder().decode(compact), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun normalizeGfwListLine(raw: String): String {
        val line = raw.trim()
        if (line.isEmpty() ||
            line.startsWith('!') ||
            line.startsWith('#') ||
            line.startsWith("[AutoProxy")
        ) {
            return ""
        }
        return line.substringBefore('#').trim()
    }

    private fun parseGfwListRule(line: String): AclDomainRule? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith('/') || '*' in trimmed) return null
        return parseDomainRule(trimmed)
    }

    private fun parseDomainRule(line: String): AclDomainRule? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        parseSsrRegexDomain(trimmed)?.let { return AclDomainRule(it, suffix = true) }

        var rule = trimmed
            .trimStart('|')
            .trimStart('.')
            .trimEnd('|')
            .trimEnd('/')
        val schemeIndex = rule.indexOf("://")
        if (schemeIndex >= 0) rule = rule.substring(schemeIndex + 3)
        rule = rule.substringBefore('/')
        rule = rule.substringBefore(':')

        val domain = normalizeDomain(rule)
        if (domain.isEmpty() ||
            !domain.contains('.') ||
            domain.isIpLiteral() ||
            domain.any { it.isWhitespace() || it == '*' || it == '@' || it == '^' || it == '/' }
        ) {
            return null
        }
        return AclDomainRule(domain, suffix = trimmed.startsWith("||") || trimmed.startsWith('.'))
    }

    private fun parseSsrRegexDomain(line: String): String? {
        val prefix = "^(.*\\.)?"
        val suffix = "$"
        val inner = line.removePrefix(prefix).takeIf { it.length != line.length }
            ?.removeSuffix(suffix)
            ?.takeIf { it.length != line.removePrefix(prefix).length }
            ?: return null
        val domain = normalizeDomain(inner.replace("\\.", "."))
        return domain.takeIf(String::isNotEmpty)
    }

    private fun normalizeDomain(domain: String): String {
        return domain.trim().trimEnd('.').lowercase()
    }

    private fun String.isIpLiteral(): Boolean {
        return IPV4_LITERAL.matches(this) || ':' in this
    }

    private data class AclDomainRule(
        val domain: String,
        val suffix: Boolean,
    ) {
        fun toAclLine(): String = if (suffix) "||$domain" else domain
    }

    private fun normalizeUrl(customUrl: String?, defaultUrl: String): String {
        val trimmed = customUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return defaultUrl
        val parsed = runCatching { URL(trimmed) }.getOrNull() ?: return defaultUrl
        val protocol = parsed.protocol.lowercase()
        return if ((protocol == "https" || protocol == "http") && !parsed.host.isNullOrBlank()) {
            trimmed
        } else {
            defaultUrl
        }
    }

    private fun normalizeOptionalUrl(customUrl: String?): String? {
        val trimmed = customUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parsed = runCatching { URL(trimmed) }.getOrNull() ?: return null
        val protocol = parsed.protocol.lowercase()
        return if ((protocol == "https" || protocol == "http") && !parsed.host.isNullOrBlank()) {
            trimmed
        } else {
            null
        }
    }

    private fun cacheFileName(baseName: String, url: String, defaultUrl: String): String {
        if (url == defaultUrl) return baseName
        val extensionIndex = baseName.lastIndexOf('.').takeIf { it > 0 } ?: baseName.length
        val prefix = baseName.substring(0, extensionIndex)
        val suffix = baseName.substring(extensionIndex)
        return "$prefix-${sha256(url).take(16)}$suffix"
    }

    private fun sha256(value: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }

    const val CHINA_IPV4_URL =
        "https://raw.githubusercontent.com/gaoyifan/china-operator-ip/ip-lists/china.txt"
    const val CHINA_IPV6_URL =
        "https://raw.githubusercontent.com/gaoyifan/china-operator-ip/ip-lists/china6.txt"
    const val GFWLIST_URL =
        "https://raw.githubusercontent.com/gfwlist/gfwlist/master/gfwlist.txt"
    private const val CHINA_IPV4_FILE = "china.txt"
    private const val CHINA_IPV6_FILE = "china6.txt"
    private const val GFWLIST_FILE = "gfwlist.acl"
    private const val CUSTOM_ACL_FILE = "custom-rules.acl"
    private const val REFRESH_INTERVAL_MILLIS = 7L * 24L * 60L * 60L * 1_000L
    private const val CONNECT_TIMEOUT_MILLIS = 2_500
    private const val READ_TIMEOUT_MILLIS = 5_000
    private const val TAG = "ChinaRouteData"
    private val IPV4_LITERAL = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")
    private val PRIVATE_BYPASS_CIDRS = listOf(
        "0.0.0.0/8",
        "10.0.0.0/8",
        "100.64.0.0/10",
        "127.0.0.0/8",
        "169.254.0.0/16",
        "172.16.0.0/12",
        "192.0.0.0/24",
        "192.0.2.0/24",
        "192.88.99.0/24",
        "192.168.0.0/16",
        "198.18.0.0/15",
        "198.51.100.0/24",
        "203.0.113.0/24",
        "224.0.0.0/4",
        "240.0.0.0/4",
        "::/128",
        "::1/128",
        "::ffff:0:0/96",
        "64:ff9b::/96",
        "100::/64",
        "2001:db8::/32",
        "fc00::/7",
        "fe80::/10",
        "ff00::/8",
    )
    private val CHINA_IPV4_ASSET_PATHS = listOf(
        "geodata/china.txt",
        "ip-lists/china.txt",
        "china.txt",
    )
    private val CHINA_IPV6_ASSET_PATHS = listOf(
        "geodata/china6.txt",
        "ip-lists/china6.txt",
        "china6.txt",
    )
    private val GFWLIST_ASSET_PATHS = listOf(
        "acl/gfwlist.acl",
        "gfwlist.acl",
    )
}
