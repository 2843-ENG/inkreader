package com.inkreader.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {

    @Query(
        "SELECT * FROM books ORDER BY CASE WHEN lastReadAt = 0 THEN 1 ELSE 0 END, " +
            "lastReadAt DESC, addedAt DESC"
    )
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT 1")
    fun observeRecent(): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun find(id: String): BookEntity?

    @Query("SELECT * FROM books WHERE syncKey = :key LIMIT 1")
    suspend fun findBySyncKey(key: String): BookEntity?

    @Query("SELECT * FROM books")
    suspend fun all(): List<BookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE books SET lastReadAt = :time, progressPercent = :percent, " +
            "progressLabel = :label, finished = :finished WHERE id = :id"
    )
    suspend fun touch(id: String, time: Long, percent: Float, label: String, finished: Boolean)

    @Query("UPDATE books SET groupId = :groupId WHERE id = :bookId")
    suspend fun setGroup(bookId: String, groupId: String)

    @Query("UPDATE books SET groupId = '' WHERE groupId = :groupId")
    suspend fun clearGroup(groupId: String)
}

@Dao
interface BookGroupDao {

    @Query("SELECT * FROM book_groups ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<BookGroupEntity>>

    @Query("SELECT * FROM book_groups ORDER BY createdAt ASC")
    suspend fun all(): List<BookGroupEntity>

    @Query("SELECT * FROM book_groups WHERE id = :id")
    suspend fun find(id: String): BookGroupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(group: BookGroupEntity)

    @Query("DELETE FROM book_groups WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ProgressDao {

    @Query("SELECT * FROM progress WHERE bookId = :bookId")
    suspend fun get(bookId: String): ProgressEntity?

    @Query("SELECT * FROM progress")
    suspend fun all(): List<ProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(progress: ProgressEntity)

    @Query("DELETE FROM progress WHERE bookId = :bookId")
    suspend fun delete(bookId: String)

    @Query("UPDATE progress SET syncedAt = :time WHERE bookId = :bookId")
    suspend fun markSynced(bookId: String, time: Long)
}

@Dao
interface BookmarkDao {

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY percent ASC")
    fun observe(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY percent ASC")
    suspend fun list(bookId: String): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: String)
}
