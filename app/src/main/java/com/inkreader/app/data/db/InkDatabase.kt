package com.inkreader.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [BookEntity::class, ProgressEntity::class, BookmarkEntity::class],
    version = 1,
    exportSchema = false
)
abstract class InkDatabase : RoomDatabase() {

    abstract fun books(): BookDao
    abstract fun progress(): ProgressDao
    abstract fun bookmarks(): BookmarkDao

    companion object {
        @Volatile
        private var INSTANCE: InkDatabase? = null

        fun get(context: Context): InkDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    InkDatabase::class.java,
                    "inkreader.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
