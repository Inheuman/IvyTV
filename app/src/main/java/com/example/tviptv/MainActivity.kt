package com.example.tviptv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sampleChannels = listOf(
            Channel("1", "BBC One"),
            Channel("2", "BBC Two"),
            Channel("3", "ITV 1"),
            Channel("4", "Sky Sports Main Event"),
            Channel("5", "Sky Cinema Action"),
            Channel("6", "Eurosport 1"),
            Channel("7", "CNN International"),
            Channel("8", "Discovery Channel")
        )

        val sampleRecentlyWatched = listOf(
            Channel("4", "Sky Sports Main Event"),
            Channel("1", "BBC One"),
            Channel("5", "Sky Cinema Action")
        )

        val sampleCategories = listOf(
            "Live TV",
            "Sports",
            "Movies",
            "Series",
            "Favorites",
            "Settings"
        )

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                TvNavigationUi(
                    initialChannel = sampleChannels.first(),
                    channels = sampleChannels,
                    recentlyWatched = sampleRecentlyWatched,
                    categories = sampleCategories,
                    onCategorySelected = { /* Filter or navigate */ },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                )
            }
        }
    }
}
