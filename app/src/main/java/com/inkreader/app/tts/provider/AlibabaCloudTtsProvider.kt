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
 * 阿里云百炼 DashScope qwen-tts（OpenAI 兼容 /audio/speech 端点）。
 * 支持 qwen-tts-latest（基础）与 qwen3-tts-instruct（情感指令）。
 */
internal class AlibabaCloudTtsProvider : TtsProvider {
    override val type = TtsProviderType.AlibabaCloud

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> = PRESET_VOICES

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "阿里云 DashScope API Key 不能为空" }
        val base = engine.baseUrl.ifBlank { "https://dashscope.aliyuncs.com/compatible-mode/v1" }
            .trimEnd('/')

        val body = JSONObject().apply {
            put("model", engine.model.ifBlank { "qwen-tts-latest" })
            put("input", JSONObject()
                .put("text", request.text)
                .put("voice", request.voiceId.ifBlank { "Cherry" }))
            val instr = request.instructions.takeIf { it.isNotBlank() }
            if (instr != null) put("instructions", instr)
        }

        val req = Request.Builder()
            .url("$base/audio/speech")
            .header("Authorization", "Bearer ${engine.apiKey}")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON))
            .build()

        val text = ttsHttpClient.newCall(req).execute().use { resp ->
            resp.requireSuccess("阿里云 TTS").body.stringOrEmpty()
        }
        // 兼容两种返回：直接音频字节 或 JSON {audio: {url/ data}}
        val root = runCatching { JSONObject(text) }.getOrNull()
        if (root != null) {
            val audioObj = root.optJSONObject("audio") ?: root
            val b64 = audioObj.optString("data", "")
            if (b64.isNotBlank()) {
                return TtsAudio(decodeBase64(b64), "wav", 24000)
            }
            val url = audioObj.optString("url", "")
            if (url.isNotBlank()) {
                val bytes = ttsHttpClient.newCall(Request.Builder().url(url).build())
                    .execute().use { it.body.bytesOrEmpty() }
                return TtsAudio(bytes, "wav", 24000)
            }
            error("阿里云 TTS 未返回音频数据")
        }
        return TtsAudio(text.toByteArray(Charsets.ISO_8859_1), "mp3")
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val PRESET_VOICES = listOf(
            TtsVoice("Cherry", " Cherry · 女声"),
            TtsVoice("Bella", "Bella · 女声"),
            TtsVoice("Ethan", "Ethan · 男声"),
            TtsVoice("Dylan", "Dylan · 男声"),
        )
    }
}
