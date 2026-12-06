package com.example.ninjatools

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import rikka.shizuku.Shizuku
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.system.exitProcess

// ───────────── Phần chạy trong tiến trình Shizuku (quyền shell) ─────────────

class FileService : IFileService.Stub() {

    override fun destroy() { exitProcess(0) }

    private fun perm(f: File): String = runCatching {
        PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath()))
    }.getOrDefault("?????????")

    private fun enc(f: File): String {
        val dir = f.isDirectory
        val n = if (dir) (f.list()?.size ?: 0).toLong() else f.length()
        return "${if (dir) "d" else "f"}|$n|${f.lastModified()}|${if (dir) "d" else "-"}${perm(f)}|${f.name}"
    }

    override fun list(path: String): Array<String>? = try {
        File(path).listFiles()?.map { enc(it) }?.toTypedArray()
    } catch (e: Throwable) { null }

    override fun stat(path: String): String = try {
        val f = File(path)
        if (f.isDirectory) "d" else if (f.exists()) "f" else ""
    } catch (e: Throwable) { "" }

    override fun mkdirs(path: String): Boolean = try { File(path).mkdirs() } catch (e: Throwable) { false }

    override fun createFile(path: String): Boolean = try { File(path).createNewFile() } catch (e: Throwable) { false }

    override fun delete(path: String): Boolean = try { File(path).deleteRecursively() } catch (e: Throwable) { false }

    override fun rename(from: String, to: String): Boolean =
        try { File(from).renameTo(File(to)) } catch (e: Throwable) { false }

    override fun copy(from: String, to: String): Boolean =
        try { File(from).copyRecursively(File(to), overwrite = false) } catch (e: Throwable) { false }

    override fun openRead(path: String): ParcelFileDescriptor? = try {
        ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
    } catch (e: Throwable) { null }

    override fun openWrite(path: String): ParcelFileDescriptor? = try {
        ParcelFileDescriptor.open(
            File(path),
            ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
        )
    } catch (e: Throwable) { null }
}

// ───────────── Phần chạy trong app: quản lý kết nối Shizuku ─────────────

enum class ShzState { NOT_RUNNING, NEED_PERMISSION, CONNECTING, READY }

object Shz {
    var state by mutableStateOf(ShzState.NOT_RUNNING)
        private set
    var hint by mutableStateOf("")

    var service: IFileService? = null
        private set

    private var appCtx: Context? = null
    private var binding = false

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = if (binder != null && binder.pingBinder()) IFileService.Stub.asInterface(binder) else null
            binding = false
            state = if (service != null) ShzState.READY else ShzState.NOT_RUNNING
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            binding = false
            appCtx?.let { update(it) }
        }
    }

    private val onBinder = Shizuku.OnBinderReceivedListener { appCtx?.let { update(it) } }
    private val onDead = Shizuku.OnBinderDeadListener {
        service = null
        binding = false
        state = ShzState.NOT_RUNNING
    }
    private val onPerm = Shizuku.OnRequestPermissionResultListener { _, _ -> appCtx?.let { update(it) } }

    fun attach(ctx: Context) {
        appCtx = ctx.applicationContext
        Shizuku.addBinderReceivedListenerSticky(onBinder)
        Shizuku.addBinderDeadListener(onDead)
        Shizuku.addRequestPermissionResultListener(onPerm)
        update(ctx)
    }

    fun detach() {
        Shizuku.removeBinderReceivedListener(onBinder)
        Shizuku.removeBinderDeadListener(onDead)
        Shizuku.removeRequestPermissionResultListener(onPerm)
    }

    fun update(ctx: Context) {
        appCtx = ctx.applicationContext
        if (service != null) { state = ShzState.READY; return }
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        state = when {
            !alive -> ShzState.NOT_RUNNING
            !granted -> ShzState.NEED_PERMISSION
            else -> { bind(ctx); ShzState.CONNECTING }
        }
    }

    private fun bind(ctx: Context) {
        if (binding) return
        binding = true
        runCatching {
            val args = Shizuku.UserServiceArgs(ComponentName(ctx.packageName, FileService::class.java.name))
                .processNameSuffix("fs")
                .daemon(false)
                .debuggable(false)
                .version(1)
            Shizuku.bindUserService(args, conn)
        }.onFailure { binding = false }
    }

    fun requestPermission() {
        hint = ""
        runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                hint = "Bạn đã từ chối trước đó. Mở app Shizuku → mục ứng dụng được cấp quyền → bật Ninja Tools."
            } else {
                Shizuku.requestPermission(1001)
            }
        }.onFailure { hint = "Không gọi được Shizuku: ${it.message}" }
    }
}

// ───────────── Tệp ở xa (liệt kê qua Shizuku) ─────────────

/** Một mục trong thư mục bị chặn; thông tin lấy từ dịch vụ Shizuku nên các hàm hiển thị trả đúng dữ liệu. */
class RemoteFile(
    parent: File,
    name: String,
    private val dir: Boolean,
    private val num: Long,
    private val mtime: Long,
    val perm: String
) : File(parent, name) {
    val childCount: Int get() = if (dir) num.toInt() else 0
    override fun isDirectory(): Boolean = dir
    override fun isFile(): Boolean = !dir
    override fun exists(): Boolean = true
    override fun length(): Long = if (dir) 0L else num
    override fun lastModified(): Long = mtime
    override fun canRead(): Boolean = true
    override fun canWrite(): Boolean = true
    override fun canExecute(): Boolean = dir

    companion object {
        fun parse(parent: File, line: String): RemoteFile? {
            val p = line.split("|", limit = 5)
            if (p.size < 5) return null
            return RemoteFile(parent, p[4], p[0] == "d", p[1].toLongOrNull() ?: 0L, p[2].toLongOrNull() ?: 0L, p[3])
        }
    }
}

// ───────────── Lớp truy cập file: tự chọn trực tiếp hay qua Shizuku ─────────────

object Fs {
    private val base: String by lazy { Environment.getExternalStorageDirectory().absolutePath }

    /** Android/data và Android/obb: app thường không đọc được từ Android 11. */
    private val roots: List<String> by lazy {
        listOf(base, "/storage/emulated/0", "/sdcard", "/storage/self/primary", "/data/media/0", "/mnt/sdcard").distinct()
    }

    fun restricted(f: File): Boolean {
        val p = f.absolutePath
        return roots.any { r ->
            listOf("$r/Android/data", "$r/Android/obb").any { p == it || p.startsWith("$it/") }
        }
    }

    private fun svc(vararg fs: File): IFileService? =
        if (fs.any { restricted(it) }) Shz.service else null

    fun canon(f: File): String =
        if (restricted(f)) f.absolutePath else runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)

    fun list(dir: File): List<File>? {
        val s = svc(dir) ?: return dir.listFiles()?.toList()
        val arr = runCatching { s.list(dir.absolutePath) }.getOrNull() ?: return null
        return arr.mapNotNull { RemoteFile.parse(dir, it) }
    }

    private fun stat(f: File): String? {
        val s = svc(f) ?: return null
        return runCatching { s.stat(f.absolutePath) }.getOrDefault("")
    }

    fun exists(f: File): Boolean = stat(f)?.isNotEmpty() ?: f.exists()

    fun isDir(f: File): Boolean = stat(f)?.let { it == "d" } ?: f.isDirectory

    fun childCount(f: File): Int? = when {
        f is RemoteFile -> if (f.isDirectory) f.childCount else null
        f.isDirectory -> f.list()?.size
        else -> null
    }

    fun delete(f: File): Boolean {
        val s = svc(f) ?: return f.deleteRecursively()
        return runCatching { s.delete(f.absolutePath) }.getOrDefault(false)
    }

    fun rename(from: File, to: File): Boolean {
        val s = svc(from, to) ?: return from.renameTo(to)
        return runCatching { s.rename(from.absolutePath, to.absolutePath) }.getOrDefault(false)
    }

    fun copy(from: File, to: File): Boolean {
        val s = svc(from, to) ?: return from.copyRecursively(to, overwrite = false)
        return runCatching { s.copy(from.absolutePath, to.absolutePath) }.getOrDefault(false)
    }

    fun mkdirs(f: File): Boolean {
        val s = svc(f) ?: return f.mkdirs()
        return runCatching { s.mkdirs(f.absolutePath) }.getOrDefault(false)
    }

    fun createFile(f: File): Boolean {
        val s = svc(f) ?: return f.createNewFile()
        return runCatching { s.createFile(f.absolutePath) }.getOrDefault(false)
    }

    /** Ghi đè [target] bằng nội dung [src] (giữ tên của target). */
    fun replace(src: File, target: File): Boolean {
        if (svc(src, target) == null) { src.copyTo(target, overwrite = true); return true }
        val tmp = File(target.parentFile, ".${target.name}.tmp")
        if (!copy(src, tmp)) { delete(tmp); return false }
        if (!delete(target)) { delete(tmp); return false }
        return rename(tmp, target)
    }

    fun readBytes(f: File): ByteArray {
        val s = svc(f) ?: return f.readBytes()
        val pfd = s.openRead(f.absolutePath) ?: error("Không đọc được qua Shizuku")
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    fun writeBytes(f: File, data: ByteArray) {
        val s = svc(f)
        if (s == null) { f.writeBytes(data); return }
        val pfd = s.openWrite(f.absolutePath) ?: error("Không ghi được qua Shizuku")
        ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { it.write(data) }
    }
}
