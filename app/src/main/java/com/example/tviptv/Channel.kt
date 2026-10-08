package com.example.tviptv

data class Channel(
    val id: String,
    val name: String,
    val logoUrl: String = "",
    val streamUrl: String = "",
    val category: String = "General"
) {
    // Alias to keep backward compatibility with existing code calling channel.url
    val url: String 
        get() = streamUrl
}
