package com.v2ray.ang.dto

data class IPAPIInfo(
    var ip: String? = null,
    var clientIp: String? = null,
    var ip_addr: String? = null,
    var query: String? = null,
    var country: String? = null,
    var country_name: String? = null,
    var country_code: String? = null,
    var countryCode: String? = null,
    // PattNG-7Plus: where the exit stands, for the info strip's expanded line.
    var city: String? = null,
    // PattNG-7Plus: ipleak.net names the city city_name.
    var city_name: String? = null,
    var location: LocationBean? = null
) {
    data class LocationBean(
        var country_code: String? = null
    )
}