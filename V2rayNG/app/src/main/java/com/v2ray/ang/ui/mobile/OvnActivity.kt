package com.v2ray.ang.ui.mobile

import android.annotation.SuppressLint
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
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.fmt.OvnFmt
import com.v2ray.ang.fmt.OvnImport
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.OvnCredentialPromptDialog
import com.v2ray.ang.ui.mobile.main.component.MainBottomBar
import com.v2ray.ang.ui.mobile.main.component.MainInfoStrip
import com.v2ray.ang.ui.mobile.main.component.ShareMethodDialog
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult
import com.v2ray.ang.ui.mobile.server.ServerOvnActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * PattNG: the dedicated OpenVPN section, opened from the main drawer's "OpenVPN" entry as a page sliding in from the
 * right. It lists only the OpenVPN profiles with the shared status strip and connection bar, and its own drawer menu
 * (per-app, proxy presets, saved accounts, home, settings and the app pages). The toolbar holds home, search, import
 * and the OpenVPN overflow; the config of a profile is edited, shared, exported or removed from its row.
 */
class OvnActivity : BaseComponentActivity() {

    companion object {
        /** PattNG: the main screen asks this page to scroll to the selected profile; set in the launch intent. */
        const val EXTRA_LOCATE_SELECTED = "locateSelected"
        /** PattNG: "locate selected" was picked here while the selected profile belongs to another page. */
        const val EXTRA_RETURN_LOCATE_SELECTED = "returnLocateSelected"
    }

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application)
    }

    override fun onResume() {
        super.onResume()
        // The selection can be changed by the other page; the row stripe must show what is selected now.
        mainViewModel.refreshSelectedGuid()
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

    /** PattNG: the picker of an OpenVPN configuration archive holding only `.ovpn` files, see [importOvnZip]. */
    private val ovnZipPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            result.data?.data?.let { importOvnZip(it) }
        }

    private var pendingExportGuid: String? = null
    private val exportOvnLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri != null) writeExportOvn(uri) else pendingExportGuid = null
        }

    /** PattNG: the bulk export picks one zip file once, instead of asking for a save for every single profile. */
    private val exportAllOvnLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) writeExportAllOvnZip(uri)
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

    /**
     * PattNG: launcher of the OpenVPN drawers' destinations. Like the main screen's settings launcher, the screen on
     * return takes the pending restart/refresh flags and re-reads the UI settings, so a shared setting changed in the
     * OpenVPN settings (speed display, delete confirmation, ...) applies at once.
     */
    private val managerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val restartService = SettingsChangeManager.consumeRestartService()
            val refreshGroups = SettingsChangeManager.consumeSetupGroupTab()
            mainViewModel.refreshUiSettings()
            if (refreshGroups) mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService) LauncherManager.restartService(this)
        }

    private var pendingOvnUris: List<Uri> = emptyList()
    private var pendingOvnZipUri: Uri? = null

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val uris = pendingOvnUris
            pendingOvnUris = emptyList()
            val zip = pendingOvnZipUri
            pendingOvnZipUri = null
            if (granted) {
                var stored = false
                for (uri in uris) {
                    if (readAndImportOvn(uri)) stored = true
                }
                if (uris.isNotEmpty() && !stored) toastError(R.string.toast_failure)
                if (zip != null) importOvnZip(zip)
            } else if (uris.isNotEmpty() || zip != null) {
                toastError(R.string.ovn_import_only_ovpn_files)
            }
        }

    @Composable
    override fun ScreenContent() {
        BackHandler(onBack = close)
        val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
        val status by mainViewModel.status.collectAsStateWithLifecycle()
        val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
        val authRequest by mainViewModel.ovnAuthRequest.collectAsStateWithLifecycle()
        val ovnServers by mainViewModel.ovnServers.collectAsStateWithLifecycle()
        val isDarkTheme = LocalDarkTheme.current
        val scope = rememberCoroutineScope()
        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val listState = rememberLazyListState()
        // PattNG: set on open from the main screen's "find selected" or from this page's own locate action.
        var pendingLocate by rememberSaveable {
            mutableStateOf(intent.getBooleanExtra(EXTRA_LOCATE_SELECTED, false))
        }

        LaunchedEffect(Unit) {
            mainViewModel.onAction(MainAction.Initialize)
            mainViewModel.onAction(MainAction.RefreshServiceState)
        }

        // PattNG: read the value, not the State object, so a saved account shows at once without restarting the app.
        val settingsRevision = MmkvManager.rememberSettingsRevision().value
        val savedAccounts = remember(settingsRevision) { MmkvManager.getSavedAccounts() }

        var showSearch by rememberSaveable { mutableStateOf(false) }
        var searchQuery by rememberSaveable { mutableStateOf("") }

        val rows = remember(ovnServers, searchQuery) {
            val keyword = searchQuery.trim()
            ovnServers
                .filter { keyword.isEmpty() || it.profile.remarks.contains(keyword, ignoreCase = true) }
                .map { server ->
                    com.v2ray.ang.ui.mobile.main.component.buildServerRowUiModel(
                        server = server,
                        subscriptionRemarks = "",
                    )
                }
        }

        LaunchedEffect(rows, uiState.selectedGuid, pendingLocate) {
            if (!pendingLocate) return@LaunchedEffect
            val index = rows.indexOfFirst { it.guid == uiState.selectedGuid }
            if (index >= 0) {
                listState.animateScrollToItem(index)
                pendingLocate = false
            }
        }

        var shareTarget by remember { mutableStateOf<Triple<String, ProfileItem, Boolean>?>(null) }
        var deleteTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
        var confirmDeleteAll by remember { mutableStateOf(false) }

        val onOvnAction: (MainAction) -> Unit = { onAction(it) }
        val rowActions = com.v2ray.ang.ui.mobile.main.component.ServerRowActions(
            select = { guid -> selectServer(guid) },
            edit = { guid, profile -> editServer(guid, profile) },
            // PattNG: the share icon offers only the .ovpn export; the full menu (with edit and delete) is the "more".
            share = { guid, profile -> shareTarget = Triple(guid, profile, false) },
            more = { guid, profile -> shareTarget = Triple(guid, profile, true) },
            remove = { guid, name ->
                if (uiState.confirmRemove) deleteTarget = guid to name else deleteServer(guid)
            },
        )

        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                OvnDrawerContent(
                    drawerState = drawerState,
                    onNavigate = { dest ->
                        scope.launch { drawerState.close() }
                        handleDrawerDestination(dest)
                    }
                )
            }
        ) {
            Scaffold(
                topBar = {
                    Column {
                        OvnTopBar(
                            isLoading = isLoading,
                            showSearch = showSearch,
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                            onSearchClose = {
                                searchQuery = ""
                                showSearch = false
                            },
                            onSearchToggle = { showSearch = it },
                            onMenuClick = { scope.launch { drawerState.open() } },
                            onHomeClick = close,
                            onImportOvn = ::importOvn,
                            onImportOvnZip = { importOvnZip() },
                            onMoreMenuAction = { action ->
                                if (action == OvnMoreAction.Locate) {
                                    val selected = uiState.selectedGuid
                                    val selectedIsOvn = selected != null &&
                                        MmkvManager.decodeServerConfig(selected)?.configType == EConfigType.OPENVPN
                                    if (selectedIsOvn) {
                                        // Clear a search that may hide the row, then scroll once the rows are back.
                                        searchQuery = ""
                                        pendingLocate = true
                                    } else {
                                        returnSelectedLocateToMain()
                                    }
                                } else {
                                    handleOvnMore(action) { confirmDeleteAll = true }
                                }
                            },
                        )
                        MainInfoStrip(status = status, onAction = onOvnAction, sortByTestResults = true)
                    }
                },
                floatingActionButton = {},
            ) { innerPadding ->
                val layoutDirection = LocalLayoutDirection.current
                Box(Modifier.fillMaxSize()) {
                    if (rows.isEmpty()) {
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
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    start = innerPadding.calculateStartPadding(layoutDirection),
                                    top = innerPadding.calculateTopPadding(),
                                    end = innerPadding.calculateEndPadding(layoutDirection)
                                ),
                            contentPadding = PaddingValues(bottom = 96.dp)
                        ) {
                            items(rows, key = { it.guid }) { row ->
                                com.v2ray.ang.ui.mobile.main.component.ServerItemRow(
                                    row = row,
                                    isSelected = row.guid == uiState.selectedGuid,
                                    actions = rowActions,
                                )
                                com.v2ray.ang.ui.mobile.compose.ItemDivider()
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
        }

        val shareRow = shareTarget
        if (shareRow != null) {
            ShareMethodDialog(
                guid = shareRow.first,
                profile = shareRow.second,
                more = shareRow.third,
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

    private fun openActivity(target: Class<out Activity>) {
        managerLauncher.launch(Intent(this, target))
    }

    private fun handleDrawerDestination(dest: OvnDest) {
        when (dest) {
            OvnDest.PerApp -> openActivity(PerAppProxyActivity::class.java)
            OvnDest.Proxies -> openActivity(OvnProxiesActivity::class.java)
            OvnDest.Accounts -> openActivity(OvnAccountsActivity::class.java)
            OvnDest.PattNG -> close()
            OvnDest.Settings -> openActivity(OvnSettingsActivity::class.java)
            OvnDest.Telegram -> Utils.openUri(this, AppConfig.TG_CHANNEL_URL)
            OvnDest.Logcat -> openActivity(LogcatActivity::class.java)
            OvnDest.CheckUpdate -> openActivity(CheckUpdateActivity::class.java)
            OvnDest.Backup -> openActivity(BackupActivity::class.java)
            OvnDest.About -> openActivity(AboutActivity::class.java)
        }
    }

    private fun onAction(action: MainAction) {
        when (action) {
            MainAction.ToggleService -> onToggleService()
            MainAction.TestCurrentServer -> handleTestClick()
            MainAction.ImportOvn -> importOvn()
            is MainAction.ExportOvnFile -> exportOvn(action.guid)
            is MainAction.EditServer -> editServer(action.guid, action.profile)
            MainAction.RestartService -> LauncherManager.restartServiceOrStart(this, ::requestOvnStart)
            // PattNG: the OpenVPN page tests only its own profiles, so the strip's two test icons never touch the
            // main list's Xray profiles; the results land in the OpenVPN list as they arrive.
            MainAction.TestRealAllServers -> mainViewModel.testAllOvnRealPing()
            MainAction.TestAllServers -> mainViewModel.testAllOvnRealPing(onlyTcp = true)
            MainAction.SortByTestResults -> mainViewModel.sortOvnByTestResults()
            else -> mainViewModel.onAction(action)
        }
    }

    private fun handleOvnMore(action: OvnMoreAction, requestDeleteAll: () -> Unit) {
        when (action) {
            OvnMoreAction.Restart -> LauncherManager.restartServiceOrStart(this, ::requestOvnStart)
            OvnMoreAction.DeleteAll -> requestDeleteAll()
            OvnMoreAction.DeleteDuplicate -> deleteDuplicateOvn()
            OvnMoreAction.DeleteInvalid -> deleteInvalidOvn()
            OvnMoreAction.ExportAll -> exportAllOvn()
            OvnMoreAction.Locate -> Unit
            OvnMoreAction.Sort -> mainViewModel.sortOvnByTestResults()
            OvnMoreAction.TestTcp -> mainViewModel.testAllOvnRealPing(onlyTcp = true)
            OvnMoreAction.TestReal -> mainViewModel.testAllOvnRealPing()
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
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/x-openvpn-profile", "application/octet-stream", "text/plain")
            )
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

    /** PattNG: a zip archive of OpenVPN configurations; only valid `.ovpn` entries are imported, else nothing. */
    private fun importOvnZip() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            // Broad on purpose: some pickers ignore EXTRA_MIME_TYPES and grey out zip files whose reported MIME differs;
            // the picked file is validated as a zip of .ovpn configurations before anything is stored.
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            ovnZipPicker.launch(Intent.createChooser(intent, getString(R.string.title_file_chooser)))
        } catch (e: ActivityNotFoundException) {
            LogUtil.e(AppConfig.TAG, "File chooser activity not found", e)
            toast(R.string.toast_require_file_manager)
        }
    }

    /** Reads a picked archive off the main thread, then stores its configurations, or tells why nothing was stored. */
    private fun importOvnZip(uri: Uri) {
        lifecycleScope.launch {
            val configs = withContext(Dispatchers.IO) {
                openUriStream(uri)?.use { OvnImport.readZip(it) }
            }
            if (configs.isNullOrEmpty()) {
                if (uri.scheme == "file" && Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2 &&
                    checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    pendingOvnZipUri = uri
                    storagePermissionLauncher.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                } else {
                    toastError(R.string.ovn_import_only_ovpn_files)
                }
                return@launch
            }
            mainViewModel.onAction(
                MainAction.ImportOvnConfigs(configs.map { MainAction.ImportOvnConfig(it.content, it.name) })
            )
        }
    }

    /**
     * PattNG: the selected profile is not on this page; hand the locate request back to the main screen, which opens
     * the page that holds it (or scrolls its own list) and highlights the selected row there.
     */
    private fun returnSelectedLocateToMain() {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_RETURN_LOCATE_SELECTED, true))
        close()
    }

    /** Stores every OpenVPN [uris] the user picked; a `file://` path on Android 7-12 needs the storage permission. */
    private fun importOvnUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        var stored = false
        val retryUris = ArrayList<Uri>()
        var rejected = false
        for (uri in uris) {
            if (!OvnImport.isOvnName(ovnFileName(uri))) {
                rejected = true
                continue
            }
            if (readAndImportOvn(uri)) {
                stored = true
            } else if (uri.scheme == "file" && Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                retryUris += uri
            } else {
                rejected = true
            }
        }
        if (retryUris.isNotEmpty()) {
            pendingOvnUris = retryUris
            storagePermissionLauncher.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        } else if (!stored) {
            toastError(if (rejected) R.string.ovn_import_only_ovpn_files else R.string.toast_failure)
        }
    }

    private fun readAndImportOvn(uri: Uri): Boolean {
        val file = ovnFileName(uri) ?: return false
        if (!OvnImport.isOvnName(file)) return false
        val content = readUriText(uri)
        if (content.isNullOrBlank()) return false
        if (OvnImport.acceptOvn(file, content) == null) return false
        mainViewModel.onAction(MainAction.ImportOvnConfig(content, file.dropLast(5)))
        mainViewModel.onAction(MainAction.RefreshGroups)
        return true
    }

    /**
     * The name of the imported `.ovpn` file, its extension stripped: what the picker names the file, which the profile
     * takes as its name when the configuration names none, see [com.v2ray.ang.fmt.OvnFmt.remarks].
     */
    private fun ovnFileName(uri: Uri): String? {
        val name = if (uri.scheme == "file") {
            uri.path?.let { java.io.File(it).name }
        } else {
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
        } ?: uri.lastPathSegment
        return name?.takeIf { it.isNotBlank() }
    }

    private fun readUriText(uri: Uri): String? =
        runCatching { contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }
            .getOrNull()
            ?: if (uri.scheme == "file") {
                runCatching { java.io.File(uri.path!!).readText() }.getOrNull()
            } else {
                null
            }

    private fun openUriStream(uri: Uri): java.io.InputStream? =
        runCatching { contentResolver.openInputStream(uri) }.getOrNull()
            ?: if (uri.scheme == "file") {
                runCatching { java.io.FileInputStream(uri.path!!) }.getOrNull()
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
        val suggested = ovnFileName(profile.remarks) + ".ovpn"
        pendingExportGuid = guid
        exportOvnLauncher.launch(suggested)
    }

    /** PattNG: exports every OpenVPN profile as its `.ovpn` entry inside one zip file, with a single document picker. */
    private fun exportAllOvn() {
        if (ovnGuiProfilePairs().isEmpty()) {
            toastError(R.string.toast_failure)
            return
        }
        exportAllOvnLauncher.launch("PattNG-OpenVPN.zip")
    }

    /** A file name safe for every document provider: letters, digits, dot, dash and underscore only. */
    private fun ovnFileName(remarks: String): String =
        remarks.ifBlank { "OpenVPN" }.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64).ifBlank { "OpenVPN" }

    /** Writes the zip holding one credential-free `.ovpn` per OpenVPN profile, names made unique. */
    private fun writeExportAllOvnZip(uri: Uri) {
        val pairs = ovnGuiProfilePairs()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val out = contentResolver.openOutputStream(uri) ?: return@withContext false
                    ZipOutputStream(out).use { zip ->
                        val used = mutableSetOf<String>()
                        for ((guid, profile) in pairs) {
                            val raw = MmkvManager.decodeServerRaw(guid) ?: continue
                            val base = ovnFileName(profile.remarks)
                            var name = "$base.ovpn"
                            var n = 2
                            while (!used.add(name.lowercase())) {
                                name = "${base}_$n.ovpn"
                                n++
                            }
                            zip.putNextEntry(ZipEntry(name))
                            zip.write(OvnFmt.withoutCredentials(raw).toByteArray(Charsets.UTF_8))
                            zip.closeEntry()
                        }
                    }
                    true
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to export .ovpn zip", e)
                    false
                }
            }
            if (ok) toastSuccess(R.string.toast_success) else toastError(R.string.toast_failure)
        }
    }

    /** Writes the raw `.ovpn` of the profile named by [uri]'s picked file; failure is told, never silent. */
    private fun writeExportOvn(uri: Uri) {
        val guid = pendingExportGuid
        pendingExportGuid = null
        val raw = MmkvManager.decodeServerRaw(guid ?: return)?.let { OvnFmt.withoutCredentials(it) }
        if (raw == null) {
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

/** The destinations of the OpenVPN page's own drawer menu. */
private enum class OvnDest(@DrawableRes val iconRes: Int, @StringRes val labelRes: Int) {
    PerApp(R.drawable.ic_per_apps_24dp, R.string.per_app_proxy_settings),
    Proxies(R.drawable.ic_proxy_24dp, R.string.ovn_manage_proxies),
    Accounts(R.drawable.ic_account_24dp, R.string.ovn_manage_accounts),
    PattNG(R.drawable.ic_home_24dp, R.string.app_name),
    Settings(R.drawable.ic_settings_24dp, R.string.title_settings),
    Telegram(R.drawable.ic_telegram_24dp, R.string.title_tg_channel),
    Logcat(R.drawable.ic_logcat_24dp, R.string.title_logcat),
    CheckUpdate(R.drawable.ic_check_update_24dp, R.string.update_check_for_update),
    Backup(R.drawable.ic_restore_24dp, R.string.title_configuration_backup_restore),
    About(R.drawable.ic_about_24dp, R.string.title_about),
}

/** The OpenVPN overflow, exactly the actions of the settled design. */
private enum class OvnMoreAction(@StringRes val labelRes: Int) {
    Restart(R.string.title_service_restart),
    DeleteAll(R.string.title_del_all_config),
    DeleteDuplicate(R.string.title_del_duplicate_config),
    DeleteInvalid(R.string.title_del_invalid_config),
    ExportAll(R.string.ovn_export_all),
    Locate(R.string.title_locate_selected_config),
    Sort(R.string.title_sort_by_test_results),
    TestTcp(R.string.title_ping_all_server),
    TestReal(R.string.title_real_ping_all_server),
}

@Composable
private fun OvnDrawerContent(drawerState: DrawerState, onNavigate: (OvnDest) -> Unit) {
    ModalDrawerSheet(
        drawerState = drawerState,
        modifier = Modifier.fillMaxWidth(0.82f),
        drawerContainerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        painterResource(R.drawable.ic_openvpn_24dp),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = stringResource(R.string.title_open_vpn),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            OvnDest.entries.forEach { dest ->
                NavigationDrawerItem(
                    label = { Text(stringResource(dest.labelRes)) },
                    selected = false,
                    onClick = { onNavigate(dest) },
                    icon = {
                        Icon(painterResource(dest.iconRes), contentDescription = null)
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
            }
        }
    }
}

@Composable
private fun OvnTopBar(
    isLoading: Boolean,
    showSearch: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchClose: () -> Unit,
    onSearchToggle: (Boolean) -> Unit,
    onMenuClick: () -> Unit,
    onHomeClick: () -> Unit,
    onImportOvn: () -> Unit,
    onImportOvnZip: () -> Unit,
    onMoreMenuAction: (OvnMoreAction) -> Unit,
) {
    var showMore by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    AppTopBar(
        title = stringResource(R.string.title_open_vpn),
        onBackClick = onHomeClick,
        isLoading = isLoading,
        isSearchActive = showSearch,
        searchQuery = searchQuery,
        onSearchQueryChange = onSearchQueryChange,
        onSearchClose = onSearchClose,
        searchPlaceholder = stringResource(R.string.menu_item_search),
        navigationIcon = {
            if (showSearch) {
                IconButton(onClick = onSearchClose) {
                    Icon(painterResource(R.drawable.ic_arrow_back_24dp), contentDescription = stringResource(R.string.acc_back))
                }
            } else {
                IconButton(onClick = onMenuClick) {
                    Icon(painterResource(R.drawable.ic_menu_24dp), contentDescription = stringResource(R.string.acc_open_menu))
                }
            }
        },
        actions = {
            if (!showSearch) {
                // PattNG: the same order as the main screen's toolbar: the home icon first, then search, add, more.
                IconButton(onClick = onHomeClick) {
                    Icon(painterResource(R.drawable.ic_home_24dp), contentDescription = stringResource(R.string.ovn_home))
                }
                IconButton(onClick = { onSearchToggle(true) }) {
                    Icon(painterResource(R.drawable.ic_search_24dp), contentDescription = stringResource(R.string.acc_search))
                }
                // PattNG: the "+" opens a small list whose only item imports an .ovpn file, instead of picking at once.
                Box(Modifier.wrapContentSize(Alignment.TopEnd)) {
                    IconButton(onClick = { showImport = true }) {
                        Icon(painterResource(R.drawable.ic_add_24dp), contentDescription = stringResource(R.string.acc_add))
                    }
                    DropdownMenu(expanded = showImport, onDismissRequest = { showImport = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_item_import_config_ovpn)) },
                            onClick = {
                                showImport = false
                                onImportOvn()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_item_import_config_ovpn_zip)) },
                            onClick = {
                                showImport = false
                                onImportOvnZip()
                            }
                        )
                    }
                }
                Box(Modifier.wrapContentSize(Alignment.TopEnd)) {
                    IconButton(onClick = { showMore = true }) {
                        Icon(
                            painterResource(R.drawable.ic_more_vert_24dp),
                            contentDescription = stringResource(R.string.acc_more)
                        )
                    }
                    DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                        OvnMoreAction.entries.forEach { action ->
                            DropdownMenuItem(
                                text = { Text(stringResource(action.labelRes)) },
                                onClick = {
                                    showMore = false
                                    onMoreMenuAction(action)
                                }
                            )
                        }
                    }
                }
            }
        }
    )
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
