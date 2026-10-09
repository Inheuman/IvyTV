package com.example.tviptv

data class Channel(
    val id: String = "",
    val name: String = "",
    val streamUrl: String = "",
    val category: String = "General",
    val logoUrl: String = ""
) {
    // Property getters for legacy code calling .url, .group, or .logo
    val url: String 
        get() = streamUrl

    val group: String 
        get() = category

    val logo: String 
        get() = logoUrl

    companion object {
        // Factory operator allowing instantiation with legacy parameter names (logo, url, group)
        operator fun invoke(
            id: String = "",
            name: String = "",
            logo: String = "",
            url: String = "",
            group: String = "General"
        ): Channel = Channel(
            id = id,
            name = name,
            streamUrl = url,
            category = group,
            logoUrl = logo
        )
    }
}
