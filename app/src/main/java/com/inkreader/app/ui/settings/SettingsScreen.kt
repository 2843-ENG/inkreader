package com.inkreader.app.ui.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.AppContainer
import com.inkreader.app.data.repo.AppThemeMode
import com.inkreader.app.data.repo.ReaderThemes
import com.inkreader.app.data.repo.SyncResult
import com.inkreader.app.ui.theme.Paper
import com.inkreader.app.ui.theme.SerifFamily
import com.inkreader.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val books by container.library.observeBooks().collectAsStateWithLifecycle(emptyList())

    var syncing by remember { mutableStateOf(false) }
    var lastSync by remember { mutableStateOf(container.webDav.lastSyncAt()) }

    // 「应用外观」跟随系统且系统是深色时，阅读页会临时使用夜间纸张
    val autoNight = settings.appTheme == AppThemeMode.System &&
        isSystemInDarkTheme() &&
        Paper.isLight(ReaderThemes.getOrElse(settings.themeIndex) { ReaderThemes[0] }.bg)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
        ) {
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 12.dp)
        ) {
            Text(
                text = "设置",
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = SerifFamily,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp
            )
            Text(
                text = "阅读偏好与云端同步",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 3.dp)
            )
        }

        Spacer(Modifier.height(20.dp))

        // ---------- 应用外观 ----------
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.DarkMode,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "应用外观",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "书架、云端、设置页的明暗，与阅读纸张互不影响",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                AppThemeMode.entries.forEach { mode ->
                    val selected = settings.appTheme == mode
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            )
                            .border(
                                width = if (selected) 1.dp else 0.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                container.settings.update { it.copy(appTheme = mode) }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            mode.label,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ---------- 云端同步 ----------
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.CloudSync,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "阅读进度同步",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = container.webDav.active()?.let { account ->
                            if (lastSync > 0) "${account.name} · 上次 ${FileUtils.formatRelative(lastSync)}"
                            else "${account.name} · 尚未同步"
                        } ?: "请先在「云端」配置服务器",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (container.webDav.active() == null)
                                MaterialTheme.colorScheme.surfaceVariant
                            else MaterialTheme.colorScheme.primary
                        )
                        .clickable(enabled = !syncing && container.webDav.active() != null) {
                            scope.launch {
                                syncing = true
                                val account = container.webDav.active()
                                val result = if (account == null) null
                                else withContext(Dispatchers.IO) {
                                    container.library.syncProgress(account)
                                }
                                syncing = false
                                if (result is SyncResult.Success) {
                                    lastSync = System.currentTimeMillis()
                                    container.webDav.setLastSyncAt(lastSync)
                                    val basePath = account?.url?.let { url ->
                                        runCatching {
                                            java.net.URI(url.trim()).path.orEmpty().trim('/')
                                        }.getOrNull().orEmpty()
                                    }.orEmpty()
                                    val where = if (basePath.isEmpty()) "/inkreader-sync.json"
                                    else "/$basePath/inkreader-sync.json"
                                    Toast.makeText(
                                        context,
                                        "同步完成：上传 ${result.uploaded}，拉取 ${result.downloaded}\n已写入 $where",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else if (result is SyncResult.Failure) {
                                    Toast.makeText(
                                        context,
                                        "同步失败：${result.message}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.6.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = if (syncing) "同步中" else "同步",
                        color = if (container.webDav.active() == null)
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onPrimary,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "进度会以 book + 文件名 为标识存到 WebDAV 的 .inkreader/progress.json，" +
                    "换设备后按时间取最新的一份。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.5.sp,
                lineHeight = 15.sp
            )
        }


        Spacer(Modifier.height(14.dp))

        // ---------- 阅读偏好 ----------
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "阅读背景",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.5.sp
                    )
                    Text(
                        if (autoNight) "系统夜间中，阅读页临时使用夜间纸张"
                        else "仅影响阅读正文与阅读菜单，不改动书架",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.5.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ReaderThemes.forEachIndexed { index, theme ->
                    val selected = settings.themeIndex == index
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(theme.bg))
                                .clickable {
                                    container.settings.update { it.copy(themeIndex = index) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Box(
                                    Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(theme.accent))
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            theme.name,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.TextFields,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "阅读字号",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.5.sp,
                    modifier = Modifier.width(70.dp)
                )
                Slider(
                    value = settings.fontSize.toFloat(),
                    onValueChange = { v ->
                        container.settings.update { it.copy(fontSize = v.toInt()) }
                    },
                    valueRange = 12f..34f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${settings.fontSize}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    modifier = Modifier.width(24.dp)
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "音量键翻页",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.5.sp,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.volumeKeyTurn,
                    onCheckedChange = { v ->
                        container.settings.update { it.copy(volumeKeyTurn = v) }
                    }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "阅读时屏幕常亮",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.5.sp,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.keepScreenOn,
                    onCheckedChange = { v ->
                        container.settings.update { it.copy(keepScreenOn = v) }
                    }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // ---------- 关于 ----------
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "关于墨阅",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.height(12.dp))
            InfoRow("版本", "1.0.0")
            InfoRow("书架", "${books.size} 本书")
            InfoRow("EPUB 引擎", "epub.js 0.3.93")
            InfoRow("TXT 引擎", "自研分页引擎")
            Spacer(Modifier.height(10.dp))
            Text(
                "墨阅是一个完全离线的本地阅读器。书籍、封面与阅读进度都保存在本机，" +
                    "只有在你主动点击同步时才会访问你配置的 WebDAV。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.5.sp,
                lineHeight = 15.sp
            )
        }

        Spacer(Modifier.height(30.dp))
        }
    }

}

@Composable
private fun SectionCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        content = content
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.width(88.dp)
        )
        Text(
            value,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f)
        )
    }
}
