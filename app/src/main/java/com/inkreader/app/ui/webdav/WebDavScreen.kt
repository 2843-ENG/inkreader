package com.inkreader.app.ui.webdav

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Upload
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.AppContainer
import com.inkreader.app.data.db.BookEntity
import com.inkreader.app.data.repo.ImportResult
import com.inkreader.app.data.webdav.RemoteEntry
import com.inkreader.app.data.webdav.WebDavAccount
import com.inkreader.app.ui.theme.SerifFamily
import com.inkreader.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun WebDavScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var account by remember { mutableStateOf(container.webDav.active()) }
    var path by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var showConfig by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }

    val localBooks by container.library.observeBooks().collectAsStateWithLifecycle(emptyList())

    // 用户配置的地址可能自带子目录（如 https://dav.xxx.com/abc），
    // 这里把它拼进标题，避免永远只显示「根目录」让人以为配置没生效。
    val basePathLabel = remember(account?.url) {
        account?.url?.let { url ->
            runCatching { java.net.URI(url.trim()).path.orEmpty().trim('/') }.getOrNull().orEmpty()
        }.orEmpty()
    }
    val pathLabel = listOf(basePathLabel, path)
        .filter { it.isNotEmpty() }
        .joinToString("/")
        .let { if (it.isEmpty()) "根目录" else "/$it" }

    LaunchedEffect(account?.id, path, reloadKey) {
        val acc = account ?: return@LaunchedEffect
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { acc.client().list(path) }
        }
        loading = false
        result.onSuccess { entries = it }
            .onFailure {
                error = it.message ?: "加载失败"
                entries = emptyList()
            }
    }

    Column(Modifier.fillMaxSize()) {
        WebDavHeader(
            account = account,
            pathLabel = pathLabel,
            canGoUp = path.isNotEmpty(),
            onBack = {
                path = path.substringBeforeLast('/', "")
            },
            onRefresh = { reloadKey++ },
            onConfig = { showConfig = true }
        )

        if (account == null) {
            ConnectGuide(onAdd = { showConfig = true })
            return@Column
        }

        Box(Modifier.fillMaxSize()) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                error != null -> Column(
                    Modifier
                        .fillMaxSize()
                        .padding(36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Outlined.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        error!!,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = { reloadKey++ }) { Text("重试") }
                }

                entries.isEmpty() -> Column(
                    Modifier
                        .fillMaxSize()
                        .padding(36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        "这个文件夹是空的",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "点右下角把书架里的书传上去",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        fontSize = 11.5.sp
                    )
                }

                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    items(entries, key = { it.path }) { entry ->
                        RemoteRow(
                            entry = entry,
                            busy = downloading == entry.path || uploading == entry.path,
                            onClick = {
                                if (entry.isDir) {
                                    path = entry.path
                                } else {
                                    val ext = FileUtils.extensionOf(entry.name)
                                    if (ext != "epub" && ext != "txt") {
                                        Toast.makeText(context, "只支持 EPUB / TXT", Toast.LENGTH_SHORT)
                                            .show()
                                    } else {
                                        scope.launch {
                                            downloading = entry.path
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    val temp = File(
                                                        context.cacheDir,
                                                        "dav_${System.currentTimeMillis()}.$ext"
                                                    )
                                                    account!!.client().download(entry.path, temp)
                                                    val imported = container.library.importLocalFile(
                                                        temp,
                                                        entry.name,
                                                        ext,
                                                        entry.path
                                                    )
                                                    temp.delete()
                                                    imported
                                                }
                                            }
                                            downloading = null
                                            result.onSuccess { r ->
                                                val msg = when (r) {
                                                    is ImportResult.Success ->
                                                        if (r.replaced) "已更新《${r.book.title}》"
                                                        else "已导入《${r.book.title}》"
                                                    is ImportResult.Failure -> "导入失败：${r.message}"
                                                }
                                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                            }.onFailure {
                                                Toast.makeText(
                                                    context,
                                                    "下载失败：${it.message}",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }

            // 上传按钮
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { showPicker = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Outlined.Upload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text("上传", color = MaterialTheme.colorScheme.onPrimary, fontSize = 13.sp)
            }
        }
    }

    if (showConfig) {
        val deleteAction: (() -> Unit)? = account?.let { acc ->
            {
                container.webDav.remove(acc.id)
                account = container.webDav.active()
                path = ""
                showConfig = false
            }
        }
        AccountDialog(
            initial = account,
            onDismiss = { showConfig = false },
            onSave = { acc ->
                val saved = container.webDav.save(acc)
                container.webDav.setActiveId(saved.id)
                account = saved
                path = ""
                showConfig = false
            },
            onDelete = deleteAction
        )
    }

    if (showPicker) {
        UploadPickerDialog(
            books = localBooks,
            onDismiss = { showPicker = false },
            onPick = { book ->
                showPicker = false
                val acc = account ?: return@UploadPickerDialog
                scope.launch {
                    uploading = book.title
                    val result = withContext(Dispatchers.IO) {
                        container.library.uploadBook(book, acc, path)
                    }
                    uploading = null
                    Toast.makeText(
                        context,
                        result.fold({ "已上传到 /$it" }, { "上传失败：${it.message}" }),
                        Toast.LENGTH_LONG
                    ).show()
                    reloadKey++
                }
            }
        )
    }
}

@Composable
private fun WebDavHeader(
    account: WebDavAccount?,
    pathLabel: String,
    canGoUp: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onConfig: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "云端",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontFamily = SerifFamily,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = account?.let { "${it.name} · $pathLabel" }
                        ?: "还没有连接 WebDAV",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
            if (account != null) {
                IconButton(onClick = onRefresh) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = "刷新",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            IconButton(onClick = onConfig) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = "配置",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (account != null && canGoUp) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onBack)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "上一级",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
private fun ConnectGuide(onAdd: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(78.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Outlined.CloudQueue,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "连接你的 WebDAV",
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = SerifFamily,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "连上之后，可以直接从云端取书，\n也能把书架里的书传上去、同步阅读进度。\n支持坚果云、Nextcloud、Alist、群晖等。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.5.sp,
            lineHeight = 20.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(onClick = onAdd)
                .padding(horizontal = 22.dp, vertical = 11.dp)
        ) {
            Text("添加服务器", color = MaterialTheme.colorScheme.onPrimary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RemoteRow(
    entry: RemoteEntry,
    busy: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (entry.isDir) Icons.Outlined.FolderOpen else Icons.Outlined.Description,
            contentDescription = null,
            tint = if (entry.isDir) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(Modifier.padding(top = 2.dp)) {
                Text(
                    text = if (entry.isDir) "文件夹" else entry.displaySize,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
                if (entry.lastModified > 0) {
                    Text(
                        text = "  ·  " + FileUtils.formatDate(entry.lastModified),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        fontSize = 11.sp
                    )
                }
            }
        }
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 1.8.dp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun AccountDialog(
    initial: WebDavAccount?,
    onDismiss: () -> Unit,
    onSave: (WebDavAccount) -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(initial?.name ?: "我的 WebDAV") }
    var url by remember { mutableStateOf(initial?.url ?: "") }
    var user by remember { mutableStateOf(initial?.username ?: "") }
    var pass by remember { mutableStateOf(initial?.password ?: "") }
    var testing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("WebDAV 服务器", fontFamily = SerifFamily, fontSize = 17.sp) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("服务器地址", fontSize = 12.sp) },
                    placeholder = { Text("https://dav.example.com/dav", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("用户名", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("密码 / 应用密码", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            if (url.isBlank()) {
                                Toast.makeText(context, "请填写服务器地址", Toast.LENGTH_SHORT).show()
                                return@TextButton
                            }
                            testing = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        WebDavAccount("t", name, url.trim(), user, pass).client().test()
                                    }
                                }
                                testing = false
                                Toast.makeText(
                                    context,
                                    result.fold({ it }, { "连接失败：${it.message}" }),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        enabled = !testing
                    ) {
                        Text(if (testing) "测试中…" else "测试连接", fontSize = 12.5.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (onDelete != null) {
                        TextButton(onClick = onDelete) {
                            Text("删除", color = MaterialTheme.colorScheme.error, fontSize = 12.5.sp)
                        }
                    }
                }
                Text(
                    "密码使用 Android Keystore 加密后保存在本机，不会上传到任何服务器。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (url.isBlank()) {
                        Toast.makeText(context, "请填写服务器地址", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    onSave(
                        WebDavAccount(
                            id = initial?.id ?: "",
                            name = name.ifBlank { "WebDAV" },
                            url = url.trim(),
                            username = user,
                            password = pass
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun UploadPickerDialog(
    books: List<BookEntity>,
    onDismiss: () -> Unit,
    onPick: (BookEntity) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择要上传的书", fontFamily = SerifFamily, fontSize = 17.sp) },
        text = {
            if (books.isEmpty()) {
                Text("书架是空的", fontSize = 13.sp)
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(books, key = { it.id }) { book ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPick(book) }
                                .padding(vertical = 11.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = book.title,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = book.format.uppercase(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}
