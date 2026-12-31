package com.v2ray.ang.ui.mobile.main

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SavedAccount
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.fmt.OvnFmt
import com.v2ray.ang.fmt.OvnImport
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.QRCodeScanContract
import com.v2ray.ang.ui.mobile.AboutActivity
import com.v2ray.ang.ui.mobile.BackupActivity
import com.v2ray.ang.ui.mobile.CheckUpdateActivity
import com.v2ray.ang.ui.mobile.LogcatActivity
import com.v2ray.ang.ui.mobile.PerAppProxyActivity
import com.v2ray.ang.ui.mobile.RoutingSettingActivity
import com.v2ray.ang.ui.mobile.SettingsActivity
import com.v2ray.ang.ui.mobile.SubSettingActivity
import com.v2ray.ang.ui.mobile.UserAssetActivity
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.ui.mobile.main.component.MainScreen
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult
import com.v2ray.ang.ui.mobile.server.ServerAetherActivity
import com.v2ray.ang.ui.mobile.server.ServerCustomConfigActivity
import com.v2ray.ang.ui.mobile.server.ServerGroupActivity
import com.v2ray.ang.ui.mobile.server.ServerHttpActivity
import com.v2ray.ang.ui.mobile.server.ServerHysteria2Activity
import com.v2ray.ang.ui.mobile.server.ServerMasqueActivity
import com.v2ray.ang.ui.mobile.server.ServerProxyChainActivity
import com.v2ray.ang.ui.mobile.server.ServerShadowsocksActivity
import com.v2ray.ang.ui.mobile.OvnActivity
import com.v2ray.ang.ui.mobile.server.ServerOvnActivity
import com.v2ray.ang.ui.mobile.server.ServerSocksActivity
import com.v2ray.ang.ui.mobile.server.ServerTrojanActivity
import com.v2ray.ang.ui.mobile.server.ServerVlessActivity
import com.v2ray.ang.ui.mobile.server.ServerVmessActivity
import com.v2ray.ang.ui.mobile.server.ServerWireguardActivity
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.tv.main.TvMainActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.MainViewModel

open class MainActivity : HelperBaseComponentActivity() {

    /** PattNG: whether this screen hands over to the TV screen, see [televisionDestination]. */
    private var forwardingToTv = false

    /**
     * PattNG: the TV screen, when the phone's main screen opens on a TV, as from the notification, after an import or
     * from the scanner shortcut (upstream opens it from the TV launcher alone), with the intent's extras, so that an
     * import's refresh (EXTRA_REFRESH_AFTER_IMPORT) reaches it too; null on other devices, and for [TvMainActivity].
     */
    private fun televisionDestination(): Intent? {
        if (this is TvMainActivity) return null
        val isTelevision = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
        return if (isTelevision) Intent(this, TvMainActivity::class.java).putExtras(intent) else null
    }

    protected val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application)
    }

    private val qrScanner = registerForActivityResult(QRCodeScanContract()) { text ->
        if (text != null) mainViewModel.onAction(MainAction.ImportBatchConfig(text))
    }

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) startV2Ray()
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
            val selectedProfileSaved = action == ProfileEditorResult.ACTION_SAVED &&
                    data.getStringExtra(ProfileEditorResult.EXTRA_GUID) == mainViewModel.uiState.value.selectedGuid
            mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService || selectedProfileSaved) LauncherManager.restartService(this)
        }

    protected val settingsActivityLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val restartService = SettingsChangeManager.consumeRestartService()
            val refreshGroups = SettingsChangeManager.consumeSetupGroupTab()
            mainViewModel.refreshUiSettings()
            // PattNG: the selection may have been changed by the OpenVPN page (or its managers) while it was open.
            mainViewModel.refreshSelectedGuid()
            if (refreshGroups) mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService) LauncherManager.restartService(this)
            // PattNG: the OpenVPN page passed on the locate request because the selected profile is on this page.
            if (result.data?.getBooleanExtra(OvnActivity.EXTRA_RETURN_LOCATE_SELECTED, false) == true) {
                locateSelectedServer()
            }
        }

    /** PattNG: the system document picker chose where the exported `.ovpn` file is written. */
    private var pendingExportGuid: String? = null
    private val exportOvnLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri != null) writeExportOvn(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val destination = televisionDestination()
        forwardingToTv = destination != null
        super.onCreate(savedInstanceState)
        if (destination != null) {
            startActivity(destination)
            finish()
            return
        }
        mainViewModel.onAction(MainAction.Initialize)

        checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) {}
        handleRefreshIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // The service can have gone away while the screen was not shown, without a word if its process died.
        mainViewModel.onAction(MainAction.RefreshServiceState)
        // PattNG: a profile picked on the OpenVPN page is the selected one; the main list must not keep the old stripe.
        mainViewModel.refreshSelectedGuid()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRefreshIntent(intent)
    }

    private fun handleRefreshIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT, false) == true) {
            intent.removeExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT)
            mainViewModel.onAction(MainAction.RefreshGroups)
        }
    }

    @Composable
    override fun ScreenContent() {
        if (forwardingToTv) return
        BackHandler { moveTaskToBack(false) }
        val authRequest by mainViewModel.ovnAuthRequest.collectAsState()
        // PattNG: re-read the saved accounts as settings change, so one saved elsewhere shows here without restart.
        val settingsRevision by MmkvManager.rememberSettingsRevision()
        val savedAccounts = remember(settingsRevision) { MmkvManager.getSavedAccounts() }
        MainContent(mainViewModel, ::handleMainAction, ::navigateTo)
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

    @Composable
    protected open fun MainContent(
        mainViewModel: MainViewModel,
        onAction: (MainAction) -> Unit,
        onNavigate: (MainDestination) -> Unit
    ) {
        MainScreen(mainViewModel, onAction, onNavigate)
    }

    private fun handleMainAction(action: MainAction) {
        when (action) {
            MainAction.ToggleService -> handleFabAction()
            MainAction.TestCurrentServer -> handleLayoutTestClick()
            MainAction.ImportQRcode -> qrScanner.launch(Unit)
            MainAction.ImportConfigLocal -> importConfigLocal()
            MainAction.ImportOvn -> importOvn()
            is MainAction.ImportManually -> importManually(action.type)
            MainAction.RestartService -> LauncherManager.restartServiceOrStart(this, ::requestServiceStart)
            MainAction.LocateSelectedServer -> locateSelectedServer()
            MainAction.Exit -> {
                LauncherManager.stopService(this)
                finishAndRemoveTask()
            }

            is MainAction.SelectServer -> setSelectServer(action.guid)
            is MainAction.EditServer -> editServer(action.guid, action.profile)
            is MainAction.CopyDonationAddress -> copyDonationAddress(action.address)
            is MainAction.ExportOvnFile -> exportOvn(action.guid)
            else -> mainViewModel.onAction(action)
        }
    }

    /**
     * PattNG: asks the system where the exported `.ovpn` file of the profile [guid] goes. Raw content is kept whole, as
     * the tunnel runs it; exporting it unchanged lets another app import the exact same profile.
     */
    private fun exportOvn(guid: String) {
        val profile = MmkvManager.decodeServerConfig(guid) ?: return
        if (profile.configType != EConfigType.OPENVPN) return
        val suggested = profile.remarks.ifBlank { "OpenVPN" }.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".ovpn"
        pendingExportGuid = guid
        exportOvnLauncher.launch(suggested)
    }

    /** PattNG: writes the raw `.ovpn` of the profile named by [uri]'s picked file; failure is told, never silent. */
    private fun writeExportOvn(uri: Uri) {
        val guid = pendingExportGuid ?: return
        pendingExportGuid = null
        val raw = MmkvManager.decodeServerRaw(guid)?.let { OvnFmt.withoutCredentials(it) } ?: run {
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

    /** PattNG: puts a donation address on the clipboard just as the Donate dialog shows it. */
    private fun copyDonationAddress(address: String) {
        Utils.setClipboard(this, address)
        toastSuccess(R.string.toast_success)
    }

    /**
     * PattNG: "find selected" from the main screen. An OpenVPN profile lives on its own page and is kept out of this
     * list, so the page is opened and asked to scroll to it; a profile of this list is found in its group as before.
     */
    private fun locateSelectedServer() {
        val guid = MmkvManager.getSelectServer()
        val profile = guid?.let { MmkvManager.decodeServerConfig(it) }
        if (profile?.configType == EConfigType.OPENVPN) {
            if (!SettingsManager.isVpnMode()) {
                toast(R.string.ovn_proxy_mode_blocked_message)
                return
            }
            settingsActivityLauncher.launch(
                Intent(this, OvnActivity::class.java).putExtra(OvnActivity.EXTRA_LOCATE_SELECTED, true)
            )
        } else {
            mainViewModel.triggerLocateSelectedServer()
        }
    }

    private fun navigateTo(destination: MainDestination) {
        // PattNG: an OpenVPN profile always needs its own VPN tunnel, so the page is entered only in VPN mode.
        if (destination == MainDestination.OpenVPN && !SettingsManager.isVpnMode()) {
            // The entry is greyed in proxy mode; tapping it only tells why, in the transient toast the app uses.
            toast(R.string.ovn_proxy_mode_blocked_message)
            return
        }
        val intent = when (destination) {
            MainDestination.Subscriptions -> Intent(this, SubSettingActivity::class.java)
            MainDestination.PerAppProxy -> Intent(this, PerAppProxyActivity::class.java)
            MainDestination.Routing -> Intent(this, RoutingSettingActivity::class.java)
            MainDestination.UserAssets -> Intent(this, UserAssetActivity::class.java)
            MainDestination.OpenVPN -> {
                // PattNG: the OpenVPN page slides in from the right and slides back out when it closes.
                settingsActivityLauncher.launch(Intent(this, OvnActivity::class.java))
                overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
                return
            }
            MainDestination.Settings -> Intent(this, SettingsActivity::class.java)
            MainDestination.Logcat -> Intent(this, LogcatActivity::class.java)
            MainDestination.CheckUpdate -> Intent(this, CheckUpdateActivity::class.java)
            MainDestination.BackupRestore -> Intent(this, BackupActivity::class.java)
            MainDestination.About -> Intent(this, AboutActivity::class.java)
            MainDestination.TelegramChannel -> {
                Utils.openUri(this, AppConfig.TG_CHANNEL_URL)
                return
            }
        }
        settingsActivityLauncher.launch(intent)
    }

    private fun handleFabAction() {
        if (mainViewModel.uiState.value.isRunning) {
            LauncherManager.stopService(this)
            // A service whose process died takes no stop and answers nothing; asking for its state right
            // after lets that silence show the screen as stopped instead of leaving it connected.
            mainViewModel.onAction(MainAction.RefreshServiceState)
        } else {
            requestServiceStart()
        }
    }

    private fun requestServiceStart() {
        if (!SettingsManager.isVpnMode() && !isOvnSelected()) {
            startV2Ray()
            return
        }
        val intent = VpnService.prepare(this)
        if (intent == null) startV2Ray() else requestVpnPermission.launch(intent)
    }

    /** PattNG: an OpenVPN profile is a tunnel of its own and always needs the VPN permission, even in proxy mode. */
    private fun isOvnSelected(): Boolean =
        MmkvManager.getSelectServer()
            ?.let { MmkvManager.decodeServerConfig(it)?.configType == EConfigType.OPENVPN }
            ?: false

    private fun handleLayoutTestClick() {
        if (mainViewModel.uiState.value.isRunning) {
            mainViewModel.testCurrentServerRealPing()
        }
    }

    private fun startV2Ray() {
        if (mainViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
        ) {
            checkAndRequestPermission(PermissionType.ACCESS_LOCAL_NETWORK) {}
        }
        LauncherManager.startService(this)
    }

    private fun importManually(createConfigType: Int) {
        val intent = when (createConfigType) {
            EConfigType.POLICYGROUP.value -> Intent(this, ServerGroupActivity::class.java)
            EConfigType.PROXYCHAIN.value -> Intent(this, ServerProxyChainActivity::class.java)
            EConfigType.VMESS.value -> Intent(this, ServerVmessActivity::class.java)
            EConfigType.VLESS.value -> Intent(this, ServerVlessActivity::class.java)
            EConfigType.SHADOWSOCKS.value -> Intent(this, ServerShadowsocksActivity::class.java)
            EConfigType.SOCKS.value -> Intent(this, ServerSocksActivity::class.java)
            EConfigType.HTTP.value -> Intent(this, ServerHttpActivity::class.java)
            EConfigType.TROJAN.value -> Intent(this, ServerTrojanActivity::class.java)
            EConfigType.WIREGUARD.value -> Intent(this, ServerWireguardActivity::class.java)
            EConfigType.HYSTERIA2.value -> Intent(this, ServerHysteria2Activity::class.java)
            EConfigType.MASQUE.value -> Intent(this, ServerMasqueActivity::class.java)
            EConfigType.AETHER.value -> Intent(this, ServerAetherActivity::class.java)
            else -> Intent(this, ServerHttpActivity::class.java).apply {
                putExtra("createConfigType", createConfigType)
            }
        }.apply {
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun importConfigLocal() {
        launchFileChooser { uri ->
            if (uri == null) return@launchFileChooser
            try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    mainViewModel.onAction(MainAction.ImportBatchConfig(reader.readText()))
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to read content from URI", e)
            }
        }
    }

    /**
     * PattNG: `.ovpn` files from the picker, one or several, are stored whole as OpenVPN profiles, see
     * [MainAction.ImportOvnConfig]. The picker asks to allow many; a file manager that cannot still returns one.
     */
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

    /** PattNG: the picker of the OpenVPN imports, its clip of several files or its single [Uri], [importOvnUris] takes. */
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
        // A file manager may hand back a file:// path; on Android 7-12 reading it needs the
        // storage permission, which the picker does not grant. Request it once and retry.
        if (retryUris.isNotEmpty()) {
            pendingOvnUris = retryUris
            storagePermissionLauncher.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        } else if (!stored) {
            toastError(if (rejected) R.string.ovn_import_only_ovpn_files else R.string.toast_failure)
        }
    }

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
                toastError(R.string.ovn_import_only_ovpn_files)
            }
        }

    private fun readAndImportOvn(uri: Uri): Boolean {
        val file = ovnFileName(uri) ?: return false
        if (!OvnImport.isOvnName(file)) return false
        val content = readUriText(uri)
        if (content.isNullOrBlank()) return false
        if (OvnImport.acceptOvn(file, content) == null) return false
        mainViewModel.onAction(MainAction.ImportOvnConfig(content, file.dropLast(5)))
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

    private fun editServer(guid: String, profile: ProfileItem) {
        val activityClass = when (profile.configType) {
            EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND -> ServerCustomConfigActivity::class.java
            EConfigType.POLICYGROUP -> ServerGroupActivity::class.java
            EConfigType.PROXYCHAIN -> ServerProxyChainActivity::class.java
            EConfigType.VMESS -> ServerVmessActivity::class.java
            EConfigType.VLESS -> ServerVlessActivity::class.java
            EConfigType.SHADOWSOCKS -> ServerShadowsocksActivity::class.java
            EConfigType.SOCKS -> ServerSocksActivity::class.java
            EConfigType.HTTP -> ServerHttpActivity::class.java
            EConfigType.TROJAN -> ServerTrojanActivity::class.java
            EConfigType.WIREGUARD -> ServerWireguardActivity::class.java
            EConfigType.HYSTERIA2 -> ServerHysteria2Activity::class.java
            EConfigType.MASQUE -> ServerMasqueActivity::class.java
            EConfigType.AETHER -> ServerAetherActivity::class.java
            EConfigType.OPENVPN -> ServerOvnActivity::class.java
            else -> ServerHttpActivity::class.java
        }
        val intent = Intent(this, activityClass).apply {
            putExtra("guid", guid)
            putExtra("isRunning", mainViewModel.uiState.value.isRunning)
            putExtra("createConfigType", profile.configType.value)
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun setSelectServer(guid: String) {
        val selected = mainViewModel.uiState.value.selectedGuid
        if (guid != selected) {
            mainViewModel.updateSelectedGuid(guid)
            LauncherManager.restartService(this)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            moveTaskToBack(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

/**
 * PattNG: the compact prompt the running OpenVPN server raised for an account. Confirming (the single OK) sends the
 * pair to the tunnel, persisting it for the next connect when Remember is on; tapping away or back stops the
 * unanswered connect. Load account fills the pair from a saved one; [retry] marks an answer the server rejected.
 */
@Composable
// PattNG: shared with the dedicated OpenVPN section (OvnActivity), which runs the same tunnel.
internal fun OvnCredentialPromptDialog(
    shown: Boolean,
    retry: Boolean,
    savedAccounts: List<SavedAccount>,
    onDismiss: () -> Unit,
    onConfirm: (username: String, password: String, remember: Boolean) -> Unit,
) {
    if (!shown) return
    var username by remember(retry) { mutableStateOf("") }
    var password by remember(retry) { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var rememberPw by remember(retry) { mutableStateOf(true) }
    var showLoader by remember { mutableStateOf(false) }
    val filled = username.isNotBlank() && password.isNotBlank()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(
                    stringResource(R.string.ovn_title_credentials),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (retry) {
                    Text(
                        stringResource(R.string.ovn_auth_wrong),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                CredentialField(
                    label = stringResource(R.string.server_lab_username),
                    value = username,
                    onValueChange = { username = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                CredentialField(
                    label = stringResource(R.string.server_lab_password),
                    value = password,
                    onValueChange = { password = it },
                    keyboardType = KeyboardType.Password,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    trailing = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                painterResource(if (passwordVisible) R.drawable.ic_eye_off else R.drawable.ic_eye),
                                contentDescription = stringResource(
                                    if (passwordVisible) R.string.ovn_hide_password else R.string.ovn_show_password
                                ),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                ) {
                    Checkbox(
                        checked = rememberPw,
                        onCheckedChange = { rememberPw = it },
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        stringResource(R.string.ovn_remember),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showLoader = true }) {
                        Text(stringResource(R.string.acc_load_account))
                    }
                }
                Button(
                    onClick = { onConfirm(username.trim(), password, rememberPw) },
                    enabled = filled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) {
                    Text(stringResource(R.string.ovn_ok))
                }
            }
        }
    }

    if (showLoader) {
        OvnAccountPickerDialog(
            accounts = savedAccounts,
            onDismiss = { showLoader = false },
            onSelect = { account ->
                showLoader = false
                if (account.username.isNotBlank()) username = account.username
                if (account.password.isNotBlank()) password = account.password
            },
        )
    }
}

/** PattNG: the compact single-line field of the credential prompt, so the browser-style ask stays small. */
@Composable
private fun CredentialField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = visualTransformation,
        trailingIcon = trailing,
        modifier = modifier,
    )
}

/**
 * PattNG: the small list of saved OpenVPN accounts, opened from the credential prompt's Load account, to fill the
 * pair with one tap instead of typing it again.
 */
@Composable
private fun OvnAccountPickerDialog(
    accounts: List<SavedAccount>,
    onDismiss: () -> Unit,
    onSelect: (SavedAccount) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ovn_title_select_account)) },
        text = {
            if (accounts.isEmpty()) {
                Text(stringResource(R.string.ovn_no_saved_accounts))
            } else {
                Column {
                    accounts.forEach { account ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(account) },
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(account.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    maskUserName(account.username),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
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

/** The short preview of an account's username, as the account picker shows it. */
private fun maskUserName(value: String): String =
    if (value.length <= 8) value else value.take(8) + "…"
