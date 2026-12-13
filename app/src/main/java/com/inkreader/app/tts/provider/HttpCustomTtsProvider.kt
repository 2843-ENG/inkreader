package com.inkreader.app.tts.provider

import com.inkreader.app.tts.TtsAudio
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.tts.TtsSynthesisRequest
import com.inkreader.app.tts.TtsVoice
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 自定义 HTTP TTS —— 对齐 legado-with-MD3 的「在线朗读引擎」(HttpTTS)。
 *
 * 配置打包成 JSON 存在 [TtsEngine.baseUrl]，字段与 HttpTTS 同名：
 * ```
 * {
 *   "url": "https://api.example.com/tts?text={{speakText}}&speed={{speakSpeed}}",
 *   "contentType": "audio/mpeg",       // 期望的响应 MIME（可选，用于校验/识别音频）
 *   "concurrentRate": "0",
 *   "loginUrl": "", "loginUi": "", "header": "{\"Authorization\":\"Bearer xxx\"}",
 *   "jsLib": "", "loginCheckJs": "", "speed": 5   // 源级语速 0..80，{{speakSpeed}} = speed + 5
 * }
 * ```
 *
 * url 支持 Legado 的「URL + 逗号后的选项 JSON」写法：
 * `https://.../tts,{"method":"POST","headers":{...},"body":{"text":"{{speakText}}"}}`
 *
 * 变量：`{{speakText}}`（URL 编码文本）、`{{speakTextRaw}}`（原文）、
 * `{{speakSpeed}}`（源级语速，= 配置里的 speed + 5，与 Legado 一致）。
 */
internal class HttpCustomTtsProvider : TtsProvider {
    override val type = TtsProviderType.HttpCustom

    override suspend fun fetchVoices(engine: TtsEngine): List<TtsVoice> {
        // Legado 的在线朗读引擎音色由源脚本/目录提供，此处无静态列表。
        return emptyList()
    }

    override suspend fun synthesize(engine: TtsEngine, request: TtsSynthesisRequest): TtsAudio {
        val cfg = runCatching { JSONObject(engine.baseUrl) }
            .getOrElse { error("HTTP 朗读配置不是合法的 JSON") }
        val urlRule = cfg.optString("url").ifBlank { error("HTTP 朗读缺少 url") }
        val expectMime = cfg.optString("contentType", "").trim()
        val speedSrc = cfg.optInt("speed", 5).coerceIn(0, 80) + 5 // Legado: speakSpeed = source.speed + 5

        // 1) 拆出 URL 本体与逗号后的选项 JSON（Legado UrlOption）
        val (rawUrl, option) = splitUrlOption(urlRule)
        // 2) 解析 {{...}} 变量（Legado 内嵌表达式）
        val encoded = java.net.URLEncoder.encode(request.text, "UTF-8")
        val fillVars: (String) -> String = { s -> fillVars(s, request.text, encoded, speedSrc) }
        val url = fillVars(rawUrl)

        // 3) 请求头：源的 header 字段 + URL 选项里的 headers
        val headers = Headers.Builder().apply {
            cfg.optString("header", "").takeIf { it.isNotBlank() }?.let { h ->
                runCatching {
                    val ho = JSONObject(h)
                    ho.keys().forEach { k -> add(k, fillVars(ho.optString(k), request.text, encoded, speedSrc)) }
                }
            }
            option?.optJSONObject("headers")?.let { ho ->
                ho.keys().forEach { k -> add(k, fillVars(ho.optString(k), request.text, encoded, speedSrc)) }
            }
        }.build()

        // 4) 方法 / body：Legado 默认 GET，可用选项 JSON 指定 POST + body
        val method = option?.optString("method", "GET")?.uppercase() ?: "GET"
        val bodyObj = option?.opt("body")
        val body: RequestBody? = when {
            method == "GET" || bodyObj == null -> null
            bodyObj is JSONObject -> buildBody(bodyObj, request.text, encoded, speedSrc, headers)
            else -> fillVars(bodyObj.toString(), request.text, encoded, speedSrc)
                .toRequestBody(mediaTypeOf(headers["Content-Type"]))
        }

        val builder = Request.Builder().url(url.toHttpUrl()).headers(headers)
        when (method) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            "PUT" -> builder.put(body ?: ByteArray(0).toRequestBody(null))
            else -> builder.post(body ?: ByteArray(0).toRequestBody(null))
        }
        val req = builder.build()

        return ttsHttpClient.newCall(req).execute().use { resp ->
            val actualMime = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
            // Legado：JSON / text 响应视为服务器报错，把正文作为错误信息（脱敏后）
            if (actualMime == "application/json" || actualMime.startsWith("text/")) {
                val detail = TtsErrorSanitizer.sanitize(resp.body?.stringOrEmpty())
                error("TTS 服务器返回错误：$detail")
            }
            val good = resp.requireSuccess("HTTP 朗读")
            val bytes = good.body.bytesOrEmpty()
            require(bytes.isNotEmpty()) { "HTTP 朗读未返回音频数据" }
            TtsAudio(bytes, audioFormatOf(expectMime.ifBlank { actualMime }))
        }
    }

    /**
     * 解析 Legado 的 {{...}} 内嵌表达式。支持：
     * speakText / speakTextRaw / speakSpeed / java.encodeURI(speakText) 及其常见别名。
     * 未知表达式留空，绝不把 "{{...}}" 原样发给 TTS 念出来。
     */
    private fun fillVars(text: String, raw: String, encoded: String, speed: Int): String =
        VARIABLE_PATTERN.replace(text) { m ->
            when (m.groupValues[1].trim()) {
                "speakText" -> encoded
                "speakTextRaw", "java.decodeURI(speakText)" -> raw
                "speakSpeed" -> speed.toString()
                "java.encodeURI(speakText)", "java.encodeURI(speakText,\"UTF-8\")",
                "java.encodeURI(speakText, 'UTF-8')", "encodeURIComponent(speakText)" -> encoded
                else -> ""
            }
        }

    private fun splitUrlOption(rule: String): Pair<String, JSONObject?> {
        // Legado 用 "\\s*,\\s*(?=\\{)"：只在「逗号后跟 {」处切，避免误伤 URL 里的逗号
        val regex = Regex("""\s*,\s*(?=\{)""")
        val match = regex.find(rule) ?: return rule.trim() to null
        val urlPart = rule.substring(0, match.range.first).trim()
        val optPart = rule.substring(match.range.last + 1).trim()
        val opt = runCatching { JSONObject(optPart) }.getOrNull()
        return urlPart to opt
    }

    private fun buildBody(
        obj: JSONObject,
        raw: String,
        encoded: String,
        speed: Int,
        headers: Headers,
    ): RequestBody {
        val ct = headers["Content-Type"].orEmpty()
        val form = FormBody.Builder()
        val json = JSONObject()
        obj.keys().forEach { k ->
            val v = fillVars(obj.optString(k), raw, encoded, speed)
            form.add(k, v)
            json.put(k, v)
        }
        return if (ct.contains("json", ignoreCase = true)) {
            json.toString().toRequestBody(mediaTypeOf(ct))
        } else if (ct.isNotBlank()) {
            json.toString().toRequestBody(ct.toMediaType())
        } else {
            form.build() // Legado：无 Content-Type 的普通 body 按表单提交
        }
    }

    private fun mediaTypeOf(contentType: String?) =
        (contentType?.takeIf { it.isNotBlank() } ?: "application/json").toMediaType()

    private fun audioFormatOf(mime: String): String = when {
        mime.contains("wav", ignoreCase = true) -> "wav"
        mime.contains("ogg", ignoreCase = true) -> "ogg"
        mime.contains("opus", ignoreCase = true) -> "opus"
        mime.contains("aac", ignoreCase = true) -> "aac"
        mime.contains("flac", ignoreCase = true) -> "flac"
        else -> "mp3"
    }

    private companion object {
        val VARIABLE_PATTERN = Regex("""\{\{([^{}]+)\}\}""")
    }
}
