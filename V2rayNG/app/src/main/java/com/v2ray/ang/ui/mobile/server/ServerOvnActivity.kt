package com.v2ray.ang.ui.mobile.server

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.SavedAccount
import com.v2ray.ang.dto.entities.SavedProxy
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.fmt.OvnFmt
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.base.EditorLoading
import com.v2ray.ang.ui.mobile.ProxyFormDialog
import com.v2ray.ang.ui.mobile.SelectProxyDialog
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.FormDropdownField
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.ProfileEditorRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * PattNG: the editor of an imported OpenVPN profile: a name, optional username/password for the
 * config's auth-user-pass, and the configuration in full, kept as it was imported and run whole by
 * the OpenVPN core. The read helpers in [OvnFmt] only summarize the configuration for the editor;
 * none of it is parsed or rewritten. The two buttons beside the credentials save the pair of this
 * config under a name and load one saved under a name, so a config that shares another's
 * credentials does not have them typed again.
 */
class ServerOvnActivity : BaseComponentActivity() {

    private val editGuid by lazy { intent.getStringExtra("guid").orEmpty() }
    /** Whether the tunnel of the profile shown is running, seen at launch; a save then restarts it. */
    private val serviceRunning by lazy { intent.getBooleanExtra("isRunning", false) }
    private val repository = ProfileEditorRepository()

    /** The write, which must finish before the editor leaves the screen, outlives the activity. */
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Composable
    override fun ScreenContent() {
        val openedState = produceState<OvnEditorState?>(null, editGuid) {
            value = repository.loadProfile(editGuid)?.let { p ->
                OvnEditorState(
                    remarks = p.remarks,
                    username = p.username.orEmpty(),
                    password = p.password.orEmpty(),
                    content = repository.loadRaw(editGuid) ?: "",
                    proxyType = p.ovnProxyType,
                    proxyHost = p.ovnProxyHost.orEmpty(),
                    proxyPort = p.ovnProxyPort.orEmpty(),
                    proxyUsername = p.ovnProxyUsername.orEmpty(),
                    proxyPassword = p.ovnProxyPassword.orEmpty(),
                )
            }
        }
        val opened = openedState.value
        if (opened == null) {
            EditorLoading(EConfigType.OPENVPN.toString()) { finish() }
            return
        }
        OvnEditorContent(
            initial = opened,
            onBack = { finish() },
            onSave = { remarks, username, password, content, saved ->
                writer.launch {
                    val savedGuid = repository.saveProfile(editGuid, EConfigType.OPENVPN, raw = content) {
                        it.remarks = remarks
                        it.username = username.ifBlank { null }
                        it.password = password.ifBlank { null }
                        it.ovnProxyType = saved.proxyType
                        it.ovnProxyHost = saved.proxyHost.ifBlank { null }
                        it.ovnProxyPort = saved.proxyPort.ifBlank { null }
                        it.ovnProxyUsername = saved.proxyUsername.ifBlank { null }
                        it.ovnProxyPassword = saved.proxyPassword.ifBlank { null }
                    } ?: return@launch
                    ProfileEditorResult.run {
                        finishSaved(guid = savedGuid, restartService = serviceRunning)
                    }
                }
            },
        )
    }
}

private data class OvnEditorState(
    val remarks: String,
    val username: String,
    val password: String,
    val content: String,
    val proxyType: String?,
    val proxyHost: String,
    val proxyPort: String,
    val proxyUsername: String,
    val proxyPassword: String,
)

@Composable
private fun OvnEditorContent(
    initial: OvnEditorState,
    onBack: () -> Unit,
    onSave: (remarks: String, username: String, password: String, content: String, saved: OvnEditorState) -> Unit,
) {
    var remarks by rememberSaveable { mutableStateOf(initial.remarks) }
    var username by rememberSaveable { mutableStateOf(initial.username) }
    var password by rememberSaveable { mutableStateOf(initial.password) }
    var content by rememberSaveable { mutableStateOf(initial.content) }
    var proxyType by rememberSaveable { mutableStateOf(initial.proxyType) }
    var proxyHost by rememberSaveable { mutableStateOf(initial.proxyHost) }
    var proxyPort by rememberSaveable { mutableStateOf(initial.proxyPort) }
    var proxyUsername by rememberSaveable { mutableStateOf(initial.proxyUsername) }
    var proxyPassword by rememberSaveable { mutableStateOf(initial.proxyPassword) }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var configEditing by rememberSaveable { mutableStateOf(false) }
    var isRemarksError by rememberSaveable { mutableStateOf(false) }
    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    var showSelectDialog by rememberSaveable { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<SavedAccount?>(null) }
    var savedAccounts by remember { mutableStateOf(MmkvManager.getSavedAccounts()) }
    var showProxySelect by remember { mutableStateOf(false) }
    var editingProxy by remember { mutableStateOf<SavedProxy?>(null) }
    var showProxyEdit by remember { mutableStateOf(false) }
    var savedProxies by remember { mutableStateOf(MmkvManager.getSavedProxies()) }
    val context = LocalContext.current
    val copy: (String) -> Unit = { text ->
        if (text.isNotEmpty()) {
            Utils.setClipboard(context, text)
            context.toast(R.string.ovn_copied)
        }
    }

    // The summary line under the configuration: validation, transport and port, from the read helpers.
    val syntaxValid = remember(content) { OvnFmt.validate(content) }
    val protocolValue = remember(content) { OvnFmt.protocol(content) ?: "UDP" }
    val portValue = remember(content) { OvnFmt.port(content) ?: "—" }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = EConfigType.OPENVPN.toString(),
                onBackClick = onBack,
                actions = {
                    IconButton(onClick = {
                        val remarksBlank = remarks.isBlank()
                        isRemarksError = remarksBlank
                        if (!remarksBlank) {
                            onSave(
                                remarks, username, password, content,
                                OvnEditorState(
                                    remarks = remarks, username = username, password = password, content = content,
                                    proxyType = proxyType,
                                    proxyHost = proxyHost,
                                    proxyPort = proxyPort,
                                    proxyUsername = proxyUsername,
                                    proxyPassword = proxyPassword,
                                ),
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
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
        ) {
            SectionHeader(stringResource(R.string.server_lab_remarks))
            FormTextField(
                label = stringResource(R.string.server_lab_remarks),
                value = remarks,
                onValueChange = { remarks = it },
                isError = isRemarksError,
                trailingIcon = {
                    if (remarks.isNotEmpty()) {
                        IconButton(onClick = { remarks = "" }) {
                            Text("✕", color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            )
            SectionHeader(stringResource(R.string.ovn_sec_credentials))
            FormTextField(
                label = stringResource(R.string.server_lab_username),
                value = username,
                onValueChange = { username = it },
                trailingIcon = {
                    if (username.isNotEmpty()) {
                        IconButton(onClick = { copy(username) }) {
                            Icon(
                                painterResource(R.drawable.ic_copy),
                                contentDescription = stringResource(R.string.ovn_copy),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            )
            FormTextField(
                label = stringResource(R.string.server_lab_password),
                value = password,
                onValueChange = { password = it },
                keyboardType = KeyboardType.Password,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    if (password.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    painterResource(if (passwordVisible) R.drawable.ic_eye_off else R.drawable.ic_eye),
                                    contentDescription = stringResource(
                                        if (passwordVisible) R.string.ovn_hide_password else R.string.ovn_show_password
                                    ),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(onClick = { copy(password) }) {
                                Icon(
                                    painterResource(R.drawable.ic_copy),
                                    contentDescription = stringResource(R.string.ovn_copy),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            )
            // Save / Load of the pairs, so a config that shares another's credentials does not get them typed again.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        editingAccount = null
                        showSaveDialog = true
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(painterResource(R.drawable.ic_add_24dp), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.acc_save_account))
                }
                OutlinedButton(
                    onClick = {
                        if (savedAccounts.isEmpty()) {
                            context.toast(R.string.toast_no_saved_account)
                        } else {
                            showSelectDialog = true
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(painterResource(R.drawable.ic_arrow_downward_24dp), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.acc_load_account))
                }
            }
            SectionHeader(stringResource(R.string.ovn_proxy))
            // The proxy through which the tunnel reaches the OpenVPN server, written as a
            // http-proxy/socks-proxy directive when set; None leaves the configuration unedited.
            FormDropdownField(
                label = stringResource(R.string.ovn_proxy_type),
                value = proxyTypeLabel(proxyType),
                options = OVN_PROXY_TYPES.map { proxyTypeLabel(it) },
                onValueChange = { proxyType = OVN_PROXY_TYPES.getOrNull(OVN_PROXY_TYPE_LABELS.indexOf(it)) },
            )
            if (proxyType != null) {
                FormTextField(
                    label = stringResource(R.string.ovn_proxy_host),
                    value = proxyHost,
                    onValueChange = { proxyHost = it },
                )
                FormTextField(
                    label = stringResource(R.string.ovn_proxy_port),
                    value = proxyPort,
                    onValueChange = { proxyPort = it },
                    keyboardType = KeyboardType.Number,
                )
                FormTextField(
                    label = stringResource(R.string.ovn_proxy_username),
                    value = proxyUsername,
                    onValueChange = { proxyUsername = it },
                )
                FormTextField(
                    label = stringResource(R.string.ovn_proxy_password),
                    value = proxyPassword,
                    onValueChange = { proxyPassword = it },
                    keyboardType = KeyboardType.Password,
                )
            }
            // Load a saved proxy preset to fill the fields instead of typing them again; a profile keeps its own copy.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (savedProxies.isEmpty()) {
                            context.toast(R.string.ovn_no_saved_proxies)
                        } else {
                            showProxySelect = true
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(painterResource(R.drawable.ic_arrow_downward_24dp), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.ovn_load_proxy))
                }
            }
            SectionHeader(stringResource(R.string.server_lab_ovpn_config))
            // The Locked / Edit toggle for the configuration box, read-only until unlocked.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { configEditing = !configEditing }) {
                    Icon(
                        painterResource(if (configEditing) R.drawable.ic_lock_24dp else R.drawable.ic_edit_24dp),
                        null,
                        Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (configEditing) R.string.ovn_locked else R.string.ovn_edit))
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        context.toast(
                            if (OvnFmt.validate(content)) R.string.ovn_syntax_valid else R.string.ovn_syntax_invalid
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.ovn_validate))
                }
                OutlinedButton(
                    onClick = { copy(content) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.ovn_copy_config))
                }
            }
            // PattNG: a fixed, moderate box whose content scrolls inside, instead of the whole editor expanding to it.
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                readOnly = !configEditing,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
            if (!configEditing) {
                Text(
                    stringResource(R.string.ovn_read_only_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            // Validation / protocol / port summary under the box.
            Text(
                text = buildString {
                    append(if (syntaxValid) "✓ " else "✗ ")
                    append(context.getString(if (syntaxValid) R.string.ovn_syntax_valid else R.string.ovn_syntax_invalid))
                    append("  •  ")
                    append(context.getString(R.string.ovn_protocol))
                    append(": ")
                    append(protocolValue)
                    append("  •  ")
                    append(context.getString(R.string.ovn_port))
                    append(": ")
                    append(portValue)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (syntaxValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            NavigationBarsSpacer()
        }
    }

    if (showSaveDialog) {
        val editing = editingAccount
        SaveAccountDialog(
            initialName = editing?.name ?: "",
            username = editing?.username ?: username,
            password = editing?.password ?: password,
            existingNames = savedAccounts.map { it.name }.filter { it != editing?.name },
            onDismiss = { showSaveDialog = false },
            onSave = { name ->
                showSaveDialog = false
                val kept = savedAccounts
                    .filterNot { it.name == editing?.name && it.name == name }
                    .filterNot { it.name.equals(name, ignoreCase = true) }
                val updated = kept + SavedAccount(
                    name = name,
                    username = (editing?.username ?: username).trim(),
                    password = editing?.password ?: password,
                )
                MmkvManager.putSavedAccounts(updated)
                savedAccounts = MmkvManager.getSavedAccounts()
                context.toastSuccess(R.string.toast_success)
            },
        )
    }
    if (showSelectDialog) {
        SelectAccountDialog(
            accounts = savedAccounts,
            onDismiss = { showSelectDialog = false },
            onSelect = { account ->
                showSelectDialog = false
                if (account.username.isNotBlank()) username = account.username
                if (account.password.isNotBlank()) password = account.password
            },
            onEdit = { account ->
                showSelectDialog = false
                editingAccount = account
                showSaveDialog = true
            },
            onDelete = { account ->
                savedAccounts = savedAccounts.filterNot { it.name == account.name }
                MmkvManager.putSavedAccounts(savedAccounts)
                context.toastSuccess(R.string.toast_success)
            },
        )
    }

    if (showProxySelect) {
        SelectProxyDialog(
            proxies = savedProxies,
            onDismiss = { showProxySelect = false },
            onSelect = { proxy ->
                showProxySelect = false
                proxyType = proxy.type
                proxyHost = proxy.host
                proxyPort = proxy.port
                proxyUsername = proxy.username
                proxyPassword = proxy.password
            },
            onEdit = { proxy ->
                showProxySelect = false
                editingProxy = proxy
                showProxyEdit = true
            },
            onDelete = { proxy ->
                savedProxies = savedProxies.filterNot { it.name == proxy.name }
                MmkvManager.putSavedProxies(savedProxies)
                savedProxies = MmkvManager.getSavedProxies()
                context.toastSuccess(R.string.toast_success)
            }
        )
    }
    if (showProxyEdit) {
        ProxyFormDialog(
            initial = editingProxy,
            existingNames = savedProxies.map { it.name }.filter { it != editingProxy?.name },
            onDismiss = {
                showProxyEdit = false
                editingProxy = null
            },
            onSave = { saved ->
                val kept = savedProxies.filterNot { it.name.equals(saved.name, ignoreCase = true) }
                MmkvManager.putSavedProxies(kept + saved)
                savedProxies = MmkvManager.getSavedProxies()
                showProxyEdit = false
                editingProxy = null
            }
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)
    )
}

/** The short, clipped preview of an account name's credentials, as the dialogs show them. */
private fun maskUsername(value: String): String =
    if (value.length <= 8) value else value.take(8) + "…"

@Composable
private fun SaveAccountDialog(
    initialName: String,
    username: String,
    password: String,
    existingNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (name: String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    val context = LocalContext.current
    val duplicate = remember(name, existingNames) {
        existingNames.any { it.equals(name.trim(), ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.acc_save_account)) },
        text = {
            Column {
                FormTextField(
                    label = stringResource(R.string.server_lab_account),
                    value = name,
                    onValueChange = { name = it },
                    trailingIcon = {
                        if (name.isNotEmpty()) {
                            IconButton(onClick = { name = "" }) {
                                Text("✕", color = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                )
                Text(
                    text = buildString {
                        append(context.getString(R.string.ovn_preview))
                        append(": ")
                        append(maskUsername(username))
                        append("  •  ")
                        append(
                            context.getString(
                                if (password.isNotEmpty()) R.string.ovn_password_set else R.string.ovn_no_password
                            )
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 2.dp, end = 16.dp)
                )
                if (duplicate) {
                    Text(
                        stringResource(R.string.ovn_name_exists_replace),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onSave(name.trim()) }) {
                Text(stringResource(R.string.acc_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun SelectAccountDialog(
    accounts: List<SavedAccount>,
    onDismiss: () -> Unit,
    onSelect: (SavedAccount) -> Unit,
    onEdit: (SavedAccount) -> Unit,
    onDelete: (SavedAccount) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ovn_title_select_account)) },
        text = {
            if (accounts.isEmpty()) {
                Text(stringResource(R.string.ovn_no_saved_accounts))
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    accounts.forEach { account ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(account) }
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(account.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    maskUsername(account.username),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onEdit(account) }) {
                                Text(stringResource(R.string.ovn_edit))
                            }
                            TextButton(onClick = { onDelete(account) }) {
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

/** The order of [OVN_PROXY_TYPE_LABELS], names the profile stores ([ProfileItem.ovnProxyType]) and the tunnel reads. */
private val OVN_PROXY_TYPES = listOf<String?>(null, "http", "socks5")

/** The choice names of the proxy type dropdown, in [OVN_PROXY_TYPES] order. */
private val OVN_PROXY_TYPE_LABELS = listOf("None", "HTTP", "SOCKS5")

/** The label the proxy selection shows for a stored [type] of [OVN_PROXY_TYPES]; unknown types show "None". */
private fun proxyTypeLabel(type: String?): String =
    OVN_PROXY_TYPES.indexOf(type).takeIf { it >= 0 }?.let { OVN_PROXY_TYPE_LABELS[it] } ?: "None"
