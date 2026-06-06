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

@Entity(tableName = "ball_recovery_sessions")
data class BallRecoverySession(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val timestamp: Long,
    val ballType: String,
    val ballColor: String,
    val confidenceScore: Int,
    val fusionAnglesCount: Int,
    val status: String, // "RECOVERED", "LOST_PROBABLE", "SEARCHING"
    val terrainType: String, // "Rough", "Light Grass", "Deep Leaves", "Shadowed"
    val notes: String
)

@Dao
interface BallRecoveryDao {
    @Query("SELECT * FROM ball_recovery_sessions ORDER BY timestamp DESC")
    fun getAllSessions(): Flow<List<BallRecoverySession>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: BallRecoverySession)

    @Query("DELETE FROM ball_recovery_sessions WHERE id = :id")
    suspend fun deleteSession(id: Int)

    @Query("DELETE FROM ball_recovery_sessions")
    suspend fun clearAll()
}

@Database(entities = [BallRecoverySession::class], version = 1, exportSchema = false)
abstract class BallRecoveryDb : RoomDatabase() {
    abstract fun recoveryDao(): BallRecoveryDao

    companion object {
        @Volatile
        private var INSTANCE: BallRecoveryDb? = null

        fun getDatabase(context: Context): BallRecoveryDb {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    BallRecoveryDb::class.java,
                    "ball_recovery_db"
                ).fallbackToDestructiveMigration().build()
                INSTANCE = instance
                instance
            }
        }
    }
}
