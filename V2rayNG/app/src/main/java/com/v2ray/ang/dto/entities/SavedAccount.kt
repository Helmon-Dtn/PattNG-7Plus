package com.v2ray.ang.dto.entities

/**
 * PattNG: a saved account, where several OpenVPN profiles share the same username and password, kept by the name of the
 * account so an editor can fill itself from it. Not tied to a profile.
 */
data class SavedAccount(
    var name: String = "",
    var username: String = "",
    var password: String = "",
)
