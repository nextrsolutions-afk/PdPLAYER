package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.model.ApkInspectionInfo
import com.example.model.FileEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

enum class TextEncodingOption(val label: String, val charset: Charset?) {
    AUTO("Auto-detect", null),
    UTF_8("UTF-8", StandardCharsets.UTF_8),
    UTF_16LE("UTF-16 LE", StandardCharsets.UTF_16LE),
    UTF_16BE("UTF-16 BE", StandardCharsets.UTF_16BE),
    ISO_8859_1("ISO-8859-1", StandardCharsets.ISO_8859_1)
}

data class LoadedTextContent(
    val text: String,
    val detectedEncoding: String,
    val totalBytes: Long,
    val truncated: Boolean,
    val isRtfExtracted: Boolean = false
)

object DocumentHelper {
    private const val MAX_TEXT_PREVIEW_BYTES = 1_500_000 // ~1.5 MB safe UI memory cap

    fun readTextFromUri(
        context: Context,
        uri: Uri,
        encodingOption: TextEncodingOption = TextEncodingOption.AUTO,
        isRtf: Boolean = false
    ): LoadedTextContent {
        val raw = ByteArrayOutputStream()
        var totalRead = 0L
        var truncated = false
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open document.")
        input.use { stream ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                totalRead += read
                if (raw.size() < MAX_TEXT_PREVIEW_BYTES) {
                    val allow = minOf(read, MAX_TEXT_PREVIEW_BYTES - raw.size())
                    raw.write(buffer, 0, allow)
                    if (allow < read) truncated = true
                } else {
                    truncated = true
                }
            }
        }
        val bytes = raw.toByteArray()
        val (decoded, detectedName) = decodeBytes(bytes, encodingOption)
        return if (isRtf) {
            LoadedTextContent(
                text = extractPlainTextFromRtf(decoded),
                detectedEncoding = detectedName,
                totalBytes = totalRead,
                truncated = truncated,
                isRtfExtracted = true
            )
        } else {
            LoadedTextContent(
                text = decoded,
                detectedEncoding = detectedName,
                totalBytes = totalRead,
                truncated = truncated,
                isRtfExtracted = false
            )
        }
    }

    fun decodeBytes(
        bytes: ByteArray,
        option: TextEncodingOption = TextEncodingOption.AUTO
    ): Pair<String, String> {
        if (bytes.isEmpty()) return "" to "UTF-8"

        if (option.charset != null) {
            return String(bytes, option.charset) to option.label
        }

        // BOM checks
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8) to "UTF-8 (BOM)"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE) to "UTF-16 BE"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE) to "UTF-16 LE"
        }

        // Strict UTF-8 decoder test
        val utf8Decoder = StandardCharsets.UTF_8.newDecoder()
        return try {
            val cb = utf8Decoder.decode(java.nio.ByteBuffer.wrap(bytes))
            cb.toString() to "UTF-8"
        } catch (_: Exception) {
            String(bytes, StandardCharsets.ISO_8859_1) to "ISO-8859-1"
        }
    }

    fun extractPlainTextFromRtf(rtf: String): String {
        if (!rtf.trimStart().startsWith("{\\rtf")) return rtf
        val out = StringBuilder()
        var i = 0
        var depth = 0
        var skipGroupDepth = Int.MAX_VALUE
        val skipDestinations = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "pict",
            "object", "header", "footer", "headerl", "headerr",
            "headerf", "footerl", "footerr", "footerf", "fldinst"
        )
        while (i < rtf.length) {
            val ch = rtf[i]
            when (ch) {
                '{' -> {
                    depth++
                    i++
                }
                '}' -> {
                    if (depth <= skipGroupDepth) {
                        skipGroupDepth = Int.MAX_VALUE
                    }
                    depth = (depth - 1).coerceAtLeast(0)
                    i++
                }
                '\\' -> {
                    if (i + 1 >= rtf.length) break
                    val next = rtf[i + 1]
                    if (next == '\'' && i + 3 < rtf.length) {
                        val hex = rtf.substring(i + 2, i + 4)
                        val code = hex.toIntOrNull(16)
                        if (code != null && depth < skipGroupDepth) {
                            out.append(code.toChar())
                        }
                        i += 4
                    } else if (next == '\\' || next == '{' || next == '}') {
                        if (depth < skipGroupDepth) out.append(next)
                        i += 2
                    } else if (next == '\n' || next == '\r') {
                        if (depth < skipGroupDepth) out.append('\n')
                        i += 2
                    } else {
                        var j = i + 1
                        while (j < rtf.length && rtf[j].isLetter()) j++
                        val word = rtf.substring(i + 1, j)
                        var k = j
                        if (k < rtf.length && (rtf[k] == '-' || rtf[k].isDigit())) {
                            if (rtf[k] == '-') k++
                            while (k < rtf.length && rtf[k].isDigit()) k++
                        }
                        if (k < rtf.length && rtf[k] == ' ') k++
                        if (word in skipDestinations && skipGroupDepth == Int.MAX_VALUE) {
                            skipGroupDepth = depth
                        } else if (depth < skipGroupDepth) {
                            when (word) {
                                "par", "line" -> out.append('\n')
                                "tab" -> out.append('\t')
                                "emdash" -> out.append('—')
                                "endash" -> out.append('–')
                                "lquote" -> out.append('‘')
                                "rquote" -> out.append('’')
                                "ldblquote" -> out.append('“')
                                "rdblquote" -> out.append('”')
                            }
                        }
                        i = k
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (depth < skipGroupDepth) out.append(ch)
                    i++
                }
            }
        }
        return out.toString().trim()
    }

    fun inspectApk(context: Context, file: File, displayName: String): ApkInspectionInfo? {
        if (!file.exists() || !file.isFile) return null
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.absolutePath, flags)
        } ?: return null

        pkgInfo.applicationInfo?.apply {
            sourceDir = file.absolutePath
            publicSourceDir = file.absolutePath
        }
        val appLabel = pkgInfo.applicationInfo?.let { pm.getApplicationLabel(it).toString() } ?: displayName
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        return ApkInspectionInfo(
            fileName = displayName,
            packageName = pkgInfo.packageName ?: "Unknown",
            appLabel = appLabel,
            versionName = pkgInfo.versionName ?: "Unknown",
            versionCode = versionCode,
            minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) pkgInfo.applicationInfo?.minSdkVersion else null,
            targetSdk = pkgInfo.applicationInfo?.targetSdkVersion,
            permissionsCount = pkgInfo.requestedPermissions?.size ?: 0,
            sizeBytes = file.length()
        )
    }

    fun canOpenExternal(context: Context, uri: Uri, mimeType: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return intent.resolveActivity(context.packageManager) != null
    }

    fun buildExternalViewIntent(uri: Uri, mimeType: String): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildShareIntent(context: Context, storage: MediaStorage, entries: List<FileEntry>): Intent? {
        val uris = entries.mapNotNull { storage.shareableContentUri(it) }
        if (uris.isEmpty()) return null
        return if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = entries.first().mimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
}
