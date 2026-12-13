package com.inkreader.app.tts.provider

import com.inkreader.app.tts.TtsAudio
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.tts.TtsSynthesisRequest
import com.inkreader.app.tts.TtsVoice
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fish Audio TTS（声音克隆 / 情感语音）。
 *
 * - /v1/reference-audio/list 拉取自定义音色
 * - /v1/tts 合成；reference_id 通过 optionsJson 或 voiceId 传入
 */
internal class FishAudioTtsProvider : TtsProvider {
    override val type = TtsProviderType.FishAudio

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> {
        val key = engine.apiKey.ifBlank { return PRESET_VOICES }
        val base = engine.baseUrl.ifBlank { "https://api.fish.audio" }.trimEnd('/')
        val req = Request.Builder()
            .url("$base/v1/reference-audio/list?limit=100")
            .header("Authorization", "Bearer $key")
            .get()
            .build()
        return runCatching {
            ttsHttpClient.newCall(req).execute().use { resp ->
                val text = resp.body.stringOrEmpty()
                val items = JSONObject(text).optJSONArray("items") ?: JSONArray()
                buildList {
                    for (i in 0 until items.length()) {
                        val o = items.optJSONObject(i) ?: continue
                        val id = o.optString("id")
                        if (id.isNotBlank()) {
                            add(TtsVoice(id, o.optString("title").ifBlank { id }))
                        }
                    }
                }.ifEmpty { PRESET_VOICES }
            }
        }.getOrDefault(PRESET_VOICES)
    }

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "Fish Audio API Key 不能为空" }
        val referenceId = engine.options.optString("reference_id")
            .ifBlank { request.voiceId }
        val format = request.format.lowercase().ifBlank { "mp3" }

        val body = JSONObject().apply {
            put("text", request.text)
            put("format", format)
            put("model", engine.model.ifBlank { "speech-1.5" })
            if (referenceId.isNotBlank()) put("reference_id", referenceId)
            val speed = request.speed
            if (speed != 1f) {
                put("prosody", JSONObject()
                    .put("speed", speed.toDouble())
                    .put("volume", request.volumeFactor))
            }
            val emotion = engine.options.optString("emotion")
            if (emotion.isNotBlank()) put("emotion", emotion)
        }

        val base = engine.baseUrl.ifBlank { "https://api.fish.audio" }.trimEnd('/')
        val req = Request.Builder()
            .url("$base/v1/tts")
            .header("Authorization", "Bearer ${engine.apiKey}")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()

        return ttsHttpClient.newCall(req).execute().use { resp ->
            val bytes = resp.requireSuccess("Fish Audio").body.bytesOrEmpty()
            require(bytes.isNotEmpty()) { "Fish Audio 未返回音频数据" }
            TtsAudio(bytes, format)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val PRESET_VOICES = listOf(
            TtsVoice("", "默认音色（无需 reference_id）"),
        )
    }
}

private val TtsSynthesisRequest.volumeFactor: Double
    get() = pitch.coerceIn(0.5f, 2f).toDouble()
