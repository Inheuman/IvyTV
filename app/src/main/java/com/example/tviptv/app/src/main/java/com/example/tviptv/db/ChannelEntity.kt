package com.example.tviptv.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val url: String,
    val name: String,
    val groupName: String,
    val logoUrl: String?,
    val isFavorite: Boolean = false
)