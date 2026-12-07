package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "videos")
data class VideoItemEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val durationMs: Long,
    val lastPositionMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val resolution: String = "",
    val isNetworkStream: Boolean = false,
    val isDemo: Boolean = false,
    val sourceLanguageHint: String = "English",
    val cachedDubLanguages: String = "",
    val thumbnailPath: String? = null,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "dub_cues",
    primaryKeys = ["videoUri", "targetLanguageCode", "segmentIndex", "startMs"]
)
data class CachedDubCueEntity(
    val videoUri: String,
    val targetLanguageCode: String,
    val segmentIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val originalText: String,
    val translatedText: String,
    val detectedSourceLanguage: String
)

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<VideoItemEntity>>

    @Query("SELECT * FROM videos WHERE uri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): VideoItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(video: VideoItemEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(videos: List<VideoItemEntity>)

    @Query("UPDATE videos SET lastPositionMs = :positionMs, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END WHERE uri = :uri")
    suspend fun updateProgress(uri: String, positionMs: Long, durationMs: Long)

    @Query("UPDATE videos SET cachedDubLanguages = :languages WHERE uri = :uri")
    suspend fun updateCachedLanguages(uri: String, languages: String)

    @Query("UPDATE videos SET thumbnailPath = :thumbnailPath WHERE uri = :uri")
    suspend fun updateThumbnailPath(uri: String, thumbnailPath: String)

    @Query("DELETE FROM videos WHERE uri = :uri")
    suspend fun deleteByUri(uri: String)
}

@Dao
interface DubCacheDao {
    @Query("SELECT * FROM dub_cues WHERE videoUri = :videoUri AND targetLanguageCode = :langCode ORDER BY startMs ASC")
    suspend fun getAllCuesForVideo(videoUri: String, langCode: String): List<CachedDubCueEntity>

    @Query("SELECT * FROM dub_cues WHERE videoUri = :videoUri AND targetLanguageCode = :langCode AND segmentIndex = :segmentIndex ORDER BY startMs ASC")
    suspend fun getSegmentCues(videoUri: String, langCode: String, segmentIndex: Int): List<CachedDubCueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCues(cues: List<CachedDubCueEntity>)

    @Query("DELETE FROM dub_cues WHERE videoUri = :videoUri AND targetLanguageCode = :langCode AND segmentIndex = :segmentIndex")
    suspend fun deleteSegment(videoUri: String, langCode: String, segmentIndex: Int)
}

@Database(
    entities = [VideoItemEntity::class, CachedDubCueEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao
    abstract fun dubCacheDao(): DubCacheDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "bhashaplay.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
