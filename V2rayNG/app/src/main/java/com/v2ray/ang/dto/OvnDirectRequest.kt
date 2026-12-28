package com.v2ray.ang.dto

import java.io.Serializable

/**
 * PattNG: a direct, tunnel-bypassing probe of one OpenVPN-hosted endpoint, answered by the running OVN daemon which
 * alone can protect a socket from its own tun; see [AppConfig.MSG_OVN_MEASURE_DIRECT].
 */
data class OvnDirectRequest(
    val host: String,
    val port: Int,
    val requestId: String,
) : Serializable
