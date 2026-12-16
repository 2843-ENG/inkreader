package com.inkreader.app.data.repo

import android.content.Context
import android.net.Uri
import com.inkreader.app.data.db.BookEntity
import com.inkreader.app.data.db.BookGroupEntity
import com.inkreader.app.data.db.InkDatabase
import com.inkreader.app.data.db.ProgressEntity
import androidx.room.withTransaction
import com.inkreader.app.data.webdav.WebDavAccount
import com.inkreader.app.data.webdav.WebDavStore
import com.inkreader.app.txt.TxtStore
import com.inkreader.app.util.CoverFactory
import com.inkreader.app.util.EpubMeta
import com.inkreader.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

sealed class ImportResult {
    data class Success(val book: BookEntity, val replaced: Boolean) : ImportResult()
    data class Failure(val message: String) : ImportResult()
}

sealed class SyncResult {
    data class Success(val uploaded: Int, val downloaded: Int) : SyncResult()
    data class Failure(val message: String) : SyncResult()
}

data class SyncItem(
    val locator: String,
    val percent: Float,
    val chapter: String,
    val updatedAt: Long
)

class LibraryRepository(
    private val context: Context,
    private val db: InkDatabase,
    private val settingsStore: SettingsStore,
    private val webDavStore: WebDavStore
) {

    private val booksDir: File
        get() = File(context.filesDir, "books").apply { mkdirs() }

    private val coversDir: File
        get() = File(context.filesDir, "covers").apply { mkdirs() }

    fun bookFile(book: BookEntity): File = File(booksDir, book.fileName)

    fun coverFile(book: BookEntity): File? =
        book.coverFile?.let { File(coversDir, it) }?.takeIf { it.exists() }

    fun observeBooks(): Flow<List<BookEntity>> = db.books().observeAll()

    fun observeRecent(): Flow<BookEntity?> = db.books().observeRecent()

    suspend fun findBook(id: String): BookEntity? = db.books().find(id)

    // ---------------- 分组 ----------------

    fun observeGroups(): Flow<List<BookGroupEntity>> = db.bookGroups().observeAll()

    suspend fun createGroup(name: String): BookGroupEntity = withContext(Dispatchers.IO) {
        val group = BookGroupEntity(id = UUID.randomUUID().toString(), name = name.trim())
        db.bookGroups().upsert(group)
        group
    }

    suspend fun renameGroup(id: String, name: String) {
        withContext(Dispatchers.IO) {
            val existing = db.bookGroups().find(id) ?: return@withContext
            db.bookGroups().upsert(existing.copy(name = name.trim()))
        }
    }

    /** 删除分组：组内书籍回到「未分组」，不删除书。 */
    suspend fun deleteGroup(id: String) {
        withContext(Dispatchers.IO) {
            db.withTransaction {
                db.books().clearGroup(id)
                db.bookGroups().delete(id)
            }
        }
    }

    /** 移动书籍到分组；groupId 为空表示移出分组。返回最终生效的 groupId。 */
    suspend fun setBookGroup(bookId: String, groupId: String): String = withContext(Dispatchers.IO) {
        val valid = if (groupId.isNotEmpty() && db.bookGroups().find(groupId) == null) "" else groupId
        db.books().setGroup(bookId, valid)
        valid
    }

    // ---------------- 导入 ----------------

    suspend fun importFromUri(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        try {
            val name = FileUtils.resolveName(context, uri)
            val ext = FileUtils.extensionOf(name)
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()

            val format = when {
                ext == "epub" -> "epub"
                ext == "txt" -> "txt"
                mime?.contains("epub", true) == true -> "epub"
                mime?.startsWith("text/") == true -> "txt"
                else -> return@withContext ImportResult.Failure("只支持 EPUB 与 TXT 文件")
            }

            val temp = File(context.cacheDir, "import_${System.currentTimeMillis()}.$format")
            try {
                FileUtils.copyUriToFile(context, uri, temp)
                ingest(temp, name, format, null)
            } finally {
                temp.delete()
            }
        } catch (e: Exception) {
            ImportResult.Failure(e.message ?: "导入失败")
        }
    }

    /**
     * 已经落在本地临时文件里的书（WebDAV 下载），直接入库。
     */
    suspend fun importLocalFile(
        file: File,
        displayName: String,
        format: String,
        sourcePath: String?
    ): ImportResult = withContext(Dispatchers.IO) {
        try {
            ingest(file, displayName, format, sourcePath)
        } catch (e: Exception) {
            ImportResult.Failure(e.message ?: "导入失败")
        }
    }

    private suspend fun ingest(
        file: File,
        displayName: String,
        format: String,
        sourcePath: String?
    ): ImportResult {
        val syncKey = sourcePath?.let { "dav:$it" }
            ?: "local:${displayName.lowercase()}:${file.length()}"

        val existing = db.books().findBySyncKey(syncKey)
        val id = existing?.id ?: UUID.randomUUID().toString()

        val target = File(booksDir, "$id.$format")
        if (file.absolutePath != target.absolutePath) {
            file.copyTo(target, overwrite = true)
        }

        TxtStore.evict(id)

        var title = FileUtils.titleFromFileName(displayName)
        var author = ""
        var coverFile: String? = existing?.coverFile
        var totalChars = 0
        var chunkCount = 0
        var chapterCount = 0

        if (format == "epub") {
            val meta = EpubMeta.read(target)
            if (meta.title.isNotBlank()) title = meta.title.trim()
            if (meta.author.isNotBlank()) author = meta.author.trim()
            meta.cover?.let { bytes ->
                val coverName = "$id.${meta.coverExt}"
                File(coversDir, coverName).writeBytes(bytes)
                coverFile = coverName
            }
        } else {
            val parsed = TxtStore.load(id, target)
            totalChars = parsed.text.length
            chunkCount = parsed.chunks.size
            chapterCount = parsed.chapters.size
            val coverName = "$id.jpg"
            if (CoverFactory.generate(title, author, File(coversDir, coverName))) {
                coverFile = coverName
            }
        }

        val book = BookEntity(
            id = id,
            title = title,
            author = author,
            format = format,
            fileName = target.name,
            coverFile = coverFile,
            sizeBytes = target.length(),
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
            lastReadAt = existing?.lastReadAt ?: 0L,
            totalChars = totalChars,
            chunkCount = chunkCount,
            chapterCount = chapterCount,
            sourcePath = sourcePath,
            syncKey = syncKey,
            progressPercent = existing?.progressPercent ?: 0f,
            progressLabel = existing?.progressLabel ?: "",
            finished = existing?.finished ?: false,
            groupId = existing?.groupId ?: ""
        )
        db.books().upsert(book)
        return ImportResult.Success(book, existing != null)
    }

    suspend fun deleteBook(book: BookEntity) = withContext(Dispatchers.IO) {
        db.books().delete(book.id)
        db.progress().delete(book.id)
        TxtStore.evict(book.id)
        runCatching { bookFile(book).delete() }
        runCatching { book.coverFile?.let { File(coversDir, it).delete() } }
    }

    // ---------------- 进度 ----------------

    suspend fun saveProgress(bookId: String, locator: String, percent: Float, chapter: String) {
        val now = System.currentTimeMillis()
        db.progress().put(ProgressEntity(bookId, locator, percent, chapter, now))
        db.books().touch(bookId, now, percent, chapter, percent >= 0.995f)
    }

    suspend fun progressOf(bookId: String): ProgressEntity? = db.progress().get(bookId)

    // ---------------- WebDAV 同步 ----------------

    suspend fun syncProgress(account: WebDavAccount): SyncResult = withContext(Dispatchers.IO) {
        try {
            val client = account.client()
            val remoteRaw = runCatching { client.readText(WebDavStore.PROGRESS_FILE) }.getOrNull()
            val remote = parseRemote(remoteRaw)

            val books = db.books().all()
            val localProgress = db.progress().all().associateBy { it.bookId }

            var uploaded = 0
            var downloaded = 0

            for (book in books) {
                val local = localProgress[book.id]
                val remoteItem = remote[book.syncKey]

                if (local == null && remoteItem == null) continue

                if (local == null && remoteItem != null) {
                    db.progress().put(
                        ProgressEntity(
                            book.id, remoteItem.locator, remoteItem.percent,
                            remoteItem.chapter, remoteItem.updatedAt
                        )
                    )
                    db.books().touch(
                        book.id, remoteItem.updatedAt, remoteItem.percent,
                        remoteItem.chapter, remoteItem.percent >= 0.995f
                    )
                    downloaded++
                    continue
                }

                if (local != null && remoteItem == null) {
                    remote[book.syncKey] = SyncItem(local.locator, local.percent, local.chapter, local.updatedAt)
                    uploaded++
                    continue
                }

                if (local != null && remoteItem != null) {
                    when {
                        local.updatedAt > remoteItem.updatedAt + 800 -> {
                            remote[book.syncKey] =
                                SyncItem(local.locator, local.percent, local.chapter, local.updatedAt)
                            uploaded++
                        }
                        remoteItem.updatedAt > local.updatedAt + 800 -> {
                            db.progress().put(
                                ProgressEntity(
                                    book.id, remoteItem.locator, remoteItem.percent,
                                    remoteItem.chapter, remoteItem.updatedAt
                                )
                            )
                            db.books().touch(
                                book.id, remoteItem.updatedAt, remoteItem.percent,
                                remoteItem.chapter, remoteItem.percent >= 0.995f
                            )
                            downloaded++
                        }
                        else -> Unit
                    }
                }
            }

            client.uploadText(buildPayload(remote), WebDavStore.PROGRESS_FILE)
            SyncResult.Success(uploaded, downloaded)
        } catch (e: Exception) {
            SyncResult.Failure(e.message ?: "同步失败")
        }
    }

    private fun parseRemote(raw: String?): MutableMap<String, SyncItem> {
        val out = LinkedHashMap<String, SyncItem>()
        if (raw.isNullOrBlank()) return out
        try {
            val root = JSONObject(raw)
            val books = root.optJSONObject("books") ?: return out
            val keys = books.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val o = books.optJSONObject(key) ?: continue
                out[key] = SyncItem(
                    locator = o.optString("locator", ""),
                    percent = o.optDouble("percent", 0.0).toFloat(),
                    chapter = o.optString("chapter", ""),
                    updatedAt = o.optLong("updatedAt", 0L)
                )
            }
        } catch (e: Exception) {
            // 忽略损坏的远端文件
        }
        return out
    }

    private fun buildPayload(items: Map<String, SyncItem>): String {
        val books = JSONObject()
        items.forEach { (key, item) ->
            books.put(
                key,
                JSONObject().apply {
                    put("locator", item.locator)
                    put("percent", item.percent.toDouble())
                    put("chapter", item.chapter)
                    put("updatedAt", item.updatedAt)
                }
            )
        }
        return JSONObject().apply {
            put("version", 1)
            put("device", android.os.Build.MODEL ?: "android")
            put("updatedAt", System.currentTimeMillis())
            put("books", books)
        }.toString()
    }

    suspend fun uploadBook(
        book: BookEntity,
        account: WebDavAccount,
        remoteDir: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val file = bookFile(book)
            if (!file.exists()) return@withContext Result.failure(Exception("本地文件已丢失"))
            val client = account.client()
            if (remoteDir.isNotBlank()) client.mkdirs(remoteDir)
            val remotePath = if (remoteDir.isBlank()) {
                "${FileUtils.safeName(book.title)}.${book.format}"
            } else {
                "$remoteDir/${FileUtils.safeName(book.title)}.${book.format}"
            }
            client.upload(file, remotePath)
            Result.success(remotePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
