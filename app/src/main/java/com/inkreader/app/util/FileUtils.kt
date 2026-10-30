package com.inkreader.app.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileUtils {

    fun displayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 尽量拿到「带扩展名」的文件名。
     * 「打开方式」进来的 Uri 可能来自 file:// 或某些不实现 OpenableColumns 的 provider，
     * 这时 query 拿不到 DISPLAY_NAME，退回 Uri 末段，否则后面判不出格式。
     */
    fun resolveName(context: Context, uri: Uri): String {
        val fromResolver = displayName(context, uri)
        if (!fromResolver.isNullOrBlank()) return fromResolver
        val segment = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() && it != "/" }
        return segment ?: "未命名.txt"
    }

    fun sizeOf(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) {
                    cursor.getLong(idx)
                } else 0L
            } ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    fun copyUriToFile(context: Context, uri: Uri, dest: File): Long {
        dest.parentFile?.mkdirs()
        var total = 0L
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    total += read
                }
            }
        } ?: throw IllegalStateException("无法读取所选文件")
        return total
    }

    fun formatSize(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
        else -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0) return ""
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        return fmt.format(Date(millis))
    }

    fun formatRelative(millis: Long): String {
        if (millis <= 0) return ""
        val diff = System.currentTimeMillis() - millis
        return when {
            diff < 60_000 -> "刚刚"
            diff < 3_600_000 -> "${diff / 60_000} 分钟前"
            diff < 86_400_000 -> "${diff / 3_600_000} 小时前"
            diff < 7 * 86_400_000L -> "${diff / 86_400_000} 天前"
            else -> SimpleDateFormat("MM-dd", Locale.CHINA).format(Date(millis))
        }
    }

    fun extensionOf(name: String): String =
        name.substringAfterLast('.', "").lowercase(Locale.US)

    fun safeName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return if (cleaned.isEmpty()) "untitled" else cleaned.take(80)
    }

    fun titleFromFileName(name: String): String {
        val base = name.substringBeforeLast('.')
        return base.replace(Regex("[_]+"), " ").trim().ifEmpty { name }
    }
}
