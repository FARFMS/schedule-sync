package com.schedulesync.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(courses: List<CourseEntity>)

    @Query("DELETE FROM courses")
    suspend fun clear()

    @androidx.room.Transaction
    suspend fun replaceAll(courses: List<CourseEntity>) { clear(); upsertAll(courses) }

    @Query("DELETE FROM courses WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM courses ORDER BY dayOfWeek, periodStart")
    fun observeAll(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses ORDER BY dayOfWeek, periodStart")
    suspend fun allOnce(): List<CourseEntity>

    @Query("SELECT COUNT(*) FROM courses")
    suspend fun countOnce(): Int
}

@Dao
interface PendingOpDao {
    @Insert
    suspend fun insert(op: PendingOpEntity)

    @Query("SELECT * FROM pending_ops ORDER BY createdAtMs ASC, id ASC")
    suspend fun orderedOnce(): List<PendingOpEntity>

    @Query("DELETE FROM pending_ops WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM pending_ops")
    suspend fun countOnce(): Int
}

@Dao
interface MetaDao {
    @Query("SELECT * FROM sync_meta WHERE key = 'schedule'")
    suspend fun getOnce(): MetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: MetaEntity)
}
