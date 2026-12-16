package com.inkreader.app.tts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.tts.ReadAloudManager
import com.inkreader.app.tts.TtsEngine
import com.inkreader.app.tts.TtsEngineStore
import com.inkreader.app.tts.TtsProviderType
import com.inkreader.app.ui.theme.SerifFamily

/**
 * TTS 引擎管理页。
 *
 * 支持：切换系统/云端引擎、增删改引擎、选择音色、试听、语速/音调。
 * 这里复刻了 Legado 的「朗读设置」核心能力，并针对 AI TTS 增加了模型/接口/密钥配置。
 */
@Composable
fun TtsSettingsScreen(
    manager: ReadAloudManager,
    onBack: () -> Unit,
) {
    val store = remember { manager.engineStore() }
    val engines by store.engines.collectAsStateWithLifecycle()
    val prefs by store.readAloud.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<TtsEngine?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // 顶栏
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                "语音朗读",
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = SerifFamily,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // ---- 引擎选择 ----
            SectionTitle("朗读引擎")
            EngineRow(
                name = "系统内置 TTS",
                subtitle = "离线可用 · 依赖系统语音数据",
                selected = prefs.engineId == TtsEngineStore.SYSTEM_ENGINE_ID,
                onClick = { store.updateReadAloud { it.copy(engineId = TtsEngineStore.SYSTEM_ENGINE_ID) } },
            )
            engines.forEach { engine ->
                EngineRow(
                    name = engine.name,
                    subtitle = "${engine.provider.label}${if (engine.model.isNotBlank()) " · ${engine.model}" else ""}",
                    selected = prefs.engineId == engine.id,
                    enabled = engine.enabled,
                    onClick = { store.updateReadAloud { it.copy(engineId = engine.id) } },
                    onEdit = { editing = engine },
                    onToggle = { store.setEnabled(engine.id, !engine.enabled) },
                )
            }
            TextButton(onClick = { showAdd = true }) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("添加云端 / AI 引擎")
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(12.dp))

            // ---- 语速 / 音调 ----
            SectionTitle("语速与音调")
            SettingSlider("语速", prefs.speed, 0.5f..2f) {
                store.updateReadAloud { p -> p.copy(speed = it) }
            }
            SettingSlider("音调", prefs.pitch, 0.5f..2f) {
                store.updateReadAloud { p -> p.copy(pitch = it) }
            }
            Spacer(Modifier.height(4.dp))
            Text("每段字数（越小越快出声，本地 TTS 建议 60~120）",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = prefs.readChunkSize.toFloat(),
                    onValueChange = { v -> store.updateReadAloud { p -> p.copy(readChunkSize = v.toInt()) } },
                    valueRange = 40f..300f,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text("${prefs.readChunkSize} 字", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp, modifier = Modifier.width(52.dp))
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(12.dp))

            // ---- 预合成缓冲池 ----
            SectionTitle("缓冲池大小")
            Text("提前合成的段数，越大越流畅、占用内存/显存越多（3~10 段）",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = prefs.bufferSize.toFloat().coerceIn(
                        com.inkreader.app.tts.ReadAloudPreferences.MIN_BUFFER_SIZE.toFloat(),
                        com.inkreader.app.tts.ReadAloudPreferences.MAX_BUFFER_SIZE.toFloat(),
                    ),
                    onValueChange = { v ->
                        val n = kotlin.math.round(v).toInt().coerceIn(
                            com.inkreader.app.tts.ReadAloudPreferences.MIN_BUFFER_SIZE,
                            com.inkreader.app.tts.ReadAloudPreferences.MAX_BUFFER_SIZE,
                        )
                        store.updateReadAloud { p -> p.copy(bufferSize = n) }
                    },
                    valueRange = com.inkreader.app.tts.ReadAloudPreferences.MIN_BUFFER_SIZE.toFloat()..
                        com.inkreader.app.tts.ReadAloudPreferences.MAX_BUFFER_SIZE.toFloat(),
                    steps = com.inkreader.app.tts.ReadAloudPreferences.MAX_BUFFER_SIZE -
                        com.inkreader.app.tts.ReadAloudPreferences.MIN_BUFFER_SIZE - 1,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text("${prefs.bufferSize} 段", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp, modifier = Modifier.width(52.dp))
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    // 新增 / 编辑引擎弹窗
    if (showAdd) {
        EngineEditorDialog(
            initial = null,
            onDismiss = { showAdd = false },
            onSave = { e ->
                store.upsert(e)
                store.updateReadAloud { it.copy(engineId = e.id, voiceId = "") }
                showAdd = false
            },
        )
    }
    editing?.let { e ->
        EngineEditorDialog(
            initial = e,
            onDismiss = { editing = null },
            onSave = { updated ->
                store.upsert(updated)
                editing = null
            },
            onDelete = {
                store.remove(e.id)
                if (prefs.engineId == e.id) {
                    store.updateReadAloud { it.copy(engineId = TtsEngineStore.SYSTEM_ENGINE_ID) }
                }
                editing = null
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

@Composable
private fun EngineRow(
    name: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onToggle: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surface
            )
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline
                )
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onToggle != null) {
            Switch(checked = enabled, onCheckedChange = { onToggle() },
                modifier = Modifier.height(28.dp))
        }
        if (onEdit != null) {
            IconButton(onClick = onEdit) {
                Text("编辑", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun SettingSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, modifier = Modifier.width(56.dp))
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range,
            modifier = Modifier.weight(1f))
        Text(String.format("%.1f", value), color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp, modifier = Modifier.width(36.dp))
    }
    Spacer(Modifier.height(4.dp))
}
