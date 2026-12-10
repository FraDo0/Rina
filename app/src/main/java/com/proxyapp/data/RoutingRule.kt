package com.proxyapp.data

import com.google.gson.annotations.SerializedName

/**
 * A single routing rule.
 *
 * Action decides what to do with a connection whose target matches [value]:
 *  - DIRECT: bypass any upstream proxy, connect directly
 *  - PROXY:  force through the upstream proxy (if configured)
 *  - BLOCK:  drop the connection
 *
 * Type decides how [value] is interpreted:
 *  - DOMAIN:        exact match (e.g. "example.com")
 *  - DOMAIN_SUFFIX: suffix match (e.g. ".google.com" matches "mail.google.com")
 *  - IP_CIDR:       IP or CIDR (e.g. "10.0.0.0/8" or "1.2.3.4")
 */
data class RoutingRule(
    @SerializedName("id") val id: String = java.util.UUID.randomUUID().toString(),
    @SerializedName("action") val action: Action,
    @SerializedName("type") val type: Type,
    @SerializedName("value") val value: String,
    @SerializedName("enabled") val enabled: Boolean = true,
    @SerializedName("priority") val priority: Int = 100
) : Comparable<RoutingRule> {

    enum class Action { DIRECT, PROXY, BLOCK }
    enum class Type { DOMAIN, DOMAIN_SUFFIX, IP_CIDR }

    override fun compareTo(other: RoutingRule): Int =
        compareValuesBy(this, other, { it.priority }, { it.id })
}
