package com.example.ninjatools

import android.app.WallpaperManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun WallpaperScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var msg by remember { mutableStateOf("") }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        uri = it
    }

    Column(
        modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Chọn ảnh rồi đặt làm hình nền.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Button({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
            Text("Chọn ảnh")
        }
        uri?.let { u ->
            val bmp = remember(u) {
                runCatching {
                    ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            Spacer(Modifier.height(16.dp))
            bmp?.let {
                Image(it.asImageBitmap(), null, Modifier.heightIn(max = 280.dp))
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({
                        msg = runCatching {
                            WallpaperManager.getInstance(ctx).setBitmap(it, null, true, WallpaperManager.FLAG_SYSTEM)
                            "Đã đặt hình nền màn hình chính"
                        }.getOrElse { e -> "Lỗi: ${e.message}" }
                    }) { Text("Màn hình chính") }
                    Button({
                        msg = runCatching {
                            WallpaperManager.getInstance(ctx).setBitmap(it, null, true, WallpaperManager.FLAG_LOCK)
                            "Đã đặt hình nền khoá máy"
                        }.getOrElse { e -> "Lỗi: ${e.message}" }
                    }) { Text("Khoá máy") }
                }
            }
        }
        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(msg)
        }
    }
}
