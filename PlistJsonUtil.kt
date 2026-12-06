package com.example.ninjatools

import com.dd.plist.BinaryPropertyListWriter
import com.dd.plist.NSObject
import com.dd.plist.PropertyListParser
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

object PlistJsonUtil {

    fun isBinaryPlist(bytes: ByteArray): Boolean =
        bytes.size >= 8 && String(bytes, 0, 8, Charsets.US_ASCII) == "bplist00"

    /** Returns text to show in the editor, and whether the original file was a binary plist. */
    fun bytesToEditableText(name: String, bytes: ByteArray): Pair<String, Boolean> {
        if (isBinaryPlist(bytes)) {
            val root: NSObject = PropertyListParser.parse(bytes)
            return root.toXMLPropertyList() to true
        }
        if (name.endsWith(".json", ignoreCase = true)) {
            return runCatching { prettyJson(String(bytes, Charsets.UTF_8)) }
                .getOrDefault(String(bytes, Charsets.UTF_8)) to false
        }
        return String(bytes, Charsets.UTF_8) to false
    }

    /** Converts edited [text] back to bytes. If [wasBinary], re-encodes as a binary plist. */
    fun textToBytes(text: String, wasBinary: Boolean): ByteArray {
        if (wasBinary) {
            val root: NSObject = PropertyListParser.parse(text.toByteArray(Charsets.UTF_8))
            val out = ByteArrayOutputStream()
            BinaryPropertyListWriter.write(root, out)
            return out.toByteArray()
        }
        return text.toByteArray(Charsets.UTF_8)
    }

    private fun prettyJson(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
            trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
            else -> raw
        }
    }
}
