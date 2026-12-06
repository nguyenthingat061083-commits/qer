package com.example.ninjatools

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BackupEntry(
    val fileName: String,     // name of the backup file on disk, inside filesDir/backups
    val originalName: String, // display name of the original file
    val originalUri: String,  // content:// uri to write the restore back to
    val timestamp: Long,
    val wasBinary: Boolean = false // true if the original file was a binary plist
)

object BackupManager {
    private const val INDEX = "index.json"

    private fun dir(ctx: Context): File =
        File(ctx.filesDir, "backups").apply { mkdirs() }

    private fun indexFile(ctx: Context): File = File(dir(ctx), INDEX)

    private fun readIndex(ctx: Context): JSONArray {
        val f = indexFile(ctx)
        if (!f.exists()) return JSONArray()
        return runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
    }

    private fun writeIndex(ctx: Context, arr: JSONArray) {
        indexFile(ctx).writeText(arr.toString())
    }

    /** Saves [content] as a new backup for the file at [originalUri], returns the entry created. */
    fun save(
        ctx: Context,
        originalUri: Uri,
        originalName: String,
        content: String,
        wasBinary: Boolean = false
    ): BackupEntry {
        val ts = System.currentTimeMillis()
        val fileName = "${ts}_$originalName"
        File(dir(ctx), fileName).writeText(content)
        val entry = BackupEntry(fileName, originalName, originalUri.toString(), ts, wasBinary)
        val arr = readIndex(ctx)
        val obj = JSONObject()
            .put("fileName", entry.fileName)
            .put("originalName", entry.originalName)
            .put("originalUri", entry.originalUri)
            .put("timestamp", entry.timestamp)
            .put("wasBinary", entry.wasBinary)
        arr.put(obj)
        writeIndex(ctx, arr)
        return entry
    }

    fun list(ctx: Context): List<BackupEntry> {
        val arr = readIndex(ctx)
        val out = mutableListOf<BackupEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                BackupEntry(
                    o.getString("fileName"),
                    o.getString("originalName"),
                    o.getString("originalUri"),
                    o.getLong("timestamp"),
                    o.optBoolean("wasBinary", false)
                )
            )
        }
        return out.sortedByDescending { it.timestamp }
    }

    fun readContent(ctx: Context, entry: BackupEntry): String =
        File(dir(ctx), entry.fileName).readText()

    fun delete(ctx: Context, entry: BackupEntry) {
        File(dir(ctx), entry.fileName).delete()
        val arr = readIndex(ctx)
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("fileName") != entry.fileName) kept.put(o)
        }
        writeIndex(ctx, kept)
    }
}
