package com.noisefit.halo.controller.data.tally

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tally_sessions")
data class TallySessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    val target: Int,
    val count: Int,
    val totalTaps: Int,
    val startedAtMs: Long,
    val lastTapAtMs: Long,
    val inputMode: String
)

@Entity(
    tableName = "tally_events",
    foreignKeys = [
        ForeignKey(
            entity = TallySessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class TallyEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val delta: Int,
    val countAfter: Int,
    val source: String,
    val timestampMs: Long
)

@Dao
interface TallyDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: TallySessionEntity): Long

    @Query("SELECT * FROM tally_sessions ORDER BY lastTapAtMs DESC LIMIT 1")
    suspend fun getLatestSession(): TallySessionEntity?

    @Query("SELECT * FROM tally_sessions ORDER BY lastTapAtMs DESC LIMIT 30")
    fun observeRecentSessions(): Flow<List<TallySessionEntity>>

    @Insert
    suspend fun insertEvent(event: TallyEventEntity)

    @Query("SELECT * FROM tally_events WHERE sessionId = :sessionId ORDER BY timestampMs ASC")
    suspend fun getEventsForSession(sessionId: Long): List<TallyEventEntity>
}

@Database(entities = [TallySessionEntity::class, TallyEventEntity::class], version = 1, exportSchema = false)
abstract class TallyDatabase : RoomDatabase() {
    abstract fun tallyDao(): TallyDao

    companion object {
        @Volatile private var INSTANCE: TallyDatabase? = null

        fun getInstance(context: Context): TallyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TallyDatabase::class.java,
                    "halo_tally.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
