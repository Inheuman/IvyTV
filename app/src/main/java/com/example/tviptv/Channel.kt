package com.example.tviptv

class Channel(
    val id: String = "",
    val name: String = "",
    streamUrl: String = "",
    category: String = "",
    logoUrl: String = "",
    url: String = "",
    group: String = "",
    logo: String = ""
) {
    // Property fields resolving both legacy and modern naming conventions
    val streamUrl: String = streamUrl.ifEmpty { url }
    val url: String = url.ifEmpty { streamUrl }
    val category: String = category.ifEmpty { group.ifEmpty { "General" } }
    val group: String = group.ifEmpty { category.ifEmpty { "General" } }
    val logoUrl: String = logoUrl.ifEmpty { logo }
    val logo: String = logo.ifEmpty { logoUrl }

    // Secondary constructor supporting 4-argument positional calls: Channel(id, name, url, group)
    constructor(id: String, name: String, url: String, group: String) : this(
        id = id,
        name = name,
        url = url,
        group = group
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Channel) return false
        return id == other.id && name == other.name && streamUrl == other.streamUrl
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + streamUrl.hashCode()
        return result
    }
}
