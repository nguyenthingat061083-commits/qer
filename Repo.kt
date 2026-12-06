package com.example.ninjatools

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class RepoItem(val name: String, val description: String, val url: String)

@Composable
fun RepoScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var repoUrl by remember { mutableStateOf("") }
    var items by remember { mutableStateOf(listOf<RepoItem>()) }
    var status by remember { mutableStateOf("") }
    var destDir by remember { mutableStateOf<DocumentFile?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        ctx.contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        destDir = DocumentFile.fromTreeUri(ctx, uri)
    }

    Column(modifier.fillMaxSize().padding(16.dp)) {
        Text("Nhập link một file JSON mô tả danh sách gói (name, description, url).",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = repoUrl, onValueChange = { repoUrl = it },
            label = { Text("URL danh sách (repo.json)") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({
                status = "Đang tải..."
                scope.launch {
                    status = runCatching {
                        val text = withContext(Dispatchers.IO) { fetchText(repoUrl) }
                        val arr = JSONArray(text)
                        val list = mutableListOf<RepoItem>()
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            list.add(RepoItem(
                                o.optString("name", "?"),
                                o.optString("description", ""),
                                o.optString("url", "")
                            ))
                        }
                        items = list
                        "Đã tải ${list.size} mục"
                    }.getOrElse { "Lỗi tải: ${it.message}" }
                }
            }) { Text("Tải danh sách") }
            OutlinedButton({ folderPicker.launch(null) }) { Text("Thư mục lưu") }
        }
        destDir?.let { Text("Lưu vào: ${it.name}", style = MaterialTheme.typography.bodySmall) }
        if (status.isNotEmpty()) Text(status, Modifier.padding(top = 4.dp))

        LazyColumn(Modifier.padding(top = 8.dp)) {
            items(items) { item ->
                ListItem(
                    headlineContent = { Text(item.name) },
                    supportingContent = { Text(item.description) },
                    trailingContent = {
                        TextButton({
                            val dir = destDir
                            if (dir == null) {
                                status = "Hãy chọn thư mục lưu trước"
                            } else {
                                status = "Đang tải ${item.name}..."
                                scope.launch {
                                    status = runCatching {
                                        val bytes = withContext(Dispatchers.IO) { fetchBytes(item.url) }
                                        val fileName = item.url.substringAfterLast('/').ifBlank { item.name }
                                        val out = dir.createFile("application/octet-stream", fileName)
                                            ?: error("Không tạo được file")
                                        ctx.contentResolver.openOutputStream(out.uri)!!.use { it.write(bytes) }
                                        "Đã lưu $fileName"
                                    }.getOrElse { "Lỗi: ${it.message}" }
                                }
                            }
                        }) { Text("Cài") }
                    }
                )
                HorizontalDivider()
            }
        }
    }
}

private fun fetchText(url: String): String = fetchBytes(url).toString(Charsets.UTF_8)

private fun fetchBytes(url: String): ByteArray {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 15000
    conn.readTimeout = 15000
    conn.instanceFollowRedirects = true
    return try {
        conn.inputStream.use { it.readBytes() }
    } finally {
        conn.disconnect()
    }
}
