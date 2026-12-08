package com.example.data.local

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
import androidx.room.Transaction
import com.example.data.TimePunch
import com.example.data.UserWorkSettings
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "user_work_settings")
data class UserWorkSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val employeeName: String? = null,
    val dailyShiftMinutes: Int = 480,
    val mealBreakMinutes: Int = 60,
    val cycleResetDay: Int = 10,
    val overtimeMode: String = "OVERTIME_PAY",
    val requireBiometrics: Boolean = false,
    val themeMode: String = "SYSTEM",
    val remindersEnabled: Boolean = true,
    val reminderEntryMinute: Int = 480,
    val reminderBreakStartMinute: Int = 720,
    val reminderBreakEndMinute: Int = 780,
    val reminderExitMinute: Int = 1020,
    val scheduledShiftEnabled: Boolean = false,
    val scheduledStartMinute: Int = 480,
    val scheduledEndMinute: Int = 1020,
    val onboardingCompleted: Boolean = false
) {
    fun toDomain(): UserWorkSettings = UserWorkSettings(
        employeeName = employeeName,
        dailyShiftMinutes = dailyShiftMinutes,
        mealBreakMinutes = mealBreakMinutes,
        cycleResetDay = cycleResetDay,
        overtimeMode = overtimeMode,
        requireBiometrics = requireBiometrics,
        themeMode = themeMode,
        remindersEnabled = remindersEnabled,
        reminderEntryMinute = reminderEntryMinute,
        reminderBreakStartMinute = reminderBreakStartMinute,
        reminderBreakEndMinute = reminderBreakEndMinute,
        reminderExitMinute = reminderExitMinute,
        scheduledShiftEnabled = scheduledShiftEnabled,
        scheduledStartMinute = scheduledStartMinute,
        scheduledEndMinute = scheduledEndMinute,
        onboardingCompleted = onboardingCompleted
    )

    companion object {
        fun fromDomain(settings: UserWorkSettings): UserWorkSettingsEntity = UserWorkSettingsEntity(
            id = 1,
            employeeName = settings.employeeName,
            dailyShiftMinutes = settings.dailyShiftMinutes,
            mealBreakMinutes = settings.mealBreakMinutes,
            cycleResetDay = settings.cycleResetDay,
            overtimeMode = settings.overtimeMode,
            requireBiometrics = settings.requireBiometrics,
            themeMode = settings.themeMode,
            remindersEnabled = settings.remindersEnabled,
            reminderEntryMinute = settings.reminderEntryMinute,
            reminderBreakStartMinute = settings.reminderBreakStartMinute,
            reminderBreakEndMinute = settings.reminderBreakEndMinute,
            reminderExitMinute = settings.reminderExitMinute,
            scheduledShiftEnabled = settings.scheduledShiftEnabled,
            scheduledStartMinute = settings.scheduledStartMinute,
            scheduledEndMinute = settings.scheduledEndMinute,
            onboardingCompleted = settings.onboardingCompleted
        )
    }
}

@Entity(tableName = "time_punches")
data class TimePunchEntity(
    @PrimaryKey val id: String,
    val epochMillis: Long,
    val dateKey: String,
    val punchType: String,
    val latitude: Double?,
    val longitude: Double?,
    val addressLabel: String,
    val biometricVerified: Boolean,
    val manualEntry: Boolean,
    val note: String?
) {
    fun toDomain(): TimePunch = TimePunch(
        id = id,
        epochMillis = epochMillis,
        dateKey = dateKey,
        punchType = punchType,
        latitude = latitude,
        longitude = longitude,
        addressLabel = addressLabel,
        biometricVerified = biometricVerified,
        manualEntry = manualEntry,
        note = note
    )

    companion object {
        fun fromDomain(punch: TimePunch): TimePunchEntity = TimePunchEntity(
            id = punch.id,
            epochMillis = punch.epochMillis,
            dateKey = punch.dateKey,
            punchType = punch.punchType,
            latitude = punch.latitude,
            longitude = punch.longitude,
            addressLabel = punch.addressLabel,
            biometricVerified = punch.biometricVerified,
            manualEntry = punch.manualEntry,
            note = punch.note
        )
    }
}

@Dao
interface PontoDao {
    @Query("SELECT * FROM user_work_settings WHERE id = 1")
    fun observeSettings(): Flow<UserWorkSettingsEntity?>

    @Query("SELECT * FROM user_work_settings WHERE id = 1")
    suspend fun getSettingsOnce(): UserWorkSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(entity: UserWorkSettingsEntity)

    @Query("SELECT * FROM time_punches ORDER BY epochMillis DESC")
    fun observePunches(): Flow<List<TimePunchEntity>>

    @Query("SELECT * FROM time_punches ORDER BY epochMillis DESC")
    suspend fun getAllPunchesOnce(): List<TimePunchEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPunch(entity: TimePunchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllPunches(entities: List<TimePunchEntity>)

    @Query("DELETE FROM time_punches WHERE id = :punchId")
    suspend fun deletePunchById(punchId: String)

    @Query("DELETE FROM time_punches")
    suspend fun clearAllPunches()

    @Transaction
    suspend fun replaceAllData(
        settings: UserWorkSettingsEntity,
        punches: List<TimePunchEntity>
    ) {
        upsertSettings(settings)
        clearAllPunches()
        if (punches.isNotEmpty()) {
            upsertAllPunches(punches)
        }
    }
}

@Database(
    entities = [UserWorkSettingsEntity::class, TimePunchEntity::class],
    version = 1,
    exportSchema = false
)
abstract class PontoDatabase : RoomDatabase() {
    abstract fun pontoDao(): PontoDao

    companion object {
        private const val DATABASE_NAME = "pontocert_local.db"

        @Volatile
        private var INSTANCE: PontoDatabase? = null

        fun getInstance(context: Context): PontoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PontoDatabase::class.java,
                    DATABASE_NAME
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
