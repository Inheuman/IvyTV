package com.example.tviptv

data class Channel(
    val id: String,
    val name: String,
    val logoUrl: String = "",
    val streamUrl: String = "",
    val category: String = "General"
) {
    // Backward compatibility aliases for legacy code in PlayerScreen.kt
    val url: String 
        get() = streamUrl

    val group: String 
        get() = category
}
