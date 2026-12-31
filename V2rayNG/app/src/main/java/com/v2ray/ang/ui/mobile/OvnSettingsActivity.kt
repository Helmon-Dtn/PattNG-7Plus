package com.v2ray.ang.ui.mobile

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.enums.Language
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.handler.MmkvManager.rememberMmkvString
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.PreferenceGroupHeader
import com.v2ray.ang.ui.mobile.compose.SettingsListItem
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.ThemeManager

/**
 * PattNG: the OpenVPN settings, opened from the OpenVPN page's drawer. It holds the shared UI settings (five of them;
 * two-column layout and the All group tab are deliberately not offered here) and the OpenVPN tunnel settings. The
 * tunnel wiring of the OpenVPN-specific values is done by the service in the runtime phase and verified on a device.
 */
class OvnSettingsActivity : BaseComponentActivity() {

    @Composable
    override fun ScreenContent() {
        BackHandler { finish() }

        // Shared UI settings, the same values the main settings read and write.
        var speedEnabled by rememberMmkvBool(AppConfig.PREF_SPEED_ENABLED, false)
        var confirmRemove by rememberMmkvBool(AppConfig.PREF_CONFIRM_REMOVE, false)
        val dynamicColorSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        var dynamicColor by rememberMmkvBool(AppConfig.PREF_DYNAMIC_COLOR, true)
        var language by rememberMmkvString(AppConfig.PREF_LANGUAGE, "auto")
        var uiModeNight by rememberMmkvString(AppConfig.PREF_UI_MODE_NIGHT, "0")
        var vpnBypassLan by rememberMmkvString(AppConfig.PREF_VPN_BYPASS_LAN, AppConfig.DEFAULT_VPN_BYPASS_LAN)

        // OpenVPN tunnel settings, new values of this section.
        var ovnProtocol by rememberMmkvString(AppConfig.PREF_OVN_PROTOCOL, "adaptive")
        var ovnTimeout by rememberMmkvString(AppConfig.PREF_OVN_CONNECT_TIMEOUT, "60")
        var ovnTls13 by rememberMmkvBool(AppConfig.PREF_OVN_TLS13, false)
        var ovnSeamless by rememberMmkvBool(AppConfig.PREF_OVN_SEAMLESS, false)
        LaunchedEffect(dynamicColorSupported) {
            if (!dynamicColorSupported && dynamicColor) {
                dynamicColor = false
            }
        }

        val languageEntries = Language.languageEntries
        val languageValues = Language.languageValues
        val uiModeNightEntries = stringArrayResource(R.array.ui_mode_night).toList()
        val uiModeNightValues = stringArrayResource(R.array.ui_mode_night_value).toList()
        val bypassLanEntries = stringArrayResource(R.array.vpn_bypass_lan).toList()
        val bypassLanValues = stringArrayResource(R.array.vpn_bypass_lan_value).toList()
        val protocolEntries = stringArrayResource(R.array.ovn_protocol).toList()
        val protocolValues = stringArrayResource(R.array.ovn_protocol_value).toList()
        val timeoutEntries = stringArrayResource(R.array.ovn_connect_timeout).toList()
        val timeoutValues = stringArrayResource(R.array.ovn_connect_timeout_value).toList()

        Scaffold(
            topBar = {
                AppTopBar(
                    title = stringResource(R.string.ovn_settings_title),
                    onBackClick = { finish() }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
            ) {
                // PattNG: the coloured OpenVPN logo heads the settings page, in the brand's own colours.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_openvpn_logo),
                        contentDescription = null,
                        modifier = Modifier.size(88.dp)
                    )
                }
                PreferenceGroupHeader(stringResource(R.string.ovn_ui_settings))
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_speed_enabled),
                    summary = stringResource(R.string.summary_pref_speed_enabled),
                    checked = speedEnabled,
                    onCheckedChange = { speedEnabled = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_confirm_remove),
                    checked = confirmRemove,
                    onCheckedChange = { confirmRemove = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_dynamic_color),
                    summary = stringResource(R.string.summary_pref_dynamic_color),
                    checked = dynamicColor,
                    enabled = dynamicColorSupported,
                    onCheckedChange = {
                        dynamicColor = it
                        ThemeManager.setDynamicColorEnabled(it)
                    }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_language),
                    entries = languageEntries,
                    values = languageValues,
                    selectedValue = language,
                    onSelected = { value ->
                        language = value
                        AppLocaleManager.setApplicationLanguage(value)
                    }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_ui_mode_night),
                    entries = uiModeNightEntries,
                    values = uiModeNightValues,
                    selectedValue = uiModeNight,
                    onSelected = {
                        uiModeNight = it
                        ThemeManager.setThemeMode(it)
                    }
                )

                PreferenceGroupHeader(stringResource(R.string.ovn_vpn_settings))
                SettingsListItem(
                    title = stringResource(R.string.ovn_settings_protocol),
                    entries = protocolEntries,
                    values = protocolValues,
                    selectedValue = ovnProtocol,
                    onSelected = { ovnProtocol = it }
                )
                SettingCaption(stringResource(R.string.ovn_settings_protocol_summary))
                SettingsListItem(
                    title = stringResource(R.string.ovn_settings_timeout),
                    entries = timeoutEntries,
                    values = timeoutValues,
                    selectedValue = ovnTimeout,
                    onSelected = { ovnTimeout = it }
                )
                SettingCaption(stringResource(R.string.ovn_settings_timeout_summary))
                SettingsSwitchItem(
                    title = stringResource(R.string.ovn_settings_tls13),
                    summary = stringResource(R.string.ovn_settings_tls13_summary),
                    checked = ovnTls13,
                    onCheckedChange = { ovnTls13 = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.ovn_settings_seamless),
                    summary = stringResource(R.string.ovn_settings_seamless_summary),
                    checked = ovnSeamless,
                    onCheckedChange = { ovnSeamless = it }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_vpn_bypass_lan),
                    entries = bypassLanEntries,
                    values = bypassLanValues,
                    selectedValue = vpnBypassLan,
                    onSelected = { vpnBypassLan = it }
                )
            }
        }
    }
}

/** The small explanation line under an OpenVPN setting, exactly where the settled design puts it. */
@Composable
private fun SettingCaption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp, top = 2.dp)
    )
}
