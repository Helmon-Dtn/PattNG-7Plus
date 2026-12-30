package com.v2ray.ang.dto.entities

/**
 * PattNG: a saved OpenVPN proxy preset, where several configs reach their server through the same proxy, kept by the
 * name of the preset so an editor can fill itself from it. Not tied to a profile: a config that loads it keeps its own
 * copy, so removing a preset later never changes a profile.
 */
data class SavedProxy(
    var name: String = "",
    var type: String = "http",
    var host: String = "",
    var port: String = "",
    var username: String = "",
    var password: String = "",
)
