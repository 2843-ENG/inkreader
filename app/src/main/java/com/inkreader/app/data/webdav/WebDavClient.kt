package com.inkreader.app.data.webdav

import android.util.Xml
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val lastModified: Long
) {
    val displaySize: String
        get() {
            if (isDir) return ""
            if (size < 0) return ""
            if (size < 1024) return "$size B"
            if (size < 1024 * 1024) return String.format(Locale.US, "%.1f KB", size / 1024.0)
            return String.format(Locale.US, "%.1f MB", size / 1024.0 / 1024.0)
        }
}

/**
 * 极简 WebDAV 客户端：PROPFIND 列目录、GET 下载、PUT 上传、MKCOL 建目录。
 * 只依赖 OkHttp，不引入额外 SDK，兼容坚果云 / Nextcloud / Alist / Synology 等。
 */
class WebDavClient(
    baseUrl: String,
    private val username: String,
    private val password: String
) {

    private val base: HttpUrl = baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
        ?: throw IllegalArgumentException("服务器地址无效")

    private val basePath: String = base.encodedPath.trimEnd('/')

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private fun authHeader(): String =
        Credentials.basic(username, password, Charsets.UTF_8)

    fun buildUrl(path: String): HttpUrl {
        val clean = path.trim().trim('/')
        val b = base.newBuilder()
        if (clean.isEmpty()) {
            // 目录请求必须以 / 结尾，否则很多服务器会 301 到 /abc/，
            // 而 PROPFIND 这类自定义方法在重定向时容易丢掉方法体。
            b.addPathSegment("")
        } else {
            clean.split('/').forEach { if (it.isNotEmpty()) b.addPathSegment(it) }
        }
        return b.build()
    }

    /**
     * 取标签本地名。服务器可能返回 <d:response> / <D:response> / <response>，
     * 这里统一去掉命名空间前缀，避免因前缀不同导致整个列表解析为空。
     */
    private fun localTag(parser: XmlPullParser): String {
        val name = parser.name ?: return ""
        val idx = name.indexOf(':')
        val local = if (idx >= 0) name.substring(idx + 1) else name
        return local.lowercase(Locale.US)
    }

    private fun toRelative(href: String): String? = WebDavPaths.relative(href, basePath)

    // ---------------- 列目录 ----------------

    private val propfindBody = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:displayname/>
    <d:getcontentlength/>
    <d:getlastmodified/>
    <d:resourcetype/>
  </d:prop>
</d:propfind>"""

    fun list(path: String): List<RemoteEntry> {
        val body = propfindBody.toRequestBody("application/xml; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(buildUrl(path))
            .method("PROPFIND", body)
            .header("Depth", "1")
            .header("Authorization", authHeader())
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 401) throw IOException("认证失败，请检查用户名和密码")
            if (response.code == 404) throw IOException("路径不存在")
            if (!response.isSuccessful) {
                throw IOException("列目录失败：HTTP ${response.code}")
            }
            val xml = response.body?.string().orEmpty()
            return parseMultiStatus(xml, path)
        }
    }

    private fun parseMultiStatus(xml: String, requested: String): List<RemoteEntry> {
        val result = ArrayList<RemoteEntry>()
        val self = requested.trim('/')
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))

            var href = ""
            var name = ""
            var size = -1L
            var modified = 0L
            var isDir = false
            var inResponse = false

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (localTag(parser)) {
                        "response" -> {
                            inResponse = true
                            href = ""
                            name = ""
                            size = -1L
                            modified = 0L
                            isDir = false
                        }
                        "href" -> if (inResponse) href = safeText(parser)
                        "displayname" -> if (inResponse) name = safeText(parser)
                        "getcontentlength" -> if (inResponse) {
                            size = safeText(parser).trim().toLongOrNull() ?: -1L
                        }
                        "getlastmodified" -> if (inResponse) {
                            modified = parseDate(safeText(parser))
                        }
                        "collection" -> if (inResponse) isDir = true
                    }
                } else if (event == XmlPullParser.END_TAG && localTag(parser) == "response") {
                    inResponse = false
                    val rel = toRelative(href)
                    if (rel != null && rel != self) {
                        val display = if (name.isNotBlank()) name else rel.substringAfterLast('/')
                        result.add(RemoteEntry(display, rel, isDir, size, modified))
                    }
                }
                event = parser.next()
            }
        } catch (e: Exception) {
            if (result.isEmpty()) throw IOException("解析服务器响应失败：${e.message}")
        }

        return result.sortedWith(
            compareByDescending<RemoteEntry> { it.isDir }.thenBy { it.name.lowercase(Locale.US) }
        )
    }

    private fun safeText(parser: XmlPullParser): String = try {
        parser.nextText().trim()
    } catch (e: Exception) {
        ""
    }

    private fun parseDate(raw: String): Long {
        val s = raw.trim()
        if (s.isEmpty()) return 0L
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
        )
        for (p in patterns) {
            try {
                val f = SimpleDateFormat(p, Locale.US)
                f.timeZone = TimeZone.getTimeZone("GMT")
                val d = f.parse(s)
                if (d != null) return d.time
            } catch (_: Exception) {
                // try next
            }
        }
        return 0L
    }

    // ---------------- 下载 / 上传 ----------------

    fun download(
        path: String,
        dest: File,
        onProgress: ((Long, Long) -> Unit)? = null
    ): Long {
        val request = Request.Builder()
            .url(buildUrl(path))
            .header("Authorization", authHeader())
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 401) throw IOException("认证失败")
            if (response.code == 404) throw IOException("文件不存在")
            if (!response.isSuccessful) throw IOException("下载失败：HTTP ${response.code}")

            val body = response.body ?: throw IOException("服务器返回空内容")
            val total = body.contentLength()
            dest.parentFile?.mkdirs()

            var sum = 0L
            body.byteStream().use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        sum += read
                        onProgress?.invoke(sum, total)
                    }
                    output.flush()
                }
            }
            if (sum == 0L) throw IOException("下载内容为空")
            return sum
        }
    }

    fun upload(file: File, remotePath: String) {
        val media = "application/octet-stream".toMediaType()
        val request = Request.Builder()
            .url(buildUrl(remotePath))
            .put(file.asRequestBody(media))
            .header("Authorization", authHeader())
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 401) throw IOException("认证失败")
            if (!response.isSuccessful) {
                throw IOException("上传失败：HTTP ${response.code}")
            }
        }
    }

    fun uploadText(text: String, remotePath: String) {
        val media = "application/json; charset=utf-8".toMediaType()
        val request = Request.Builder()
            .url(buildUrl(remotePath))
            .put(text.toRequestBody(media))
            .header("Authorization", authHeader())
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 401) throw IOException("认证失败")
            if (!response.isSuccessful) throw IOException("写入失败：HTTP ${response.code}")
        }
    }

    fun readText(remotePath: String): String? {
        val request = Request.Builder()
            .url(buildUrl(remotePath))
            .header("Authorization", authHeader())
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("读取失败：HTTP ${response.code}")
            return response.body?.string()
        }
    }

    fun mkdirs(path: String) {
        val segments = path.trim('/').split('/').filter { it.isNotEmpty() }
        var current = ""
        for (segment in segments) {
            current = if (current.isEmpty()) segment else "$current/$segment"
            try {
                val request = Request.Builder()
                    .url(buildUrl(current))
                    .method("MKCOL", null)
                    .header("Authorization", authHeader())
                    .build()
                client.newCall(request).execute().use { response ->
                    // 201 创建成功，405 已存在，两种都算通过
                    if (response.code != 201 && response.code != 405 &&
                        !response.isSuccessful && response.code != 409
                    ) {
                        // 忽略，继续尝试下一级
                    }
                }
            } catch (_: Exception) {
                // 忽略单级失败
            }
        }
    }

    fun exists(path: String): Boolean {
        val body = propfindBody.toRequestBody("application/xml; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(buildUrl(path))
            .method("PROPFIND", body)
            .header("Depth", "0")
            .header("Authorization", authHeader())
            .build()
        return try {
            client.newCall(request).execute().use { it.isSuccessful }
        } catch (e: Exception) {
            false
        }
    }

    fun test(): String {
        val body = propfindBody.toRequestBody("application/xml; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(buildUrl(""))
            .method("PROPFIND", body)
            .header("Depth", "0")
            .header("Authorization", authHeader())
            .build()
        client.newCall(request).execute().use { response ->
            return when {
                response.code == 401 -> throw IOException("认证失败：用户名或密码错误")
                response.code == 403 -> throw IOException("无访问权限（403）")
                response.code == 404 -> throw IOException("路径不存在（404），请检查地址")
                response.isSuccessful -> "连接成功"
                else -> throw IOException("连接失败：HTTP ${response.code}")
            }
        }
    }
}
