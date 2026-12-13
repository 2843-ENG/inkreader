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
 * Breeze TTS —— 音色目录由远端返回（Remote catalog）。
 * optionsJson 可填 custom_voices（JSON 数组，元素 {id,name}）。
 */
internal class BreezeTtsProvider : TtsProvider {
    override val type = TtsProviderType.BreezeTts

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> {
        val custom = engine.options.optJSONArray("custom_voices")
        if (custom != null && custom.length() > 0) {
            return buildList {
                for (i in 0 until custom.length()) {
                    val o = custom.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isNotBlank()) add(TtsVoice(id, o.optString("name").ifBlank { id }))
                }
            }
        }
        val key = engine.apiKey.ifBlank { return emptyList() }
        val base = engine.baseUrl.ifBlank { "https://api.breeze.ai" }.trimEnd('/')
        return runCatching {
            val req = Request.Builder()
                .url("$base/v1/voices")
                .header("Authorization", "Bearer $key")
                .build()
            ttsHttpClient.newCall(req).execute().use { resp ->
                val text = resp.body.stringOrEmpty()
                val arr = runCatching { JSONArray(text) }
                    .getOrElse { JSONObject(text).optJSONArray("voices") ?: JSONArray() }
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").ifBlank { o.optString("voice_id") }
                        if (id.isNotBlank()) add(TtsVoice(id, o.optString("name").ifBlank { id }))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "Breeze API Key 不能为空" }
        val base = engine.baseUrl.ifBlank { "https://api.breeze.ai" }.trimEnd('/')
        val format = request.format.lowercase().ifBlank { "mp3" }
        val body = JSONObject().apply {
            put("text", request.text)
            put("voice", request.voiceId)
            put("model", engine.model.ifBlank { "breeze-tts" })
            put("format", format)
            put("speed", request.speed.toDouble())
        }
        val req = Request.Builder()
            .url("$base/v1/tts")
            .header("Authorization", "Bearer ${engine.apiKey}")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()
        return ttsHttpClient.newCall(req).execute().use { resp ->
            val bytes = resp.requireSuccess("Breeze TTS").body.bytesOrEmpty()
            require(bytes.isNotEmpty()) { "Breeze TTS 未返回音频数据" }
            TtsAudio(bytes, format)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
