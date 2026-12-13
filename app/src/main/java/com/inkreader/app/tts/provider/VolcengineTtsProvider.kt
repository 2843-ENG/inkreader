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
import java.util.UUID

/**
 * 火山引擎语音合成（v1 TTS，大模型音色）。
 * apiKey = Access Token，appId = App ID，optionsJson 里可填 cluster。
 */
internal class VolcengineTtsProvider : TtsProvider {
    override val type = TtsProviderType.Volcengine

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> = PRESET_VOICES

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "火山引擎 Access Token 不能为空" }
        require(engine.appId.isNotBlank()) { "火山引擎 App ID 不能为空" }
        val cluster = engine.options.optString("cluster").ifBlank { "volcano_tts" }
        val voice = request.voiceId.ifBlank { "BV001_streaming" }
        val format = request.format.lowercase().ifBlank { "mp3" }

        val body = JSONObject().apply {
            put("app", JSONObject()
                .put("appid", engine.appId)
                .put("token", "access_token")
                .put("cluster", cluster))
            put("user", JSONObject().put("uid", "inkreader"))
            put("audio", JSONObject()
                .put("voice_type", voice)
                .put("encoding", format)
                .put("speed_ratio", request.speed.toDouble())
                .put("volume_ratio", 1.0))
            put("request", JSONObject()
                .put("reqid", UUID.randomUUID().toString())
                .put("text", request.text)
                .put("text_type", "plain"))
        }

        val base = engine.baseUrl.ifBlank { "https://openspeech.bytedance.com" }.trimEnd('/')
        val req = Request.Builder()
            .url("$base/api/v1/tts")
            .header("Authorization", "Bearer;${engine.apiKey}")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()

        return ttsHttpClient.newCall(req).execute().use { resp ->
            val text = resp.requireSuccess("火山引擎 TTS").body.stringOrEmpty()
            val root = runCatching { JSONObject(text) }.getOrElse { error("火山 TTS 返回格式错误") }
            val code = root.optInt("code", -1)
            require(code == 3000) { "火山 TTS 错误：${root.optString("message")}" }
            val b64 = root.optString("data", "")
            require(b64.isNotBlank()) { "火山 TTS 未返回音频数据" }
            TtsAudio(decodeBase64(b64), format)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val PRESET_VOICES = listOf(
            TtsVoice("BV001_streaming", "通用女声"),
            TtsVoice("BV002_streaming", "通用男声"),
            TtsVoice("BV700_streaming", "情感女声"),
            TtsVoice("BV705_streaming", "阳光青年"),
        )
    }
}
