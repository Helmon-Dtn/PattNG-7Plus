package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.main.component.MainMoreMenuAction
import com.v2ray.ang.ui.mobile.main.component.ServerMenuAction
import com.v2ray.ang.ui.mobile.main.component.serverMenuActions
import com.v2ray.ang.ui.mobile.main.component.serverMenuActionsForType
import com.v2ray.ang.ui.tv.main.tvMoreMenuActions
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MainImportMenuTest {

    @Test
    fun tvMoreMenuLeavesRestartToTheToolbarAndOmitsDeleteAll() {
        assertEquals(listOf(MainMoreMenuAction.RestartService, MainMoreMenuAction.DeleteAll, MainMoreMenuAction.UpdateSubscriptionsMore),
            MainMoreMenuAction.entries - tvMoreMenuActions.toSet())
    }

    @Test
    fun regularShareMenuContainsOnlyShareActions() {
        val expected = listOf(
            ServerMenuAction.ShareQRCode,
            ServerMenuAction.ShareClipboard,
            ServerMenuAction.ShareFullContent,
            ServerMenuAction.ExportOvnFile,
        )
        assertEquals(expected, serverMenuActions(isComplexProfile = false, includeManagementActions = false))
    }

    @Test
    fun regularMoreMenuContainsEveryActionInDisplayOrder() {
        assertEquals(
            ServerMenuAction.entries,
            serverMenuActions(isComplexProfile = false, includeManagementActions = true),
        )
    }

    @Test
    fun complexShareMenuContainsOnlyFullContent() {
        assertEquals(
            listOf(ServerMenuAction.ShareFullContent, ServerMenuAction.ExportOvnFile),
            serverMenuActions(isComplexProfile = true, includeManagementActions = false),
        )
    }

    @Test
    fun complexMoreMenuRetainsManagementActions() {
        val expected = listOf(
            ServerMenuAction.ShareFullContent,
            ServerMenuAction.ExportOvnFile,
            ServerMenuAction.Edit,
            ServerMenuAction.Delete,
        )
        assertEquals(expected, serverMenuActions(isComplexProfile = true, includeManagementActions = true))
    }

    @Test
    fun xrayShareMenuHasNoOvnExport() {
        assertEquals(
            listOf(
                ServerMenuAction.ShareQRCode,
                ServerMenuAction.ShareClipboard,
                ServerMenuAction.ShareFullContent,
            ),
            serverMenuActionsForType(
                EConfigType.VLESS,
                isComplexProfile = false,
                includeManagementActions = false,
            ),
        )
    }

    @Test
    fun openVpnShareMenuOnlyExportsItsFile() {
        assertEquals(
            listOf(ServerMenuAction.ExportOvnFile),
            serverMenuActionsForType(
                EConfigType.OPENVPN,
                isComplexProfile = true,
                includeManagementActions = false,
            ),
        )
    }
}
