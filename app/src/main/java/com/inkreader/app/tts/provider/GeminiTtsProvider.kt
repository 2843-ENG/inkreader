package com.inkreader.app.tts.provider

import com.inkreader.app.tts.TtsAudio
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.tts.TtsSynthesisRequest
import com.inkreader.app.tts.TtsVoice
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Google Gemini TTS（多说话人预览模型）。
 *
 * 请求 :generateContent，返回 inlineData（base64 裸 PCM 24kHz），这里包成 WAV。
 * 音色通过 speechConfig / voiceConfig / prebuiltVoiceConfig.voiceName 指定。
 */
internal class GeminiTtsProvider : TtsProvider {
    override val type = TtsProviderType.GeminiTts

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> =
        VOICES.map { TtsVoice(it, it.replaceFirstChar(Char::uppercase)) }

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "Gemini API Key 不能为空" }
        val model = engine.model.ifBlank { "gemini-2.5-flash-preview-tts" }
        val voice = request.voiceId.ifBlank { "Kore" }

        val speechConfig = JSONObject().apply {
            put("voiceConfig", JSONObject().put(
                "prebuiltVoiceConfig", JSONObject().put("voiceName", voice)
            ))
        }
        val body = JSONObject().apply {
            put("contents", org.json.JSONArray().put(
                JSONObject().put("role", "user").put("parts", org.json.JSONArray().put(
                    JSONObject().put("text", request.text)
                ))
            ))
            put("generationConfig", JSONObject()
                .put("responseModalities", org.json.JSONArray().put("AUDIO"))
                .put("speechConfig", speechConfig))
        }

        val base = engine.baseUrl.ifBlank { "https://generativelanguage.googleapis.com/v1beta" }
            .trimEnd('/')
        val url = "$base/models/$model:generateContent".toHttpUrl().newBuilder()
            .addQueryParameter("key", engine.apiKey)
            .build()

        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(JSON))
            .build()

        val text = ttsHttpClient.newCall(req).execute().use { resp ->
            resp.requireSuccess("Gemini TTS").body.stringOrEmpty()
        }
        val root = runCatching { JSONObject(text) }.getOrElse { error("Gemini TTS 返回格式错误") }
        val data = runCatching {
            root.getJSONArray("candidates")
                .getJSONObject(0).getJSONObject("content")
                .getJSONArray("parts").getJSONObject(0)
                .getJSONObject("inlineData").getString("data")
        }.getOrElse { error("Gemini TTS 未返回音频数据：${TtsErrorSanitizer.sanitize(text)}") }

        val pcm = decodeBase64(data)
        val wav = pcm16MonoToWav(pcm, 24000)
        return TtsAudio(wav, "wav", 24000)
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val VOICES = listOf(
            "Kore", "Aoede", "Leda", "Orus", "Zephyr",
            "Puck", "Charon", "Fenrir", "Atlas", "Iapetus",
        )
    }
}
