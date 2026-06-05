package com.example

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.api.EmotionAnalysisResult
import com.example.api.GeminiClient
import com.example.data.*
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

// --- Navigation Screens ---
sealed class Screen {
    object Login : Screen()
    object Signup : Screen()
    object MainHub : Screen()
    object AdminHub : Screen()
}

sealed class SubTab {
    object Dashboard : SubTab()
    object ImageAnalysis : SubTab()
    object Exercises : SubTab()
    object Profile : SubTab()
}

// --- Main App ViewModel ---
class MentalHealthViewModel(
    private val userDao: UserDao,
    private val moodLogDao: MoodLogDao,
    private val exerciseDao: ExerciseDao,
    private val exerciseProgressDao: ExerciseProgressDao,
    private val gratitudeDao: GratitudeDao
) : ViewModel() {

    private val TAG = "MentalHealthViewModel"

    // UI States
    var currentScreen = mutableStateOf<Screen>(Screen.Login)
    var selectedUser = mutableStateOf<User?>(null)
    var activeSubTab = mutableStateOf<SubTab>(SubTab.Dashboard)

    // User Mood Real-time Flows
    val userMoodLogs = MutableStateFlow<List<MoodLog>>(emptyList())
    val userExerciseProgress = MutableStateFlow<List<ExerciseProgress>>(emptyList())
    val userGratitudeEntries = MutableStateFlow<List<GratitudeEntry>>(emptyList())
    val allExercises = MutableStateFlow<List<Exercise>>(emptyList())

    // Admin Panel Real-time Flows
    val allPlatformUsers = MutableStateFlow<List<User>>(emptyList())
    val allPlatformMoodLogs = MutableStateFlow<List<MoodLog>>(emptyList())
    val allPlatformProgress = MutableStateFlow<List<ExerciseProgress>>(emptyList())

    // Live Metrics
    val totalUsers = MutableStateFlow(0)
    val onlineUsersCount = MutableStateFlow(0)
    val offlineUsersCount = MutableStateFlow(0)

    // Active Exercise Player
    var activeStreamingExercise = mutableStateOf<Exercise?>(null)

    // Temporary Image Analysis State
    var selectedImageUri = mutableStateOf<Uri?>(null)
    var isAnalyzingImage = mutableStateOf(false)
    var latestAnalysisResult = mutableStateOf<EmotionAnalysisResult?>(null)

    init {
        // Load global exercises
        viewModelScope.launch {
            exerciseDao.getAllExercisesFlow().collect {
                allExercises.value = it
            }
        }
    }

    // Load logged in user's individual statistics
    fun selectLoggedInUser(user: User) {
        selectedUser.value = user
        viewModelScope.launch {
            // Put user online
            userDao.updateOnlineStatus(user.email, true)
            refreshDashboardData(user.email)
            refreshAdminStatsIfRequired(user.isAdmin)
        }
    }

    private fun refreshDashboardData(email: String) {
        viewModelScope.launch {
            // Load mood logs
            moodLogDao.getLogsForUserFlow(email).collect {
                userMoodLogs.value = it
            }
        }
        viewModelScope.launch {
            // Load exercise progress
            exerciseProgressDao.getProgressForUserFlow(email).collect {
                userExerciseProgress.value = it
            }
        }
        viewModelScope.launch {
            // Load gratitude journal notes
            gratitudeDao.getGratitudeForUserFlow(email).collect {
                userGratitudeEntries.value = it
            }
        }
    }

    fun submitGratitude(note: String) {
        val email = selectedUser.value?.email ?: return
        viewModelScope.launch {
            gratitudeDao.insertGratitude(com.example.data.GratitudeEntry(userEmail = email, note = note))
        }
    }

    fun deleteGratitude(id: Int) {
        viewModelScope.launch {
            gratitudeDao.deleteGratitudeById(id)
        }
    }

    private fun refreshAdminStatsIfRequired(isAdmin: Boolean) {
        if (isAdmin) {
            viewModelScope.launch {
                // Load users list
                userDao.getAllUsersFlow().collect { users ->
                    allPlatformUsers.value = users
                    totalUsers.value = users.size
                    val online = users.count { it.isOnline }
                    onlineUsersCount.value = online
                    offlineUsersCount.value = users.size - online
                }
            }
            viewModelScope.launch {
                // Load mood logs globally
                moodLogDao.getAllLogsFlow().collect { logs ->
                    allPlatformMoodLogs.value = logs
                }
            }
            viewModelScope.launch {
                // Load completion logs globally
                exerciseProgressDao.getAllProgressFlow().collect { progress ->
                    allPlatformProgress.value = progress
                }
            }
        }
    }

    // Trigger explicit session status changes when switching screens
    fun triggerLogOut() {
        val email = selectedUser.value?.email
        selectedUser.value = null
        currentScreen.value = Screen.Login
        activeSubTab.value = SubTab.Dashboard
        latestAnalysisResult.value = null
        selectedImageUri.value = null

        if (email != null) {
            viewModelScope.launch {
                userDao.updateOnlineStatus(email, false)
            }
        }
    }

    // User check-in
    fun submitMoodCheckIn(rating: Int, notes: String, imageB64: String? = null, analysis: String? = null, dominant: String? = null, onCompleted: () -> Unit) {
        val email = selectedUser.value?.email ?: return
        viewModelScope.launch {
            val log = MoodLog(
                userEmail = email,
                rating = rating,
                notes = notes,
                imageBase64 = imageB64,
                emotionalAnalysis = analysis,
                dominantEmotion = dominant
            )
            moodLogDao.insertMoodLog(log)
            withContext(Dispatchers.Main) {
                onCompleted()
            }
        }
    }

    // Analyze emotional state from chosen picture
    fun analyzeSelectedPicture(context: android.content.Context, bitmap: Bitmap) {
        val user = selectedUser.value ?: return
        isAnalyzingImage.value = true
        latestAnalysisResult.value = null

        viewModelScope.launch {
            try {
                // Read API Key securely via BuildConfig or standard environments
                val apiKey = BuildConfig.GEMINI_API_KEY ?: ""
                Log.d(TAG, "Starting emotional analysis via Gemini, key length: ${apiKey.length}")
                
                // Let the scanner bar animate briefly to build responsive tactile feedback
                delay(400)

                val result = GeminiClient.analyzeImageEmotion(bitmap, apiKey)
                
                withContext(Dispatchers.Main) {
                    latestAnalysisResult.value = result
                    isAnalyzingImage.value = false
                    
                    // Auto-append this image check-in to mood log
                    val b64 = GeminiClient.bitmapToBase64(bitmap)
                    submitMoodCheckIn(
                        rating = result.rating,
                        notes = "Derived via visual state analysis: ${result.analysis}",
                        imageB64 = b64,
                        analysis = result.analysis,
                        dominant = result.emotion,
                        onCompleted = {
                            Toast.makeText(context, "Analyzed Emotion: ${result.emotion}. Mood logged!", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in image analysis: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    isAnalyzingImage.value = false
                    Toast.makeText(context, "Analysis processing issue. Please try again.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Complete meditation / stretch exercise
    fun completeActiveExercise(onComplete: () -> Unit) {
        val user = selectedUser.value ?: return
        val exercise = activeStreamingExercise.value ?: return
        viewModelScope.launch {
            val progress = ExerciseProgress(
                userEmail = user.email,
                exerciseId = exercise.id,
                exerciseTitle = exercise.title,
                category = exercise.category,
                durationMinutes = exercise.durationMinutes
            )
            exerciseProgressDao.insertProgress(progress)
            
            withContext(Dispatchers.Main) {
                activeStreamingExercise.value = null
                onComplete()
            }
        }
    }

    // Edit user details
    fun updateProfile(name: String, age: Int, gender: String, country: String, dp: String, onCompleted: () -> Unit) {
        val user = selectedUser.value ?: return
        viewModelScope.launch {
            val updatedUser = user.copy(
                name = name,
                age = age,
                gender = gender,
                country = country,
                profileDp = dp
            )
            userDao.insertUser(updatedUser)
            selectedUser.value = updatedUser
            withContext(Dispatchers.Main) {
                onCompleted()
            }
        }
    }

    // Prepopulate simulation data inside Admin panel to showcase layout integrity instantly
    fun seedSimulationUsersForAdmin() {
        viewModelScope.launch {
            val simulationUsers = listOf(
                User("zoya@gmail.com", "pass", "Zoya Malik", 22, "Female", "UAE", "avatar_1", false, System.currentTimeMillis() - 86400000 * 5, true),
                User("khan@gmail.com", "pass", "Ahmad Khan", 29, "Male", "Pakistan", "avatar_2", false, System.currentTimeMillis() - 86400000 * 3, false),
                User("sarah@gmail.com", "pass", "Sarah Jones", 35, "Female", "UK", "avatar_4", false, System.currentTimeMillis() - 86400000 * 10, true),
                User("haris@gmail.com", "pass", "Haris Ali", 19, "Male", "Pakistan", "avatar_5", false, System.currentTimeMillis() - 86400000 * 1, false)
            )
            for (su in simulationUsers) {
                userDao.insertUser(su)
                
                // Add simulated historic mood logs for beautiful platform graph metrics
                val timeOffset = 86400000L
                moodLogDao.insertMoodLog(MoodLog(userEmail = su.email, rating = 4, notes = "Feeling relaxed.", timestamp = System.currentTimeMillis() - timeOffset))
                moodLogDao.insertMoodLog(MoodLog(userEmail = su.email, rating = 3, notes = "Average busy routine.", timestamp = System.currentTimeMillis() - timeOffset * 2))
                moodLogDao.insertMoodLog(MoodLog(userEmail = su.email, rating = 5, notes = "Best workout results!", timestamp = System.currentTimeMillis() - timeOffset * 3))
            }
        }
    }
}

// --- Main Application Launcher Entry point ---
class MainActivity : ComponentActivity() {
    private lateinit var appDatabase: AppDatabase
    private lateinit var viewModel: MentalHealthViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Initialize Room Database carefully
        appDatabase = AppDatabase.getDatabase(applicationContext, lifecycleScope)

        // Pre-seed admin on startup to guarantee access
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val adminUser = com.example.data.User(
                email = "asadarisar21@gmail.com",
                passwordHash = "Asad.0796",
                name = "ASAD ARISAR",
                age = 21,
                gender = "Male",
                country = "Pakistan",
                profileDp = "avatar_3",
                isAdmin = true,
                isOnline = false
            )
            appDatabase.userDao().insertUser(adminUser)
        }
        
        viewModel = MentalHealthViewModel(
            userDao = appDatabase.userDao(),
            moodLogDao = appDatabase.moodLogDao(),
            exerciseDao = appDatabase.exerciseDao(),
            exerciseProgressDao = appDatabase.exerciseProgressDao(),
            gratitudeDao = appDatabase.gratitudeDao()
        )

        setContent {
            MyApplicationTheme {
                AppNavigator(viewModel = viewModel)
            }
        }
    }
}

// --- Core Screen Orchestrator Navigation ---
@Composable
fun AppNavigator(viewModel: MentalHealthViewModel) {
    val current by remember { viewModel.currentScreen }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                fadeIn(animationSpec = tween(150)).togetherWith(
                    fadeOut(animationSpec = tween(150))
                )
            },
            label = "ScreenTransition"
        ) { state ->
            when (state) {
                is Screen.Login -> LoginScreen(viewModel = viewModel)
                is Screen.Signup -> SignupScreen(viewModel = viewModel)
                is Screen.MainHub -> MainHubScreen(viewModel = viewModel)
                is Screen.AdminHub -> AdminHubScreen(viewModel = viewModel)
            }
        }
    }
}

// - Helper profile avatars
val avatars = listOf("avatar_1", "avatar_2", "avatar_3", "avatar_4", "avatar_5", "avatar_6")
val avatarEmojis = mapOf(
    "avatar_1" to "🧘‍♀️",
    "avatar_2" to "🍃",
    "avatar_3" to "☀️",
    "avatar_4" to "🌸",
    "avatar_5" to "✨",
    "avatar_6" to "🏔️"
)

// --- USER LOGIN SCREEN ---
@Composable
fun LoginScreen(viewModel: MentalHealthViewModel) {
    val context = LocalContext.current
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val appDatabase = AppDatabase.getDatabase(context, scope)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF7F9FB)), // Minimalist body bg
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Elegant brand indicator icon
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFF0FDFA)) // Teal 50
                    .border(BorderStroke(1.dp, Color(0xFFE2E8F0)), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Spa,
                    contentDescription = "Mindfulness logo",
                    tint = Color(0xFF0D9488), // Teal 600
                    modifier = Modifier.size(36.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "SERENE MIND",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color.Black,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = 2.sp
            )
            Text(
                text = "Your gentle space for daily mental focus",
                fontSize = 13.sp,
                color = Color.Black,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 14.dp)
            )

            Spacer(modifier = Modifier.height(32.dp))

            // Outlined Fields with clean borders and container colors
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email Address", color = Color.Black) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.Black,
                    unfocusedTextColor = Color.Black,
                    focusedBorderColor = Color(0xFF0D9488),
                    unfocusedBorderColor = Color(0xFFE2E8F0),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("email_input"),
                shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Default.Email, contentDescription = "Email", tint = Color(0xFF94A3B8)) }
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password", color = Color.Black) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.Black,
                    unfocusedTextColor = Color.Black,
                    focusedBorderColor = Color(0xFF0D9488),
                    unfocusedBorderColor = Color(0xFFE2E8F0),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                ),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("password_input"),
                shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = "Password", tint = Color(0xFF94A3B8)) }
            )

            Spacer(modifier = Modifier.height(26.dp))

            Button(
                onClick = {
                    if (email.isBlank() || password.isBlank()) {
                        Toast.makeText(context, "Please enter all fields", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    scope.launch {
                        val user = appDatabase.userDao().getUserByEmail(email.trim().lowercase())
                        if (user != null && user.passwordHash == password) {
                            // Launch appropriate hub
                            viewModel.selectLoggedInUser(user)
                            if (user.isAdmin) {
                                viewModel.currentScreen.value = Screen.AdminHub
                            } else {
                                viewModel.currentScreen.value = Screen.MainHub
                            }
                            Toast.makeText(context, "Welcome back, ${user.name}!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Invalid username or password", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488), contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("login_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Sign In", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(18.dp))

            TextButton(
                onClick = { viewModel.currentScreen.value = Screen.Signup },
                modifier = Modifier.testTag("signup_navigation")
            ) {
                Row {
                    Text("New to Serene? ", color = Color.Black, fontSize = 13.sp)
                    Text("Create a persistent profile", color = Color(0xFF0D9488), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color(0xFFE2E8F0))
            Spacer(modifier = Modifier.height(14.dp))

            // Styled Quick Access Container (Helpful hint panel)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFF1F5F9))
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Pre-loaded admin profile login:\nasadarisar21@gmail.com (pwd: Asad.0796)",
                    fontSize = 11.sp,
                    color = Color.Black,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

// --- USER PROFILE REGISTER SIGNUP SCREEN ---
@Composable
fun SignupScreen(viewModel: MentalHealthViewModel) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var age by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("Male") }
    var country by remember { mutableStateOf("Pakistan") }
    var selectedAvatarCode by remember { mutableStateOf("avatar_1") }
    val scope = rememberCoroutineScope()
    val appDatabase = AppDatabase.getDatabase(context, scope)

    val genderOptions = listOf("Male", "Female", "Non-binary", "Prefer not to say")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF7F9FB)) // Solid slate-white background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "CREATE PROFILE",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Color.Black,
                modifier = Modifier.padding(top = 12.dp),
                letterSpacing = 1.5.sp
            )
            Text(
                text = "Track daily mood logs, perform guided breathing loops, and save analytical health progress secure on device",
                fontSize = 13.sp,
                color = Color.Black,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Choose Profile Icon Label
            Text("Select Your Healing Avatar", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.Black)
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                avatars.forEach { avCode ->
                    val isSelected = selectedAvatarCode == avCode
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) Color(0xFFCCFBF1) else Color.White)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) Color(0xFF0D9488) else Color(0xFFE2E8F0),
                                shape = CircleShape
                            )
                            .clickable { selectedAvatarCode = avCode },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(avatarEmojis[avCode] ?: "🧘‍♂️", fontSize = 22.sp)
                    }
                }
            }

            // Input Fields
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Your Dynamic Name", color = Color.Black) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.Black,
                    unfocusedTextColor = Color.Black,
                    focusedBorderColor = Color(0xFF0D9488),
                    unfocusedBorderColor = Color(0xFFE2E8F0),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("name_input"),
                shape = RoundedCornerShape(14.dp),
                leadingIcon = { Icon(Icons.Default.Person, contentDescription = "Name", tint = Color(0xFF94A3B8)) }
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email Address", color = Color.Black) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.Black,
                    unfocusedTextColor = Color.Black,
                    focusedBorderColor = Color(0xFF0D9488),
                    unfocusedBorderColor = Color(0xFFE2E8F0),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("email_signup_input"),
                shape = RoundedCornerShape(14.dp),
                leadingIcon = { Icon(Icons.Default.Email, contentDescription = "Email", tint = Color(0xFF94A3B8)) }
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Secure Password", color = Color.Black) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.Black,
                    unfocusedTextColor = Color.Black,
                    focusedBorderColor = Color(0xFF0D9488),
                    unfocusedBorderColor = Color(0xFFE2E8F0),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                ),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("password_signup_input"),
                shape = RoundedCornerShape(14.dp),
                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = "Password", tint = Color(0xFF94A3B8)) }
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = age,
                    onValueChange = { age = it },
                    label = { Text("Age", color = Color.Black) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.Black,
                        unfocusedTextColor = Color.Black,
                        focusedBorderColor = Color(0xFF0D9488),
                        unfocusedBorderColor = Color(0xFFE2E8F0),
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("age_input"),
                    shape = RoundedCornerShape(14.dp)
                )

                OutlinedTextField(
                    value = country,
                    onValueChange = { country = it },
                    label = { Text("Country", color = Color.Black) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.Black,
                        unfocusedTextColor = Color.Black,
                        focusedBorderColor = Color(0xFF0D9488),
                        unfocusedBorderColor = Color(0xFFE2E8F0),
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1.5f)
                        .testTag("country_input"),
                    shape = RoundedCornerShape(14.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Gender selector styled with premium filter options
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("Select Self Identity / Gender", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    genderOptions.forEach { option ->
                        val isSelected = gender == option
                        FilterChip(
                            selected = isSelected,
                            onClick = { gender = option },
                            label = { Text(option, fontSize = 12.sp, color = if (isSelected) Color(0xFF0D9488) else Color.Black) },
                            shape = RoundedCornerShape(10.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFFCCFBF1),
                                containerColor = Color.White
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                selectedBorderColor = Color(0xFF0D9488),
                                borderColor = Color(0xFFE2E8F0)
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            Button(
                onClick = {
                    if (name.isBlank() || email.isBlank() || password.isBlank() || age.isBlank() || country.isBlank()) {
                        Toast.makeText(context, "Please answer all questions", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val emailClean = email.trim().lowercase()
                    val ageInt = age.toIntOrNull() ?: 24
                    
                    scope.launch {
                        val exists = appDatabase.userDao().getUserByEmail(emailClean)
                        if (exists != null) {
                            Toast.makeText(context, "Account with this email already exists", Toast.LENGTH_LONG).show()
                            return@launch
                        }

                        // Determine admin status
                        val isAdmin = (emailClean == "asadarisar21@gmail.com")

                        val newUser = User(
                            email = emailClean,
                            passwordHash = password,
                            name = name,
                            age = ageInt,
                            gender = gender,
                            country = country,
                            profileDp = selectedAvatarCode,
                            isAdmin = isAdmin,
                            isOnline = true
                        )

                        appDatabase.userDao().insertUser(newUser)
                        viewModel.selectLoggedInUser(newUser)
                        
                        if (isAdmin) {
                            viewModel.currentScreen.value = Screen.AdminHub
                        } else {
                            viewModel.currentScreen.value = Screen.MainHub
                        }
                        Toast.makeText(context, "Welcome, $name!", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488), contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("signup_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Create Account", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(14.dp))

            TextButton(onClick = { viewModel.currentScreen.value = Screen.Login }) {
                Row {
                    Text("Already registered? ", color = Color(0xFF64748B), fontSize = 13.sp)
                    Text("Sign In instead", color = Color(0xFF0D9488), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

// --- MAIN HUB FOR USERS ---
@Composable
fun MainHubScreen(viewModel: MentalHealthViewModel) {
    val subTab by remember { viewModel.activeSubTab }
    val activeExercise by remember { viewModel.activeStreamingExercise }

    Scaffold(
        bottomBar = {
            if (activeExercise == null) {
                NavigationBar(
                    containerColor = Color.White,
                    tonalElevation = 0.dp,
                    modifier = Modifier.drawBehind {
                        drawLine(
                            color = Color(0xFFE2E8F0), // Fine border-t
                            start = Offset(0f, 0f),
                            end = Offset(size.width, 0f),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                ) {
                    NavigationBarItem(
                        selected = subTab == SubTab.Dashboard,
                        onClick = { viewModel.activeSubTab.value = SubTab.Dashboard },
                        icon = { Icon(Icons.Default.Spa, contentDescription = "Dashboard") },
                        label = { Text("Home", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFF0D9488),
                            selectedTextColor = Color(0xFF0D9488),
                            unselectedIconColor = Color(0xFF94A3B8),
                            unselectedTextColor = Color(0xFF94A3B8),
                            indicatorColor = Color(0xFFCCFBF1)
                        )
                    )
                    NavigationBarItem(
                        selected = subTab == SubTab.ImageAnalysis,
                        onClick = { viewModel.activeSubTab.value = SubTab.ImageAnalysis },
                        icon = { Icon(Icons.Outlined.Analytics, contentDescription = "Picture mode") },
                        label = { Text("Insights", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFF0D9488),
                            selectedTextColor = Color(0xFF0D9488),
                            unselectedIconColor = Color(0xFF94A3B8),
                            unselectedTextColor = Color(0xFF94A3B8),
                            indicatorColor = Color(0xFFCCFBF1)
                        )
                    )
                    NavigationBarItem(
                        selected = subTab == SubTab.Exercises,
                        onClick = { viewModel.activeSubTab.value = SubTab.Exercises },
                        icon = { Icon(Icons.Default.FitnessCenter, contentDescription = "Exercises") },
                        label = { Text("Exercises", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFF0D9488),
                            selectedTextColor = Color(0xFF0D9488),
                            unselectedIconColor = Color(0xFF94A3B8),
                            unselectedTextColor = Color(0xFF94A3B8),
                            indicatorColor = Color(0xFFCCFBF1)
                        )
                    )
                    NavigationBarItem(
                        selected = subTab == SubTab.Profile,
                        onClick = { viewModel.activeSubTab.value = SubTab.Profile },
                        icon = { Icon(Icons.Default.Person, contentDescription = "Profile") },
                        label = { Text("Profile", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFF0D9488),
                            selectedTextColor = Color(0xFF0D9488),
                            unselectedIconColor = Color(0xFF94A3B8),
                            unselectedTextColor = Color(0xFF94A3B8),
                            indicatorColor = Color(0xFFCCFBF1)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (activeExercise != null) {
                StreamingExerciseSession(viewModel = viewModel)
            } else {
                AnimatedContent(
                    targetState = subTab,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(150)).togetherWith(
                            fadeOut(animationSpec = tween(150))
                        )
                    },
                    label = "TabTransition"
                ) { target ->
                    when (target) {
                        is SubTab.Dashboard -> UserDashboardTab(viewModel = viewModel)
                        is SubTab.ImageAnalysis -> PictureModeTab(viewModel = viewModel)
                        is SubTab.Exercises -> ExercisesTab(viewModel = viewModel)
                        is SubTab.Profile -> UserProfileTab(viewModel = viewModel)
                    }
                }
            }
        }
    }
}

// --- SUB-TAB 1: USER DASHBOARD (DAILY MOOD & LINE GRAPH) ---
@Composable
fun UserDashboardTab(viewModel: MentalHealthViewModel) {
    var checkInMoodRating by remember { mutableStateOf(3) }
    var notesText by remember { mutableStateOf("") }
    val moodLogs by viewModel.userMoodLogs.collectAsState()
    val user by remember { viewModel.selectedUser }

    val moodEmojiList = listOf("😭", "😕", "😐", "🙂", "😄")
    val moodTitles = listOf("Terrible", "Bad", "Neutral", "Good", "Excellent")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Welcome Banner (Perfect Clean Minimalism: Uppercase track label, bold title, white border avatar)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "WELCOME BACK, ${if (user?.isAdmin == true) "ADMIN" else "MEMBER"}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF64748B), // Slate 500
                        letterSpacing = 1.2.sp
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Hello, ${user?.name ?: "Asad"}",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0F172A) // Slate 900
                    )
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFCCFBF1)) // Teal 100
                        .border(BorderStroke(2.dp, Color.White), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(avatarEmojis[user?.profileDp ?: "avatar_3"] ?: "🧘‍♂️", fontSize = 26.sp)
                }
            }
        }

        // Glowing Habit Rings (Self-Care Tracker)
        item {
            GlowingHabitRings()
        }

        // Real Health Insights Section (Dark Teal-900 container, shadow, and beautiful 7-day mini bar graph)
        item {
            val moodCount = moodLogs.size
            val avgMood = if (moodCount > 0) moodLogs.map { it.rating }.average() else 0.0

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF115E59)), // bg-teal-900 (HTML design)
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "HEALTH INSIGHT",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFCCFBF1), // text-teal-100 (HTML design)
                        letterSpacing = 1.2.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (moodCount == 0) {
                            "Stability resting. Log your first check-in below to populate custom insights."
                        } else {
                            val patternMsg = when {
                                avgMood >= 4.0 -> "Your state remains steadily positive. You thrive beautifully when pairing continuous gratitude exercises with fresh breathing intervals."
                                avgMood >= 3.0 -> "You maintain a steady baseline. Consider adding a short physical stretch to shift focus whenever tension builds up."
                                else -> "We detect moderate levels of stress. Please schedule a mindful pacing walk. Giving yourself slow, deliberate, somatic grounding assists mental restoration."
                            }
                            "Stability baseline: ${"%.1f".format(avgMood)}/5.0. $patternMsg"
                        },
                        fontSize = 13.sp,
                        color = Color.White,
                        lineHeight = 18.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // 7-day Mini Bar Graph (from the HTML: flex gap-2 h-16 bg-teal-400)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        val last7Logs = moodLogs.take(7).reversed()
                        for (dayIdx in 0 until 7) {
                            val activeHeightRatio = if (dayIdx < last7Logs.size) {
                                last7Logs[dayIdx].rating / 5f
                            } else {
                                // Default subtle placeholder ratios to keep the minimal graph gorgeous
                                (0.3f + (dayIdx * 0.12f) % 0.6f)
                            }
                            val labelDay = when (dayIdx) {
                                0 -> "Mon"
                                1 -> "Tue"
                                2 -> "Wed"
                                3 -> "Thu"
                                4 -> "Fri"
                                5 -> "Sat"
                                else -> "Sun"
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF2DD4BF).copy(alpha = 0.2f)) // bg-teal-400 20%
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .fillMaxHeight(activeHeightRatio)
                                            .align(Alignment.BottomCenter)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFF2DD4BF)) // bg-teal-400 (bright active accent)
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = labelDay,
                                    fontSize = 8.sp,
                                    color = Color.White.copy(alpha = 0.6f),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Daily Mood Tracker Logging Box (Pure White, Rounded 3XL, Soft borders matching HTML section)
        item {
            Card(
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)), // border-slate-100 (very fine Slate grey border)
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "DAILY MOOD",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A),
                            letterSpacing = 1.sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFF0FDFA))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Log Now",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0D9488)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        for (i in 1..5) {
                            val isSelected = checkInMoodRating == i
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { checkInMoodRating = i }
                                    .padding(vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) Color(0xFFCCFBF1) else Color.Transparent)
                                        .border(
                                            width = if (isSelected) 2.dp else 0.dp,
                                            color = if (isSelected) Color(0xFF0D9488) else Color.Transparent,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(moodEmojiList[i - 1], fontSize = 26.sp)
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = moodTitles[i - 1],
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) Color(0xFF0D9488) else Color(0xFF64748B)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = notesText,
                        onValueChange = { notesText = it },
                        placeholder = { Text("Write personal notes about your wellness, achievements, or rest...", fontSize = 13.sp, color = Color(0xFF94A3B8)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF0D9488),
                            unfocusedBorderColor = Color(0xFFE2E8F0),
                            focusedContainerColor = Color(0xFFF8FAFC),
                            unfocusedContainerColor = Color(0xFFF8FAFC)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(82.dp)
                            .testTag("mood_notes_input"),
                        shape = RoundedCornerShape(16.dp)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            viewModel.submitMoodCheckIn(
                                rating = checkInMoodRating,
                                notes = notesText.trim().ifEmpty { "Daily check-in completed" },
                                onCompleted = {
                                    notesText = ""
                                    checkInMoodRating = 3
                                }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488), contentColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("log_mood_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Record Entry", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }

        // Daily Gratitude Journal Card
        item {
            DailyGratitudeJournal(viewModel = viewModel)
        }

        // Users own health graph
        item {
            Card(
                border = BorderStroke(1.dp, Color.LightGray.copy(alpha = 0.5f)),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "YOUR EMOTIONAL MOOD CHART",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Gray,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    if (moodLogs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "No logs available. Your line trend graph will render once you add logs.",
                                fontSize = 12.sp,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        // Custom Canvas Line Graph
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .padding(horizontal = 8.dp)
                        ) {
                            val canvasWidth = size.width
                            val canvasHeight = size.height

                            // Draw grid lines
                            val gridLinesCount = 5
                            val gridSpacing = canvasHeight / (gridLinesCount - 1)
                            for (j in 0 until gridLinesCount) {
                                val y = j * gridSpacing
                                drawLine(
                                    color = Color.LightGray.copy(alpha = 0.3f),
                                    start = Offset(0f, y),
                                    end = Offset(canvasWidth, y),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }

                            // Plot mood line
                            val points = moodLogs.take(7).reversed()
                            if (points.isNotEmpty()) {
                                val xSpacing = if (points.size > 1) canvasWidth / (points.size - 1) else canvasWidth
                                val path = Path()

                                points.forEachIndexed { idx, log ->
                                    // Scale mood rating 1-5 to fit canvasHeight (leaving 10% margins)
                                    val mappedRating = (log.rating - 1) / 4.0 // 0.0 to 1.0
                                    val x = idx * xSpacing
                                    val y = canvasHeight - (mappedRating * (canvasHeight * 0.8f) + (canvasHeight * 0.1f)).toFloat()

                                    if (idx == 0) {
                                        path.moveTo(x, y)
                                    } else {
                                        path.lineTo(x, y)
                                    }

                                    // Draw node dot
                                    drawCircle(
                                        color = Color(0xFF64A5C3),
                                        radius = 5.dp.toPx(),
                                        center = Offset(x, y)
                                    )
                                    drawCircle(
                                        color = Color.White,
                                        radius = 2.dp.toPx(),
                                        center = Offset(x, y)
                                    )
                                }

                                drawPath(
                                    path = path,
                                    color = Color(0xFF1E5B75),
                                    style = Stroke(width = 3.dp.toPx())
                                )
                            }
                        }
                        
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Past History (Oldest)", fontSize = 10.sp, color = Color.Gray)
                            Text("Current (Newest)", fontSize = 10.sp, color = Color.Gray)
                        }
                    }
                }
            }
        }

        // Mood Pixel Calendar Card
        item {
            MoodPixelCalendar(logs = moodLogs)
        }

        // List of previous Mood entries
        item {
            Text(
                text = "RECENT ENTRIES HISTORY",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.Gray,
                letterSpacing = 1.sp
            )
        }

        if (moodLogs.isEmpty()) {
            item {
                Text(
                    "Your personal history card stack is empty. Simply log above!",
                    fontSize = 12.sp,
                    color = Color.Gray,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                )
            }
        } else {
            items(moodLogs.take(5)) { log ->
                val simpleDate = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(log.timestamp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color.LightGray.copy(alpha = 0.3f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFE8F1F5)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = moodEmojiList[log.rating - 1],
                                    fontSize = 18.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = moodTitles[log.rating -  1],
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = Color(0xFF1B3D4F)
                                )
                                Text(
                                    text = simpleDate,
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                            if (log.imageBase64 != null) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.LightGray)
                                ) {
                                    // Visual indicator of an attached picture (base64 string content exists)
                                    Icon(
                                        imageVector = Icons.Default.Image,
                                        contentDescription = "Analyzed image details",
                                        tint = Color.White,
                                        modifier = Modifier.fillMaxSize().padding(4.dp)
                                    )
                                }
                            }
                        }
                        if (log.notes.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = log.notes,
                                fontSize = 12.sp,
                                color = Color.DarkGray,
                                fontStyle = if (log.emotionalAnalysis != null) FontStyle.Normal else FontStyle.Italic
                            )
                        }
                    }
                }
            }
        }
    }
}

// --- NEW CORRESPONDING CUSTOM SELF-CARE METRICS TAB VIEWS ---

@Composable
fun GlowingHabitRings() {
    // Elegant client-side interactive states for premium speed and click feel
    var hydration by remember { mutableStateOf(2) } // out of 4
    var meditation by remember { mutableStateOf(false) } // out of 1
    var walkSteps by remember { mutableStateOf(1) } // out of 3
    var selfCare by remember { mutableStateOf(false) } // out of 1

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "GLOWING SELF-CARE RINGS",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0F172A),
                letterSpacing = 1.sp
            )
            Text(
                text = "Tap a habit circle below to progress your ring and activate its glow",
                fontSize = 11.sp,
                color = Color(0xFF64748B),
                modifier = Modifier.padding(top = 2.dp, bottom = 16.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Ring 1: Hydration
                HabitRingItem(
                    title = "Hydrate",
                    emoji = "💧",
                    progress = hydration / 4f,
                    goalLabel = "$hydration/4",
                    color = Color(0xFF0284C7),
                    glowColor = Color(0xFF38BDF8),
                    onClick = {
                        hydration = (hydration + 1) % 5
                    }
                )

                // Ring 2: Meditate
                HabitRingItem(
                    title = "Meditate",
                    emoji = "🧘‍♂️",
                    progress = if (meditation) 1f else 0.2f,
                    goalLabel = if (meditation) "Done" else "0/1",
                    color = Color(0xFF7C3AED),
                    glowColor = Color(0xFFC084FC),
                    onClick = {
                        meditation = !meditation
                    }
                )

                // Ring 3: Movement
                HabitRingItem(
                    title = "Stretch",
                    emoji = "🚶‍♂️",
                    progress = walkSteps / 3f,
                    goalLabel = "$walkSteps/3",
                    color = Color(0xFF059669),
                    glowColor = Color(0xFF34D399),
                    onClick = {
                        walkSteps = (walkSteps + 1) % 4
                    }
                )

                // Ring 4: Appreciation
                HabitRingItem(
                    title = "Journal",
                    emoji = "💝",
                    progress = if (selfCare) 1f else 0f,
                    goalLabel = if (selfCare) "Done" else "0/1",
                    color = Color(0xFFDB2777),
                    glowColor = Color(0xFFF472B6),
                    onClick = {
                        selfCare = !selfCare
                    }
                )
            }
        }
    }
}

@Composable
fun HabitRingItem(
    title: String,
    emoji: String,
    progress: Float,
    goalLabel: String,
    color: Color,
    glowColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(
                onClick = onClick,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null // Custom clean click feedback without heavy overlay
            )
            .padding(4.dp)
    ) {
        Box(
            modifier = Modifier.size(68.dp),
            contentAlignment = Alignment.Center
        ) {
            // Draw background track ring and glowing forward arc
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 5.dp.toPx()
                val radius = (size.minDimension - strokeWidth) / 2f
                
                // Track circle
                drawCircle(
                    color = color.copy(alpha = 0.12f),
                    style = Stroke(width = strokeWidth),
                    radius = radius
                )

                // Progressive glowing arc
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = progress * 360f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )

                // Glowing outer blurred halo if completed/progressing
                if (progress > 0f) {
                    drawArc(
                        color = glowColor.copy(alpha = 0.3f),
                        startAngle = -90f,
                        sweepAngle = progress * 360f,
                        useCenter = false,
                        style = Stroke(width = strokeWidth * 2.2f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    )
                }
            }

            // Central emoji or symbol
            Text(emoji, fontSize = 20.sp)
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1E293B))
        Text(goalLabel, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
fun DailyGratitudeJournal(viewModel: MentalHealthViewModel) {
    val context = LocalContext.current
    var gratitudeText by remember { mutableStateOf("") }
    val gratitudeEntries by viewModel.userGratitudeEntries.collectAsState()

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "DAILY GRATITUDE JOURNAL",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0F172A),
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "What is warming your heart today?",
                        fontSize = 11.sp,
                        color = Color(0xFF64748B)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFFF1F2)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("💝", fontSize = 18.sp)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = gratitudeText,
                onValueChange = { gratitudeText = it },
                placeholder = { Text("Write about a person, a beautiful sound, or a warm meal...", fontSize = 12.sp, color = Color(0xFF94A3B8)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFFDB2777),
                    unfocusedBorderColor = Color(0xFFE2E8F0),
                    focusedContainerColor = Color(0xFFFFF1F2).copy(alpha = 0.3f),
                    unfocusedContainerColor = Color(0xFFF8FAFC)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp),
                shape = RoundedCornerShape(16.dp),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp)
            )

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = {
                    if (gratitudeText.isBlank()) {
                        Toast.makeText(context, "State your gratitude first", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    viewModel.submitGratitude(gratitudeText.trim())
                    gratitudeText = ""
                    Toast.makeText(context, "Gratitude saved inside your heart journal!", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDB2777), contentColor = Color.White),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Gratitude Node", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            if (gratitudeEntries.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(gratitudeEntries) { entry ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFDF2F8)),
                            border = BorderStroke(1.dp, Color(0xFFFBCFE8)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .width(220.dp)
                                .height(100.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = entry.note,
                                    fontSize = 11.sp,
                                    color = Color(0xFF500732),
                                    maxLines = 3,
                                    lineHeight = 15.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val dateStr = SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(entry.timestamp))
                                    Text(
                                        text = dateStr,
                                        fontSize = 8.sp,
                                        color = Color(0xFF9D174D),
                                        fontWeight = FontWeight.Bold
                                    )
                                    IconButton(
                                        onClick = { viewModel.deleteGratitude(entry.id) },
                                        modifier = Modifier.size(18.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete",
                                            tint = Color(0xFF9D174D).copy(alpha = 0.6f),
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MoodPixelCalendar(logs: List<MoodLog>) {
    var selectedLogDetail by remember { mutableStateOf<MoodLog?>(null) }
    val moodColors = listOf(
        Color(0xFFE2E8F0), // No log: Light Gray
        Color(0xFFDDD6FE), // Terrible: Light Violet/Lavender
        Color(0xFFFED7AA), // Bad: Peach/Orange
        Color(0xFFFEF08A), // Neutral: Soft yellow
        Color(0xFFA7F3D0), // Good: Soft mint green
        Color(0xFFCCFBF1)  // Excellent: Bright clean teal
    )
    val moodTitles = listOf("No Event", "Terrible", "Bad", "Neutral", "Good", "Excellent")
    val moodColorsFull = listOf(
        Color(0xFF94A3B8), // slate
        Color(0xFF8B5CF6), // purple
        Color(0xFFF97316), // orange
        Color(0xFFEAB308), // yellow
        Color(0xFF10B981), // green
        Color(0xFF0D9488)  // teal
    )
    
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "YOUR MOOD PIXEL CALENDAR",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0F172A),
                letterSpacing = 1.sp
            )
            Text(
                text = "A 30-day visual memory field. Click a colored pixel to read history notes.",
                fontSize = 11.sp,
                color = Color(0xFF64748B),
                modifier = Modifier.padding(top = 2.dp, bottom = 14.dp)
            )

            // 7x5 Grid or 30-day Grid
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in 0 until 5) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (col in 0 until 6) {
                            val pixelIndex = row * 6 + col // 0 to 29
                            val reversedLogs = logs.take(30).reversed()
                            val logAtPixel = if (pixelIndex < reversedLogs.size) {
                                reversedLogs[pixelIndex]
                            } else {
                                null
                            }

                            val rating = logAtPixel?.rating ?: 0
                            val color = moodColors[rating]

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(color)
                                    .border(
                                        width = if (logAtPixel != null) 1.dp else 0.dp,
                                        color = if (logAtPixel != null) moodColorsFull[rating].copy(alpha = 0.5f) else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable(enabled = logAtPixel != null) {
                                        selectedLogDetail = logAtPixel
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (logAtPixel != null) {
                                    Text(
                                        text = "${pixelIndex + 1}",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = moodColorsFull[rating]
                                    )
                                } else {
                                    Text(
                                        text = "${pixelIndex + 1}",
                                        fontSize = 9.sp,
                                        color = Color.LightGray
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Map legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Legend: ", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray)
                listOf(1, 3, 5).forEach { rate ->
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(moodColors[rate])
                    )
                    Text(moodTitles[rate], fontSize = 9.sp, color = Color.DarkGray)
                    Spacer(modifier = Modifier.width(4.dp))
                }
            }
        }
    }

    // Detail Dialog when a pixel is clicked
    if (selectedLogDetail != null) {
        val log = selectedLogDetail!!
        AlertDialog(
            onDismissRequest = { selectedLogDetail = null },
            confirmButton = {
                TextButton(onClick = { selectedLogDetail = null }) {
                    Text("Close", color = Color(0xFF0D9488), fontWeight = FontWeight.Bold)
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val moodEmojiList = listOf("😭", "😕", "😐", "🙂", "😄")
                    Text(moodEmojiList[log.rating - 1], fontSize = 24.sp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Day Log Memory",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = Color(0xFF0F172A)
                    )
                }
            },
            text = {
                Column {
                    val dateStr = SimpleDateFormat("EEEE, dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(log.timestamp))
                    Text(text = "Logged on $dateStr", fontSize = 11.sp, color = Color.Gray, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Notes: \"${log.notes}\"",
                        fontSize = 14.sp,
                        color = Color(0xFF334155),
                        style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
                    )
                    if (log.dominantEmotion != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Detected Mood Bias: ${log.dominantEmotion}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0D9488)
                        )
                    }
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
    }
}

// --- SUB-TAB 2: PICTURE MODE (GEMINI ANALYSIS & VISUAL SCANNER) ---
@Composable
fun PictureModeTab(viewModel: MentalHealthViewModel) {
    val context = LocalContext.current
    var sourceUri by remember { viewModel.selectedImageUri }
    val isAnalyzing by remember { viewModel.isAnalyzingImage }
    val result by remember { viewModel.latestAnalysisResult }
    
    val scope = rememberCoroutineScope()
    
    // Choose photo launcher
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            sourceUri = uri
            viewModel.latestAnalysisResult.value = null
        }
    }

    // Helper decoding bitmap
    fun decodeUriToBitmap(uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT < 28) {
                MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
            } else {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source)
            }
        } catch (e: Exception) {
            Log.e("PictureModeTab", "Error decoding bitmap: ${e.message}")
            null
        }
    }

    // List of predefined serene scenic avatars they can choose if they don't have files on emulators
    val mockScenicList = listOf(
        Pair("Waterfalls", "https://images.unsplash.com/photo-1432406186217-1909db7c6e2a"),
        Pair("Forest Mist", "https://images.unsplash.com/photo-1441974231531-c6227db76b6e"),
        Pair("Ocean Waves", "https://images.unsplash.com/photo-1507525428034-b723cf961d3e")
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF7F9FB)) // Clean minimal body background
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "VISUAL EMOTIONAL ANALYSIS",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF64748B), // Slate 500
                letterSpacing = 1.2.sp,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Upload a photo of yourself, your day, or a surrounding scene. Our secure processor analyzes composition elements to highlight your underlying emotional state.",
                fontSize = 13.sp,
                color = Color(0xFF475569), // Slate 600
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Active Picture Card
        item {
            Card(
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (sourceUri != null) {
                        AsyncImage(
                            model = sourceUri,
                            contentDescription = "Selected checking image",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Scanner bar animation overlay when analyzing
                        if (isAnalyzing) {
                            val infiniteTransition = rememberInfiniteTransition(label = "Laser")
                            val laserY by infiniteTransition.animateFloat(
                                initialValue = 0f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(1500, easing = LinearEasing),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "LaserPosition"
                            )

                            // Light scanning shader line
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(0.04f)
                                    .align(Alignment.TopCenter)
                                    .offset(y = 230.dp * laserY)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color(0xFF2DD4BF).copy(alpha = 0.8f), // Teal analyzer laser
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }

                        // Remove picture button
                        IconButton(
                            onClick = { 
                                sourceUri = null
                                viewModel.latestAnalysisResult.value = null
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Clear", tint = Color.White)
                        }
                    } else {
                        // Empty State Graphic
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = null,
                                tint = Color(0xFFCBD5E1), // Slate 300
                                modifier = Modifier.size(56.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                "No picture loaded",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF64748B)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Ideal for facial expressions or tranquil views",
                                fontSize = 11.sp,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }
                }
            }
        }

        // Selection Actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { imagePickerLauncher.launch("image/*") },
                    enabled = !isAnalyzing,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("upload_picture_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF475569)),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Select Photo", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                Button(
                    onClick = {
                        val uri = sourceUri
                        if (uri != null) {
                            val bitmap = decodeUriToBitmap(uri)
                            if (bitmap != null) {
                                viewModel.analyzeSelectedPicture(context, bitmap)
                            } else {
                                Toast.makeText(context, "Error decoding file. Take another look.", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, "Please choose a photo first.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = sourceUri != null && !isAnalyzing,
                    modifier = Modifier
                        .weight(1.2f)
                        .height(50.dp)
                        .testTag("analyze_picture_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488), contentColor = Color.White)
                ) {
                    if (isAnalyzing) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reading State...", fontSize = 13.sp)
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Analyze Emotion", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Simulator placeholders for Quick check on Emulators
        if (sourceUri == null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    Text(
                        "Demo Sandbox: Choose a tranquil simulator view",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF64748B),
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        mockScenicList.forEach { scenic ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(60.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        sourceUri = Uri.parse(scenic.second)
                                    }
                                    .background(Color.White)
                                    .border(BorderStroke(1.dp, Color(0xFFE2E8F0)), RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(scenic.first, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0D9488))
                            }
                        }
                    }
                }
            }
        }
 
        // Complete Output report - beautifully themed as Minimalist High-Attention Card
        if (result != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFCCFBF1)), // Mint border
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val emoji = when (result?.emotion?.lowercase()) {
                                "happy" -> "😄"
                                "sad" -> "😭"
                                "calm" -> "🧘"
                                "stressed" -> "😕"
                                "anxious" -> "😞"
                                else -> "😐"
                            }
                            Text(emoji, fontSize = 28.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    "Apparent State: ${result?.emotion}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    color = Color(0xFF0F172A)
                                )
                                Text(
                                    "Emotional Score: ${result?.rating}/5.0",
                                    fontSize = 12.sp,
                                    color = Color(0xFF0D9488) // Teal Focus details
                                )
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = result?.analysis ?: "",
                            fontSize = 13.sp,
                            color = Color(0xFF475569), // Slate 600 text
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        
                        HorizontalDivider(color = Color(0xFFCCFBF1))
                        Spacer(modifier = Modifier.height(12.dp))
                        
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Spa, contentDescription = null, tint = Color(0xFF0D9488), modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "INTELLIGENT SUGGESTION",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                                color = Color(0xFF0D9488)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = result?.guidance ?: "",
                            fontSize = 12.sp,
                            color = Color(0xFF475569)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        // Direct Quick link Button
                        Button(
                            onClick = { viewModel.activeSubTab.value = SubTab.Exercises },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488), contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open Recommended Exercise", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// --- SUB-TAB 3: EXERCISES (GUIDED MEDITATION & Somatics) ---
@Composable
fun ExercisesTab(viewModel: MentalHealthViewModel) {
    val exercises by viewModel.allExercises.collectAsState()
    val progress by viewModel.userExerciseProgress.collectAsState()

    val completedIds = progress.map { it.exerciseId }.toSet()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFCFCFD))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        tint = Color(0xFF4CAF50),
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            "Exercises Completed: ${progress.size} sessions",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = Color(0xFF2E7D32)
                        )
                        Text(
                            "Each completed session builds durable mental resilience and saves state.",
                            fontSize = 11.sp,
                            color = Color(0xFF4E8E53)
                        )
                    }
                }
            }
        }

        // Meditation Sections
        item {
            Text(
                text = "GUIDED MEDITATION LABS",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.Gray,
                letterSpacing = 1.sp
            )
        }

        val meditations = exercises.filter { it.category == "Meditation" }
        if (meditations.isEmpty()) {
            item { Text("No meditation labs loaded yet.", fontSize = 12.sp, color = Color.Gray) }
        } else {
            items(meditations) { exercise ->
                val isCompleted = completedIds.contains(exercise.id)
                ExerciseCard(
                    exercise = exercise,
                    isCompleted = isCompleted,
                    onStart = { viewModel.activeStreamingExercise.value = exercise }
                )
            }
        }

        // Regular somatic / physical category
        item {
            Text(
                text = "PHYSICAL WELLNESS & SOMATICS",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.Gray,
                letterSpacing = 1.sp
            )
        }

        val physicals = exercises.filter { it.category == "Physical" }
        if (physicals.isEmpty()) {
            item { Text("No physical somatic exercises loaded yet.", fontSize = 12.sp, color = Color.Gray) }
        } else {
            items(physicals) { exercise ->
                val isCompleted = completedIds.contains(exercise.id)
                ExerciseCard(
                    exercise = exercise,
                    isCompleted = isCompleted,
                    onStart = { viewModel.activeStreamingExercise.value = exercise }
                )
            }
        }
    }
}

@Composable
fun ExerciseCard(exercise: Exercise, isCompleted: Boolean, onStart: () -> Unit) {
    Card(
        border = BorderStroke(1.dp, Color.LightGray.copy(alpha = 0.3f)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Category Tag
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (exercise.category == "Meditation") Color(0xFFE1F5FE) else Color(0xFFFFF3E0))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        exercise.category,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (exercise.category == "Meditation") Color(0xFF0288D1) else Color(0xFFF57C00)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                // Completions check
                if (isCompleted) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFE8F5E9))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF4CAF50), modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Done", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4CAF50))
                        }
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.AccessTime, contentDescription = "Duration", tint = Color.Gray, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("${exercise.durationMinutes} min", fontSize = 11.sp, color = Color.Gray)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                exercise.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1B3D4F)
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                exercise.description,
                fontSize = 12.sp,
                color = Color.Gray,
                lineHeight = 16.sp
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onStart,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Start Session")
            }
        }
    }
}

// --- ACTIVE LIVING MEDITATION PLAYER SCREEN (ORB breathing animations) ---
@Composable
fun StreamingExerciseSession(viewModel: MentalHealthViewModel) {
    val exercise = viewModel.activeStreamingExercise.value ?: return
    var currentStepIdx by remember { mutableStateOf(0) }
    val steps = exercise.steps.split(";")
    var timeRemainingSeconds by remember { mutableStateOf(exercise.durationMinutes * 60) }
    var isPaused by remember { mutableStateOf(false) }

    // Breathing guidance loop: Inhale(4s), HoldIn(4s), Exhale(4s)
    var breathePhaseState by remember { mutableStateOf("Ready") }

    // Breathing expanding circular scale
    val breathingTransition = rememberInfiniteTransition(label = "BreatheCircle")
    val circleScale by breathingTransition.animateFloat(
        initialValue = 1f,
        targetValue = 2.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = LinearOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "OrbScale"
    )

    // Countdown clock and phase trigger
    LaunchedEffect(isPaused) {
        if (!isPaused) {
            while (timeRemainingSeconds > 0) {
                delay(1000)
                timeRemainingSeconds--

                // Synchronize descriptive text tags
                val modulo = timeRemainingSeconds % 12
                breathePhaseState = when {
                    modulo >= 8 -> "Inhale slowly..."
                    modulo >= 4 -> "Hold gently..."
                    else -> "Exhale softly..."
                }

                // Auto rotate steps every 25 seconds
                if (timeRemainingSeconds % 25 == 0 && currentStepIdx < steps.lastIndex) {
                    currentStepIdx++
                }
            }
            // Auto complete on finish
            viewModel.completeActiveExercise {}
        }
    }

    val minutes = timeRemainingSeconds / 60
    val seconds = timeRemainingSeconds % 60
    val clockString = String.format("%02d:%02d", minutes, seconds)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF132A35)) // Midnight relaxing shade
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header back buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { viewModel.activeStreamingExercise.value = null }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Exit", tint = Color.LightGray)
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(exercise.title, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
                Spacer(modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.size(48.dp)) // Equalizer pad
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Timer Clock display
            Text(
                clockString,
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                fontFamily = FontFamily.Monospace
            )

            // Dynamic Orb area for meditation category
            if (exercise.category == "Meditation") {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    // Soft background glow layers
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .drawBehind {
                                drawCircle(
                                    color = Color(0xFF64B5F6).copy(alpha = 0.15f * circleScale),
                                    radius = size.minDimension / 2 * circleScale
                                )
                            }
                    )
                    
                    // Main core ring
                    Box(
                        modifier = Modifier
                            .size(100.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF26C6DA).copy(alpha = 0.7f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Breathe", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Breathing floating label
                    Text(
                        text = breathePhaseState,
                        color = Color.Cyan,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                    )
                }
            } else {
                // Physical category beautiful instructions list
                Spacer(modifier = Modifier.height(24.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.DirectionsRun, contentDescription = null, tint = Color.Green, modifier = Modifier.size(40.dp))
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "CURRENT PHYSICAL STEP",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.Green,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = steps.getOrNull(currentStepIdx) ?: "Ready to proceed stretch",
                            fontSize = 16.sp,
                            textAlign = TextAlign.Center,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 22.sp
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        
                        // Indicators dots
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            steps.forEachIndexed { sIdx, _ ->
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (sIdx == currentStepIdx) Color.Green else Color.Gray)
                                )
                            }
                        }
                    }
                }
            }

            // Benefits reminder banner
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.05f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Favorite, contentDescription = null, tint = Color.Red, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Benefit: ${exercise.benefit}",
                        fontSize = 11.sp,
                        color = Color.LightGray
                    )
                }
            }

            // Control Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Button(
                    onClick = { isPaused = !isPaused },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.15f))
                ) {
                    Icon(if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = "PauseBtn")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isPaused) "Resume" else "Pause")
                }

                Button(
                    onClick = { viewModel.completeActiveExercise {} },
                    modifier = Modifier.weight(1.3f)
                ) {
                    Icon(Icons.Default.Done, contentDescription = "CompleteBtn")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Complete Session")
                }
            }
        }
    }
}

// --- SUB-TAB 4: USER PROFILE (EDIT PROFILE & ACCESS DISCLOSURES / EMERGENCY NOTICE) ---
@Composable
fun UserProfileTab(viewModel: MentalHealthViewModel) {
    val context = LocalContext.current
    val user by remember { viewModel.selectedUser }
    
    var nameEdit by remember { mutableStateOf(user?.name ?: "") }
    var ageEdit by remember { mutableStateOf(user?.age?.toString() ?: "") }
    var genderEdit by remember { mutableStateOf(user?.gender ?: "") }
    var countryEdit by remember { mutableStateOf(user?.country ?: "") }
    var avatarEdit by remember { mutableStateOf(user?.profileDp ?: "avatar_1") }

    var isEditing by remember { mutableStateOf(false) }
    var showDisclosures by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFCFCFD))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Main Header Frame
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color.LightGray.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Avatar bubble
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(avatarEmojis[avatarEdit] ?: "🧘‍♂️", fontSize = 36.sp)
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (!isEditing) {
                        Text(user?.name ?: "ASAD ARISAR", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color(0xFF1B3D4F))
                        Text("${user?.email}", color = Color.Gray, fontSize = 12.sp)

                        Spacer(modifier = Modifier.height(10.dp))
                        
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("Age: ${user?.age}", fontSize = 12.sp, color = Color.DarkGray)
                            Text("Gender: ${user?.gender}", fontSize = 12.sp, color = Color.DarkGray)
                            Text("Country: ${user?.country}", fontSize = 12.sp, color = Color.DarkGray)
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = { isEditing = true },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Edit Profile Details")
                        }
                    } else {
                        // Editable text entries
                        OutlinedTextField(
                            value = nameEdit,
                            onValueChange = { nameEdit = it },
                            label = { Text("Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = ageEdit,
                                onValueChange = { ageEdit = it },
                                label = { Text("Age") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = countryEdit,
                                onValueChange = { countryEdit = it },
                                label = { Text("Country") },
                                singleLine = true,
                                modifier = Modifier.weight(1.5f)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = genderEdit,
                            onValueChange = { genderEdit = it },
                            label = { Text("Gender") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Avatar Picker inside edit mode
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Edit Icon", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            avatars.forEach { av ->
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(if (avatarEdit == av) MaterialTheme.colorScheme.primaryContainer else Color(0xFFE8F1F5))
                                        .clickable { avatarEdit = av },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(avatarEmojis[av] ?: "🧘‍♂️", fontSize = 18.sp)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = { isEditing = false },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.LightGray)
                            ) {
                                Text("Cancel", color = Color.Black)
                            }

                            Button(
                                onClick = {
                                    val checkedAge = ageEdit.toIntOrNull() ?: 21
                                    viewModel.updateProfile(
                                        name = nameEdit,
                                        age = checkedAge,
                                        gender = genderEdit,
                                        country = countryEdit,
                                        dp = avatarEdit,
                                        onCompleted = {
                                            isEditing = false
                                            Toast.makeText(context, "Profile updated successfully!", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            ) {
                                Text("Save Updates")
                            }
                        }
                    }
                }
            }
        }

        // Emergency SOS support notices / Notice section
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFDE8E8)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFD32F2F))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "EMERGENCY NOTICE & DISCLOSED AID",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFC62828),
                            letterSpacing = 1.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Serene Mind is a daily mindfulness and tracking application designed to aid grounding. This tool is NOT a replacement for qualified psychiatry or clinical services.\n\n" +
                                "If you or a loved one are facing deep crisis, please call supportive crisis lifelines instantly:\n" +
                                "• Global Lifeline Assistance: Call 988\n" +
                                "• Pakistan Emergency Support: Call 115",
                        fontSize = 11.sp,
                        color = Color(0xFFD32F2F),
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // Button to show general privacy policy
        item {
            Button(
                onClick = { showDisclosures = !showDisclosures },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF0F4F7), contentColor = Color.DarkGray)
            ) {
                Icon(Icons.Default.Security, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (showDisclosures) "Hide Privacy Policy" else "View Privacy Policy & Terms")
            }
        }

        if (showDisclosures) {
            item {
                Card(
                    border = BorderStroke(1.dp, Color.LightGray.copy(alpha = 0.5f)),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("PRIVACY POLICY", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.Black)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "1. Data Collection: Serene Mind records and persists your profile values, mood ratings, and meditation timers securely into highly private encrypted mobile storage (Room SQLite Database engine).\n\n" +
                                    "2. Multi-model Analytics: Pictures uploaded for state analysis are processed purely to read emotional state. Direct payloads are securely processed via standard REST API scopes.\n\n" +
                                    "3. Information Sharing: No personal metrics are uploaded to external agencies, or brokers. Your logged database data remains exclusively localized on this mobile environment.",
                            fontSize = 11.sp,
                            color = Color.Gray,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }

        // Logout
        item {
            Button(
                onClick = { viewModel.triggerLogOut() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
                    .testTag("logout_button")
            ) {
                Icon(Icons.Default.ExitToApp, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Secure Log Out")
            }
        }
    }
}

// --- SPECIAL MODULE: ADMIN HUB INTERFACES (asadarisar21@gmail.com login) ---
@Composable
fun AdminHubScreen(viewModel: MentalHealthViewModel) {
    val users by viewModel.allPlatformUsers.collectAsState()
    val moodLogs by viewModel.allPlatformMoodLogs.collectAsState()
    val completions by viewModel.allPlatformProgress.collectAsState()

    val onlineCount by viewModel.onlineUsersCount.collectAsState()
    val offlineCount by viewModel.offlineUsersCount.collectAsState()
    val totalCount by viewModel.totalUsers.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedUserDetail by remember { mutableStateOf<User?>(null) }

    val filteredUsers = users.filter {
        it.name.contains(searchQuery, ignoreCase = true) || it.email.contains(searchQuery, ignoreCase = true)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF7F9FB)) // Clean minimal body background
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Admin header bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("ADMIN CONTROL CENTER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B), letterSpacing = 1.2.sp)
                    Text("System Operator: ASAD ARISAR", fontWeight = FontWeight.Black, fontSize = 22.sp, color = Color(0xFF0F172A))
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(
                    onClick = { viewModel.triggerLogOut() },
                    modifier = Modifier.background(Color.White, CircleShape).border(BorderStroke(1.dp, Color(0xFFE2E8F0)), CircleShape)
                ) {
                    Icon(Icons.Default.ExitToApp, contentDescription = "Exit Admin", tint = Color(0xFFEF4444))
                }
            }
        }

        // Clean Solid White Minimal Statistics Tiles with fine focus borders (instead of high-contrast color fills)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Online Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF10B981))) // Emerald 500
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("LIVE ON APP", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF10B981))
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("$onlineCount", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                    }
                }

                // Offline Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF94A3B8))) // Slate 400
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("OFFLINE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B))
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("$offlineCount", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                    }
                }

                // Total accounts Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Group, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFF0D9488)) // Teal 600
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("TOTAL USERS", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0D9488))
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("$totalCount", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                    }
                }
            }
        }

        // Dynamic Quick Seeding tool for visual demonstration
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Showcase Simulator", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color(0xFF0F172A))
                        Text("Seed mock users with historical logs to instantly populate graphs.", fontSize = 11.sp, color = Color(0xFF64748B))
                    }
                    Button(
                        onClick = { viewModel.seedSimulationUsersForAdmin() },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488), contentColor = Color.White)
                    ) {
                        Text("Seed Data", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Composite Platform Analytics Graphs
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("AGGREGATED USER PATTERN MATRIX", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B), letterSpacing = 1.2.sp)
                    Spacer(modifier = Modifier.height(14.dp))

                    if (moodLogs.isEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                            Text("Seeding mock simulation displays composite charts instantly.", fontSize = 11.sp, color = Color(0xFF64748B))
                        }
                    } else {
                        // Graph 1: Platform average mood rating distribution using Canvas
                        Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
                            val w = size.width
                            val h = size.height
                            
                            // Segmented bar chart representing counts of 1, 2, 3, 4, 5 ratings
                            val scoresDistribution = IntArray(5)
                            moodLogs.forEach { log ->
                                if (log.rating in 1..5) {
                                    scoresDistribution[log.rating -  1]++
                                }
                            }
                            
                            val maxCount = scoresDistribution.maxOrNull() ?: 1
                            val barWidth = w / 11f
                            val spacing = w / 10f

                            for (idx in 0 until 5) {
                                val scoreRatio = scoresDistribution[idx].toFloat() / maxCount
                                val barHeight = h * 0.82f * scoreRatio
                                val x = spacing + idx * (barWidth + spacing)
                                val y = h - barHeight

                                // Draw bar container background
                                drawRect(
                                    color = Color(0xFFF1F5F9), // Slate 100 bg
                                    topLeft = Offset(x, 0f),
                                    size = androidx.compose.ui.geometry.Size(barWidth, h),
                                )
                                // Active bar
                                drawRect(
                                    color = when (idx) {
                                        0 -> Color(0xFFF87171) // Red 400
                                        1 -> Color(0xFFFB923C) // Orange 400
                                        2 -> Color(0xFFFDE047) // Yellow 300
                                        3 -> Color(0xFF4ADE80) // Green 400
                                        else -> Color(0xFF2DD4BF) // Teal 400
                                    },
                                    topLeft = Offset(x, y),
                                    size = androidx.compose.ui.geometry.Size(barWidth, barHeight)
                                )
                            }
                        }
                        
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceAround
                        ) {
                            Text("😭😭 (1)", fontSize = 10.sp, color = Color(0xFF64748B))
                            Text("😕😕 (2)", fontSize = 10.sp, color = Color(0xFF64748B))
                            Text("😐😐 (3)", fontSize = 10.sp, color = Color(0xFF64748B))
                            Text("🙂🙂 (4)", fontSize = 10.sp, color = Color(0xFF64748B))
                            Text("😄😄 (5)", fontSize = 10.sp, color = Color(0xFF64748B))
                        }
                    }
                }
            }
        }

        // Search panel for platform users
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter registered users by name or email...", color = Color(0xFF94A3B8), fontSize = 13.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF0D9488),
                    unfocusedBorderColor = Color(0xFFE2E8F0),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFF94A3B8)) }
            )
        }

        // List of Users
        items(filteredUsers) { userItem ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedUserDetail = userItem }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF0FDFA)) // Teal 50
                            .border(BorderStroke(1.dp, Color(0xFFCCFBF1)), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(avatarEmojis[userItem.profileDp] ?: "🧘‍♂️", fontSize = 22.sp)
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(userItem.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF0F172A))
                        Text(userItem.email, fontSize = 11.sp, color = Color(0xFF64748B))
                        Text("Age: ${userItem.age} | Country: ${userItem.country}", fontSize = 11.sp, color = Color(0xFF64748B))
                    }

                    // Green live beacon dot
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (userItem.isOnline) Color(0xFF10B981) else Color(0xFFCBD5E1))
                    )
                }
            }
        }
    }

    // Modal Sheet showing particulars of selected user
    if (selectedUserDetail != null) {
        val userItem = selectedUserDetail!!
        AlertDialog(
            onDismissRequest = { selectedUserDetail = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(avatarEmojis[userItem.profileDp] ?: "🧘‍♂️", fontSize = 26.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(userItem.name, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Email: ${userItem.email}")
                    Text("Age: ${userItem.age}")
                    Text("Gender: ${userItem.gender}")
                    Text("Country: ${userItem.country}")
                    Text("Admin Rights: ${if (userItem.isAdmin) "Yes" else "No"}")
                    Text("Registration Date: ${SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(userItem.registrationDate))}")
                    Text("Session Status: ${if (userItem.isOnline) "LIVE ON APP" else "OFFLINE"}")
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedUserDetail = null }) {
                    Text("Close Window")
                }
            }
        )
    }
}
