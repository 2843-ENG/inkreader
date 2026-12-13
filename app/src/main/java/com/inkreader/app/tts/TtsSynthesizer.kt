package com.inkreader.app.tts

import com.inkreader.app.tts.provider.TtsProviderRegistry
import java.io.File

/**
 * TTS 合成门面：负责「引擎 → Provider → 音频文件」的完整链路。
 *
 * 朗读管理器只跟它打交道，不感知具体 Provider 的实现细节。
 */
class TtsSynthesizer internal constructor(
    private val store: TtsEngineStore,
    private val registry: TtsProviderRegistry = TtsProviderRegistry(),
) {

    /** 当前可用的云端引擎列表。 */
    fun cloudEngines(): List<TtsEngine> = store.engines.value.filter { it.enabled }

    /** 拉取某个引擎的音色列表。 */
    suspend fun voices(engine: TtsEngine): List<TtsVoice> =
        registry.get(engine.provider).fetchVoices(store.decrypted(engine))

    suspend fun searchVoices(engine: TtsEngine, query: String): List<TtsVoice> =
        registry.get(engine.provider).searchVoices(store.decrypted(engine), query)

    /** 合成一段文本，写入缓存文件，返回文件。 */
    suspend fun synthesizeToFile(
        engine: TtsEngine,
        request: TtsSynthesisRequest,
        output: File,
    ): Boolean {
        val audio = registry.get(engine.provider).synthesize(store.decrypted(engine), request)
        output.parentFile?.mkdirs()
        output.writeBytes(audio.bytes)
        return output.length() > 0
    }
}

/**
 * 按自然段切分朗读文本。
 *
 * 阅读器 getVisibleText() 用换行拼接段落，所以这里优先按空行/换行切出自然段；
 * 只有当一个自然段超过 [maxLen] 时，才在段内按标点二次切分作为兜底。
 * 这样绝大多数情况一段 = 一个自然段，语义完整、也便于预合成缓冲。
 */
object SpeechSegmenter {

    private val SENTENCE_BREAKS = charArrayOf('。', '！', '？', '；', '.', '!', '?', ';')

    fun split(text: String, maxLen: Int = 150): List<String> {
        val normalized = text.replace("\r", "")
        val result = mutableListOf<String>()
        // 1) 先按换行切自然段（连续空行视为一个分隔）
        normalized.split('\n')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { paragraph ->
                if (paragraph.length <= maxLen) {
                    result.add(paragraph)
                } else {
                    // 2) 超长自然段按标点二次切分
                    result.addAll(splitLongParagraph(paragraph, maxLen))
                }
            }
        return result
    }

    private fun splitLongParagraph(paragraph: String, maxLen: Int): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        val len = paragraph.length
        while (start < len) {
            val hardEnd = (start + maxLen).coerceAtMost(len)
            var cut = hardEnd
            val searchFrom = (start + maxLen / 2).coerceAtMost(len - 1)
            var i = hardEnd - 1
            while (i >= searchFrom) {
                if (paragraph[i] in SENTENCE_BREAKS) {
                    cut = i + 1
                    break
                }
                i--
            }
            val piece = paragraph.substring(start, cut).trim()
            if (piece.isNotBlank()) out.add(piece)
            start = cut
        }
        return out
    }
}
