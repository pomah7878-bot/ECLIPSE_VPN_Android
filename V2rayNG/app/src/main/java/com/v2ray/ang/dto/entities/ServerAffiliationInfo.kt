package com.v2ray.ang.dto.entities

data class ServerAffiliationInfo(
    var testDelayMillis: Long = 0L,
    /** Wall-clock time of the last real test; 0 means "unknown/legacy result". */
    var testDelayTimeMillis: Long = 0L,
)
