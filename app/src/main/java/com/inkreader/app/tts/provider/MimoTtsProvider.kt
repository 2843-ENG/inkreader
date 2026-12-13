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
 * 小米 MiMo TTS（OpenAI 兼容接口）。
 * 一些第三方分支（如 legado-with-MD3 的 mimo 分支）用它做多角色智能朗读。
 */
internal class MimoTtsProvider : TtsProvider {
    override val type = TtsProviderType.Mimo

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> = PRESET_VOICES

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "MiMo API Key 不能为空" }
        val base = engine.baseUrl.ifBlank { "https://api.mimo.ai/v1" }.trimEnd('/')
        val format = request.format.lowercase().ifBlank { "mp3" }
        val body = JSONObject().apply {
            put("model", engine.model.ifBlank { "mimo-v2-tts" })
            put("input", request.text)
            put("voice", request.voiceId.ifBlank { "default" })
            put("response_format", format)
            put("speed", request.speed.toDouble())
        }
        val req = Request.Builder()
            .url("$base/audio/speech")
            .header("Authorization", "Bearer ${engine.apiKey}")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()
        return ttsHttpClient.newCall(req).execute().use { resp ->
            val bytes = resp.requireSuccess("MiMo TTS").body.bytesOrEmpty()
            require(bytes.isNotEmpty()) { "MiMo TTS 未返回音频数据" }
            TtsAudio(bytes, format)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val PRESET_VOICES = listOf(TtsVoice("default", "默认音色"))
    }
}
