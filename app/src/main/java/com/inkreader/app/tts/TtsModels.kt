package com.inkreader.app.tts

import org.json.JSONObject

/**
 * 云端 TTS 引擎类型。
 *
 * 覆盖了 Legado with MD3 支持的全部云端 Provider，并额外保留 [HttpCustom] 用于
 * 「书源式」自定义在线朗读接口（url + JS 规则），以及 [System] 表示系统内置引擎。
 */
enum class TtsProviderType(val storageValue: String, val label: String) {
    System("system", "系统内置"),
    HttpCustom("http_custom", "自定义 HTTP 接口"),
    OpenAiSpeech("openai_speech", "OpenAI Speech"),
    GeminiTts("gemini_tts", "Google Gemini TTS"),
    Mimo("mimo", "MiMo"),
    FishAudio("fish_audio", "Fish Audio"),
    AzureSpeech("azure_speech", "Azure 语音"),
    AlibabaCloud("alibaba_cloud", "阿里云百炼"),
    AwsPolly("aws_polly", "AWS Polly"),
    Volcengine("volcengine", "火山引擎"),
    BreezeTts("breeze_tts", "Breeze TTS");

    companion object {
        fun fromStorage(value: String?): TtsProviderType =
            entries.firstOrNull { it.storageValue == value } ?: System
    }
}

/**
 * 一条云端 TTS 引擎配置。
 *
 * 字段设计对齐 Legado 的 CloudTtsEngine：baseUrl / apiKey / secretKey / region /
 * appId / model 全部可选，不同 Provider 按需取用；optionsJson 存放 Provider 特有
 * 参数（如 Fish Audio 的 reference_id、Breeze 的自定义音色等）。
 */
data class TtsEngine(
    val id: String,
    val name: String,
    val provider: TtsProviderType,
    val baseUrl: String = "",
    val apiKey: String = "",
    val secretKey: String = "",
    val region: String = "",
    val appId: String = "",
    val model: String = "",
    val voiceId: String = "",
    val optionsJson: String = "{}",
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val options: JSONObject
        get() = runCatching { JSONObject(optionsJson) }.getOrDefault(JSONObject())

    companion object {
        fun new(provider: TtsProviderType, name: String? = null): TtsEngine = TtsEngine(
            id = "tts_${System.currentTimeMillis()}_${(Math.random() * 1000).toInt()}",
            name = name ?: provider.label,
            provider = provider,
            model = provider.defaultModel,
            baseUrl = provider.defaultBaseUrl
        )
    }
}

/** 音色描述。 */
data class TtsVoice(
    val id: String,
    val displayName: String,
    val locale: String = "",
    val gender: String = "",
    val styles: List<String> = emptyList()
)

/** 一次合成请求。 */
data class TtsSynthesisRequest(
    val text: String,
    val voiceId: String,
    val locale: String = "",
    val style: String = "",
    val instructions: String = "",
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val format: String = "mp3",
    val sampleRate: Int? = null
)

/** 合成得到的音频。 */
data class TtsAudio(
    val bytes: ByteArray,
    val format: String,
    val sampleRate: Int? = null
)

/** 朗读偏好（全局）。 */
data class ReadAloudPreferences(
    val engineId: String = TtsEngineStore.SYSTEM_ENGINE_ID,
    val voiceId: String = "",
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val autoNextChapter: Boolean = false,
    val readChunkSize: Int = 150,
    /** 预合成缓冲池大小：1 条在播 + 最多 bufferSize 条已合成待播。范围 3~10。 */
    val bufferSize: Int = DEFAULT_BUFFER_SIZE,
    /** 手动翻页离开朗读位置时是否自动暂停朗读（回顾前文时不打扰）。 */
    val pauseOnManualTurn: Boolean = false
) {
    fun toJson(): String = JSONObject().apply {
        put("engineId", engineId)
        put("voiceId", voiceId)
        put("speed", speed.toDouble())
        put("pitch", pitch.toDouble())
        put("autoNextChapter", autoNextChapter)
        put("readChunkSize", readChunkSize)
        put("bufferSize", bufferSize.coerceIn(MIN_BUFFER_SIZE, MAX_BUFFER_SIZE))
        put("pauseOnManualTurn", pauseOnManualTurn)
    }.toString()

    companion object {
        const val MIN_BUFFER_SIZE = 3
        const val MAX_BUFFER_SIZE = 10
        const val DEFAULT_BUFFER_SIZE = 3

        fun fromJson(json: String): ReadAloudPreferences = runCatching {
            val o = JSONObject(json)
            ReadAloudPreferences(
                engineId = o.optString("engineId", TtsEngineStore.SYSTEM_ENGINE_ID),
                voiceId = o.optString("voiceId", ""),
                speed = o.optDouble("speed", 1.0).toFloat(),
                pitch = o.optDouble("pitch", 1.0).toFloat(),
                autoNextChapter = o.optBoolean("autoNextChapter", false),
                readChunkSize = o.optInt("readChunkSize", 150).coerceIn(40, 300),
                bufferSize = o.optInt("bufferSize", DEFAULT_BUFFER_SIZE)
                    .coerceIn(MIN_BUFFER_SIZE, MAX_BUFFER_SIZE),
                pauseOnManualTurn = o.optBoolean("pauseOnManualTurn", false)
            )
        }.getOrDefault(ReadAloudPreferences())
    }
}

/** Provider 的默认模型与接口地址，供新建引擎时预填。 */
val TtsProviderType.defaultModel: String
    get() = when (this) {
        TtsProviderType.OpenAiSpeech -> "gpt-4o-mini-tts"
        TtsProviderType.GeminiTts -> "gemini-2.5-flash-preview-tts"
        TtsProviderType.Mimo -> "mimo-v2-tts"
        TtsProviderType.FishAudio -> "speech-1.5"
        TtsProviderType.AzureSpeech -> ""
        TtsProviderType.AlibabaCloud -> "qwen-tts-latest"
        TtsProviderType.AwsPolly -> ""
        TtsProviderType.Volcengine -> "voice_creation"
        TtsProviderType.BreezeTts -> "breeze-tts"
        TtsProviderType.System, TtsProviderType.HttpCustom -> ""
    }

val TtsProviderType.defaultBaseUrl: String
    get() = when (this) {
        TtsProviderType.OpenAiSpeech -> "https://api.openai.com/v1"
        TtsProviderType.GeminiTts -> "https://generativelanguage.googleapis.com/v1beta"
        TtsProviderType.Mimo -> "https://api.mimo.ai/v1"
        TtsProviderType.FishAudio -> "https://api.fish.audio/v1"
        TtsProviderType.AlibabaCloud -> "https://dashscope.aliyuncs.com/api/v1"
        TtsProviderType.BreezeTts -> "https://api.breeze.ai/v1"
        TtsProviderType.Volcengine -> "https://openspeech.bytedance.com/api/v1"
        else -> ""
    }

val TtsProviderType.audioFormats: List<String>
    get() = when (this) {
        TtsProviderType.OpenAiSpeech -> listOf("mp3", "opus", "aac", "flac", "wav", "pcm")
        TtsProviderType.FishAudio -> listOf("mp3", "wav", "opus")
        TtsProviderType.AlibabaCloud -> listOf("mp3", "wav", "pcm")
        TtsProviderType.Volcengine -> listOf("mp3", "ogg_opus", "wav", "pcm")
        else -> listOf("mp3")
    }
