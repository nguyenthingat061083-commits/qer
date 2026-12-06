package com.example.ninjatools

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun BackupsScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var entries by remember { mutableStateOf(BackupManager.list(ctx)) }
    var msg by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    Column(modifier.fillMaxSize()) {
        Text(
            "Mỗi lần bạn bấm Lưu trong trình chỉnh sửa, bản gốc trước đó được giữ lại ở đây.",
            Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall
        )
        if (msg.isNotEmpty()) Text(msg, Modifier.padding(horizontal = 16.dp))
        if (entries.isEmpty()) {
            Text("Chưa có bản sao lưu nào.", Modifier.padding(16.dp))
        }
        LazyColumn {
            items(entries) { e ->
                ListItem(
                    headlineContent = { Text(e.originalName) },
                    supportingContent = { Text(fmt.format(Date(e.timestamp))) },
                    trailingContent = {
                        Row {
                            IconButton({
                                msg = runCatching {
                                    val content = BackupManager.readContent(ctx, e)
                                    val bytes = PlistJsonUtil.textToBytes(content, e.wasBinary)
                                    val u = Uri.parse(e.originalUri)
                                    val path = u.path
                                    if (u.scheme == "file" && path != null) Fs.writeBytes(java.io.File(path), bytes)
                                    else ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(bytes) }
                                    "Đã khôi phục ${e.originalName}"
                                }.getOrElse { "Lỗi khôi phục: ${it.message}" }
                            }) { Icon(Icons.Default.Restore, "Khôi phục") }
                            IconButton({
                                BackupManager.delete(ctx, e)
                                entries = BackupManager.list(ctx)
                            }) { Icon(Icons.Default.Delete, "Xoá") }
                        }
                    }
                )
                HorizontalDivider()
            }
        }
    }
}
