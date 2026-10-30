package com.inkreader.app.txt

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * TXT 解析引擎（自研）。
 *
 * 流程：字节 → 编码探测 → 全文解码 → 章节识别 → 定长切片。
 * 切片是为了让 WebView 每次只排版 6000 字左右，避免大文件卡顿。
 */
object TxtParser {

    const val CHUNK_SIZE = 6000

    data class Chapter(
        val title: String,
        val start: Int
    )

    data class Chunk(
        val chapterIndex: Int,
        val chapterTitle: String,
        val charStart: Int,
        val charEnd: Int,
        /** 该块是否是章节的第一块（首段按标题样式渲染） */
        val heading: Boolean
    )

    data class Parsed(
        val text: String,
        val encoding: String,
        val chapters: List<Chapter>,
        val chunks: List<Chunk>
    )

    // ---------------- 编码 ----------------

    private val GB18030: Charset = Charset.forName("GB18030")

    fun decode(bytes: ByteArray): Pair<String, String> {
        val n = bytes.size
        if (n >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, n - 3, Charsets.UTF_8) to "UTF-8"
        }
        if (n >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, n - 2, Charsets.UTF_16LE) to "UTF-16LE"
        }
        if (n >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, n - 2, Charsets.UTF_16BE) to "UTF-16BE"
        }
        if (isStrictUtf8(bytes)) {
            return String(bytes, Charsets.UTF_8) to "UTF-8"
        }
        // 中文 txt 绝大多数是 GBK 系
        return String(bytes, GB18030) to "GB18030"
    }

    private fun isStrictUtf8(bytes: ByteArray): Boolean {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes))
            true
        } catch (e: CharacterCodingException) {
            false
        }
    }

    // ---------------- 章节 ----------------

    private val chapterPatterns = listOf(
        Regex("^第\\s*[0-9０-９零〇一二三四五六七八九十百千万两]{1,12}\\s*[章节節回卷篇集幕话話](\\s|$|[:：·.、,，-]).{0,40}$"),
        Regex("^(序章|序言|自序|楔子|引子|前言|后记|後記|尾声|尾聲|终章|終章|番外|附录|附錄|外传|外傳|正文)(\\s|$|[:：·.、]).{0,40}$"),
        Regex("^(Chapter|CHAPTER|Part|PART|Book|BOOK)\\s+[0-9IVXLCDMivxlcdm]{1,8}(\\s|$|[:：.、]).{0,50}$"),
        Regex("^[（(]?[0-9]{1,3}[）)]\\s*\\S.{0,30}$")
    )

    private fun isChapterTitle(line: String): Boolean {
        if (line.isEmpty() || line.length > 48) return false
        // 过滤掉以句号/逗号结尾的普通句子
        val last = line.last()
        if (last == '。' || last == '，' || last == ',' || last == '.' || last == '；') return false
        for (p in chapterPatterns) {
            if (p.matches(line)) return true
        }
        return false
    }

    fun parse(text: String): Parsed {
        val chapters = findChapters(text)
        val chunks = buildChunks(text, chapters)
        return Parsed(text, "", chapters, chunks)
    }

    private fun findChapters(text: String): List<Chapter> {
        val found = ArrayList<Chapter>()
        var lineStart = 0
        val n = text.length
        while (lineStart < n) {
            var lineEnd = text.indexOf('\n', lineStart)
            if (lineEnd < 0) lineEnd = n
            val raw = text.substring(lineStart, lineEnd).trim()
            if (raw.isNotEmpty() && isChapterTitle(raw)) {
                // 相邻标题至少间隔 120 字，避免正文误判
                val last = found.lastOrNull()
                if (last == null || lineStart - last.start >= 120) {
                    found.add(Chapter(raw, lineStart))
                }
            }
            lineStart = lineEnd + 1
        }
        if (found.isEmpty()) {
            return listOf(Chapter("正文", 0))
        }
        if (found[0].start > 0) {
            found.add(0, Chapter("正文", 0))
        }
        return found
    }

    private fun buildChunks(text: String, chapters: List<Chapter>): List<Chunk> {
        val out = ArrayList<Chunk>(chapters.size + 8)
        for (i in chapters.indices) {
            val ch = chapters[i]
            val end = if (i + 1 < chapters.size) chapters[i + 1].start else text.length
            if (end <= ch.start) {
                out.add(Chunk(i, ch.title, ch.start, ch.start, true))
                continue
            }
            var s = ch.start
            var first = true
            while (s < end) {
                var e = minOf(s + CHUNK_SIZE, end)
                if (e < end) {
                    // 回退到换行处，避免把段落切断
                    val nl = text.lastIndexOf('\n', e - 1)
                    if (nl > s + CHUNK_SIZE / 2) e = nl + 1
                }
                out.add(Chunk(i, ch.title, s, e, first))
                s = e
                first = false
            }
        }
        return out
    }
}
