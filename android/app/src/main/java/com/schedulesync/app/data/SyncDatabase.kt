package com.schedulesync.app.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [CourseEntity::class, PendingOpEntity::class, MetaEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class SyncDatabase : RoomDatabase() {
    abstract fun courseDao(): CourseDao
    abstract fun pendingOpDao(): PendingOpDao
    abstract fun metaDao(): MetaDao
}
