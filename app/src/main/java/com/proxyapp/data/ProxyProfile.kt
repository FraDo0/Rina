package com.proxyapp.data

import com.google.gson.annotations.SerializedName

/**
 * A proxy profile bundles a [ProxyConfig] and a list of [RoutingRule]s
 * so the user can quickly switch between server presets (Gaming, Browser, Normal, ...).
 */
data class ProxyProfile(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("icon") val icon: String = "default",
    @SerializedName("config") val config: ProxyConfig,
    @SerializedName("rules") val rules: List<RoutingRule> = emptyList()
) {
    companion object {
        const val PROFILE_NORMAL = "normal"
        const val PROFILE_GAMING = "gaming"
        const val PROFILE_BROWSER = "browser"
        const val PROFILE_CUSTOM = "custom"

        /** Built-in profiles. Shown as a fixed set in the Profiles screen. */
        fun defaults(): List<ProxyProfile> = listOf(
            ProxyProfile(
                id = PROFILE_NORMAL,
                name = "Normal",
                icon = "default",
                config = ProxyConfig(),
                rules = emptyList()
            ),
            ProxyProfile(
                id = PROFILE_GAMING,
                name = "Gaming",
                icon = "game",
                config = ProxyConfig(
                    httpPort = 8081,
                    socks5Port = 1081,
                    dnsMode = ProxyConfig.DnsMode.GOOGLE,
                    pingRefreshMode = ProxyConfig.PingRefreshMode.AGGRESSIVE
                ),
                rules = listOf(
                    RoutingRule(
                        action = RoutingRule.Action.DIRECT,
                        type = RoutingRule.Type.DOMAIN_SUFFIX,
                        value = ".steamcontent.com",
                        priority = 10
                    )
                )
            ),
            ProxyProfile(
                id = PROFILE_BROWSER,
                name = "Browser",
                icon = "browser",
                config = ProxyConfig(
                    httpPort = 8082,
                    socks5Port = 1082,
                    dnsMode = ProxyConfig.DnsMode.THROUGH_SOCKS5,
                    logDomains = true
                ),
                rules = listOf(
                    RoutingRule(
                        action = RoutingRule.Action.BLOCK,
                        type = RoutingRule.Type.DOMAIN_SUFFIX,
                        value = ".doubleclick.net",
                        priority = 5
                    )
                )
            )
        )
    }
}
