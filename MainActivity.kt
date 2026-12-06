package com.example.ninjatools

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}

@Composable
fun App() {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        Triple("Files", Icons.Default.Folder) {},
        Triple("Backups", Icons.Default.History) {},
        Triple("Wallpaper", Icons.Default.Wallpaper) {},
        Triple("Repo", Icons.Default.Storefront) {}
    )
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { i, (label, icon, _) ->
                NavigationBarItem(
                    selected = tab == i,
                    onClick = { tab = i },
                    icon = { Icon(icon, null) },
                    label = { Text(label) }
                )
            }
        }
    }) { pad ->
        val m = Modifier.padding(pad)
        when (tab) {
            0 -> FilesScreen(m)
            1 -> BackupsScreen(m)
            2 -> WallpaperScreen(m)
            else -> RepoScreen(m)
        }
    }
}
