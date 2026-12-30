package com.v2ray.ang.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.SavedAccount
import com.v2ray.ang.dto.entities.SavedProxy
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.FormDropdownField
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer

/**
 * PattNG: the OpenVPN proxy presets, opened from the OpenVPN section. It only keeps the presets the config editor can
 * fill itself from; a config that loads one keeps its own copy, so removing a preset here never changes a profile.
 */
class OvnProxiesActivity : BaseComponentActivity() {

    @Composable
    override fun ScreenContent() {
        BackHandler { finish() }
        var proxies by remember { mutableStateOf(MmkvManager.getSavedProxies()) }
        var editing by remember { mutableStateOf<SavedProxy?>(null) }
        var showForm by remember { mutableStateOf(false) }
        val settingsRevision = MmkvManager.rememberSettingsRevision()
        val context = LocalContext.current
        LaunchedEffect(settingsRevision) { proxies = MmkvManager.getSavedProxies() }

        Scaffold(
            topBar = {
                AppTopBar(
                    title = stringResource(R.string.ovn_title_proxies),
                    onBackClick = { finish() },
                    actions = {
                        IconButton(onClick = {
                            editing = null
                            showForm = true
                        }) {
                            Icon(
                                painterResource(R.drawable.ic_add_24dp),
                                contentDescription = stringResource(R.string.ovn_add_proxy)
                            )
                        }
                    }
                )
            }
        ) { padding ->
            if (proxies.isEmpty()) {
                ManagerEmptyState(
                    text = stringResource(R.string.ovn_empty_proxies),
                    actionLabel = stringResource(R.string.ovn_add_proxy),
                    onAction = {
                        editing = null
                        showForm = true
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                    items(proxies, key = { it.name }) { proxy ->
                        ManagerRow(
                            icon = R.drawable.ic_settings_24dp,
                            title = proxy.name,
                            preview = proxyPreview(proxy),
                            onOpen = {
                                editing = proxy
                                showForm = true
                            },
                            onEdit = {
                                editing = proxy
                                showForm = true
                            },
                            onDelete = {
                                val kept = proxies.filterNot { it.name == proxy.name }
                                MmkvManager.putSavedProxies(kept)
                                proxies = MmkvManager.getSavedProxies()
                                context.toastSuccess(R.string.toast_success)
                            }
                        )
                    }
                }
            }
        }

        if (showForm) {
            ProxyFormDialog(
                initial = editing,
                existingNames = proxies.map { it.name }.filter { it != editing?.name },
                onDismiss = {
                    showForm = false
                    editing = null
                },
                onSave = { saved ->
                    val kept = proxies.filterNot { it.name.equals(saved.name, ignoreCase = true) }
                    MmkvManager.putSavedProxies(kept + saved)
                    proxies = MmkvManager.getSavedProxies()
                    showForm = false
                    editing = null
                }
            )
        }
    }
}

/**
 * PattNG: the saved OpenVPN accounts, opened from the OpenVPN section. A config that loads one keeps its own
 * credentials, so removing an account here never changes a profile.
 */
class OvnAccountsActivity : BaseComponentActivity() {

    @Composable
    override fun ScreenContent() {
        BackHandler { finish() }
        var accounts by remember { mutableStateOf(MmkvManager.getSavedAccounts()) }
        var editing by remember { mutableStateOf<SavedAccount?>(null) }
        var showForm by remember { mutableStateOf(false) }
        val settingsRevision = MmkvManager.rememberSettingsRevision()
        val context = LocalContext.current
        LaunchedEffect(settingsRevision) { accounts = MmkvManager.getSavedAccounts() }

        Scaffold(
            topBar = {
                AppTopBar(
                    title = stringResource(R.string.ovn_title_accounts),
                    onBackClick = { finish() },
                    actions = {
                        IconButton(onClick = {
                            editing = null
                            showForm = true
                        }) {
                            Icon(
                                painterResource(R.drawable.ic_add_24dp),
                                contentDescription = stringResource(R.string.ovn_add_account)
                            )
                        }
                    }
                )
            }
        ) { padding ->
            if (accounts.isEmpty()) {
                ManagerEmptyState(
                    text = stringResource(R.string.ovn_empty_accounts),
                    actionLabel = stringResource(R.string.ovn_add_account),
                    onAction = {
                        editing = null
                        showForm = true
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                    items(accounts, key = { it.name }) { account ->
                        ManagerRow(
                            icon = R.drawable.ic_openvpn_24dp,
                            title = account.name,
                            preview = accountPreview(account),
                            onOpen = {
                                editing = account
                                showForm = true
                            },
                            onEdit = {
                                editing = account
                                showForm = true
                            },
                            onDelete = {
                                val kept = accounts.filterNot { it.name == account.name }
                                MmkvManager.putSavedAccounts(kept)
                                accounts = MmkvManager.getSavedAccounts()
                                context.toastSuccess(R.string.toast_success)
                            }
                        )
                    }
                }
            }
        }

        if (showForm) {
            AccountFormDialog(
                initial = editing,
                existingNames = accounts.map { it.name }.filter { it != editing?.name },
                onDismiss = {
                    showForm = false
                    editing = null
                },
                onSave = { saved ->
                    val kept = accounts.filterNot { it.name.equals(saved.name, ignoreCase = true) }
                    MmkvManager.putSavedAccounts(kept + saved)
                    accounts = MmkvManager.getSavedAccounts()
                    showForm = false
                    editing = null
                }
            )
        }
    }
}

/** The short preview of a proxy preset, e.g. "HTTP · host:port". */
private fun proxyPreview(proxy: SavedProxy): String =
    listOf(proxy.type.uppercase(), "${proxy.host}:${proxy.port}")
        .filter { it.isNotBlank() }
        .joinToString(" · ")

/** The short preview of an account: its username, or a bullet when only a password is set. */
private fun accountPreview(account: SavedAccount): String =
    account.username.ifBlank { if (account.password.isNotEmpty()) "•••" else "" }

@Composable
private fun ManagerEmptyState(
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onAction) { Text(actionLabel) }
    }
}

@Composable
private fun ManagerRow(
    icon: Int,
    title: String,
    preview: String,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (preview.isNotBlank()) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onEdit) {
            Icon(painterResource(R.drawable.ic_edit_24dp), contentDescription = stringResource(R.string.ovn_edit))
        }
        IconButton(onClick = onDelete) {
            Icon(
                painterResource(R.drawable.ic_delete_24dp),
                contentDescription = stringResource(R.string.action_delete),
                tint = MaterialTheme.colorScheme.error
            )
        }
    }
    HorizontalDivider()
}

/** The order of the proxy type values; names the presets and what the config editor reads. */
private val PROXY_TYPES = listOf("http", "socks5")

/** The choice names of the proxy type dropdown, in [PROXY_TYPES] order. */
private val PROXY_TYPE_LABELS = listOf("HTTP", "SOCKS5")

@Composable
internal fun ProxyFormDialog(
    initial: SavedProxy?,
    existingNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (SavedProxy) -> Unit,
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var type by rememberSaveable { mutableStateOf(initial?.type ?: "http") }
    var host by rememberSaveable { mutableStateOf(initial?.host ?: "") }
    var port by rememberSaveable { mutableStateOf(initial?.port ?: "") }
    var username by rememberSaveable { mutableStateOf(initial?.username ?: "") }
    var password by rememberSaveable { mutableStateOf(initial?.password ?: "") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                AppTopBar(
                    title = stringResource(if (initial == null) R.string.ovn_add_proxy else R.string.ovn_edit),
                    onBackClick = onDismiss,
                    actions = {
                        IconButton(onClick = {
                            if (name.isBlank() || host.isBlank() || port.isBlank()) {
                                context.toast(R.string.toast_failure)
                            } else {
                                onSave(
                                    SavedProxy(
                                        name = name.trim(),
                                        type = type,
                                        host = host.trim(),
                                        port = port.trim(),
                                        username = username,
                                        password = password,
                                    )
                                )
                            }
                        }) {
                            Icon(
                                painterResource(R.drawable.ic_fab_check),
                                contentDescription = stringResource(R.string.acc_save)
                            )
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
            ) {
                FormTextField(
                    label = stringResource(R.string.ovn_proxy_name),
                    value = name,
                    onValueChange = { name = it },
                )
                Spacer(Modifier.height(8.dp))
                FormDropdownField(
                    label = stringResource(R.string.ovn_proxy_type),
                    value = PROXY_TYPE_LABELS[PROXY_TYPES.indexOf(type).coerceAtLeast(0)],
                    options = PROXY_TYPE_LABELS,
                    onValueChange = { label ->
                        type = PROXY_TYPES[PROXY_TYPE_LABELS.indexOf(label).coerceAtLeast(0)]
                    },
                )
                Spacer(Modifier.height(8.dp))
                FormTextField(
                    label = stringResource(R.string.ovn_proxy_host),
                    value = host,
                    onValueChange = { host = it },
                )
                Spacer(Modifier.height(8.dp))
                FormTextField(
                    label = stringResource(R.string.ovn_proxy_port),
                    value = port,
                    onValueChange = { port = it },
                    keyboardType = KeyboardType.Number,
                )
                Spacer(Modifier.height(8.dp))
                FormTextField(
                    label = stringResource(R.string.ovn_proxy_username),
                    value = username,
                    onValueChange = { username = it },
                )
                Spacer(Modifier.height(8.dp))
                PasswordFormField(
                    label = stringResource(R.string.ovn_proxy_password),
                    value = password,
                    onValueChange = { password = it },
                )
                NavigationBarsSpacer()
            }
        }
    }
}

@Composable
private fun AccountFormDialog(
    initial: SavedAccount?,
    existingNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (SavedAccount) -> Unit,
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var username by rememberSaveable { mutableStateOf(initial?.username ?: "") }
    var password by rememberSaveable { mutableStateOf(initial?.password ?: "") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                AppTopBar(
                    title = stringResource(if (initial == null) R.string.ovn_add_account else R.string.ovn_edit),
                    onBackClick = onDismiss,
                    actions = {
                        IconButton(onClick = {
                            if (name.isBlank()) {
                                context.toast(R.string.toast_failure)
                            } else {
                                onSave(
                                    SavedAccount(
                                        name = name.trim(),
                                        username = username,
                                        password = password,
                                    )
                                )
                            }
                        }) {
                            Icon(
                                painterResource(R.drawable.ic_fab_check),
                                contentDescription = stringResource(R.string.acc_save)
                            )
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
            ) {
                FormTextField(
                    label = stringResource(R.string.server_lab_account),
                    value = name,
                    onValueChange = { name = it },
                )
                Spacer(Modifier.height(8.dp))
                FormTextField(
                    label = stringResource(R.string.server_lab_username),
                    value = username,
                    onValueChange = { username = it },
                )
                Spacer(Modifier.height(8.dp))
                PasswordFormField(
                    label = stringResource(R.string.server_lab_password),
                    value = password,
                    onValueChange = { password = it },
                )
                NavigationBarsSpacer()
            }
        }
    }
}

/** A password input with the eye toggle, hidden by default, matching the rest of the OpenVPN screens. */
@Composable
private fun PasswordFormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    FormTextField(
        label = label,
        value = value,
        onValueChange = onValueChange,
        keyboardType = KeyboardType.Password,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    painterResource(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye),
                    contentDescription = stringResource(
                        if (visible) R.string.ovn_hide_password else R.string.ovn_show_password
                    ),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    )
}

/**
 * PattNG: the small list of saved proxy presets, opened from a config's Load proxy, to fill the proxy fields with one
 * tap instead of typing them again. A preset is deleted here without touching any config, which keeps its own copy.
 */
@Composable
internal fun SelectProxyDialog(
    proxies: List<SavedProxy>,
    onDismiss: () -> Unit,
    onSelect: (SavedProxy) -> Unit,
    onEdit: (SavedProxy) -> Unit,
    onDelete: (SavedProxy) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ovn_title_select_proxy)) },
        text = {
            if (proxies.isEmpty()) {
                Text(stringResource(R.string.ovn_no_saved_proxies))
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    proxies.forEach { proxy ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(proxy) }
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(proxy.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    proxyPreview(proxy),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onEdit(proxy) }) {
                                Text(stringResource(R.string.ovn_edit))
                            }
                            TextButton(onClick = { onDelete(proxy) }) {
                                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        dismissButton = {},
    )
}
