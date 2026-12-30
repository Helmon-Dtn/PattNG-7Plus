package com.v2ray.ang.ui.mobile

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.OvnCredentialPromptDialog
import com.v2ray.ang.ui.mobile.main.component.MainBottomBar
import com.v2ray.ang.ui.mobile.main.component.MainInfoStrip
import com.v2ray.ang.ui.mobile.main.component.MainMoreMenuAction
import com.v2ray.ang.ui.mobile.main.component.MoreMenuContent
import com.v2ray.ang.ui.mobile.main.component.ShareMethodDialog
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult
import com.v2ray.ang.ui.mobile.server.ServerOvnActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.vm.MainViewModel

/**
 * PattNG: the dedicated OpenVPN section, opened from the main drawer's "OpenVPN" entry as a page sliding in from the
 * right. It lists only the OpenVPN profiles, each with its check and the shared status actions, and reuses the same
 * connection bar, status strip and config management as the main screen, all kept inside the OpenVPN scope.
 */
class OvnActivity : BaseComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application)
    }

    private val close: () -> Unit = {
        finish()
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) startOvn()
        }

    /** The picker of the OpenVPN imports, its clip of several files or its single [Uri], [importOvnUris] takes. */
    private val multiOvnPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val uris = buildList {
                data.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) add(clip.getItemAt(i).uri)
                }
                data.data?.let { add(it) }
            }
            importOvnUris(uris)
        }

    private var pendingExportGuid: String? = null
    private val exportOvnLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri != null) writeExportOvn(uri)
        }

    private val profileEditorLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val action = data.getStringExtra(ProfileEditorResult.EXTRA_ACTION)
                ?: return@registerForActivityResult
            if (action != ProfileEditorResult.ACTION_SAVED &&
                action != ProfileEditorResult.ACTION_DELETED
            ) return@registerForActivityResult
            val restartService = data.getBooleanExtra(
                ProfileEditorResult.EXTRA_RESTART_SERVICE, false
            )
            val selectedSaved = action == ProfileEditorResult.ACTION_SAVED &&
                data.getStringExtra(ProfileEditorResult.EXTRA_GUID) == mainViewModel.uiState.value.selectedGuid
            mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService || selectedSaved) LauncherManager.restartService(this)
        }

    /** Launcher of the OpenVPN managers; nothing to consume on return, the list re-reads by its own revision. */
    private val managerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    private var pendingOvnUris: List<Uri> = emptyList()

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val uris = pendingOvnUris
            pendingOvnUris = emptyList()
            if (uris.isEmpty()) return@registerForActivityResult
            if (granted) {
                var stored = false
                for (uri in uris) {
                    if (readAndImportOvn(uri)) stored = true
                }
                if (!stored) toastError(R.string.toast_failure)
            } else {
                toastError(R.string.toast_failure)
            }
        }

    @Composable
    override fun ScreenContent() {
        BackHandler(onBack = close)
        val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
        val status by mainViewModel.status.collectAsStateWithLifecycle()
        val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
        val authRequest by mainViewModel.ovnAuthRequest.collectAsStateWithLifecycle()
        val isDarkTheme = LocalDarkTheme.current

        LaunchedEffect(Unit) {
            mainViewModel.onAction(MainAction.Initialize)
            mainViewModel.onAction(MainAction.RefreshServiceState)
        }

        val settingsRevision = MmkvManager.rememberSettingsRevision()
        val savedAccounts = remember(settingsRevision) { MmkvManager.getSavedAccounts() }

        // PattNG: re-read the OpenVPN profiles whenever the groups or the selection change, so an import, an edit or a
        // deletion done through this screen (or another) shows here without restarting it.
        val profiles = remember(uiState.groups, uiState.selectedGuid) { buildOvnProfiles() }

        var shareTarget by remember { mutableStateOf<Pair<String, ProfileItem>?>(null) }
        var deleteTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
        var confirmDeleteAll by remember { mutableStateOf(false) }

        val onOvnAction: (MainAction) -> Unit = { onAction(it) }

        Scaffold(
            topBar = {
                Column {
                    OvnTopBar(
                        isLoading = isLoading,
                        onBackClick = close,
                        onImportOvn = ::importOvn,
                        onManageProxies = { openManager(OvnProxiesActivity::class.java) },
                        onManageAccounts = { openManager(OvnAccountsActivity::class.java) },
                        onMoreMenuAction = { action ->
                            handleOvnMenuAction(action) { confirmDeleteAll = true }
                        },
                    )
                    MainInfoStrip(status = status, onAction = onOvnAction)
                }
            },
            floatingActionButton = {},
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            Box(Modifier.fillMaxSize()) {
                if (profiles.isEmpty()) {
                    EmptyOvnState(
                        onImport = ::importOvn,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = innerPadding.calculateStartPadding(layoutDirection),
                                top = innerPadding.calculateTopPadding(),
                                end = innerPadding.calculateEndPadding(layoutDirection),
                                bottom = 96.dp
                            )
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = innerPadding.calculateStartPadding(layoutDirection),
                                top = innerPadding.calculateTopPadding(),
                                end = innerPadding.calculateEndPadding(layoutDirection)
                            ),
                        contentPadding = PaddingValues(bottom = 96.dp)
                    ) {
                        items(profiles, key = { it.guid }) { row ->
                            OvnServerRow(
                                row = row,
                                onClick = { selectServer(row.guid) },
                                onMore = { shareTarget = row.guid to row.profile },
                            )
                        }
                    }
                }
                MainBottomBar(
                    isRunning = uiState.isRunning,
                    status = status,
                    isDarkTheme = isDarkTheme,
                    onAction = onOvnAction,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }

        val shareRow = shareTarget
        if (shareRow != null) {
            ShareMethodDialog(
                guid = shareRow.first,
                profile = shareRow.second,
                more = true,
                onDismiss = { shareTarget = null },
                onAction = onOvnAction,
                onRemove = { guid, name ->
                    shareTarget = null
                    if (uiState.confirmRemove) deleteTarget = guid to name else deleteServer(guid)
                },
            )
        }

        val target = deleteTarget
        if (target != null) {
            DeleteConfirmDialog(
                message = stringResource(R.string.confirm_delete_profile),
                itemName = target.second,
                onConfirm = {
                    val guid = target.first
                    deleteTarget = null
                    deleteServer(guid)
                },
                onDismiss = { deleteTarget = null }
            )
        }

        if (confirmDeleteAll) {
            DeleteConfirmDialog(
                message = stringResource(R.string.confirm_delete_visible_profiles),
                onConfirm = {
                    confirmDeleteAll = false
                    removeAllOvn()
                },
                onDismiss = { confirmDeleteAll = false }
            )
        }

        OvnCredentialPromptDialog(
            shown = authRequest != null,
            retry = authRequest?.retry == true,
            savedAccounts = savedAccounts,
            onDismiss = { mainViewModel.cancelOvnAuth() },
            onConfirm = { username, password, rememberPw ->
                mainViewModel.respondOvnAuth(username, password, rememberPw)
            },
        )
    }

    // ---------- actions ----------

    private fun openManager(target: Class<out Activity>) {
        managerLauncher.launch(Intent(this, target))
    }

    private fun onAction(action: MainAction) {
        when (action) {
            MainAction.ToggleService -> onToggleService()
            MainAction.TestCurrentServer -> handleTestClick()
            MainAction.ImportOvn -> importOvn()
            is MainAction.ExportOvnFile -> exportOvn(action.guid)
            is MainAction.EditServer -> editServer(action.guid, action.profile)
            MainAction.RestartService -> LauncherManager.restartServiceOrStart(this, ::requestOvnStart)
            MainAction.LocateSelectedServer -> mainViewModel.triggerLocateSelectedServer()
            else -> mainViewModel.onAction(action)
        }
    }

    private fun handleOvnMenuAction(
        action: MainMoreMenuAction,
        requestDeleteAll: () -> Unit,
    ) {
        when (action) {
            MainMoreMenuAction.RestartService ->
                LauncherManager.restartServiceOrStart(this, ::requestOvnStart)
            MainMoreMenuAction.DeleteAll -> requestDeleteAll()
            MainMoreMenuAction.DeleteDuplicate -> deleteDuplicateOvn()
            MainMoreMenuAction.DeleteInvalid -> deleteInvalidOvn()
            MainMoreMenuAction.LocateSelected -> mainViewModel.triggerLocateSelectedServer()
            MainMoreMenuAction.SortByTestResults -> mainViewModel.onAction(MainAction.SortByTestResults)
            MainMoreMenuAction.TestAll -> mainViewModel.onAction(MainAction.TestAllServers)
            MainMoreMenuAction.TestAllRealPing -> mainViewModel.onAction(MainAction.TestRealAllServers)
            else -> Unit
        }
    }

    private fun onToggleService() {
        if (mainViewModel.uiState.value.isRunning) {
            LauncherManager.stopService(this)
            // A service whose process died takes no stop and answers nothing; asking for its state right
            // after lets that silence show the screen as stopped instead of leaving it connected.
            mainViewModel.onAction(MainAction.RefreshServiceState)
        } else {
            requestOvnStart()
        }
    }

    /** An OpenVPN profile is a tunnel of its own and always needs the VPN permission, even in proxy mode. */
    private fun requestOvnStart() {
        val intent = VpnService.prepare(this)
        if (intent == null) startOvn() else requestVpnPermission.launch(intent)
    }

    private fun startOvn() {
        if (mainViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        LauncherManager.startService(this)
    }

    private fun handleTestClick() {
        if (mainViewModel.uiState.value.isRunning) {
            mainViewModel.testCurrentServerRealPing()
        }
    }

    private fun deleteServer(guid: String) {
        MmkvManager.removeServer(guid)
        mainViewModel.onAction(MainAction.RefreshGroups)
    }

    private fun selectServer(guid: String) {
        if (guid != mainViewModel.uiState.value.selectedGuid) {
            mainViewModel.updateSelectedGuid(guid)
            LauncherManager.restartService(this)
        }
    }

    private fun removeAllOvn() {
        val guids = ovnGuids()
        guids.forEach { MmkvManager.removeServer(it) }
        if (guids.isNotEmpty()) {
            mainViewModel.onAction(MainAction.RefreshGroups)
            toastSuccess(R.string.toast_success)
        }
    }

    private fun deleteDuplicateOvn() {
        val seen = mutableSetOf<ProfileItem>()
        val toRemove = mutableListOf<String>()
        for (guid in ovnGuids()) {
            val profile = MmkvManager.decodeServerConfig(guid) ?: continue
            if (!seen.add(profile.duplicateIdentity())) toRemove += guid
        }
        toRemove.forEach { MmkvManager.removeServer(it) }
        if (toRemove.isNotEmpty()) {
            mainViewModel.onAction(MainAction.RefreshGroups)
            toastSuccess(R.string.toast_success)
        } else {
            toast(R.string.toast_failure)
        }
    }

    private fun deleteInvalidOvn() {
        val toRemove = ovnGuiProfilePairs().filter { (guid, _) ->
            (MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L) < 0
        }.map { it.first }
        toRemove.forEach { MmkvManager.removeServer(it) }
        if (toRemove.isNotEmpty()) {
            mainViewModel.onAction(MainAction.RefreshGroups)
            toastSuccess(R.string.toast_success)
        } else {
            toast(R.string.toast_failure)
        }
    }

    private fun ovnGuids(): List<String> = ovnGuiProfilePairs().map { it.first }

    private fun ovnGuiProfilePairs(): List<Pair<String, ProfileItem>> =
        MmkvManager.decodeAllServerList().mapNotNull { guid ->
            MmkvManager.decodeServerConfig(guid)
                ?.takeIf { it.configType == EConfigType.OPENVPN }
                ?.let { guid to it }
        }

    private fun importOvn() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        try {
            multiOvnPicker.launch(Intent.createChooser(intent, getString(R.string.title_file_chooser)))
        } catch (e: ActivityNotFoundException) {
            LogUtil.e(AppConfig.TAG, "File chooser activity not found", e)
            toast(R.string.toast_require_file_manager)
        }
    }

    /** Stores every OpenVPN [uris] the user picked; a `file://` path on Android 7-12 needs the storage permission. */
    private fun importOvnUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        var stored = false
        val fileUris = ArrayList<Uri>()
        for (uri in uris) {
            if (readAndImportOvn(uri)) {
                stored = true
            } else if (uri.scheme == "file" && Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                fileUris += uri
            }
        }
        if (fileUris.isNotEmpty()) {
            pendingOvnUris = fileUris
            storagePermissionLauncher.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        } else if (!stored) {
            toastError(R.string.toast_failure)
        }
    }

    private fun readAndImportOvn(uri: Uri): Boolean {
        val content = readUriText(uri)
        if (content.isNullOrBlank()) return false
        mainViewModel.onAction(MainAction.ImportOvnConfig(content, ovnDisplayName(uri).orEmpty()))
        mainViewModel.onAction(MainAction.RefreshGroups)
        return true
    }

    /**
     * The name of the imported `.ovpn` file, its extension stripped: what the picker names the file, which the profile
     * takes as its name when the configuration names none, see [com.v2ray.ang.fmt.OvnFmt.remarks].
     */
    private fun ovnDisplayName(uri: Uri): String? {
        val name = if (uri.scheme == "file") {
            uri.path?.let { java.io.File(it).name }
        } else {
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
        } ?: uri.lastPathSegment
        return name
            ?.takeIf { it.isNotBlank() }
            ?.let { if (it.endsWith(".ovpn", ignoreCase = true)) it.dropLast(5) else it }
    }

    private fun readUriText(uri: Uri): String? =
        runCatching { contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }
            .getOrNull()
            ?: if (uri.scheme == "file") {
                runCatching { java.io.File(uri.path!!).readText() }.getOrNull()
            } else {
                null
            }

    private fun editServer(guid: String, profile: ProfileItem) {
        val intent = Intent(this, ServerOvnActivity::class.java).apply {
            putExtra("guid", guid)
            putExtra("isRunning", mainViewModel.uiState.value.isRunning)
            putExtra("createConfigType", EConfigType.OPENVPN.value)
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    /** Asks the system where the exported `.ovpn` file of the profile [guid] goes; raw content is kept whole. */
    private fun exportOvn(guid: String) {
        val profile = MmkvManager.decodeServerConfig(guid) ?: return
        if (profile.configType != EConfigType.OPENVPN) return
        val suggested = profile.remarks.ifBlank { "OpenVPN" }.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".ovpn"
        pendingExportGuid = guid
        exportOvnLauncher.launch(suggested)
    }

    /** Writes the raw `.ovpn` of the profile named by [uri]'s picked file; failure is told, never silent. */
    private fun writeExportOvn(uri: Uri) {
        val guid = pendingExportGuid ?: return
        pendingExportGuid = null
        val raw = MmkvManager.decodeServerRaw(guid) ?: run {
            toastError(R.string.toast_failure)
            return
        }
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(raw.toByteArray(Charsets.UTF_8)) }
                ?: run { toastError(R.string.toast_failure); return }
            toastSuccess(R.string.toast_success)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to export .ovpn", e)
            toastError(R.string.toast_failure)
        }
    }
}

/** One row of the OpenVPN list: its name, its last real delay and its selection, with the shared config menu. */
private data class OvnProfileRow(
    val guid: String,
    val profile: ProfileItem,
    val name: String,
    val testDelayMillis: Long,
    val selected: Boolean,
)

private fun buildOvnProfiles(): List<OvnProfileRow> {
    val selected = MmkvManager.getSelectServer()
    return MmkvManager.decodeAllServerList().mapNotNull { guid ->
        val profile = MmkvManager.decodeServerConfig(guid)
        if (profile?.configType == EConfigType.OPENVPN) {
            OvnProfileRow(
                guid = guid,
                profile = profile,
                name = profile.remarks.ifBlank { "OpenVPN" },
                testDelayMillis = MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L,
                selected = guid == selected,
            )
        } else {
            null
        }
    }
}

@Composable
private fun OvnTopBar(
    isLoading: Boolean,
    onBackClick: () -> Unit,
    onImportOvn: () -> Unit,
    onManageProxies: () -> Unit,
    onManageAccounts: () -> Unit,
    onMoreMenuAction: (MainMoreMenuAction) -> Unit,
) {
    var showMore by remember { mutableStateOf(false) }
    AppTopBar(
        title = stringResource(R.string.title_open_vpn),
        onBackClick = onBackClick,
        isLoading = isLoading,
        actions = {
            // PattNG: the "+" imports an .ovpn file, the three dots hold the OpenVPN management and config actions.
            IconButton(onClick = onImportOvn) {
                Icon(painterResource(R.drawable.ic_add_24dp), contentDescription = stringResource(R.string.acc_add))
            }
            Box(Modifier.wrapContentSize(Alignment.TopEnd)) {
                IconButton(onClick = { showMore = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more_vert_24dp),
                        contentDescription = stringResource(R.string.acc_more)
                    )
                }
                DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.ovn_manage_proxies)) },
                        onClick = {
                            showMore = false
                            onManageProxies()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.ovn_manage_accounts)) },
                        onClick = {
                            showMore = false
                            onManageAccounts()
                        }
                    )
                    HorizontalDivider()
                    MoreMenuContent { action ->
                        showMore = false
                        onMoreMenuAction(action)
                    }
                }
            }
        }
    )
}

@Composable
private fun OvnServerRow(
    row: OvnProfileRow,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    val container = if (row.selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    Surface(
        color = container,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painterResource(R.drawable.ic_openvpn_24dp),
                contentDescription = null,
                tint = if (row.selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(28.dp)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
            ) {
                Text(
                    text = row.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (row.testDelayMillis >= 0) {
                        stringResource(R.string.server_test_delay_value, row.testDelayMillis)
                    } else {
                        stringResource(R.string.connection_test_empty_message)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onMore) {
                Icon(
                    painterResource(R.drawable.ic_more_vert_24dp),
                    contentDescription = stringResource(R.string.acc_more)
                )
            }
        }
    }
}

@Composable
private fun EmptyOvnState(onImport: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painterResource(R.drawable.ic_openvpn_24dp),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.ovn_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
        Spacer(Modifier.height(18.dp))
        Button(onClick = onImport) {
            Text(stringResource(R.string.menu_item_import_config_ovpn))
        }
    }
}
