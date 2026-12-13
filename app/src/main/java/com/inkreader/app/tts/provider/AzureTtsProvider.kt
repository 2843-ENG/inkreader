package com.inkreader.app.tts.provider

import com.inkreader.app.tts.TtsAudio
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.tts.TtsSynthesisRequest
import com.inkreader.app.tts.TtsVoice
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Azure Cognitive Services 语音合成（SSML）。
 * region 填 "eastasia" / "chinaeast2" 等；密钥放 apiKey。
 */
internal class AzureTtsProvider : TtsProvider {
    override val type = TtsProviderType.AzureSpeech

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> = PRESET_VOICES

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "Azure 语音密钥不能为空" }
        val region = engine.region.ifBlank { "eastasia" }
        val voice = request.voiceId.ifBlank { "zh-CN-XiaoxiaoNeural" }
        val format = when (request.format.lowercase()) {
            "wav" -> "riff-24khz-16bit-mono-pcm"
            else -> "audio-24khz-48kbitrate-mono-mp3"
        }
        val ratePct = ((request.speed - 1f) * 100).toInt()
        val rate = if (ratePct == 0) "0%" else "${if (ratePct > 0) "+" else ""}$ratePct%"
        val pitchPct = ((request.pitch - 1f) * 100).toInt()
        val pitch = if (pitchPct == 0) "0%" else "${if (pitchPct > 0) "+" else ""}$pitchPct%"

        val ssml = buildString {
            append("<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/Synthesis\" ")
            append("xml:lang=\"zh-CN\">")
            append("<voice name=\"${voice.escapeXml()}\">")
            append("<prosody rate=\"$rate\" pitch=\"$pitch\">")
            append(request.text.escapeXml())
            append("</prosody></voice></speak>")
        }

        val req = Request.Builder()
            .url("https://$region.tts.speech.microsoft.com/cognitiveservices/v1")
            .header("Ocp-Apim-Subscription-Key", engine.apiKey)
            .header("Content-Type", "application/ssml+xml")
            .header("X-Microsoft-OutputFormat", format)
            .header("User-Agent", "InkReader")
            .post(ssml.toRequestBody(SSML))
            .build()

        return ttsHttpClient.newCall(req).execute().use { resp ->
            val bytes = resp.requireSuccess("Azure 语音").body.bytesOrEmpty()
            require(bytes.isNotEmpty()) { "Azure 语音未返回音频数据" }
            TtsAudio(bytes, if (format.startsWith("riff")) "wav" else "mp3")
        }
    }

    private companion object {
        val SSML = "application/ssml+xml".toMediaType()
        val PRESET_VOICES = listOf(
            TtsVoice("zh-CN-XiaoxiaoNeural", "晓晓 · 女声"),
            TtsVoice("zh-CN-YunxiNeural", "云希 · 男声"),
            TtsVoice("zh-CN-YunjianNeural", "云健 · 男声"),
            TtsVoice("zh-CN-XiaoyiNeural", "晓伊 · 女声"),
            TtsVoice("zh-CN-YunyangNeural", "云扬 · 新闻"),
            TtsVoice("zh-CN-liaoning-XiaobeiNeural", "晓北 · 东北话"),
            TtsVoice("zh-CN-shaanxi-XiaoniNeural", "晓妮 · 陕西话"),
            TtsVoice("zh-HK-HiuGaaiNeural", "曉佳 · 粤语女声"),
            TtsVoice("zh-TW-HsiaoChenNeural", "曉臻 · 台湾女声"),
            TtsVoice("en-US-JennyNeural", "Jenny · 英文女声"),
        )
    }
}
