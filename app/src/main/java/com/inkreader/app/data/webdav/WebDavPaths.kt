package com.inkreader.app.data.webdav

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder

/**
 * WebDAV 路径换算。
 *
 * 服务器返回的 <href> 有两种形态：
 *   - 绝对路径：`/dav/abc/book.epub`（最常见）
 *   - 完整 URL：`https://dav.xxx.com/dav/abc/book.epub`
 * 注意不能直接对绝对路径调用 toHttpUrlOrNull()，它只认带 scheme 的完整 URL，
 * 会返回 null，导致整份目录被当成空。
 */
object WebDavPaths {

    fun relative(href: String, basePath: String): String? {
        val raw = href.trim()
        if (raw.isEmpty()) return null

        val encodedPath: String = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            raw.toHttpUrlOrNull()?.encodedPath ?: return null
        } else {
            raw.substringBefore('?').substringBefore('#')
        }

        val base = basePath.trimEnd('/')
        var p = encodedPath
        if (base.isNotEmpty()) {
            p = when {
                p.trimEnd('/') == base -> ""
                p.startsWith("$base/") -> p.substring(base.length)
                else -> p
            }
        }

        val decoded = try {
            URLDecoder.decode(p.replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) {
            p
        }
        return decoded.trim('/')
    }
}
