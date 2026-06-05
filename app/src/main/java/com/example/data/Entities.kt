package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class User(
    @PrimaryKey val email: String,
    val passwordHash: String,
    val name: String,
    val age: Int,
    val gender: String,
    val country: String,
    val profileDp: String, // Predefined avatar code (e.g. "avatar_1") or custom base64
    val isAdmin: Boolean = false,
    val registrationDate: Long = System.currentTimeMillis(),
    val isOnline: Boolean = false,
    val lastActiveTime: Long = System.currentTimeMillis()
)

@Entity(tableName = "mood_logs")
data class MoodLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val userEmail: String,
    val rating: Int, // 1 (Terrible) to 5 (Excellent)
    val notes: String,
    val timestamp: Long = System.currentTimeMillis(),
    val imageBase64: String? = null, // Store analyzed picture as base64 string
    val emotionalAnalysis: String? = null, // Gemini analysis result
    val dominantEmotion: String? = null // e.g., "Calm", "Anxious", "Happy", "Sad"
)

@Entity(tableName = "exercises")
data class Exercise(
    @PrimaryKey val id: String,
    val title: String,
    val category: String, // "Meditation" or "Physical"
    val durationMinutes: Int,
    val description: String,
    val steps: String, // Semi-colon separated detailed instructions
    val benefit: String
)

@Entity(tableName = "exercise_progress")
data class ExerciseProgress(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val userEmail: String,
    val exerciseId: String,
    val exerciseTitle: String,
    val category: String,
    val completedTimestamp: Long = System.currentTimeMillis(),
    val durationMinutes: Int
)

@Entity(tableName = "gratitude_entries")
data class GratitudeEntry(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val userEmail: String,
    val note: String,
    val timestamp: Long = System.currentTimeMillis()
)
