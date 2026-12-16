package com.inkreader.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 书架条目。
 * fileName 为 books 目录下的相对文件名；coverFile 为 covers 目录下的相对文件名。
 */
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String = "",
    /** epub | txt */
    val format: String,
    val fileName: String,
    val coverFile: String? = null,
    val sizeBytes: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val lastReadAt: Long = 0L,
    val totalChars: Int = 0,
    val chunkCount: Int = 0,
    val chapterCount: Int = 0,
    /** 来自 WebDAV 时的远端相对路径 */
    val sourcePath: String? = null,
    /** 跨设备同步用的稳定键 */
    val syncKey: String,
    val progressPercent: Float = 0f,
    val progressLabel: String = "",
    val finished: Boolean = false,
    /** 所属分组 id；空字符串表示未分组 */
    @ColumnInfo(defaultValue = "")
    val groupId: String = ""
)

/** 书架分组。删除分组时只清空书籍的 groupId，不删除书籍本身。 */
@Entity(tableName = "book_groups")
data class BookGroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** 阅读进度，locator 是 JSON 字符串，由阅读引擎解释。 */
@Entity(tableName = "progress")
data class ProgressEntity(
    @PrimaryKey val bookId: String,
    val locator: String,
    val percent: Float,
    val chapter: String,
    val updatedAt: Long,
    val syncedAt: Long = 0L
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val locator: String,
    val label: String,
    val percent: Float,
    val createdAt: Long = System.currentTimeMillis()
)
