@file:OptIn(ExperimentalFoundationApi::class)

package com.inkreader.app.ui.library

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.inkreader.app.AppContainer
import com.inkreader.app.data.db.BookEntity
import com.inkreader.app.data.repo.ImportResult
import com.inkreader.app.reader.ReaderActivity
import com.inkreader.app.ui.theme.SerifFamily
import com.inkreader.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val books by container.library.observeBooks().collectAsStateWithLifecycle(emptyList())
    val recent by container.library.observeRecent().collectAsStateWithLifecycle(null)

    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importHint by remember { mutableStateOf("") }
    var actionBook by remember { mutableStateOf<BookEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<BookEntity?>(null) }
    var infoTarget by remember { mutableStateOf<BookEntity?>(null) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            importing = true
            var ok = 0
            var fail = 0
            var lastError = ""
            uris.forEachIndexed { index, uri ->
                importHint = "正在导入 ${index + 1}/${uris.size}"
                when (val result = withContext(Dispatchers.IO) { container.library.importFromUri(uri) }) {
                    is ImportResult.Success -> ok++
                    is ImportResult.Failure -> {
                        fail++
                        lastError = result.message
                    }
                }
            }
            importing = false
            val msg = buildString {
                append("成功导入 $ok 本")
                if (fail > 0) append("，失败 $fail 本")
                if (fail > 0 && lastError.isNotBlank()) append("（$lastError）")
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    val filtered = remember(books, query) {
        if (query.isBlank()) books
        else books.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.author.contains(query, ignoreCase = true)
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 1040.dp)
                .fillMaxWidth()
                .fillMaxHeight()
        ) {
            // 手机保持 3 列；平板 / 横屏按宽度加列，避免每本书被拉成巨幅封面
            val columns = when {
                maxWidth >= 1000.dp -> 6
                maxWidth >= 840.dp -> 5
                maxWidth >= 620.dp -> 4
                else -> 3
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 0.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(13.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LibraryHeader(
                        count = books.size,
                        searching = searching,
                        query = query,
                        onQueryChange = { query = it },
                        onToggleSearch = {
                            searching = !searching
                            if (!searching) query = ""
                        },
                        onImport = {
                            picker.launch(
                                arrayOf(
                                    "application/epub+zip",
                                    "text/plain",
                                    "application/octet-stream"
                                )
                            )
                        }
                    )
                }

                if (recent != null && !searching) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ContinueReadingCard(
                            book = recent!!,
                            cover = container.library.coverFile(recent!!),
                            onOpen = {
                                context.startActivity(ReaderActivity.intent(context, recent!!.id))
                            }
                        )
                    }
                }

                if (books.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (query.isBlank()) "全部书籍" else "搜索结果",
                                color = MaterialTheme.colorScheme.onBackground,
                                fontFamily = SerifFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${filtered.size}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                items(filtered, key = { it.id }) { book ->
                    BookCell(
                        book = book,
                        cover = container.library.coverFile(book),
                        onClick = { context.startActivity(ReaderActivity.intent(context, book.id)) },
                        onLongClick = { actionBook = book }
                    )
                }

                if (books.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyLibrary(onImport = {
                            picker.launch(
                                arrayOf(
                                    "application/epub+zip",
                                    "text/plain",
                                    "application/octet-stream"
                                )
                            )
                        })
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = importing,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                Modifier
                    .padding(bottom = 24.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.8.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = importHint.ifBlank { "正在导入…" },
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 12.sp
                )
            }
        }
    }

    // 长按操作
    if (actionBook != null) {
        val target = actionBook!!
        AlertDialog(
            onDismissRequest = { actionBook = null },
            title = {
                Text(
                    target.title,
                    fontFamily = SerifFamily,
                    fontSize = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column {
                    ActionRow(Icons.Outlined.Info, "书籍信息") {
                        actionBook = null
                        infoTarget = target
                    }
                    ActionRow(Icons.Outlined.CloudUpload, "上传到云端") {
                        actionBook = null
                        scope.launch {
                            val account = container.webDav.active()
                            if (account == null) {
                                Toast.makeText(context, "请先在「云端」配置 WebDAV", Toast.LENGTH_LONG)
                                    .show()
                                return@launch
                            }
                            val result = container.library.uploadBook(target, account, "")
                            Toast.makeText(
                                context,
                                result.fold(
                                    { "已上传到 /${it}" },
                                    { "上传失败：${it.message}" }
                                ),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    ActionRow(Icons.Outlined.DeleteOutline, "从书架移除", danger = true) {
                        actionBook = null
                        deleteTarget = target
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionBook = null }) { Text("关闭") }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (deleteTarget != null) {
        val target = deleteTarget!!
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("移除这本书？", fontFamily = SerifFamily, fontSize = 17.sp) },
            text = {
                Text(
                    "「${target.title}」及其阅读进度将被删除，操作不可撤销。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = target.id
                    deleteTarget = null
                    scope.launch { container.library.deleteBook(target) }
                    Toast.makeText(context, "已移除", Toast.LENGTH_SHORT).show()
                }) {
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (infoTarget != null) {
        val target = infoTarget!!
        AlertDialog(
            onDismissRequest = { infoTarget = null },
            title = { Text("书籍信息", fontFamily = SerifFamily, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    InfoLine("书名", target.title)
                    if (target.author.isNotBlank()) InfoLine("作者", target.author)
                    InfoLine("格式", target.format.uppercase())
                    InfoLine("大小", FileUtils.formatSize(target.sizeBytes))
                    if (target.format == "txt") {
                        InfoLine("字数", "${target.totalChars} 字")
                        InfoLine("章节", "${target.chapterCount} 章")
                    }
                    InfoLine("导入时间", FileUtils.formatDate(target.addedAt))
                    InfoLine("阅读进度", "${(target.progressPercent * 100).toInt()}%")
                    if (!target.sourcePath.isNullOrBlank()) {
                        InfoLine("来源", target.sourcePath!!)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { infoTarget = null }) { Text("好") }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}

@Composable
private fun LibraryHeader(
    count: Int,
    searching: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onImport: () -> Unit
) {
    Column(Modifier.statusBarsPadding().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "墨阅",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontFamily = SerifFamily,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = if (count > 0) "书架上有 $count 本书" else "把想读的书放进来",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
            IconButton(onClick = onToggleSearch) {
                Icon(
                    imageVector = if (searching) Icons.Rounded.Close else Icons.Outlined.Search,
                    contentDescription = "搜索",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp)
                )
            }
            IconButton(onClick = onImport) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = "导入",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        AnimatedVisibility(visible = searching) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(9.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            "搜索书名或作者",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            fontSize = 13.sp
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.sp
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueReadingCard(
    book: BookEntity,
    cover: File?,
    onOpen: () -> Unit
) {
    Column(Modifier.padding(top = 18.dp)) {
        Text(
            text = "继续阅读",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            letterSpacing = 0.5.sp
        )
        Spacer(Modifier.height(9.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(10.dp, RoundedCornerShape(16.dp), spotColor = Color(0x33000000))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .combinedClickable(onClick = onOpen, onLongClick = onOpen)
                .padding(13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCover(
                cover = cover,
                title = book.title,
                modifier = Modifier
                    .width(62.dp)
                    .aspectRatio(0.68f)
                    .clip(RoundedCornerShape(7.dp))
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = SerifFamily,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        if (book.progressLabel.isNotBlank()) append(book.progressLabel)
                        else append("尚未开始")
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(9.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(book.progressPercent.coerceIn(0.02f, 1f))
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = "${(book.progressPercent * 100).toInt()}%",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun BookCell(
    book: BookEntity,
    cover: File?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        )
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .shadow(7.dp, RoundedCornerShape(9.dp), spotColor = Color(0x33000000))
                .clip(RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            BookCover(
                cover = cover,
                title = book.title,
                modifier = Modifier.fillMaxSize()
            )
            if (book.progressPercent > 0.001f) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(14.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0x66000000))
                            )
                        )
                )
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(book.progressPercent.coerceIn(0.03f, 1f))
                        .height(2.5.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            if (book.finished) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC2B2620))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text("读完", color = Color(0xFFF3EADA), fontSize = 8.5.sp)
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = book.title,
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BookCover(cover: File?, title: String, modifier: Modifier = Modifier) {
    if (cover != null && cover.exists()) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(cover)
                .crossfade(true)
                .build(),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier.background(
                Brush.linearGradient(
                    listOf(Color(0xFF5A4B3E), Color(0xFF2E2721))
                )
            ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title.take(4),
                color = Color(0xFFE9DCC6),
                fontFamily = SerifFamily,
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 17.sp,
                modifier = Modifier.padding(6.dp)
            )
        }
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 60.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Outlined.AutoStories,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = "书架还是空的",
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = SerifFamily,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = "从手机里选一本 EPUB 或 TXT，\n或者去「云端」从 WebDAV 取书。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickableNoRipple(onImport)
                .padding(horizontal = 22.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "导入本地书籍",
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun ActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (danger) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickableNoRipple(onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = tint, fontSize = 14.sp)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.5.sp,
            modifier = Modifier.width(64.dp)
        )
        Text(
            value,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 12.5.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return this.clickable(interactionSource = interaction, indication = null, onClick = onClick)
}
