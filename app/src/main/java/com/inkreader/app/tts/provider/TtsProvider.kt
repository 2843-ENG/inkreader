package com.inkreader.app.tts.provider

import com.inkreader.app.tts.TtsAudio
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.tts.TtsSynthesisRequest
import com.inkreader.app.tts.TtsVoice
import okhttp3.OkHttpClient
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * 云端 TTS Provider 抽象，签名与 Legado 的 CloudTtsProvider 一致：
 * 每个引擎实现音色列表 + 音频合成，注册表按类型分发。
 */
internal interface TtsProvider {
    val type: TtsProviderType

    /** 拉取（或返回内置）音色列表。 */
    suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice>

    /** 搜索音色。 */
    suspend fun searchVoices(engine: TtsEngine, query: String): List<TtsVoice> =
        fetchVoices(engine).filter { voice ->
            query.isBlank() ||
                voice.displayName.contains(query, ignoreCase = true) ||
                voice.locale.contains(query, ignoreCase = true) ||
                voice.id.contains(query, ignoreCase = true)
        }

    /** 合成音频。 */
    suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio
}

/** 按 Provider 类型分发的注册表。 */
internal class TtsProviderRegistry(
    providers: List<TtsProvider> = listOf(
        OpenAiTtsProvider(),
        GeminiTtsProvider(),
        FishAudioTtsProvider(),
        AzureTtsProvider(),
        AlibabaCloudTtsProvider(),
        AwsPollyTtsProvider(),
        VolcengineTtsProvider(),
        BreezeTtsProvider(),
        MimoTtsProvider(),
        HttpCustomTtsProvider(),
    ),
) {
    private val byType = providers.associateBy { it.type }

    fun get(type: TtsProviderType): TtsProvider =
        byType[type] ?: error("暂不支持的 TTS 引擎：${type.label}")
}

/** 云端请求专用客户端：长读超时，兼容慢速合成接口。 */
internal val ttsHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .readTimeout(300, TimeUnit.SECONDS)
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
}

/**
 * 错误信息脱敏：避免把 Authorization / api-key / sk- 等密钥泄漏到日志或界面。
 */
internal object TtsErrorSanitizer {
    private val bearer = Regex("""(?i)Bearer\s+[A-Za-z0-9:._\-+=/]+""")
    private val headerKey = Regex("""(?i)(api[-_]?key["']?\s*(?:=|:)\s*["']?)[A-Za-z0-9:._\-+=/]+""")
    private val prefixKey = Regex("""(?i)\b(?:sk|tp|ttp)-[A-Za-z0-9_\-]{4,}""")

    fun sanitize(raw: String?, maxLen: Int = 240): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ""
        return runCatching {
            text.replace(bearer, "Bearer ***")
                .replace(headerKey, "$1***")
                .replace(prefixKey, "***")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(maxLen)
        }.getOrElse { text.take(maxLen) }
    }
}

/** 把裸 PCM16 单声道数据包装成 WAV。 */
internal fun pcm16MonoToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
    val out = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
    out.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
    out.put("fmt ".toByteArray()).putInt(16).putShort(1.toShort()).putShort(1.toShort())
    out.putInt(sampleRate).putInt(sampleRate * 2).putShort(2.toShort()).putShort(16.toShort())
    out.put("data".toByteArray()).putInt(pcm.size).put(pcm)
    return out.array()
}

/** Base64（允许 URL-safe）解码，失败抛错。 */
internal fun decodeBase64(data: String): ByteArray =
    android.util.Base64.decode(data, android.util.Base64.DEFAULT)

/** XML 转义（Azure SSML 用）。 */
internal fun String.escapeXml(): String = buildString(length) {
    this@escapeXml.forEach { c ->
        append(when (c) {
            '&' -> "&amp;"
            '<' -> "&lt;"
            '>' -> "&gt;"
            '\"' -> "&quot;"
            '\'' -> "&apos;"
            else -> c
        })
    }
}

/** 安全读取响应体字节：空体返回空数组。 */
internal fun okhttp3.ResponseBody?.bytesOrEmpty(): ByteArray = this?.bytes() ?: ByteArray(0)

/** 安全读取响应体文本：空体返回空串。 */
internal fun okhttp3.ResponseBody?.stringOrEmpty(): String = this?.string() ?: ""

/** 读取响应体并在失败时抛出脱敏后的错误。 */
internal fun okhttp3.Response.requireSuccess(providerName: String): okhttp3.Response {
    if (isSuccessful) return this
    val raw = runCatching { body?.string() }.getOrDefault("")
    val detail = TtsErrorSanitizer.sanitize(raw)
    val suffix = detail.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
    error("$providerName 请求失败：HTTP $code$suffix")
}
