package com.inkreader.app.tts.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.tts.ReadAloudManager
import com.inkreader.app.tts.ReadAloudState

/**
 * 阅读页底部的朗读控制条。
 * 观察 [ReadAloudManager.state]，提供 播放/暂停/上一段/下一段/停止。
 */
@Composable
fun ReadAloudBar(manager: ReadAloudManager, visible: Boolean) {
    val state by manager.state.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.totalSegments > 0) {
                LinearProgressIndicator(
                    progress = {
                        (state.currentSegment + 1).toFloat() / state.totalSegments
                    },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            Row(
                Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { manager.prev() }, enabled = state.currentSegment > 0) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "上一段",
                        tint = MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = { manager.togglePlayPause() }) {
                    Icon(
                        imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.playing) "暂停" else "继续",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp),
                    )
                }
                IconButton(
                    onClick = { manager.next() },
                    enabled = state.currentSegment < state.totalSegments - 1,
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "下一段",
                        tint = MaterialTheme.colorScheme.onSurface)
                }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = when {
                            state.synthesizing -> "正在合成第 ${state.currentSegment + 1}/${state.totalSegments} 段…（已缓存 ${state.buffered} 段）"
                            state.buffered > 0 && state.currentText.isNotBlank() ->
                                "${state.currentText}  〔已缓存 ${state.buffered} 段〕"
                            state.currentText.isNotBlank() -> state.currentText
                            else -> "朗读就绪"
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    state.error?.let { err ->
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                IconButton(onClick = { manager.dismissError() }) {
                    // 复用关闭图标做「忽略错误」，无错误时不可见
                    if (state.error != null) {
                        Icon(Icons.Rounded.Close, contentDescription = "忽略",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
