package com.moviro.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchProgressDao {

    @Query("SELECT * FROM watch_progress ORDER BY updatedAt DESC, id")
    fun observeAll(): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE completed = 1 ORDER BY updatedAt DESC")
    fun observeCompleted(): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE id = :id LIMIT 1")
    suspend fun get(id: String): WatchProgressEntity?

    @Query("SELECT * FROM watch_progress WHERE id = :id LIMIT 1")
    fun observe(id: String): Flow<WatchProgressEntity?>

    @Query("SELECT * FROM watch_progress WHERE id IN (:keys) OR downloadId IN (:keys) ORDER BY updatedAt DESC")
    suspend fun findByAnyKey(keys: List<String>): List<WatchProgressEntity>

    @Query("SELECT * FROM watch_progress WHERE id IN (:keys) OR downloadId IN (:keys) ORDER BY updatedAt DESC")
    fun observeByAnyKey(keys: List<String>): Flow<List<WatchProgressEntity>>

    @Query("""
        SELECT * FROM watch_progress WHERE (seriesSlug = :seriesSlug OR id = :seriesSlug) AND positionMs > 0 AND durationMs > 0
        ORDER BY CASE WHEN seriesSlug = :seriesSlug THEN 0 ELSE 1 END, updatedAt DESC, id LIMIT 1
    """)
    fun observeLatestForSeries(seriesSlug: String): Flow<WatchProgressEntity?>

    @Upsert
    suspend fun upsert(entry: WatchProgressEntity)

    @Query("DELETE FROM watch_progress WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM watch_progress WHERE seriesSlug = :seriesSlug OR id = :seriesSlug")
    suspend fun deleteSeries(seriesSlug: String)

    @Query("DELETE FROM watch_progress")
    suspend fun clear()
}

@Dao
interface FavoriteDao {

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites WHERE slug = :slug LIMIT 1")
    fun observe(slug: String): Flow<FavoriteEntity?>

    @Query("SELECT * FROM favorites WHERE slug = :slug LIMIT 1")
    suspend fun get(slug: String): FavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE slug = :slug")
    suspend fun delete(slug: String)
}

@Dao
interface MovieCacheDao {

    @Query("SELECT * FROM movie_cache WHERE slug = :slug LIMIT 1")
    suspend fun get(slug: String): MovieCacheEntity?

    @Upsert
    suspend fun upsert(entry: MovieCacheEntity)
}
