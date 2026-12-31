package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus

/**
 * PattNG-7Plus: the compact strip under the toolbar. Once a lookup answered, the chip stands in two
 * small lines for good: the exit's country and city on top, its address alone below; before that it
 * names the connection state in one line. The right icons run the selected profile's check, the
 * group's real delays, and the subscription update — all actions the screen already had.
 *
 * The whole strip is pinned left-to-right on every language: what it carries is technical — an
 * address, a code, a delay — and a mirrored address is not the same address.
 */
@Composable
fun MainInfoStrip(
    status: MainStatus,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
    /** PattNG: the OpenVPN page sorts its own list by test results in place of the main list's subscription update. */
    sortByTestResults: Boolean = false
) {
    val stateLine = when (status) {
        MainStatus.Disconnected -> stringResource(R.string.connection_disconnected_short)
        MainStatus.Connected -> stringResource(R.string.connection_connected_tv)
        is MainStatus.Connecting -> status.message
        MainStatus.Testing -> stringResource(R.string.connection_test_testing)
        is MainStatus.TestProgress -> status.progress
        is MainStatus.ConnectionTest -> stripTestText(
            status.result,
            stringResource(R.string.server_test_delay_value, status.result.delayMillis),
            stringResource(R.string.connection_test_empty_message)
        )
    }
    val testResult = (status as? MainStatus.ConnectionTest)?.result?.takeIf {
        it.delayMillis >= 0 && !it.ipAddress.isNullOrBlank()
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                // The same shadow the floating bottom bar carries, so the two bars read exactly as wide.
                .shadow(elevation = 4.dp, shape = RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                // The same container the floating bottom bar wears, so the two read as one family
                // in the light and the dark theme alike.
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (testResult != null) {
                // PattNG: the exit's address, city and country stay hidden by default (only a masked address is
                // shown); a tap reveals them, another tap hides them again, for screenshots and shoulder surfers.
                var revealed by rememberSaveable(testResult.ipAddress) { mutableStateOf(false) }
                // Two lines for good: the place on top, the address alone below.
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { revealed = !revealed }
                        .padding(vertical = 6.dp)
                ) {
                    if (revealed) {
                        Text(
                            text = listOf(testResult.countryName, testResult.city)
                                .filterNot { part -> part.isNullOrBlank() }
                                .joinToString(" · ")
                                .ifEmpty { testResult.country.orEmpty() }
                                .ifEmpty { stringResource(R.string.value_unknown) },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "IP : ${testResult.ipAddress}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "IP : ${maskIpAddress(testResult.ipAddress.orEmpty())}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                Text(
                    text = stateLine,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            // The selected profile's check: the real ping plus the exit country and address, when running.
            IconButton(onClick = { onAction(MainAction.TestCurrentServer) }) {
                Icon(
                    painter = painterResource(R.drawable.ic_stopwatch_24dp),
                    contentDescription = stringResource(R.string.connection_test_pending),
                    modifier = Modifier.size(20.dp)
                )
            }
            // The whole group's real delays at once; answers without the tunnel, as the menu entry does.
            IconButton(onClick = { onAction(MainAction.TestRealAllServers) }) {
                Icon(
                    painter = painterResource(R.drawable.ic_speed_test_24dp),
                    contentDescription = stringResource(R.string.title_real_ping_all_server),
                    modifier = Modifier.size(20.dp)
                )
            }
            if (sortByTestResults) {
                IconButton(onClick = { onAction(MainAction.SortByTestResults) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sort_by_test_24dp),
                        contentDescription = stringResource(R.string.title_sort_by_test_results),
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                IconButton(onClick = { onAction(MainAction.UpdateSubscriptions) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh_24dp),
                        contentDescription = stringResource(R.string.title_sub_update),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/**
 * PattNG: the masked form of an exit address shown until the user taps it. IPv4 keeps its first octet
 * ("108.***.***.***"); IPv6 keeps its first group only.
 */
internal fun maskIpAddress(ip: String): String {
    val value = ip.trim()
    if (value.isEmpty()) return value
    return if (value.contains(':')) {
        "${value.substringBefore(':')}:****:****:****"
    } else {
        "${value.substringBefore('.')}.***.***.***"
    }
}

/**
 * One compact line for the chip while no lookup answered: a delay alone, or a failed test's error.
 */
private fun stripTestText(
    result: com.v2ray.ang.dto.ConnectionTestResult,
    delayText: String,
    unknownFallback: String
): String {
    if (result.delayMillis < 0) {
        return result.errorMessage.ifBlank { unknownFallback }
    }
    val parts = buildList {
        add(delayText)
        result.country?.takeIf { it.isNotBlank() }?.let { add(it) }
    }
    return parts.joinToString("  ·  ")
}
