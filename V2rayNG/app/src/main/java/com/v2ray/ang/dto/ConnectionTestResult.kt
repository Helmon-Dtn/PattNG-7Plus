package com.v2ray.ang.dto

import java.io.Serializable

/** Locale-neutral result sent from the daemon for presentation by the UI process. */
data class ConnectionTestResult(
    val delayMillis: Long,
    val errorMessage: String = "",
    val country: String? = null,
    val ipAddress: String? = null,
    // PattNG-7Plus: the exit's full country name and city, for the info strip's expanded line.
    val countryName: String? = null,
    val city: String? = null,
) : Serializable
