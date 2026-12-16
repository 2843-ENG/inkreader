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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.inkreader.app.data.db.BookGroupEntity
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
    val groups by container.library.observeGroups().collectAsStateWithLifecycle(emptyList())

    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importHint by remember { mutableStateOf("") }
    var actionBook by remember { mutableStateOf<BookEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<BookEntity?>(null) }
    var infoTarget by remember { mutableStateOf<BookEntity?>(null) }

    // null = 全部；"" = 未分组；其余为分组 id
    var selectedGroupId by remember { mutableStateOf<String?>(null) }
    var groupManagerOpen by remember { mutableStateOf(false) }
    var groupEditor by remember { mutableStateOf<GroupEditorState?>(null) }
    var deleteGroupTarget by remember { mutableStateOf<BookGroupEntity?>(null) }
    var moveBook by remember { mutableStateOf<BookEntity?>(null) }

    // 分组被删除后，如果正停留在该分组，回到「全部」
    LaunchedEffect(groups, selectedGroupId) {
        val id = selectedGroupId
        if (id != null && id.isNotEmpty() && groups.none { it.id == id }) {
            selectedGroupId = null
        }
    }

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

    val groupCounts = remember(books) { books.groupingBy { it.groupId }.eachCount() }

    val scoped = remember(books, selectedGroupId) {
        when (val id = selectedGroupId) {
            null -> books
            "" -> books.filter { it.groupId.isBlank() }
            else -> books.filter { it.groupId == id }
        }
    }

    val filtered = remember(scoped, query) {
        if (query.isBlank()) scoped
        else scoped.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.author.contains(query, ignoreCase = true)
        }
    }

    val selectedGroupName = when (selectedGroupId) {
        null -> null
        "" -> "未分组"
        else -> groups.firstOrNull { it.id == selectedGroupId }?.name ?: "全部书籍"
    }
    val sectionTitle = when {
        query.isNotBlank() -> "搜索结果"
        selectedGroupName != null -> selectedGroupName
        else -> "全部书籍"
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

                if (books.isNotEmpty() || groups.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        GroupBar(
                            groups = groups,
                            counts = groupCounts,
                            total = books.size,
                            selectedGroupId = selectedGroupId,
                            onSelect = { selectedGroupId = it },
                            onManage = { groupManagerOpen = true }
                        )
                    }
                }

                if (recent != null && !searching && query.isBlank() && selectedGroupId == null) {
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
                                text = sectionTitle,
                                color = MaterialTheme.colorScheme.onBackground,
                                fontFamily = SerifFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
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
                } else if (filtered.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LibraryHint(
                            title = if (query.isNotBlank()) "没有找到「${query.trim()}」"
                            else "「${selectedGroupName ?: ""}」里还没有书",
                            subtitle = if (query.isNotBlank()) "换个关键词，或切换分组再试试"
                            else "长按任意书籍，选择「移动到分组」"
                        )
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
                    ActionRow(Icons.Outlined.FolderOpen, "移动到分组") {
                        actionBook = null
                        moveBook = target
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

    // ---- 分组管理 ----
    if (groupManagerOpen) {
        GroupManagerDialog(
            groups = groups,
            counts = groupCounts,
            onDismiss = { groupManagerOpen = false },
            onNew = { groupEditor = GroupEditorState() },
            onRename = { group ->
                groupEditor = GroupEditorState(groupId = group.id, initialName = group.name)
            },
            onDelete = { group ->
                groupManagerOpen = false
                deleteGroupTarget = group
            }
        )
    }

    if (groupEditor != null) {
        val state = groupEditor!!
        val existingNames = groups.filter { it.id != state.groupId }.map { it.name }
        GroupEditorDialog(
            state = state,
            onDismiss = { groupEditor = null },
            onConfirm = { raw ->
                val name = raw.trim()
                when {
                    name.isEmpty() ->
                        Toast.makeText(context, "请输入分组名称", Toast.LENGTH_SHORT).show()
                    name == "全部" || name == "未分组" ->
                        Toast.makeText(context, "「$name」是保留名称，换一个吧", Toast.LENGTH_SHORT).show()
                    existingNames.any { it.equals(name, ignoreCase = true) } ->
                        Toast.makeText(context, "已有同名分组", Toast.LENGTH_SHORT).show()
                    else -> {
                        groupEditor = null
                        scope.launch {
                            val gid = state.groupId
                            if (gid == null) {
                                val created = container.library.createGroup(name)
                                val assignTo = state.assignBookId
                                if (assignTo != null) {
                                    container.library.setBookGroup(assignTo, created.id)
                                    Toast.makeText(
                                        context,
                                        "已新建分组「$name」并移入",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    Toast.makeText(
                                        context,
                                        "已创建分组「$name」",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            } else {
                                container.library.renameGroup(gid, name)
                                Toast.makeText(
                                    context,
                                    "已重命名为「$name」",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            }
        )
    }

    if (moveBook != null) {
        val target = moveBook!!
        MoveToGroupDialog(
            book = target,
            groups = groups,
            counts = groupCounts,
            onDismiss = { moveBook = null },
            onPick = { groupId ->
                moveBook = null
                scope.launch {
                    val effective = container.library.setBookGroup(target.id, groupId)
                    val label = if (effective.isEmpty()) "未分组"
                    else groups.firstOrNull { it.id == effective }?.name ?: "分组"
                    Toast.makeText(context, "已移动到「$label」", Toast.LENGTH_SHORT).show()
                }
            },
            onCreateNew = {
                moveBook = null
                groupEditor = GroupEditorState(assignBookId = target.id)
            }
        )
    }

    if (deleteGroupTarget != null) {
        val group = deleteGroupTarget!!
        val count = groupCounts[group.id] ?: 0
        AlertDialog(
            onDismissRequest = { deleteGroupTarget = null },
            title = { Text("删除分组？", fontFamily = SerifFamily, fontSize = 17.sp) },
            text = {
                Text(
                    if (count > 0) {
                        "删除「${group.name}」后，组内的 $count 本书会移到「未分组」，书籍本身不会被删除。"
                    } else {
                        "删除「${group.name}」后，组内书籍会移到「未分组」。"
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteGroupTarget = null
                    if (selectedGroupId == group.id) selectedGroupId = null
                    scope.launch {
                        container.library.deleteGroup(group.id)
                        Toast.makeText(context, "已删除分组", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text("删除分组", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteGroupTarget = null }) { Text("取消") }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}

private data class GroupEditorState(
    /** null 表示新建分组，否则为被重命名的分组 id。 */
    val groupId: String? = null,
    val initialName: String = "",
    /** 新建分组后顺便把这本书移进去（从「移动到分组」里新建时使用）。 */
    val assignBookId: String? = null
)

@Composable
private fun GroupBar(
    groups: List<BookGroupEntity>,
    counts: Map<String, Int>,
    total: Int,
    selectedGroupId: String?,
    onSelect: (String?) -> Unit,
    onManage: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GroupChip(
            label = "全部",
            count = total,
            selected = selectedGroupId == null,
            onClick = { onSelect(null) }
        )
        groups.forEach { group ->
            GroupChip(
                label = group.name,
                count = counts[group.id] ?: 0,
                selected = selectedGroupId == group.id,
                onClick = { onSelect(group.id) }
            )
        }
        val ungrouped = counts[""] ?: 0
        if (ungrouped > 0 || selectedGroupId == "") {
            GroupChip(
                label = "未分组",
                count = ungrouped,
                selected = selectedGroupId == "",
                onClick = { onSelect("") }
            )
        }
        GroupChip(
            label = "管理分组",
            count = null,
            selected = false,
            leadingIcon = Icons.Outlined.Edit,
            onClick = onManage
        )
    }
}

@Composable
private fun GroupChip(
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    leadingIcon: ImageVector? = null
) {
    val primary = MaterialTheme.colorScheme.primary
    val theme = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) primary.copy(alpha = 0.14f)
                else theme.surfaceVariant.copy(alpha = 0.55f)
            )
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) primary else Color.Transparent,
                shape = RoundedCornerShape(50)
            )
            .clickableNoRipple(onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(
                leadingIcon,
                contentDescription = null,
                tint = if (selected) primary else theme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = label,
            color = if (selected) primary else theme.onSurface,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (count != null) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = "$count",
                color = if (selected) primary.copy(alpha = 0.75f)
                else theme.onSurfaceVariant.copy(alpha = 0.8f),
                fontSize = 10.5.sp
            )
        }
    }
}

@Composable
private fun MoveToGroupDialog(
    book: BookEntity,
    groups: List<BookGroupEntity>,
    counts: Map<String, Int>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    onCreateNew: () -> Unit
) {
    val theme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("移动到分组", fontFamily = SerifFamily, fontSize = 17.sp) },
        text = {
            Column {
                Text(
                    text = "《${book.title}》",
                    color = theme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    item {
                        GroupOptionRow(
                            label = "未分组",
                            hint = "${counts[""] ?: 0} 本",
                            selected = book.groupId.isBlank(),
                            onClick = { onPick("") }
                        )
                    }
                    items(groups, key = { it.id }) { group ->
                        GroupOptionRow(
                            label = group.name,
                            hint = "${counts[group.id] ?: 0} 本",
                            selected = book.groupId == group.id,
                            onClick = { onPick(group.id) }
                        )
                    }
                    item {
                        HorizontalDivider(
                            color = theme.outlineVariant,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickableNoRipple(onCreateNew)
                                .padding(vertical = 11.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = null,
                                tint = theme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("新建分组并移入…", color = theme.primary, fontSize = 13.5.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        containerColor = theme.surface
    )
}

@Composable
private fun GroupOptionRow(
    label: String,
    hint: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val theme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickableNoRipple(onClick)
            .padding(vertical = 11.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (selected) theme.primary else theme.onSurface,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(hint, color = theme.onSurfaceVariant, fontSize = 11.sp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = theme.primary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun GroupManagerDialog(
    groups: List<BookGroupEntity>,
    counts: Map<String, Int>,
    onDismiss: () -> Unit,
    onNew: () -> Unit,
    onRename: (BookGroupEntity) -> Unit,
    onDelete: (BookGroupEntity) -> Unit
) {
    val theme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("分组管理", fontFamily = SerifFamily, fontSize = 17.sp) },
        text = {
            Column {
                if (groups.isEmpty()) {
                    Text(
                        "还没有分组。\n新建分组后，长按书籍即可把它移到分组里。",
                        color = theme.onSurfaceVariant,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(groups, key = { it.id }) { group ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = group.name,
                                        color = theme.onSurface,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${counts[group.id] ?: 0} 本书",
                                        color = theme.onSurfaceVariant,
                                        fontSize = 10.5.sp,
                                        modifier = Modifier.padding(top = 1.dp)
                                    )
                                }
                                IconButton(onClick = { onRename(group) }) {
                                    Icon(
                                        Icons.Outlined.Edit,
                                        contentDescription = "重命名",
                                        tint = theme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                IconButton(onClick = { onDelete(group) }) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "删除分组",
                                        tint = theme.error.copy(alpha = 0.8f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(
                    color = theme.outlineVariant,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickableNoRipple(onNew)
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = null,
                        tint = theme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("新建分组", color = theme.primary, fontSize = 13.5.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
        containerColor = theme.surface
    )
}

@Composable
private fun GroupEditorDialog(
    state: GroupEditorState,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(state) { mutableStateOf(state.initialName) }
    val isNew = state.groupId == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isNew) "新建分组" else "重命名分组",
                fontFamily = SerifFamily,
                fontSize = 17.sp
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 20) name = it },
                label = { Text("分组名称", fontSize = 12.sp) },
                placeholder = { Text("如：小说、专业书、待读", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }) {
                Text(if (isNew) "创建" else "保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun LibraryHint(title: String, subtitle: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 44.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.5.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            fontSize = 11.5.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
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
