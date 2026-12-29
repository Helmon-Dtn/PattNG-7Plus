package com.v2ray.ang.service

import android.net.VpnService
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil

/**
 * PattNG: the per-app proxy routing a tun of this app applies, shared by the Xray VPN service ([CoreVpnService]) and
 * the OpenVPN tunnel's tun ([CoreOvnService]), so every tunnel honors the same settings. The decision is a pure
 * mapping, covered by [VpnPerAppProxyTest].
 */
internal data class VpnPerAppRules(
    val disallowed: List<String>,
    val allowed: List<String>,
)

/**
 * Decides which applications a tun routes, from the per-app proxy settings.
 *
 * - Per-app proxy off, or no application selected: this app's own package is disallowed only when
 *   [excludeSelfWhenOff] is set. The Xray VPN tun needs it, so the core's own sockets never ride its tun and use the
 *   underlying network, as they must to reach their servers; the OpenVPN tunnel does not, because its own process must
 *   ride the tun for the interface's exit-location check, and its OpenVPN sockets are protected individually.
 * - Proxy mode (bypass off): only the selected applications use the tun; this app's own package stays on the
 *   underlying network.
 * - Bypass mode (bypass on): the selected applications (and this app) stay on the underlying network; everything
 *   else uses the tun.
 */
internal fun vpnPerAppRules(
    selfPackageName: String,
    perAppEnabled: Boolean,
    bypassApps: Boolean,
    selected: Set<String>?,
    excludeSelfWhenOff: Boolean,
): VpnPerAppRules {
    if (!perAppEnabled || selected.isNullOrEmpty()) {
        return VpnPerAppRules(
            disallowed = if (excludeSelfWhenOff) listOf(selfPackageName) else emptyList(),
            allowed = emptyList(),
        )
    }
    return if (bypassApps) {
        VpnPerAppRules(disallowed = (selected + selfPackageName).toList(), allowed = emptyList())
    } else {
        VpnPerAppRules(disallowed = emptyList(), allowed = (selected - selfPackageName).toList())
    }
}

/** Applies [rules] to [builder]: the disallowed stay direct, the allowed are the only ones routed through it. */
internal fun VpnService.Builder.applyVpnPerAppRules(rules: VpnPerAppRules) {
    rules.disallowed.forEach { packageName ->
        try {
            addDisallowedApplication(packageName)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore: disallowing $packageName failed", e)
        }
    }
    rules.allowed.forEach { packageName ->
        try {
            addAllowedApplication(packageName)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore: allowing $packageName failed", e)
        }
    }
}

/**
 * Builds the per-app routing for [builder] from the current settings; [excludeSelfWhenOff] decides whether this app's
 * own package is kept off the tun when per-app proxy is off, see [vpnPerAppRules].
 */
internal fun VpnService.Builder.applyVpnPerAppProxyFromSettings(excludeSelfWhenOff: Boolean = false) {
    applyVpnPerAppRules(
        vpnPerAppRules(
            selfPackageName = BuildConfig.APPLICATION_ID,
            perAppEnabled = MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY),
            bypassApps = MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS),
            selected = MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET),
            excludeSelfWhenOff = excludeSelfWhenOff,
        )
    )
}
