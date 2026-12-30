package com.v2ray.ang.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar

/**
 * PattNG: the dedicated OpenVPN section, opened from the main drawer's "OpenVPN" entry as a page sliding in from the
 * right. The OpenVPN connection list, its overflow/add/settings actions and the shared status bar are built on this
 * screen in the next phases; here it is the navigation skeleton only.
 */
class OvnActivity : BaseComponentActivity() {

    private val close: () -> Unit = {
        finish()
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    @Composable
    override fun ScreenContent() {
        BackHandler(onBack = close)
        Scaffold(
            topBar = {
                AppTopBar(
                    title = stringResource(R.string.title_open_vpn),
                    onBackClick = close,
                )
            },
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding))
        }
    }
}
