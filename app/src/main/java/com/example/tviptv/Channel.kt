package com.example.tviptv

data class Channel(
    val id: String,
    val name: String,
    val streamUrl: String = "",
    val category: String = "General",
    val logoUrl: String = ""
) {
    // Legacy constructor to support code instantiating Channel(id, name, url, group, logoUrl)
    constructor(
        id: String,
        name: String,
        url: String,
        group: String
    ) : this(
        id = id,
        name = name,
        streamUrl = url,
        category = group,
        logoUrl = ""
    )

    // Getter aliases for legacy code referencing .url and .group
    val url: String 
        get() = streamUrl

    val group: String 
        get() = category
}
