package com.inkreader.app.tts.provider

import com.inkreader.app.tts.TtsAudio
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.tts.TtsSynthesisRequest
import com.inkreader.app.tts.TtsVoice
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Amazon Polly（SigV4 签名）。
 * apiKey = Access Key ID，secretKey = Secret Access Key，region = 如 ap-northeast-1。
 *
 * 这里实现了一个精简的 AWS Signature V4（仅 Polly 的 POST /v1/speech 所需）。
 */
internal class AwsPollyTtsProvider : TtsProvider {
    override val type = TtsProviderType.AwsPolly

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> = PRESET_VOICES

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        require(engine.apiKey.isNotBlank()) { "AWS Access Key ID 不能为空" }
        require(engine.secretKey.isNotBlank()) { "AWS Secret Access Key 不能为空" }
        val region = engine.region.ifBlank { "ap-northeast-1" }
        val voiceId = request.voiceId.ifBlank { "Zhiyu" }
        val engineType = engine.model.ifBlank { "standard" }
        val format = request.format.lowercase().ifBlank { "mp3" }

        // Polly 只接受 SSML 或纯文本；用 JSON body。
        val body = buildString {
            append("{")
            append("\"Text\":").append(org.json.JSONObject.quote(request.text)).append(",")
            append("\"TextType\":\"text\",")
            append("\"VoiceId\":").append(org.json.JSONObject.quote(voiceId)).append(",")
            append("\"Engine\":").append(org.json.JSONObject.quote(engineType)).append(",")
            append("\"OutputFormat\":").append(org.json.JSONObject.quote(format))
            append("}")
        }
        val host = "polly.$region.amazonaws.com"
        val url = "https://$host/v1/speech"
        val amzDate = DATE_FORMAT.format(Date())
        val dateStamp = amzDate.substring(0, 8)
        val service = "polly"
        val canonicalUri = "/v1/speech"
        val canonicalQuery = ""
        val canonicalHeaders = "content-type:application/json\nhost:$host\nx-amz-date:$amzDate\n"
        val signedHeaders = "content-type;host;x-amz-date"
        val payloadHash = sha256Hex(body.toByteArray(Charsets.UTF_8))
        val canonicalRequest = listOf("POST", canonicalUri, canonicalQuery, canonicalHeaders,
            signedHeaders, payloadHash).joinToString("\n")
        val scope = "$dateStamp/$region/$service/aws4_request"
        val stringToSign = listOf("AWS4-HMAC-SHA256", amzDate, scope, sha256Hex(canonicalRequest.toByteArray()))
            .joinToString("\n")
        val signingKey = hmacSha256(
            hmacSha256(
                hmacSha256(
                    hmacSha256("AWS4${engine.secretKey}".toByteArray(Charsets.UTF_8), dateStamp),
                    region),
                service),
            "aws4_request")
        val signature = hmacHex(signingKey, stringToSign)
        val authorization = "AWS4-HMAC-SHA256 Credential=${engine.apiKey}/$scope, " +
            "SignedHeaders=$signedHeaders, Signature=$signature"

        val req = Request.Builder()
            .url(url)
            .header("Authorization", authorization)
            .header("Content-Type", "application/json")
            .header("X-Amz-Date", amzDate)
            .post(body.toRequestBody(JSON))
            .build()

        return ttsHttpClient.newCall(req).execute().use { resp ->
            val bytes = resp.requireSuccess("AWS Polly").body.bytesOrEmpty()
            require(bytes.isNotEmpty()) { "AWS Polly 未返回音频数据" }
            TtsAudio(bytes, format)
        }
    }

    private fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun hmacHex(key: ByteArray, data: String): String =
        hmacSha256(key, data).joinToString("") { "%02x".format(it) }

    private fun sha256Hex(data: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) }

    private companion object {
        val JSON = "application/json".toMediaType()
        val DATE_FORMAT = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val PRESET_VOICES = listOf(
            TtsVoice("Zhiyu", "知玉 · 中文女声"),
            TtsVoice("Joanna", "Joanna · 英文女声"),
            TtsVoice("Matthew", "Matthew · 英文男声"),
        )
    }
}
