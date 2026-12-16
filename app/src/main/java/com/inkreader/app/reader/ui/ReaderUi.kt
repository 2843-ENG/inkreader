package com.inkreader.app.reader.ui

import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.data.repo.ReaderTheme
import com.inkreader.app.data.repo.ReaderThemes
import com.inkreader.app.reader.ReaderActivity
import com.inkreader.app.reader.ReaderPanel
import com.inkreader.app.tts.ReadAloudManager
import com.inkreader.app.tts.ui.TtsSettingsScreen
import com.inkreader.app.ui.theme.InkBrownLight
import com.inkreader.app.ui.theme.InkOnDark
import com.inkreader.app.ui.theme.InkOnDarkSoft
import com.inkreader.app.ui.theme.Paper
import com.inkreader.app.ui.theme.SerifFamily

data class TocEntry(
    val label: String,
    val href: String,
    val level: Int,
    val index: Int,
    val percent: Float = 0f
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderRoot(
    activity: ReaderActivity,
    darkUi: Boolean,
    paper: ReaderTheme,
    autoNight: Boolean
) {
    val theme = paper
    val bg = Color(theme.bg)
    val fg = Color(theme.fg)
    val muted = Color(theme.muted)
    val accent = Color(theme.accent)

    // 菜单 / 面板底色由纸张推导，不再硬编码：
    // 之前固定 #FBF8F2 / #232019，选「纯黑」时会出现一条比正文更亮的色带。
    val barSurface = Paper.surface(theme.bg, darkUi)
    val barBg = Color(barSurface)
    val hairline = if (Paper.isLight(barSurface)) Color(0x14000000) else Color(0x1AFFFFFF)

    // 纸张是浅色、但菜单被压成深色（用户把外观固定成深色）时，
    // 纸张自带的深色文字在深底上不可读，改用深色界面的墨色。
    val invertedInk = Paper.isLight(theme.bg) && !Paper.isLight(barSurface)
    val barFg = if (invertedInk) InkOnDark else fg
    val barMuted = if (invertedInk) InkOnDarkSoft else muted
    val barAccent = if (invertedInk) InkBrownLight else accent

    Box(Modifier.fillMaxSize().background(bg)) {

        AndroidView(
            factory = { ctx -> WebView(ctx).also { activity.attachWebView(it) } },
            modifier = Modifier.fillMaxSize()
        )

        // 菜单打开时的轻遮罩
        AnimatedVisibility(
            visible = activity.menuVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (darkUi) Color(0x14000000) else Color(0x08000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { activity.closeMenu() }
            )
        }

        // 顶部栏
        AnimatedVisibility(
            visible = activity.menuVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically(tween(240)) { -it } + fadeIn(tween(240)),
            exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(160))
        ) {
            ReaderTopBar(
                title = activity.bookState?.title ?: "",
                chapter = activity.chapterState,
                fg = barFg,
                muted = barMuted,
                barBg = barBg,
                hairline = hairline,
                onBack = { activity.finish() },
                onBookmark = { activity.addBookmark() }
            )
        }

        // 底部栏
        AnimatedVisibility(
            visible = activity.menuVisible && activity.panel == ReaderPanel.None,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(240)) { it } + fadeIn(tween(240)),
            exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(160))
        ) {
            ReaderBottomBar(
                percent = activity.percentState,
                pageInfo = activity.pageState,
                chapter = activity.chapterState,
                fg = barFg,
                muted = barMuted,
                accent = barAccent,
                barBg = barBg,
                hairline = hairline,
                onSeekPreview = { activity.percentState = it },
                onSeekCommit = { activity.seekTo(activity.percentState) },
                onToc = { activity.openPanel(ReaderPanel.Toc) },
                onBookmarks = { activity.openPanel(ReaderPanel.Bookmarks) },
                onReadAloud = { activity.onReadAloudButton() },
                onSettings = { activity.openPanel(ReaderPanel.Settings) },
                onBrightness = { activity.openPanel(ReaderPanel.Brightness) }
            )
        }

        // 面板
        when (activity.panel) {
            ReaderPanel.Toc -> BottomPanel(
                title = "目录",
                fg = barFg, muted = barMuted, barBg = barBg,
                onClose = { activity.panel = ReaderPanel.None }
            ) {
                TocList(
                    entries = activity.tocState,
                    current = activity.chapterState,
                    fg = barFg, muted = barMuted, accent = barAccent,
                    onClick = { activity.openTocEntry(it) }
                )
            }

            ReaderPanel.Bookmarks -> BottomPanel(
                title = "书签",
                fg = barFg, muted = barMuted, barBg = barBg,
                onClose = { activity.panel = ReaderPanel.None }
            ) {
                BookmarkList(
                    items = activity.bookmarks,
                    fg = barFg, muted = barMuted, accent = barAccent,
                    onOpen = { activity.openBookmark(it) },
                    onDelete = { activity.removeBookmark(it.id) }
                )
            }

            ReaderPanel.Brightness -> BottomPanel(
                title = "亮度",
                fg = barFg, muted = barMuted, barBg = barBg,
                onClose = { activity.panel = ReaderPanel.None }
            ) {
                BrightnessPanel(
                    value = activity.brightness,
                    fg = barFg, muted = barMuted, accent = barAccent,
                    onChange = { activity.applyBrightness(it) }
                )
            }

            ReaderPanel.Settings -> BottomPanel(
                title = "阅读设置",
                fg = barFg, muted = barMuted, barBg = barBg,
                onClose = { activity.panel = ReaderPanel.None }
            ) {
                SettingsPanel(
                    activity = activity,
                    fg = barFg, muted = barMuted, accent = barAccent,
                    autoNight = autoNight
                )
            }

            ReaderPanel.ReadAloud -> BottomPanel(
                title = "语音朗读",
                fg = barFg, muted = barMuted, barBg = barBg,
                onClose = { activity.panel = ReaderPanel.None }
            ) {
                ReadAloudPanel(
                    activity = activity,
                    fg = barFg, muted = barMuted, accent = barAccent,
                )
            }

            ReaderPanel.None -> Unit
        }

        // 语音朗读设置（从阅读器内进入，沿用阅读器主题）
        if (activity.showTtsSettings) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                TtsSettingsScreen(
                    manager = ReadAloudManager.get(activity),
                    onBack = { activity.showTtsSettings = false },
                )
            }
        }

        // 语音朗读：用户手动翻页离开朗读位置后的跟随提示条
        val ttsState by ReadAloudManager.get(activity).state.collectAsStateWithLifecycle()
        AnimatedVisibility(
            visible = activity.readAloudVisible && ttsState.detached &&
                (ttsState.playing || ttsState.paused),
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160))
        ) {
            Row(
                Modifier
                    // 沉浸阅读时状态栏被隐藏，statusBarsPadding() 会变为 0，浮窗直接顶到水滴/挖空区域。
                    // 这里按「状态栏（忽略可见性）+ 刘海/挖空区域」取并集，再多留一段间距，
                    // 保证水滴屏、挖孔屏和横屏刘海下浮窗都落在安全区域内。
                    .windowInsetsPadding(
                        WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout)
                    )
                    .padding(top = 14.dp, start = 12.dp, end = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(barBg)
                    .border(0.8.dp, hairline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("朗读在其他页", color = barMuted, fontSize = 11.5.sp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "回到朗读",
                    color = barAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { activity.followReadAloud() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                Text(
                    "从本页读",
                    color = barAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { activity.readFromThisPage() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // 首次加载
        AnimatedVisibility(
            visible = activity.loadingState,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(260))
        ) {
            Box(Modifier.fillMaxSize().background(bg), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = accent,
                        strokeWidth = 2.2.dp
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "正在打开…",
                        color = muted,
                        fontSize = 13.sp
                    )
                }
            }
        }

    }
}

@Composable
private fun ReaderTopBar(
    title: String,
    chapter: String,
    fg: Color,
    muted: Color,
    barBg: Color,
    hairline: Color,
    onBack: () -> Unit,
    onBookmark: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(barBg)
            .statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = fg,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = title,
                    color = fg,
                    fontFamily = SerifFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (chapter.isNotBlank()) {
                    Text(
                        text = chapter,
                        color = muted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            IconButton(onClick = onBookmark) {
                Icon(
                    Icons.Outlined.BookmarkAdd,
                    contentDescription = "添加书签",
                    tint = fg,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(0.6.dp).background(hairline))
    }
}

@Composable
private fun ReaderBottomBar(
    percent: Float,
    pageInfo: String,
    chapter: String,
    fg: Color,
    muted: Color,
    accent: Color,
    barBg: Color,
    hairline: Color,
    onSeekPreview: (Float) -> Unit,
    onSeekCommit: () -> Unit,
    onToc: () -> Unit,
    onBookmarks: () -> Unit,
    onReadAloud: () -> Unit,
    onSettings: () -> Unit,
    onBrightness: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(barBg),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.fillMaxWidth().height(0.6.dp).background(hairline))
        Column(
            Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = chapter.ifBlank { "阅读中" },
                    color = muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = pageInfo,
                    color = muted,
                    fontSize = 11.sp
                )
            }
            Slider(
                value = percent.coerceIn(0f, 1f),
                onValueChange = onSeekPreview,
                onValueChangeFinished = onSeekCommit,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = muted.copy(alpha = 0.28f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                BarAction("目录", Icons.Outlined.FormatListBulleted, fg, onToc)
                BarAction("书签", Icons.Outlined.Bookmarks, fg, onBookmarks)
                BarAction("朗读", Icons.Outlined.VolumeUp, fg, onReadAloud)
                BarAction("亮度", Icons.Outlined.Brightness6, fg, onBrightness)
                BarAction("设置", Icons.Outlined.Settings, fg, onSettings)
            }
        }
    }
}

@Composable
private fun BarAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint.copy(alpha = 0.78f), fontSize = 10.5.sp)
    }
}

@Composable
private fun ReadAloudPanel(
    activity: ReaderActivity,
    fg: Color,
    muted: Color,
    accent: Color,
) {
    val manager = remember { ReadAloudManager.get(activity) }
    val store = remember { manager.engineStore() }
    val state by manager.state.collectAsStateWithLifecycle()
    val prefs by store.readAloud.collectAsStateWithLifecycle()
    val engines by store.engines.collectAsStateWithLifecycle()
    val engineName = if (prefs.engineId == com.inkreader.app.tts.TtsEngineStore.SYSTEM_ENGINE_ID) {
        "系统内置"
    } else {
        engines.firstOrNull { it.id == prefs.engineId }?.name ?: "系统内置"
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 12.dp)
    ) {
        // ---- 控件 ----
        if (state.currentText.isNotBlank()) {
            Text(
                text = state.currentText,
                color = muted,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
        }
        state.error?.let { err ->
            Text(err, color = MaterialTheme.colorScheme.error, fontSize = 11.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { manager.prev() }, enabled = state.currentSegment > 0) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "上一段", tint = fg)
            }
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f))
                    .clickable { manager.togglePlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.playing) "暂停" else "播放",
                    tint = accent,
                    modifier = Modifier.size(28.dp),
                )
            }
            IconButton(
                onClick = { manager.next() },
                enabled = state.currentSegment < state.totalSegments - 1,
            ) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "下一段", tint = fg)
            }
            IconButton(onClick = { activity.stopReadAloud() }) {
                Icon(Icons.Rounded.Close, contentDescription = "停止", tint = muted)
            }
        }
        if (state.detached) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                TextButton(
                    onClick = { activity.followReadAloud() },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = accent),
                ) {
                    Text("回到朗读位置", fontSize = 12.5.sp)
                }
                TextButton(
                    onClick = { activity.readFromThisPage() },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = accent),
                ) {
                    Text("从本页开始读", fontSize = 12.5.sp)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = muted.copy(alpha = 0.18f))
        Spacer(Modifier.height(12.dp))

        // ---- 简单设置 ----
        Text("朗读引擎 · $engineName", color = fg, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("语速", color = fg, fontSize = 12.5.sp, modifier = Modifier.width(40.dp))
            Slider(
                value = prefs.speed.coerceIn(0.5f, 2f),
                onValueChange = { v -> store.updateReadAloud { it.copy(speed = v) } },
                valueRange = 0.5f..2f,
                colors = SliderDefaults.colors(
                    thumbColor = accent, activeTrackColor = accent,
                    inactiveTrackColor = muted.copy(alpha = 0.28f),
                ),
                modifier = Modifier.weight(1f),
            )
            Text(String.format("%.1f", prefs.speed), color = muted, fontSize = 11.sp,
                modifier = Modifier.width(30.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("每段", color = fg, fontSize = 12.5.sp, modifier = Modifier.width(40.dp))
            Slider(
                value = prefs.readChunkSize.toFloat().coerceIn(40f, 300f),
                onValueChange = { v -> store.updateReadAloud { it.copy(readChunkSize = v.toInt()) } },
                valueRange = 40f..300f,
                colors = SliderDefaults.colors(
                    thumbColor = accent, activeTrackColor = accent,
                    inactiveTrackColor = muted.copy(alpha = 0.28f),
                ),
                modifier = Modifier.weight(1f),
            )
            Text("${prefs.readChunkSize}", color = muted, fontSize = 11.sp,
                modifier = Modifier.width(30.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("手动翻页时暂停朗读", color = fg, fontSize = 12.5.sp)
                Text("回顾前文时不打扰，翻回朗读页可继续", color = muted, fontSize = 10.5.sp)
            }
            androidx.compose.material3.Switch(
                checked = prefs.pauseOnManualTurn,
                onCheckedChange = { v -> store.updateReadAloud { it.copy(pauseOnManualTurn = v) } }
            )
        }
        Spacer(Modifier.height(6.dp))
        TextButton(
            onClick = { activity.showTtsSettings = true },
            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = accent),
        ) {
            Text("朗读设置（引擎等） ›", fontSize = 12.5.sp)
        }
    }
}

@Composable
private fun BottomPanel(
    title: String,
    fg: Color,
    muted: Color,
    barBg: Color,
    onClose: () -> Unit,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onClose() }
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .heightIn(max = maxHeight * 0.82f)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(barBg)
                .navigationBarsPadding()
        ) {
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .width(36.dp)
                    .height(3.5.dp)
                    .clip(CircleShape)
                    .background(muted.copy(alpha = 0.35f))
                    .align(Alignment.CenterHorizontally)
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = fg,
                    fontFamily = SerifFamily,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "收起",
                    color = muted,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClose)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            content()
        }
    }
}

@Composable
private fun TocList(
    entries: List<TocEntry>,
    current: String,
    fg: Color,
    muted: Color,
    accent: Color,
    onClick: (TocEntry) -> Unit
) {
    if (entries.isEmpty()) {
        EmptyHint("这本书没有可用的目录", muted)
        return
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
        itemsIndexed(entries) { _, entry ->
            val active = entry.label == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onClick(entry) }
                    .padding(
                        start = 20.dp + (entry.level.coerceAtMost(3) * 16).dp,
                        end = 20.dp,
                        top = 13.dp,
                        bottom = 13.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(14.dp)
                        .clip(CircleShape)
                        .background(if (active) accent else Color.Transparent)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = entry.label,
                    color = if (active) accent else fg.copy(alpha = 0.86f),
                    fontSize = if (entry.level > 0) 13.sp else 14.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun BookmarkList(
    items: List<com.inkreader.app.data.db.BookmarkEntity>,
    fg: Color,
    muted: Color,
    accent: Color,
    onOpen: (com.inkreader.app.data.db.BookmarkEntity) -> Unit,
    onDelete: (com.inkreader.app.data.db.BookmarkEntity) -> Unit
) {
    if (items.isEmpty()) {
        EmptyHint("还没有书签，阅读时点右上角书签按钮添加", muted)
        return
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        items(items, key = { it.id }) { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(item) }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.label,
                        color = fg,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${(item.percent * 100).toInt()}%  ·  " +
                            com.inkreader.app.util.FileUtils.formatDate(item.createdAt),
                        color = muted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                IconButton(onClick = { onDelete(item) }) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "删除",
                        tint = muted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun BrightnessPanel(
    value: Float,
    fg: Color,
    muted: Color,
    accent: Color,
    onChange: (Float) -> Unit
) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Brightness6,
                contentDescription = null,
                tint = muted,
                modifier = Modifier.size(18.dp)
            )
            Slider(
                value = value,
                onValueChange = onChange,
                valueRange = 0.05f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = muted.copy(alpha = 0.28f)
                ),
                modifier = Modifier.weight(1f).padding(start = 10.dp)
            )
            Text("${(value * 100).toInt()}%", color = muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun SettingsPanel(
    activity: ReaderActivity,
    fg: Color,
    muted: Color,
    accent: Color,
    autoNight: Boolean
) {
    val s = activity.settingsState
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
    ) {
        // 主题
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("背景", color = muted, fontSize = 11.sp)
            if (autoNight) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "系统夜间，已临时使用夜间纸张",
                    color = accent,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ReaderThemes.forEachIndexed { index, theme ->
                val selected = s.themeIndex == index
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable {
                        activity.updateSettings { it.copy(themeIndex = index) }
                    }
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(theme.bg))
                            .border(
                                width = if (selected) 2.dp else 0.8.dp,
                                color = if (selected) accent else muted.copy(alpha = 0.4f),
                                shape = CircleShape
                            )
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        theme.name,
                        color = if (selected) accent else muted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        // 字号
        StepperRow(
            label = "字号",
            value = "${s.fontSize}",
            fg = fg, muted = muted, accent = accent,
            onMinus = { activity.updateSettings { it.copy(fontSize = (it.fontSize - 1).coerceAtLeast(12)) } },
            onPlus = { activity.updateSettings { it.copy(fontSize = (it.fontSize + 1).coerceAtMost(34)) } }
        )

        Spacer(Modifier.height(14.dp))
        // 行距
        SliderRow(
            label = "行距",
            value = s.lineHeight,
            text = String.format("%.1f", s.lineHeight),
            range = 1.2f..2.6f,
            accent = accent, muted = muted, fg = fg,
            onChange = { v -> activity.updateSettings { it.copy(lineHeight = v) } }
        )

        Spacer(Modifier.height(6.dp))
        // 边距
        SliderRow(
            label = "页边距",
            value = s.marginH.toFloat(),
            text = "${s.marginH}",
            range = 8f..56f,
            accent = accent, muted = muted, fg = fg,
            onChange = { v -> activity.updateSettings { it.copy(marginH = v.toInt()) } }
        )

        Spacer(Modifier.height(16.dp))
        // 字体
        Text("字体", color = muted, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            // 只放 Android 真正有的字族。楷体在绝大多数 Android 上没有内置字体，
            // 之前那个选项选了和没选一样，已经去掉。
            listOf(
                Triple("serif", "宋体", SerifFamily),
                Triple("sans", "黑体", androidx.compose.ui.text.font.FontFamily.SansSerif)
            ).forEach { (key, label, family) ->
                val selected = s.fontFamily == key
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) accent.copy(alpha = 0.14f)
                            else muted.copy(alpha = 0.08f)
                        )
                        .border(
                            width = if (selected) 1.dp else 0.dp,
                            color = if (selected) accent else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable {
                            activity.updateSettings { it.copy(fontFamily = key) }
                        }
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                ) {
                    Text(
                        label,
                        color = if (selected) accent else fg.copy(alpha = 0.8f),
                        fontFamily = family,
                        fontSize = 14.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        HorizontalDivider(color = muted.copy(alpha = 0.18f))
        Spacer(Modifier.height(12.dp))
        // 语音朗读：在阅读器内进入设置
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { activity.showTtsSettings = true }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.VolumeUp,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("语音朗读", color = fg, fontSize = 13.5.sp)
                Text("引擎、语速与试听", color = muted, fontSize = 11.sp)
            }
            Text("›", color = muted, fontSize = 20.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("音量键翻页", color = fg, fontSize = 13.5.sp)
                Text("用音量上下键翻页", color = muted, fontSize = 11.sp)
            }
            androidx.compose.material3.Switch(
                checked = s.volumeKeyTurn,
                onCheckedChange = { v ->
                    activity.updateSettings { it.copy(volumeKeyTurn = v) }
                }
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("阅读时屏幕常亮", color = fg, fontSize = 13.5.sp)
                Text("离开阅读页后自动恢复", color = muted, fontSize = 11.sp)
            }
            androidx.compose.material3.Switch(
                checked = s.keepScreenOn,
                onCheckedChange = { v ->
                    activity.updateSettings { it.copy(keepScreenOn = v) }
                }
            )
        }
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: String,
    fg: Color,
    muted: Color,
    accent: Color,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = fg, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(muted.copy(alpha = 0.08f))
        ) {
            StepButton("−", accent, onMinus)
            Text(
                text = value,
                color = fg,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(46.dp)
            )
            StepButton("+", accent, onPlus)
        }
    }
}

@Composable
private fun StepButton(text: String, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = tint, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    text: String,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    muted: Color,
    fg: Color,
    onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = fg, fontSize = 13.5.sp, modifier = Modifier.width(56.dp))
        Slider(
            value = value.coerceIn(range),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = muted.copy(alpha = 0.28f)
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = text,
            color = muted,
            fontSize = 11.5.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.width(34.dp)
        )
    }
}

@Composable
private fun EmptyHint(text: String, muted: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(120.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = muted,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 40.dp)
        )
    }
}
