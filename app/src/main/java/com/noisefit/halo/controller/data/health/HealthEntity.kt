package com.noisefit.halo.controller.data.health

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

/** One live reading pushed by the watch while BASIC_DATA (165) streaming is on. */
@Entity(tableName = "health_samples", indices = [Index("timestampMs")])
data class HealthSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val steps: Int? = null,
    val calories: Int? = null,
    val distanceM: Int? = null,
    val heartRate: Int? = null,
    val spo2: Int? = null,
    val sleepMin: Int? = null,
    val stress: Int? = null,
    val battery: Int? = null,
    val source: String = "live"
)

/** One completed offline record fetched with 112/113 (daily, sleep, HR, SpO2, stress...). */
@Entity(tableName = "fitness_records", indices = [Index(value = ["recordTimeSec", "fnType"], unique = true)])
data class FitnessRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val recordTimeSec: Long,
    val fnType: Int,
    val fnName: String,
    /** Raw SEWear `fitness` sub-message fields flattened as `f4=...,f9=...` for debugging. */
    val summary: String,
    val steps: Int? = null,
    val calories: Int? = null,
    val distanceM: Int? = null,
    val sleepMinutes: Int? = null,
    val sleepScore: Int? = null,
    val sleepDeep: Int? = null,
    val sleepLight: Int? = null,
    val sleepRem: Int? = null,
    val hrMax: Int? = null,
    val hrMin: Int? = null,
    val hrResting: Int? = null,
    val hrAvg: Int? = null,
    val spo2Max: Int? = null,
    val spo2Min: Int? = null,
    val spo2Avg: Int? = null,
    val stressAvg: Int? = null,
    val syncedAtMs: Long
)

@Dao
interface HealthDao {
    @Insert
    suspend fun insertSample(sample: HealthSampleEntity): Long

    @Query("SELECT * FROM health_samples ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecentSamples(limit: Int): Flow<List<HealthSampleEntity>>

    @Query("SELECT MAX(timestampMs) FROM health_samples")
    suspend fun latestSampleMs(): Long?

    @Query("DELETE FROM health_samples WHERE timestampMs < :beforeMs")
    suspend fun pruneSamplesOlderThan(beforeMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecord(record: FitnessRecordEntity): Long

    @Query("SELECT * FROM fitness_records ORDER BY recordTimeSec DESC LIMIT :limit")
    fun observeRecords(limit: Int): Flow<List<FitnessRecordEntity>>

    @Query("SELECT * FROM fitness_records WHERE fnType = :fnType ORDER BY recordTimeSec DESC LIMIT :limit")
    fun observeRecordsByType(fnType: Int, limit: Int): Flow<List<FitnessRecordEntity>>

    @Query("SELECT * FROM fitness_records ORDER BY recordTimeSec DESC LIMIT 1")
    suspend fun latestRecord(): FitnessRecordEntity?

    @Query("SELECT COUNT(*) FROM fitness_records")
    suspend fun recordCount(): Int
}

@Database(
    entities = [HealthSampleEntity::class, FitnessRecordEntity::class],
    version = 1,
    exportSchema = false
)
abstract class HealthDatabase : RoomDatabase() {
    abstract fun healthDao(): HealthDao

    companion object {
        @Volatile private var INSTANCE: HealthDatabase? = null

        fun getInstance(context: Context): HealthDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HealthDatabase::class.java,
                    "halo_health.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
