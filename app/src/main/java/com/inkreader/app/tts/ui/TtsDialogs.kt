package com.inkreader.app.tts.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.tts.defaultBaseUrl
import com.inkreader.app.tts.defaultModel
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * 「自定义 HTTP 接口」字段，一比一对齐 legado-with-MD3 的 HttpTTS 实体：
 * name / url / contentType / concurrentRate / loginUrl / loginUi / header /
 * jsLib / loginCheckJs / speed。存进 TtsEngine 时打包成 JSON 放在 baseUrl。
 *
 * Legado 的在线朗读引擎不是一个「请求规则 JSON」，而是一段带 {{speakText}}
 * 等变量的 URL，外加上面这些附属字段——所以界面也按这些字段逐项显示。
 */
private data class HttpRuleFields(
    val url: String = "",
    val contentType: String = "",
    val concurrentRate: String = "0",
    val loginUrl: String = "",
    val loginUi: String = "",
    val header: String = "",
    val jsLib: String = "",
    val loginCheckJs: String = "",
    val speed: Int = 5,
)

private fun parseHttpRule(raw: String): HttpRuleFields {
    val o = runCatching { JSONObject(raw) }.getOrNull() ?: return HttpRuleFields()
    return HttpRuleFields(
        url = o.optString("url", ""),
        contentType = o.optString("contentType", ""),
        concurrentRate = o.optString("concurrentRate", "0"),
        loginUrl = o.optString("loginUrl", ""),
        loginUi = o.optString("loginUi", ""),
        header = o.optString("header", ""),
        jsLib = o.optString("jsLib", ""),
        loginCheckJs = o.optString("loginCheckJs", ""),
        speed = o.optInt("speed", 5).coerceIn(0, 80),
    )
}

private fun buildHttpRule(f: HttpRuleFields): String = JSONObject().apply {
    put("url", f.url.trim())
    put("contentType", f.contentType.trim())
    put("concurrentRate", f.concurrentRate.trim().ifBlank { "0" })
    put("loginUrl", f.loginUrl.trim())
    put("loginUi", f.loginUi.trim())
    put("header", f.header.trim())
    put("jsLib", f.jsLib.trim())
    put("loginCheckJs", f.loginCheckJs.trim())
    put("speed", f.speed.coerceIn(0, 80))
}.toString(2)

/** 新增/编辑云端 TTS 引擎配置。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EngineEditorDialog(
    initial: TtsEngine?,
    onDismiss: () -> Unit,
    onSave: (TtsEngine) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val isNew = initial == null
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var provider by remember { mutableStateOf(initial?.provider ?: TtsProviderType.OpenAiSpeech) }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: provider.defaultBaseUrl) }
    var apiKey by remember { mutableStateOf(initial?.apiKey ?: "") }
    var secretKey by remember { mutableStateOf(initial?.secretKey ?: "") }
    var region by remember { mutableStateOf(initial?.region ?: "") }
    var appId by remember { mutableStateOf(initial?.appId ?: "") }
    var model by remember { mutableStateOf(initial?.model ?: provider.defaultModel) }
    var voiceId by remember { mutableStateOf(initial?.voiceId ?: "") }
    var optionsJson by remember { mutableStateOf(initial?.optionsJson ?: "{}") }
    var expanded by remember { mutableStateOf(false) }

    // 自定义 HTTP 接口：按 Legado HttpTTS 字段逐项填写
    val initialHttpRule = remember {
        initial?.takeIf { it.provider == TtsProviderType.HttpCustom }?.baseUrl.orEmpty()
    }
    var httpFields by remember { mutableStateOf(parseHttpRule(initialHttpRule)) }

    val isHttpCustom = provider == TtsProviderType.HttpCustom
    val providers = TtsProviderType.entries.filter { it != TtsProviderType.System }
    val canSave = !isHttpCustom || httpFields.url.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "添加 TTS 引擎" else "编辑 TTS 引擎") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = provider.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("服务商 / 接口类型") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, true).fillMaxWidth(),
                        singleLine = true,
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        providers.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p.label) },
                                onClick = {
                                    provider = p
                                    if (p == TtsProviderType.HttpCustom) {
                                        httpFields = parseHttpRule("")
                                    } else {
                                        if (isNew || baseUrl.isBlank()) baseUrl = p.defaultBaseUrl
                                        if (isNew || model.isBlank()) model = p.defaultModel
                                    }
                                    expanded = false
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("名称（自定义）") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))

                if (isHttpCustom) {
                    Text(
                        "字段与 Legado「在线朗读引擎」一致。URL 里用 {{speakText}} 或 {{java.encodeURI(speakText)}} 代表要朗读的文字，{{speakSpeed}} 代表语速。",
                        fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = httpFields.url, onValueChange = { httpFields = httpFields.copy(url = it) },
                        label = { Text("URL *") },
                        placeholder = { Text("https://api.example.com/tts?text={{speakText}}") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("源级语速 ${httpFields.speed}（实际倍速 ${String.format("%.1f", (httpFields.speed + 5) / 10f)}）",
                        fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = httpFields.speed.toFloat(),
                        onValueChange = { httpFields = httpFields.copy(speed = it.roundToInt()) },
                        valueRange = 0f..80f, steps = 79,
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = httpFields.contentType,
                        onValueChange = { httpFields = httpFields.copy(contentType = it) },
                        label = { Text("Content-Type") }, singleLine = true,
                        placeholder = { Text("audio/mpeg") }, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = httpFields.concurrentRate,
                        onValueChange = { httpFields = httpFields.copy(concurrentRate = it) },
                        label = { Text("并发率（concurrentRate）") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = httpFields.header,
                        onValueChange = { httpFields = httpFields.copy(header = it) },
                        label = { Text("请求头（header）") },
                        placeholder = { Text("{\"Authorization\":\"Bearer xxx\"}") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = httpFields.loginUrl,
                        onValueChange = { httpFields = httpFields.copy(loginUrl = it) },
                        label = { Text("登录 URL（loginUrl）") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = httpFields.loginUi,
                        onValueChange = { httpFields = httpFields.copy(loginUi = it) },
                        label = { Text("登录 UI（loginUi）") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = httpFields.loginCheckJs,
                        onValueChange = { httpFields = httpFields.copy(loginCheckJs = it) },
                        label = { Text("登录检查 JS（loginCheckJs）") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = httpFields.jsLib,
                        onValueChange = { httpFields = httpFields.copy(jsLib = it) },
                        label = { Text("jsLib") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                } else {
                    OutlinedTextField(
                        value = baseUrl, onValueChange = { baseUrl = it },
                        label = { Text("接口地址 Base URL") },
                        modifier = Modifier.fillMaxWidth(), minLines = 1,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = apiKey, onValueChange = { apiKey = it },
                        label = { Text(providerKeyLabel(provider)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    if (provider in setOf(TtsProviderType.AwsPolly, TtsProviderType.Volcengine)) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = secretKey, onValueChange = { secretKey = it },
                            label = { Text("Secret / Token 密钥") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                        )
                    }
                    if (provider in setOf(TtsProviderType.AzureSpeech, TtsProviderType.AwsPolly)) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = region, onValueChange = { region = it },
                            label = { Text("区域（如 eastasia / ap-northeast-1）") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (provider == TtsProviderType.Volcengine) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = appId, onValueChange = { appId = it },
                            label = { Text("App ID") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = model, onValueChange = { model = it },
                        label = { Text("模型 / 合成引擎（可留空用默认）") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = voiceId, onValueChange = { voiceId = it },
                        label = { Text("默认音色 ID（可留空，稍后在音色里选）") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = optionsJson, onValueChange = { optionsJson = it },
                        label = { Text("高级参数（JSON，如 cluster / reference_id）") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    val e = (initial ?: TtsEngine.new(provider, name.ifBlank { provider.label })).copy(
                        name = name.ifBlank { provider.label },
                        provider = provider,
                        baseUrl = if (isHttpCustom) buildHttpRule(httpFields) else baseUrl.trim(),
                        apiKey = if (isHttpCustom) "" else apiKey.trim(),
                        secretKey = if (isHttpCustom) "" else secretKey.trim(),
                        region = if (isHttpCustom) "" else region.trim(),
                        appId = if (isHttpCustom) "" else appId.trim(),
                        model = if (isHttpCustom) "" else model.trim(),
                        voiceId = voiceId.trim(),
                        optionsJson = if (isHttpCustom) "{}" else optionsJson.trim().ifBlank { "{}" },
                        updatedAt = System.currentTimeMillis(),
                    )
                    onSave(e)
                },
            ) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

private fun providerKeyLabel(p: TtsProviderType): String = when (p) {
    TtsProviderType.AwsPolly -> "Access Key ID"
    TtsProviderType.Volcengine -> "Access Token"
    TtsProviderType.AzureSpeech -> "Speech Key"
    else -> "API Key"
}
