package com.inkreader.app.tts.provider

import com.inkreader.app.tts.TtsAudio
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.tts.TtsSynthesisRequest
import com.inkreader.app.tts.TtsVoice
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * OpenAI Speech / 任何 OpenAI 兼容的 /audio/speech 端点。
 * 兼容 gpt-4o-mini-tts（支持 instructions 情感控制）与 tts-1 / tts-1-hd。
 */
internal class OpenAiTtsProvider : TtsProvider {
    override val type = TtsProviderType.OpenAiSpeech

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> =
        VOICES.map { TtsVoice(it, it.replaceFirstChar(Char::uppercase)) }

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "OpenAI API Key 不能为空" }
        require(engine.model.isNotBlank()) { "OpenAI TTS 模型不能为空" }
        require(request.voiceId.isNotBlank()) { "请选择音色" }
        require(request.speed in 0.25f..4f) { "语速需在 0.25~4.0 之间" }

        val format = request.format.lowercase().ifBlank { "mp3" }
        require(format in FORMATS) { "不支持的音频格式：$format" }

        val instructions = listOfNotNull(
            request.style.takeIf { it.isNotBlank() },
            request.instructions.takeIf { it.isNotBlank() },
        ).joinToString(" ")

        val body = JSONObject().apply {
            put("model", engine.model)
            put("input", request.text)
            if (request.voiceId.startsWith("voice_")) {
                put("voice", JSONObject().put("id", request.voiceId))
            } else {
                put("voice", request.voiceId)
            }
            put("response_format", format)
            put("speed", request.speed.toDouble())
            if (instructions.isNotBlank() && !engine.model.startsWith("tts-1")) {
                put("instructions", instructions)
            }
        }

        val base = engine.baseUrl.ifBlank { "https://api.openai.com/v1" }.trimEnd('/')
        val endpoint = if (base.endsWith("/audio/speech")) base else "$base/audio/speech"
        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${engine.apiKey}")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()

        return ttsHttpClient.newCall(req).execute().use { resp ->
            val bytes = resp.requireSuccess("OpenAI TTS").body.bytesOrEmpty()
            require(bytes.isNotEmpty()) { "OpenAI TTS 未返回音频数据" }
            TtsAudio(bytes, format)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val FORMATS = setOf("mp3", "opus", "aac", "flac", "wav", "pcm")
        val VOICES = listOf(
            "alloy", "ash", "ballad", "coral", "echo", "fable", "nova", "onyx",
            "sage", "shimmer", "verse", "marin", "cedar",
        )
    }
}
