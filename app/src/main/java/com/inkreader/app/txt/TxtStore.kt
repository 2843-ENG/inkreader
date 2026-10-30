package com.inkreader.app.txt

import org.json.JSONObject
import java.io.File

/**
 * TXT 全文内存缓存 + 供 WebView 同步取块的接口。
 * WebView 的 @JavascriptInterface 是同步调用，因此这里必须足够快（纯内存 substring）。
 */
object TxtStore {

    private val cache = object : LinkedHashMap<String, TxtParser.Parsed>(3, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TxtParser.Parsed>?): Boolean {
            return size > 3
        }
    }

    @Synchronized
    fun load(bookId: String, file: File): TxtParser.Parsed {
        cache[bookId]?.let { return it }
        val bytes = file.readBytes()
        val (text, encoding) = TxtParser.decode(bytes)
        val parsed = TxtParser.parse(text)
        cache[bookId] = TxtParser.Parsed(parsed.text, encoding, parsed.chapters, parsed.chunks)
        return cache[bookId]!!
    }

    @Synchronized
    fun get(bookId: String): TxtParser.Parsed? = cache[bookId]

    @Synchronized
    fun evict(bookId: String) {
        cache.remove(bookId)
    }

    @Synchronized
    fun chunkJson(bookId: String, index: Int): String? {
        val parsed = cache[bookId] ?: return null
        if (index < 0 || index >= parsed.chunks.size) return null
        val chunk = parsed.chunks[index]
        val text = if (chunk.charEnd > chunk.charStart) {
            parsed.text.substring(chunk.charStart, chunk.charEnd)
        } else {
            ""
        }
        return JSONObject().apply {
            put("text", text)
            put("charStart", chunk.charStart)
            put("charEnd", chunk.charEnd)
            put("chapterIndex", chunk.chapterIndex)
            put("chapterTitle", chunk.chapterTitle)
            put("heading", chunk.heading)
            put("index", index)
        }.toString()
    }
}
