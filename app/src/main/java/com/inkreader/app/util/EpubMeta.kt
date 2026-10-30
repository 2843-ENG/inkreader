package com.inkreader.app.util

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.net.URLDecoder
import java.util.Locale
import java.util.zip.ZipFile

/**
 * 直接读 ZIP 结构提取 EPUB 元数据和封面，避免为了拿封面而启动一次 WebView。
 */
object EpubMeta {

    data class Meta(
        val title: String,
        val author: String,
        val cover: ByteArray?,
        val coverExt: String
    )

    fun read(file: File): Meta {
        var title = ""
        var author = ""
        var cover: ByteArray? = null
        var coverExt = "jpg"

        try {
            ZipFile(file).use { zip ->
                val opfPath = findOpfPath(zip) ?: return Meta(title, author, null, coverExt)
                val opfEntry = zip.getEntry(opfPath) ?: return Meta(title, author, null, coverExt)
                val baseDir = opfPath.substringBeforeLast('/', "")

                var coverId: String? = null
                var coverHref: String? = null
                val manifest = HashMap<String, String>()

                zip.getInputStream(opfEntry).use { input ->
                    val parser = Xml.newPullParser()
                    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                    parser.setInput(input, null)

                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG) {
                            when (parser.name.lowercase(Locale.US)) {
                                "title" -> {
                                    val text = safeText(parser)
                                    if (title.isEmpty() && text.isNotBlank()) title = text
                                }
                                "creator" -> {
                                    val text = safeText(parser)
                                    if (author.isEmpty() && text.isNotBlank()) author = text
                                }
                                "meta" -> {
                                    val name = parser.getAttributeValue(null, "name")
                                    if (name != null && name.equals("cover", true)) {
                                        coverId = parser.getAttributeValue(null, "content")
                                    }
                                }
                                "item" -> {
                                    val id = parser.getAttributeValue(null, "id").orEmpty()
                                    val href = parser.getAttributeValue(null, "href").orEmpty()
                                    val props = parser.getAttributeValue(null, "properties").orEmpty()
                                    if (id.isNotEmpty() && href.isNotEmpty()) manifest[id] = href
                                    if (props.contains("cover-image", true) && href.isNotEmpty()) {
                                        coverHref = href
                                    }
                                }
                            }
                        }
                        event = parser.next()
                    }
                }

                if (coverHref == null && coverId != null) {
                    coverHref = manifest[coverId]
                }
                if (coverHref == null) {
                    // 兜底：manifest 里名字带 cover 的图片
                    coverHref = manifest.entries.firstOrNull { entry ->
                        val h = entry.value.lowercase(Locale.US)
                        (h.contains("cover")) && (h.endsWith(".jpg") || h.endsWith(".jpeg") ||
                            h.endsWith(".png") || h.endsWith(".webp"))
                    }?.value
                }

                if (coverHref != null) {
                    val normalized = normalize(baseDir, coverHref)
                    val entry = zip.getEntry(normalized)
                        ?: runCatching { zip.getEntry(URLDecoder.decode(normalized, "UTF-8")) }.getOrNull()
                    if (entry != null) {
                        cover = zip.getInputStream(entry).use { it.readBytes() }
                        coverExt = when {
                            normalized.endsWith(".png", true) -> "png"
                            normalized.endsWith(".webp", true) -> "webp"
                            normalized.endsWith(".gif", true) -> "gif"
                            else -> "jpg"
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // 解析失败不影响导入
        }

        return Meta(title, author, cover, coverExt)
    }

    private fun findOpfPath(zip: ZipFile): String? {
        val container = zip.getEntry("META-INF/container.xml")
        if (container != null) {
            try {
                zip.getInputStream(container).use { input ->
                    val parser = Xml.newPullParser()
                    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                    parser.setInput(input, null)
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG &&
                            parser.name.equals("rootfile", true)
                        ) {
                            val path = parser.getAttributeValue(null, "full-path")
                            if (!path.isNullOrBlank()) return path
                        }
                        event = parser.next()
                    }
                }
            } catch (e: Exception) {
                // fall through
            }
        }
        return zip.entries().asSequence()
            .firstOrNull { it.name.endsWith(".opf", true) }
            ?.name
    }

    private fun normalize(baseDir: String, href: String): String {
        val decoded = runCatching { URLDecoder.decode(href, "UTF-8") }.getOrDefault(href)
        val cleanHref = decoded.substringBefore('#')
        if (baseDir.isEmpty()) return cleanHref.trimStart('/')
        val parts = (baseDir + "/" + cleanHref).split('/')
        val stack = ArrayList<String>()
        for (p in parts) {
            when (p) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                else -> stack.add(p)
            }
        }
        return stack.joinToString("/")
    }

    private fun safeText(parser: XmlPullParser): String = try {
        parser.nextText().trim()
    } catch (e: Exception) {
        ""
    }
}
