package com.example.data

import android.content.Context
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE email = :email")
    suspend fun getUserByEmail(email: String): User?

    @Query("SELECT * FROM users")
    fun getAllUsersFlow(): Flow<List<User>>

    @Query("SELECT * FROM users")
    suspend fun getAllUsers(): List<User>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: User)

    @Update
    suspend fun updateUser(user: User)

    @Query("UPDATE users SET isOnline = :online, lastActiveTime = :time WHERE email = :email")
    suspend fun updateOnlineStatus(email: String, online: Boolean, time: Long = System.currentTimeMillis())

    @Query("UPDATE users SET isOnline = 0")
    suspend fun resetAllOnlineStatus()

    @Query("SELECT COUNT(*) FROM users")
    suspend fun getTotalUsersCount(): Int

    @Query("SELECT COUNT(*) FROM users WHERE isOnline = 1")
    suspend fun getOnlineUsersCount(): Int
}

@Dao
interface MoodLogDao {
    @Query("SELECT * FROM mood_logs WHERE userEmail = :email ORDER BY timestamp DESC")
    fun getLogsForUserFlow(email: String): Flow<List<MoodLog>>

    @Query("SELECT * FROM mood_logs WHERE userEmail = :email ORDER BY timestamp DESC")
    suspend fun getLogsForUser(email: String): List<MoodLog>

    @Query("SELECT * FROM mood_logs ORDER BY timestamp DESC")
    fun getAllLogsFlow(): Flow<List<MoodLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMoodLog(log: MoodLog)

    @Query("DELETE FROM mood_logs WHERE id = :id")
    suspend fun deleteLogById(id: Int)
}

@Dao
interface ExerciseDao {
    @Query("SELECT * FROM exercises")
    fun getAllExercisesFlow(): Flow<List<Exercise>>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun getExerciseById(id: String): Exercise?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExercise(exercise: Exercise)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(exercises: List<Exercise>)
}

@Dao
interface ExerciseProgressDao {
    @Query("SELECT * FROM exercise_progress WHERE userEmail = :email ORDER BY completedTimestamp DESC")
    fun getProgressForUserFlow(email: String): Flow<List<ExerciseProgress>>

    @Query("SELECT * FROM exercise_progress WHERE userEmail = :email ORDER BY completedTimestamp DESC")
    suspend fun getProgressForUser(email: String): List<ExerciseProgress>

    @Query("SELECT * FROM exercise_progress ORDER BY completedTimestamp DESC")
    fun getAllProgressFlow(): Flow<List<ExerciseProgress>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProgress(progress: ExerciseProgress)

    @Query("SELECT COUNT(*) FROM exercise_progress WHERE userEmail = :email")
    suspend fun getCompletionCountForUser(email: String): Int
}

@Dao
interface GratitudeDao {
    @Query("SELECT * FROM gratitude_entries WHERE userEmail = :email ORDER BY timestamp DESC")
    fun getGratitudeForUserFlow(email: String): Flow<List<GratitudeEntry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGratitude(entry: GratitudeEntry)

    @Query("DELETE FROM gratitude_entries WHERE id = :id")
    suspend fun deleteGratitudeById(id: Int)
}

@Database(
    entities = [User::class, MoodLog::class, Exercise::class, ExerciseProgress::class, GratitudeEntry::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun moodLogDao(): MoodLogDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun exerciseProgressDao(): ExerciseProgressDao
    abstract fun gratitudeDao(): GratitudeDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context, scope: CoroutineScope): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "mental_health_db"
                )
                .fallbackToDestructiveMigration()
                .addCallback(AppDatabaseCallback(scope))
                .build()
                INSTANCE = instance
                instance
            }
        }

        private class AppDatabaseCallback(
            private val scope: CoroutineScope
        ) : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                INSTANCE?.let { database ->
                    scope.launch(Dispatchers.IO) {
                        populateExercises(database.exerciseDao())
                        seedAdminUser(database.userDao())
                    }
                }
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                // Reset online status of users to avoid stale sessions on app restart
                INSTANCE?.let { database ->
                    scope.launch(Dispatchers.IO) {
                        database.userDao().resetAllOnlineStatus()
                        seedAdminUser(database.userDao())
                    }
                }
            }

            private suspend fun seedAdminUser(userDao: UserDao) {
                // Prepopulate Asad as admin so they can log in instantly
                val admin = User(
                    email = "asadarisar21@gmail.com",
                    passwordHash = "Asad.0796", // Simple plain password hash for ease of review & testing
                    name = "ASAD ARISAR",
                    age = 21,
                    gender = "Male",
                    country = "Pakistan",
                    profileDp = "avatar_3",
                    isAdmin = true,
                    isOnline = false
                )
                userDao.insertUser(admin)
            }

            private suspend fun populateExercises(exerciseDao: ExerciseDao) {
                val exercises = listOf(
                    // Guided Medititation
                    Exercise(
                        id = "med_mindful_breathing",
                        title = "Mindful Alternate Breathing",
                        category = "Meditation",
                        durationMinutes = 5,
                        description = "A peaceful breathing session designed to balance your nervous system, decrease heart rate, and focus your mind.",
                        steps = "Find a comfortable seated position;Close your eyes and take two deep settling breaths;Inhale slowly through your nose for 4 seconds;Hold your breath gently for 4 seconds;Exhale slowly through your mouth for 4 seconds;Wait 4 seconds before the next breath;Repeat this calm circle of breathing.",
                        benefit = "Reduces acute stress, lowers anxiety levels, and sharpens sensory clarity."
                    ),
                    Exercise(
                        id = "med_mind_clutter",
                        title = "Mental Declutter scan",
                        category = "Meditation",
                        durationMinutes = 10,
                        description = "A progressive body and mental sweep to release tension, unclasp muscles, and let go of floating worries.",
                        steps = "Lie down or sit back comfortably;Focus on your toes, slowly tense then release them;Progress up your body through calves, thighs, and abdomen;With each breath feel physical tension dissolving;Acknowledge passing worrisome thoughts like distant clouds without gripping;Rest in the expansive deep quiet state.",
                        benefit = "Improves muscular relaxation, improves sleep prep, and calms racing thoughts."
                    ),
                    Exercise(
                        id = "med_gratitude",
                        title = "Gratitude Heart Focus",
                        category = "Meditation",
                        durationMinutes = 8,
                        description = "Direct your attention to positive appreciation, cultivating warm emotional resilience.",
                        steps = "Place one hand gently on your heart;Visualize a person or memory that brings instant warmth;Inhale that memory deeply, filling your chest space;Write to yourself three things you appreciate in this moment;Express internal gratitude to your body for its tireless effort;Open your eyes with a gentle personal smile.",
                        benefit = "Boosts endorphins, shifts attention away from anxiety, feeds inner peace."
                    ),
                    // Physical/Healthy Exercises
                    Exercise(
                        id = "phy_shoulder_neck",
                        title = "Desk Neck & Shoulder Relief",
                        category = "Physical",
                        durationMinutes = 5,
                        description = "Quick physical stretches to release somatic stress build-up of your active day.",
                        steps = "Sit upright with your shoulders dropped;Softly roll your neck in circles clockwise (5 times);Change direction and roll counter-clockwise (5 times);Clasp hands behind your back and stretch chest outwards;Reach both arms high to the ceiling and extend;Relax and roll your shoulders back.",
                        benefit = "Eases tension headaches, adjusts rounded desk-posture, improves localized circulation."
                    ),
                    Exercise(
                        id = "phy_restorative_walk",
                        title = "Mindful Pacing Walk",
                        category = "Physical",
                        durationMinutes = 12,
                        description = "Synchronize deliberate slow physical steps with sensory awareness for grounding.",
                        steps = "Stand tall and feel your feet anchoring safely into the floor;Take slow, deliberate paces forward;Coordinate breathing with steps: 3 steps to inhale, 3 steps to exhale;Acknowledge 3 colors in your view, 2 sounds, and the physical wind;Complete pacing back and forth slowly;Express appreciation to your legs.",
                        benefit = "Instantly redirects acute anxiety or mental lockups, promotes natural movement."
                    ),
                    Exercise(
                        id = "phy_cardio_flow",
                        title = "Vibrant Circulation Flow",
                        category = "Physical",
                        durationMinutes = 7,
                        description = "Light full-body healthy activations to trigger blood oxygenation and positive chemistry.",
                        steps = "Stand in an open space;Begin with light, elastic bouncing on your toes (1 minute);Move into gentle, rhythmic high-knees to raise your pulse;Perform slow body-weight squats, exhaling as you ascend (10 reps);Reach and swing arms horizontally to stretch ribs;Finish with a deep hand-on-stomach deep breath.",
                        benefit = "Releases fatigue, triggers dopamine and fresh oxygenation, energizes physical state."
                    )
                )
                exerciseDao.insertAll(exercises)
            }
        }
    }
}
