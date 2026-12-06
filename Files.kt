package com.example.ninjatools

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.text.SimpleDateFormat
import java.util.*

private enum class SortBy { NAME, SIZE, DATE }

private const val RESTRICTED_MSG = "File trong Android/data không mở bằng app khác được — hãy chép ra Download trước."

private val TEXT_EXT = setOf(
    "txt", "json", "plist", "xml", "log", "md", "js", "html", "htm", "css", "conf", "ini",
    "properties", "kt", "java", "smali", "sh", "yml", "yaml", "csv", "cfg", "strings",
    "gradle", "kts", "toml"
)

// ───────────────────────── Quyền truy cập ─────────────────────────

private fun hasAllFilesAccess(ctx: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
    else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

@Composable
fun FilesScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasAllFilesAccess(ctx)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) granted = hasAllFilesAccess(ctx)
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val legacyPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted = hasAllFilesAccess(ctx) }

    if (granted) {
        FileBrowser(modifier)
    } else {
        PermissionGate(modifier) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val ok = runCatching {
                    ctx.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${ctx.packageName}")
                        )
                    )
                }.isSuccess
                if (!ok) runCatching {
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            } else {
                legacyPerm.launch(
                    arrayOf(
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    )
                )
            }
        }
    }
}

@Composable
private fun PermissionGate(modifier: Modifier, onGrant: () -> Unit) {
    Column(
        Modifier.fillMaxSize().then(modifier).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Folder, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Cần quyền truy cập tất cả tệp", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Để duyệt thư mục theo đường dẫn thật như ZArchiver / Filza, hãy bật \"Cho phép quản lý tất cả tệp\" cho app, rồi quay lại đây.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))
        Button(onGrant) { Text("Cấp quyền") }
    }
}

// ───────────────────────── Trình duyệt file (kiểu Filza) ─────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileBrowser(modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val internal = remember { Environment.getExternalStorageDirectory() }
    val prefs = remember { ctx.getSharedPreferences("files_ui", Context.MODE_PRIVATE) }
    DisposableEffect(Unit) {
        Shz.attach(ctx)
        onDispose { Shz.detach() }
    }

    var cwd by remember { mutableStateOf(internal) }
    val selected = remember { mutableStateListOf<String>() } // đường dẫn tuyệt đối
    var selectMode by remember { mutableStateOf(false) }
    var clip by remember { mutableStateOf<List<File>>(emptyList()) }
    var clipCut by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var sortBy by remember { mutableStateOf(SortBy.NAME) }
    var asc by remember { mutableStateOf(true) }
    var showHidden by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }

    var editing by remember { mutableStateOf<File?>(null) }
    var props by remember { mutableStateOf<File?>(null) }
    var renaming by remember { mutableStateOf<File?>(null) }
    var confirmDelete by remember { mutableStateOf<List<File>?>(null) }
    var creating by remember { mutableStateOf<Boolean?>(null) } // true = thư mục, false = tệp
    var moreMenu by remember { mutableStateOf(false) }
    var favDialog by remember { mutableStateOf(false) }
    var gotoDialog by remember { mutableStateOf(false) }
    var conflictCount by remember { mutableStateOf(0) }
    var replaceTarget by remember { mutableStateOf<File?>(null) }

    var favs by remember {
        mutableStateOf(
            prefs.getStringSet("favs", null)?.toList()?.sorted() ?: listOf(
                "/",
                internal.absolutePath,
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).absolutePath,
                (ctx.filesDir.parentFile ?: ctx.filesDir).absolutePath
            )
        )
    }
    fun saveFavs(l: List<String>) {
        favs = l
        prefs.edit().putStringSet("favs", l.toSet()).apply()
    }

    fun exitSelect() { selected.clear(); selectMode = false }
    fun goTo(dir: File) { cwd = dir; exitSelect(); query = null; status = "" }
    fun goUp() { cwd.parentFile?.let { goTo(it) } }
    fun toggle(f: File) { if (!selected.remove(f.absolutePath)) selected.add(f.absolutePath) }

    val inSelection = selectMode || selected.isNotEmpty()
    val isFav = cwd.absolutePath in favs

    BackHandler(
        enabled = inSelection || query != null || (cwd.parentFile != null && cwd != internal)
    ) {
        when {
            inSelection -> exitSelect()
            query != null -> query = null
            else -> goUp()
        }
    }

    val entries = remember(cwd, tick, sortBy, asc, showHidden, Shz.state) {
        val cmp = compareBy<File> { !it.isDirectory }.thenComparator { a, b ->
            val r = when (sortBy) {
                SortBy.NAME -> a.name.compareTo(b.name, ignoreCase = true)
                SortBy.SIZE -> a.length().compareTo(b.length())
                SortBy.DATE -> a.lastModified().compareTo(b.lastModified())
            }
            if (asc) r else -r
        }
        Fs.list(cwd)?.filter { showHidden || !it.name.startsWith(".") }?.sortedWith(cmp)
    }
    val shown = (entries ?: emptyList()).let { l ->
        val q = query
        if (q.isNullOrBlank()) l else l.filter { it.name.contains(q, ignoreCase = true) }
    }
    val byPath = remember(entries) { entries?.associateBy { it.absolutePath } ?: emptyMap() }
    val selFiles = selected.map { byPath[it] ?: File(it) }

    val fmt = remember { SimpleDateFormat("dd/MM/yy HH:mm", Locale.getDefault()) }
    val crumbs = remember(cwd) { generateSequence(cwd) { it.parentFile }.toList().reversed() }

    fun runPaste(mode: Int) {
        val items = clip; val cut = clipCut; val dest = cwd
        scope.launch {
            val msg = withContext(Dispatchers.IO) { pasteInto(dest, items, cut, mode) }
            status = msg
            if (cut) clip = emptyList()
            tick++
        }
    }

    fun paste() {
        val dest = cwd
        val n = clip.count { src ->
            Fs.exists(File(dest, src.name)) &&
                !(clipCut && src.parentFile?.let { Fs.canon(it) } == Fs.canon(dest))
        }
        if (n == 0) runPaste(0) else conflictCount = n
    }

    Column(Modifier.fillMaxSize().then(modifier)) {
        // ── Thanh đường dẫn ──
        Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val sc = rememberScrollState()
                LaunchedEffect(sc.maxValue) { sc.scrollTo(sc.maxValue) }
                Row(
                    Modifier.weight(1f).horizontalScroll(sc).padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    crumbs.forEachIndexed { i, f ->
                        val last = i == crumbs.lastIndex
                        if (i > 1) Text(" › ", color = MaterialTheme.colorScheme.outline)
                        Text(
                            if (i == 0) "/" else f.name,
                            fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                            color = if (last) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clickable { goTo(f) }.padding(horizontal = 2.dp, vertical = 4.dp)
                        )
                    }
                }
                IconButton({ gotoDialog = true }) { Icon(Icons.Default.Edit, "Nhập đường dẫn") }
            }
        }

        query?.let { q ->
            OutlinedTextField(
                q, { query = it },
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                singleLine = true,
                placeholder = { Text("Lọc trong thư mục này") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { IconButton({ query = null }) { Icon(Icons.Default.Close, "Đóng") } }
            )
        }

        if (status.isNotEmpty()) {
            Text(status, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()

        // ── Danh sách ──
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                entries == null -> if (Fs.restricted(cwd)) {
                    ShizukuPanel(ctx) { Shz.update(ctx); tick++ }
                } else {
                    Text("Không mở được thư mục này (không có quyền truy cập). Kiểm tra lại quyền \"Quản lý tất cả tệp\".", Modifier.padding(16.dp))
                }
                shown.isEmpty() -> Text("Thư mục trống", Modifier.padding(16.dp))
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.absolutePath }) { f ->
                        val sel = f.absolutePath in selected
                        val count = remember(f.absolutePath, tick) { Fs.childCount(f) }
                        val perm = remember(f.absolutePath, tick) { permString(f) }
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (sel) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .combinedClickable(
                                    onClick = {
                                        when {
                                            inSelection -> toggle(f)
                                            f.isDirectory -> goTo(f)
                                            f.extension.lowercase() in TEXT_EXT -> editing = f
                                            else -> openExternal(ctx, f)?.let { status = "Lỗi: $it" }
                                        }
                                    },
                                    onLongClick = { selectMode = true; toggle(f) }
                                )
                                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (inSelection) {
                                Checkbox(sel, onCheckedChange = null)
                                Spacer(Modifier.width(10.dp))
                            }
                            Icon(
                                iconFor(f), null, Modifier.size(34.dp),
                                tint = if (f.isDirectory) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    f.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                val date = fmt.format(Date(f.lastModified()))
                                Text(
                                    if (f.isDirectory) "${count ?: "?"} mục · $date" else "${formatSize(f.length())} · $date",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    perm,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            if (f.isDirectory && !inSelection) {
                                Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
                            }
                            IconButton({ props = f }) {
                                Icon(Icons.Default.Info, "Thuộc tính", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }

        // ── Thanh dán ──
        if (clip.isNotEmpty() && !inSelection) {
            Surface(tonalElevation = 6.dp) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (clipCut) Icons.Default.ContentCut else Icons.Default.ContentCopy, null)
                    Text(
                        "${clip.size} mục (${if (clipCut) "cắt" else "chép"})",
                        Modifier.weight(1f).padding(start = 8.dp)
                    )
                    TextButton({ clip = emptyList() }) { Text("Huỷ") }
                    Button({ paste() }) {
                        Icon(Icons.Default.ContentPaste, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Dán vào đây")
                    }
                }
            }
        }

        // ── Thanh công cụ dưới cùng (kiểu Filza) ──
        Surface(tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth()) {
                if (inSelection) {
                    ToolbarButton(Icons.Default.Close, "Xong", Modifier.weight(1f)) { exitSelect() }
                    ToolbarButton(Icons.Default.SelectAll, "Tất cả", Modifier.weight(1f)) {
                        selectMode = true
                        selected.clear()
                        selected.addAll(shown.map { it.absolutePath })
                    }
                    ToolbarButton(Icons.Default.ContentCopy, "Chép", Modifier.weight(1f), enabled = selected.isNotEmpty()) {
                        clip = selFiles; clipCut = false
                        status = "Đã chép ${selFiles.size} mục — mở thư mục đích rồi bấm Dán"
                        exitSelect()
                    }
                    ToolbarButton(Icons.Default.ContentCut, "Cắt", Modifier.weight(1f), enabled = selected.isNotEmpty()) {
                        clip = selFiles; clipCut = true
                        status = "Đã cắt ${selFiles.size} mục — mở thư mục đích rồi bấm Dán"
                        exitSelect()
                    }
                    ToolbarButton(Icons.Default.Delete, "Xoá", Modifier.weight(1f), enabled = selected.isNotEmpty()) {
                        confirmDelete = selFiles
                    }
                    Box(Modifier.weight(1f)) {
                        ToolbarButton(Icons.Default.MoreHoriz, "Thêm", Modifier.fillMaxWidth(), enabled = selected.isNotEmpty()) {
                            moreMenu = true
                        }
                        DropdownMenu(moreMenu, { moreMenu = false }) {
                            if (selFiles.size == 1) {
                                val f = selFiles[0]
                                DropdownMenuItem(
                                    text = { Text("Đổi tên") },
                                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                                    onClick = { renaming = f; moreMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("Thuộc tính") },
                                    leadingIcon = { Icon(Icons.Default.Info, null) },
                                    onClick = { props = f; moreMenu = false }
                                )
                                if (f.isFile) {
                                    DropdownMenuItem(
                                        text = { Text("Sửa dạng văn bản") },
                                        leadingIcon = { Icon(Icons.Default.Description, null) },
                                        onClick = { editing = f; moreMenu = false }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Mở bằng…") },
                                        leadingIcon = { Icon(Icons.Default.OpenInNew, null) },
                                        onClick = {
                                            openExternal(ctx, f)?.let { status = "Lỗi: $it" }
                                            moreMenu = false
                                        }
                                    )
                                }
                            }
                            if (selFiles.size == 1 && selFiles[0].isFile && clip.size == 1 && clip[0].isFile) {
                                DropdownMenuItem(
                                    text = { Text("Thay bằng file đã chép") },
                                    leadingIcon = { Icon(Icons.Default.ContentPaste, null) },
                                    onClick = { replaceTarget = selFiles[0]; moreMenu = false }
                                )
                            }
                            if (selFiles.any { it.isFile }) {
                                DropdownMenuItem(
                                    text = { Text("Chia sẻ") },
                                    leadingIcon = { Icon(Icons.Default.Share, null) },
                                    onClick = {
                                        shareFiles(ctx, selFiles.filter { it.isFile })?.let { status = "Lỗi: $it" }
                                        moreMenu = false
                                    }
                                )
                            }
                        }
                    }
                } else {
                    ToolbarButton(Icons.Default.ArrowUpward, "Lên", Modifier.weight(1f), enabled = cwd.parentFile != null) { goUp() }
                    ToolbarButton(Icons.Default.Home, "Home", Modifier.weight(1f)) { goTo(internal) }
                    ToolbarButton(
                        if (isFav) Icons.Default.Star else Icons.Default.StarBorder, "Yêu thích", Modifier.weight(1f),
                        tint = if (isFav) MaterialTheme.colorScheme.primary else null
                    ) { favDialog = true }
                    ToolbarButton(
                        Icons.Default.Search, "Tìm", Modifier.weight(1f),
                        tint = if (query != null) MaterialTheme.colorScheme.primary else null
                    ) { query = if (query == null) "" else null }
                    ToolbarButton(Icons.Default.CheckBox, "Chọn", Modifier.weight(1f)) { selectMode = true }
                    Box(Modifier.weight(1f)) {
                        ToolbarButton(Icons.Default.MoreHoriz, "Thêm", Modifier.fillMaxWidth()) { moreMenu = true }
                        DropdownMenu(moreMenu, { moreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Thư mục mới") },
                                leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) },
                                onClick = { creating = true; moreMenu = false }
                            )
                            DropdownMenuItem(
                                text = { Text("Tệp mới") },
                                leadingIcon = { Icon(Icons.Default.NoteAdd, null) },
                                onClick = { creating = false; moreMenu = false }
                            )
                            listOf(
                                SortBy.NAME to "Tên",
                                SortBy.SIZE to "Kích thước",
                                SortBy.DATE to "Ngày sửa"
                            ).forEach { (sb, label) ->
                                DropdownMenuItem(
                                    text = { Text((if (sortBy == sb) "✓ " else "") + "Sắp xếp theo $label") },
                                    onClick = { sortBy = sb; moreMenu = false }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (asc) "Thứ tự: tăng dần ↑" else "Thứ tự: giảm dần ↓") },
                                onClick = { asc = !asc; moreMenu = false }
                            )
                            DropdownMenuItem(
                                text = { Text(if (showHidden) "Ẩn file ẩn" else "Hiện file ẩn") },
                                onClick = { showHidden = !showHidden; moreMenu = false }
                            )
                            DropdownMenuItem(
                                text = { Text("Làm mới") },
                                onClick = { tick++; moreMenu = false }
                            )
                        }
                    }
                }
            }
        }
    }

    // ── Yêu thích ──
    if (favDialog) {
        AlertDialog(
            onDismissRequest = { favDialog = false },
            title = { Text("Yêu thích") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ favDialog = false; goTo(File(internal, "Android/data")) }) { Text("Android/data") }
                            OutlinedButton({ favDialog = false; goTo(File(internal, "Android/obb")) }) { Text("Android/obb") }
                        }
                    }
                    items(favs, key = { it }) { p ->
                        Row(
                            Modifier.fillMaxWidth().clickable { favDialog = false; goTo(File(p)) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (p == "/") "/ (Root)" else File(p).name, fontWeight = FontWeight.Bold)
                                Text(
                                    p, style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton({ saveFavs(favs - p) }) { Icon(Icons.Default.Delete, "Bỏ") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    if (isFav) saveFavs(favs - cwd.absolutePath) else saveFavs(favs + cwd.absolutePath)
                }) { Text(if (isFav) "Bỏ thư mục này" else "Thêm thư mục này") }
            },
            dismissButton = { TextButton({ favDialog = false }) { Text("Đóng") } }
        )
    }

    // ── Đi tới đường dẫn ──
    if (gotoDialog) {
        var path by remember { mutableStateOf(cwd.absolutePath) }
        AlertDialog(
            onDismissRequest = { gotoDialog = false },
            title = { Text("Đi tới đường dẫn") },
            text = { OutlinedTextField(path, { path = it }, singleLine = true) },
            confirmButton = {
                TextButton({
                    val t = File(path.trim())
                    gotoDialog = false
                    when {
                        Fs.isDir(t) -> goTo(t)
                        Fs.exists(t) -> goTo(t.parentFile ?: cwd)
                        else -> status = "Không tìm thấy: ${path.trim()}"
                    }
                }) { Text("Đi") }
            },
            dismissButton = { TextButton({ gotoDialog = false }) { Text("Huỷ") } }
        )
    }

    // ── Hộp thoại ──
    editing?.let { f -> EditorDialog(f) { editing = null; tick++ } }
    props?.let { f -> PropsDialog(f) { props = null } }

    if (conflictCount > 0) {
        AlertDialog(
            onDismissRequest = { conflictCount = 0 },
            title = { Text("Trùng tên") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Có $conflictCount mục đã tồn tại trong thư mục này. Bạn muốn làm gì?")
                    Button({ conflictCount = 0; runPaste(1) }, Modifier.fillMaxWidth()) { Text("Thay thế") }
                    OutlinedButton({ conflictCount = 0; runPaste(0) }, Modifier.fillMaxWidth()) { Text("Giữ cả hai (thêm số)") }
                    OutlinedButton({ conflictCount = 0; runPaste(2) }, Modifier.fillMaxWidth()) { Text("Bỏ qua mục trùng") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ conflictCount = 0 }) { Text("Huỷ") } }
        )
    }

    replaceTarget?.let { target ->
        val src = clip.firstOrNull()
        AlertDialog(
            onDismissRequest = { replaceTarget = null },
            title = { Text("Thay thế file?") },
            text = { Text("Nội dung của \"${target.name}\" sẽ bị ghi đè bằng \"${src?.name ?: "?"}\". Tên file giữ nguyên là \"${target.name}\". Không thể hoàn tác.") },
            confirmButton = {
                TextButton({
                    replaceTarget = null
                    if (src != null) scope.launch {
                        val err = withContext(Dispatchers.IO) {
                            runCatching {
                                if (!Fs.replace(src, target)) error("Không ghi đè được")
                                if (clipCut) Fs.delete(src)
                            }.exceptionOrNull()?.message
                        }
                        status = if (err == null) "Đã thay thế ${target.name}" else "Lỗi: $err"
                        if (err == null && clipCut) clip = emptyList()
                        exitSelect()
                        tick++
                    }
                }) { Text("Thay thế") }
            },
            dismissButton = { TextButton({ replaceTarget = null }) { Text("Huỷ") } }
        )
    }

    confirmDelete?.let { list ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Xoá?") },
            text = { Text(if (list.size == 1) "Xoá \"${list[0].name}\"? Không thể hoàn tác." else "Xoá ${list.size} mục đã chọn? Không thể hoàn tác.") },
            confirmButton = {
                TextButton({
                    confirmDelete = null
                    scope.launch {
                        val n = withContext(Dispatchers.IO) { list.count { Fs.delete(it) } }
                        status = "Đã xoá $n/${list.size} mục"
                        exitSelect()
                        tick++
                    }
                }) { Text("Xoá") }
            },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Huỷ") } }
        )
    }

    renaming?.let { f ->
        var name by remember(f) { mutableStateOf(f.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Đổi tên") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton({
                    val target = File(f.parentFile, name)
                    status = when {
                        name.isBlank() || '/' in name -> "Tên không hợp lệ"
                        Fs.exists(target) -> "Đã có mục trùng tên"
                        Fs.rename(f, target) -> "Đã đổi tên thành $name"
                        else -> "Không đổi tên được"
                    }
                    renaming = null; exitSelect(); tick++
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton({ renaming = null }) { Text("Huỷ") } }
        )
    }

    creating?.let { isFolder ->
        var name by remember(isFolder) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { creating = null },
            title = { Text(if (isFolder) "Thư mục mới" else "Tệp mới") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Tên") }) },
            confirmButton = {
                TextButton({
                    val target = File(cwd, name)
                    status = when {
                        name.isBlank() || '/' in name -> "Tên không hợp lệ"
                        Fs.exists(target) -> "Đã có mục trùng tên"
                        runCatching { if (isFolder) Fs.mkdirs(target) else Fs.createFile(target) }
                            .getOrDefault(false) -> "Đã tạo $name"
                        else -> "Không tạo được (không có quyền ghi?)"
                    }
                    creating = null; tick++
                }) { Text("Tạo") }
            },
            dismissButton = { TextButton({ creating = null }) { Text("Huỷ") } }
        )
    }
}

@Composable
private fun ShizukuPanel(ctx: Context, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Android chặn thư mục này. Dùng Shizuku để mở:", fontWeight = FontWeight.Bold)
        when (Shz.state) {
            ShzState.NOT_RUNNING -> {
                Text("Shizuku chưa chạy (hoặc chưa cài). Mở app Shizuku, bấm Start (Wireless debugging hoặc root), rồi quay lại đây.")
                Button({
                    runCatching {
                        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api"))
                    }
                }) { Text("Mở Shizuku") }
            }
            ShzState.NEED_PERMISSION -> {
                Text("Cần cấp quyền Shizuku cho Ninja Tools.")
                Button({ Shz.requestPermission() }) { Text("Cấp quyền Shizuku") }
            }
            ShzState.CONNECTING -> Text("Đang kết nối Shizuku…")
            ShzState.READY -> Text("Shizuku đã kết nối nhưng không đọc được thư mục này.")
        }
        if (Shz.hint.isNotEmpty()) Text(Shz.hint, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onRetry) { Text("Thử lại") }
    }
}

@Composable
private fun ToolbarButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
    onClick: () -> Unit
) {
    val c = if (!enabled) MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    else tint ?: MaterialTheme.colorScheme.onSurface
    Column(
        modifier.clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, Modifier.size(22.dp), tint = c)
        Text(label, style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1)
    }
}

/** Chuỗi quyền kiểu `drwxr-xr-x`; nếu hệ thống không cho đọc thì hiện quyền của app này. */
private fun permString(f: File): String {
    if (f is RemoteFile) return f.perm
    val type = if (f.isDirectory) "d" else "-"
    return runCatching {
        type + PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath()))
    }.getOrElse {
        type + (if (f.canRead()) "r" else "-") + (if (f.canWrite()) "w" else "-") + (if (f.canExecute()) "x" else "-")
    }
}

// ───────────────────────── Thao tác file ─────────────────────────

private fun uniqueTarget(dir: File, name: String): File {
    var t = File(dir, name)
    if (!Fs.exists(t)) return t
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var i = 1
    while (Fs.exists(t)) { t = File(dir, "$base ($i)$ext"); i++ }
    return t
}

/** mode: 0 = giữ cả hai (thêm số), 1 = thay thế, 2 = bỏ qua mục trùng. */
private fun pasteInto(dest: File, items: List<File>, cut: Boolean, mode: Int): String {
    var ok = 0
    var fail = 0
    var skipped = 0
    for (src in items) {
        try {
            // không dán thư mục vào chính nó hoặc thư mục con của nó
            if (src.isDirectory && (Fs.canon(dest) + "/").startsWith(Fs.canon(src) + "/")) { fail++; continue }
            // cắt rồi dán lại đúng chỗ cũ: không làm gì
            if (cut && src.parentFile?.let { Fs.canon(it) } == Fs.canon(dest)) { ok++; continue }
            var target = File(dest, src.name)
            if (Fs.exists(target)) {
                when {
                    Fs.canon(target) == Fs.canon(src) -> { // chép đè lên chính nó
                        if (mode == 1) { skipped++; continue } else target = uniqueTarget(dest, src.name)
                    }
                    mode == 2 -> { skipped++; continue }
                    mode == 1 -> if (!Fs.delete(target)) { fail++; continue }
                    else -> target = uniqueTarget(dest, src.name)
                }
            }
            if (cut) {
                if (Fs.rename(src, target)) ok++
                else if (Fs.copy(src, target) && Fs.delete(src)) ok++
                else fail++
            } else {
                if (Fs.copy(src, target)) ok++ else fail++
            }
        } catch (e: Exception) {
            fail++
        }
    }
    return "Xong: $ok thành công" + (if (skipped > 0) ", $skipped bỏ qua" else "") + (if (fail > 0) ", $fail lỗi" else "")
}

private fun mimeOf(f: File): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"

private fun uriFor(ctx: Context, f: File): Uri =
    FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)

/** Trả về null nếu ổn, hoặc thông báo lỗi. */
private fun openExternal(ctx: Context, f: File): String? = if (Fs.restricted(f)) RESTRICTED_MSG else runCatching {
    val i = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uriFor(ctx, f), mimeOf(f))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, f.name))
}.exceptionOrNull()?.message

private fun shareFiles(ctx: Context, files: List<File>): String? = if (files.any { Fs.restricted(it) }) RESTRICTED_MSG else runCatching {
    val send = if (files.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(files[0])
            putExtra(Intent.EXTRA_STREAM, uriFor(ctx, files[0]))
        }
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { uriFor(ctx, it) }))
        }
    }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "Chia sẻ"))
}.exceptionOrNull()?.message

private fun iconFor(f: File): ImageVector {
    if (f.isDirectory) return Icons.Default.Folder
    val n = f.name.lowercase()
    return when {
        n.endsWith(".json") || n.endsWith(".plist") || n.endsWith(".xml") || n.endsWith(".txt") -> Icons.Default.Description
        n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z") || n.endsWith(".tar") || n.endsWith(".gz") -> Icons.Default.FolderZip
        n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp") || n.endsWith(".gif") -> Icons.Default.Image
        n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".mov") -> Icons.Default.Movie
        n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".m4a") -> Icons.Default.AudioFile
        n.endsWith(".apk") -> Icons.Default.Android
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.1f GB".format(mb / 1024.0)
}

// ───────────────────────── Thuộc tính ─────────────────────────

@Composable
private fun PropsDialog(f: File, onClose: () -> Unit) {
    var size by remember { mutableStateOf<Long?>(null) }
    var count by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(f) {
        val (s, c) = withContext(Dispatchers.IO) {
            if (f.isDirectory && Fs.restricted(f)) {
                -1L to -1
            } else if (f.isDirectory) {
                var total = 0L
                var n = 0
                f.walkTopDown().maxDepth(32).forEach { if (it.isFile) { total += it.length(); n++ } }
                total to n
            } else f.length() to 0
        }
        size = s
        count = if (f.isDirectory) c else null
    }
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()) }
    val perms = (if (f.canRead()) "r" else "-") + (if (f.canWrite()) "w" else "-") + (if (f.canExecute()) "x" else "-")

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(f.name.ifEmpty { "/" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Đường dẫn: ${f.absolutePath}")
                Text("Loại: " + if (f.isDirectory) "Thư mục" else (f.extension.ifEmpty { "Tệp" }))
                Text("Kích thước: " + (size?.let { if (it < 0) "—" else formatSize(it) } ?: "đang tính…"))
                if (f.isDirectory) Text("Số tệp bên trong: ${count?.let { if (it < 0) "—" else it.toString() } ?: "đang tính…"}")
                Text("Sửa lần cuối: ${fmt.format(Date(f.lastModified()))}")
                Text("Quyền (app này): $perms")
            }
        },
        confirmButton = { TextButton(onClose) { Text("Đóng") } }
    )
}

// ───────────────────────── Trình soạn thảo ─────────────────────────

@Composable
fun EditorDialog(file: File, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var wasBinary by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val initialText = remember {
        runCatching {
            require(file.length() <= 2_000_000) { "File quá lớn để sửa dạng văn bản (>2MB)" }
            val bytes = Fs.readBytes(file)
            val (text, binary) = PlistJsonUtil.bytesToEditableText(file.name, bytes)
            wasBinary = binary
            text
        }.getOrElse { loadError = it.message; "" }
    }
    var text by remember { mutableStateOf(initialText) }
    var msg by remember { mutableStateOf(loadError ?: "") }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(file.name) },
        text = {
            Column {
                if (wasBinary) Text(
                    "Plist nhị phân — hiển thị dạng XML để sửa, lưu lại sẽ đóng gói lại thành nhị phân.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    enabled = loadError == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 380.dp)
                )
                if (msg.isNotEmpty()) Text(msg, Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    msg = runCatching {
                        // Sao lưu bản gốc trước khi ghi đè, có thể khôi phục ở tab Backups
                        BackupManager.save(ctx, Uri.fromFile(file), file.name, initialText, wasBinary)
                        Fs.writeBytes(file, PlistJsonUtil.textToBytes(text, wasBinary))
                        "Đã lưu (đã sao lưu bản gốc)"
                    }.getOrElse { "Lỗi: ${it.message}" }
                },
                enabled = loadError == null
            ) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClose) { Text("Đóng") } }
    )
}
