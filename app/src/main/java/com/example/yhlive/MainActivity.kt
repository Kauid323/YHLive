package com.example.yhlive

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.view.WindowManager
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.lang.reflect.InvocationHandler
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.yhlive.ui.theme.YHLiveTheme
import com.example.yhlive.proto.ConversationListResponse
import com.example.yhlive.proto.UserInfoResponse
import io.livekit.android.AudioOptions
import io.livekit.android.AudioType
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.SurfaceViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import livekit.org.webrtc.RendererCommon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

// DataStore extension
val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

private val PREF_MEDIA_AUDIO = booleanPreferencesKey("pref_media_audio")
private val PREF_SCALING_MODE = stringPreferencesKey("pref_scaling_mode") // fit | fill
private val PREF_PLAYER_HEIGHT_DP = intPreferencesKey("pref_player_height_dp")
private val PREF_DEFAULT_SCALE = floatPreferencesKey("pref_default_scale")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YHLiveTheme {
                YHLiveApp()
            }
        }
    }
}

@Composable
fun YHLiveApp() {
    val navController = rememberNavController()
    val context = LocalContext.current
    
    // Check if user is logged in
    var isLoggedIn by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    
    LaunchedEffect(Unit) {
        val token = context.dataStore.data.first()[stringPreferencesKey("user_token")]
        isLoggedIn = !token.isNullOrBlank()
        isLoading = false
    }
    
    if (isLoading) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }
    } else {
        NavHost(
            navController = navController,
            startDestination = if (isLoggedIn) "main" else "login"
        ) {
            composable("login") {
                LoginScreen(
                    onLoginSuccess = {
                        navController.navigate("main") {
                            popUpTo("login") { inclusive = true }
                        }
                    }
                )
            }
            composable("main") {
                MainScreen(navController = navController)
            }
            composable("player/{roomId}/{chatId}") { backStackEntry ->
                val roomId = backStackEntry.arguments?.getString("roomId") ?: ""
                val chatId = backStackEntry.arguments?.getString("chatId") ?: ""
                PlayerScreen(
                    roomId = roomId,
                    chatId = chatId,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(onLoginSuccess: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "YHLive",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        
        Spacer(modifier = Modifier.height(48.dp))
        
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("邮箱") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("密码") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("或直接输入 Token") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        
        if (errorMessage.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = errorMessage,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        
        Spacer(modifier = Modifier.height(32.dp))
        
        Button(
            onClick = {
                scope.launch {
                    isLoading = true
                    errorMessage = ""
                    
                    try {
                        val finalToken = if (token.isNotBlank()) {
                            token.trim()
                        } else {
                            withContext(Dispatchers.IO) {
                                emailLogin(
                                    apiBaseUrl = "https://chat-go.jwzhd.com",
                                    email = email.trim(),
                                    password = password,
                                    deviceId = "android-${System.currentTimeMillis()}",
                                    platform = "android"
                                )
                            }
                        }
                        
                        // Save token
                        context.dataStore.edit { preferences ->
                            preferences[stringPreferencesKey("user_token")] = finalToken
                        }
                        
                        onLoginSuccess()
                    } catch (e: Exception) {
                        errorMessage = e.message ?: "登录失败"
                        Log.e("YHLive", "Login failed", e)
                    } finally {
                        isLoading = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isLoading && ((email.isNotBlank() && password.isNotBlank()) || token.isNotBlank())
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text("登录")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(navController: NavHostController) {
    var selectedTab by remember { mutableStateOf(0) }
    
    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Chat, contentDescription = null) },
                    label = { Text("会话") },
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Person, contentDescription = null) },
                    label = { Text("我的") },
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 }
                )
            }
        }
    ) { paddingValues ->
        when (selectedTab) {
            0 -> ConversationListScreen(
                navController = navController,
                modifier = Modifier.padding(paddingValues)
            )
            1 -> ProfileScreen(
                navController = navController,
                modifier = Modifier.padding(paddingValues)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationListScreen(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var conversations by remember { mutableStateOf<List<ConversationItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    var showRoomSheet by remember { mutableStateOf(false) }
    var selectedChatId by remember { mutableStateOf("") }
    var rooms by remember { mutableStateOf<List<LiveRoomItem>>(emptyList()) }
    
    LaunchedEffect(Unit) {
        isLoading = true
        try {
            val token = context.dataStore.data.first()[stringPreferencesKey("user_token")] ?: ""
            val fetchedConversations = withContext(Dispatchers.IO) {
                fetchConversationList(
                    apiBaseUrl = "https://chat-go.jwzhd.com",
                    token = token
                )
            }
            conversations = fetchedConversations
        } catch (e: Exception) {
            errorMessage = e.message ?: "获取会话列表失败"
            Log.e("YHLive", "Failed to fetch conversations", e)
        } finally {
            isLoading = false
        }
    }
    
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("会话") }
        )
        
        if (isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (errorMessage.isNotEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.error
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(conversations) { conversation ->
                    ConversationItemView(
                        conversation = conversation,
                        onClick = {
                            selectedChatId = conversation.chatId
                            scope.launch {
                                try {
                                    val token = context.dataStore.data.first()[stringPreferencesKey("user_token")] ?: ""
                                    val fetchedRooms = withContext(Dispatchers.IO) {
                                        fetchLiveRooms(
                                            apiBaseUrl = "https://chat-go.jwzhd.com",
                                            token = token,
                                            groupId = conversation.chatId
                                        )
                                    }
                                    rooms = fetchedRooms
                                    showRoomSheet = true
                                } catch (e: Exception) {
                                    Log.e("YHLive", "Failed to fetch rooms", e)
                                }
                            }
                        }
                    )
                }
            }
        }
    }
    
    if (showRoomSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRoomSheet = false }
        ) {
            RoomListSheet(
                rooms = rooms,
                onJoinRoom = { roomId, chatId ->
                    showRoomSheet = false
                    navController.navigate("player/$roomId/$chatId")
                }
            )
        }
    }
}

@Composable
fun ConversationItemView(
    conversation: ConversationItem,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(conversation.avatarUrl)
                .addHeader("Referer", "https://www.yhchat.com")
                .build(),
            contentDescription = null,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
        )
        
        Spacer(modifier = Modifier.width(12.dp))
        
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = conversation.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = formatTimestamp(conversation.timestamp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            Spacer(modifier = Modifier.height(4.dp))
            
            Text(
                text = conversation.chatContent,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        
        // 移除红点显示
    }
}

@Composable
fun RoomListSheet(
    rooms: List<LiveRoomItem>,
    onJoinRoom: (String, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Text(
            text = "直播房间",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 16.dp)
        )
        
        LazyColumn {
            items(rooms) { room ->
                RoomItemView(
                    room = room,
                    onJoinClick = { onJoinRoom(room.roomId, room.chatId) }
                )
            }
        }
    }
}

@Composable
fun RoomItemView(
    room: LiveRoomItem,
    onJoinClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data("https://chat-img.jwznb.com/default-avatar.png") // 默认头像
                .addHeader("Referer", "https://www.yhchat.com")
                .build(),
            contentDescription = null,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
        )
        
        Spacer(modifier = Modifier.width(12.dp))
        
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = room.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
            
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "${room.count} 人",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatDuration(room.duration),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        
        Button(
            onClick = onJoinClick,
            modifier = Modifier.padding(start = 8.dp)
        ) {
            Text("加入房间")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var userInfo by remember { mutableStateOf<UserInfo?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    
    LaunchedEffect(Unit) {
        isLoading = true
        try {
            val token = context.dataStore.data.first()[stringPreferencesKey("user_token")] ?: ""
            val fetchedUserInfo = withContext(Dispatchers.IO) {
                fetchUserInfo(
                    apiBaseUrl = "https://chat-go.jwzhd.com",
                    token = token
                )
            }
            userInfo = fetchedUserInfo
        } catch (e: Exception) {
            errorMessage = e.message ?: "获取用户信息失败"
            Log.e("YHLive", "Failed to fetch user info", e)
        } finally {
            isLoading = false
        }
    }
    
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("我的") },
            actions = {
                IconButton(
                    onClick = {
                        scope.launch {
                            context.dataStore.edit { preferences ->
                                preferences.clear()
                            }
                            navController.navigate("login") {
                                popUpTo("main") { inclusive = true }
                            }
                        }
                    }
                ) {
                    Icon(Icons.Default.Logout, contentDescription = "退出登录")
                }
            }
        )
        
        if (isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (errorMessage.isNotEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.error
                )
            }
        } else {
            userInfo?.let { user ->
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(user.avatarUrl)
                            .addHeader("Referer", "https://www.yhchat.com")
                            .build(),
                        contentDescription = null,
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                    )
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Text(
                        text = user.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    
                    if (user.isVip > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        ) {
                            Text(
                                text = "VIP",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(24.dp))
                    
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp)
                        ) {
                            ProfileInfoRow("邮箱", user.email)
                            ProfileInfoRow("手机号", user.phone)
                            ProfileInfoRow("金币", user.coin.toString())
                            ProfileInfoRow("邀请码", user.invitationCode)
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    PlayerSettingsCard()
                }
            }
        }
    }
}

@Composable
private fun PlayerSettingsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val prefs = remember { context.dataStore.data }
    val mediaAudioEnabled by prefs.map { it[PREF_MEDIA_AUDIO] ?: true }.collectAsState(initial = true)
    val scalingMode by prefs.map { it[PREF_SCALING_MODE] ?: "fit" }.collectAsState(initial = "fit")
    val playerHeightDp by prefs.map { it[PREF_PLAYER_HEIGHT_DP] ?: 260 }.collectAsState(initial = 260)
    val defaultScale by prefs.map { it[PREF_DEFAULT_SCALE] ?: 1f }.collectAsState(initial = 1f)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "播放器设置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "媒体声道播放")
                    Text(
                        text = "开启：走媒体声道（音乐）\n关闭：走默认/通话策略",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = mediaAudioEnabled,
                    onCheckedChange = { checked ->
                        scope.launch {
                            context.dataStore.edit { it[PREF_MEDIA_AUDIO] = checked }
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(text = "画面适配")
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = scalingMode == "fit",
                    onClick = {
                        scope.launch {
                            context.dataStore.edit { it[PREF_SCALING_MODE] = "fit" }
                        }
                    },
                    label = { Text("适应(Fit)") }
                )
                FilterChip(
                    selected = scalingMode == "fill",
                    onClick = {
                        scope.launch {
                            context.dataStore.edit { it[PREF_SCALING_MODE] = "fill" }
                        }
                    },
                    label = { Text("填充(Fill)") }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(text = "默认播放器高度：${playerHeightDp}dp")
            Slider(
                value = playerHeightDp.toFloat(),
                onValueChange = { v ->
                    scope.launch {
                        context.dataStore.edit { it[PREF_PLAYER_HEIGHT_DP] = v.toInt().coerceIn(180, 520) }
                    }
                },
                valueRange = 180f..520f
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(text = "默认缩放：${String.format("%.1f", defaultScale)}x")
            Slider(
                value = defaultScale,
                onValueChange = { v ->
                    scope.launch {
                        context.dataStore.edit { it[PREF_DEFAULT_SCALE] = v.coerceIn(0.5f, 2.5f) }
                    }
                },
                valueRange = 0.5f..2.5f
            )
        }
    }
}

@Composable
fun ProfileInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
fun PlayerScreen(
    roomId: String,
    chatId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val prefs = remember { context.dataStore.data }
    val mediaAudioEnabled by prefs.map { it[PREF_MEDIA_AUDIO] ?: true }.collectAsState(initial = true)
    val scalingMode by prefs.map { it[PREF_SCALING_MODE] ?: "fit" }.collectAsState(initial = "fit")
    val playerHeightDp by prefs.map { it[PREF_PLAYER_HEIGHT_DP] ?: 260 }.collectAsState(initial = 260)
    val defaultScale by prefs.map { it[PREF_DEFAULT_SCALE] ?: 1f }.collectAsState(initial = 1f)
    
    var room: Room? by remember { mutableStateOf(null) }
    var renderer: SurfaceViewRenderer? by remember { mutableStateOf(null) }
    var attachedTrackSid: String? by remember { mutableStateOf(null) }
    var status by remember { mutableStateOf("准备中...") }
    var showControls by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(true) }
    var scale by remember { mutableStateOf(1f) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var isRendererInitialized by remember { mutableStateOf(false) }
    val audioTrackHookStarted = remember { mutableStateOf(false) }

    val audioFocusListener = remember {
        AudioManager.OnAudioFocusChangeListener { /* no-op */ }
    }

    fun hookAudioTrackCreation() {
        kotlinx.coroutines.GlobalScope.launch {
            kotlinx.coroutines.delay(500) // 等待 LiveKit 初始化
            val patchedWebRtcInstances = mutableSetOf<Int>()
            var lastScanLogAtMs = 0L
            
            while (true) {
                try {
                    val nowMs = android.os.SystemClock.elapsedRealtime()
                    if (nowMs - lastScanLogAtMs >= 2000L) {
                        Log.d("YHLive", "AudioTrack Hook: 搜索并修改 LiveKit AudioTrack 实例")
                        lastScanLogAtMs = nowMs
                    }
                    
                    // 搜索所有线程中的 AudioTrack 实例
                    val threadGroup = Thread.currentThread().threadGroup
                    val threads = arrayOfNulls<Thread>(threadGroup.activeCount() * 2)
                    val threadCount = threadGroup.enumerate(threads)
                    
                    for (i in 0 until threadCount) {
                        val thread = threads[i] ?: continue
                        
                        try {
                            // 通过反射获取线程的所有字段
                            val threadClass = thread.javaClass
                            val allFields = mutableListOf<java.lang.reflect.Field>()
                            
                            // 获取所有父类的字段
                            var currentClass: Class<*>? = threadClass
                            while (currentClass != null) {
                                allFields.addAll(currentClass.declaredFields)
                                currentClass = currentClass.superclass
                            }
                            
                            for (field in allFields) {
                                try {
                                    field.isAccessible = true
                                    val fieldValue = field.get(thread)
                                    
                                    // 检查是否是 WebRtcAudioTrack 实例
                                    if (fieldValue != null && fieldValue.javaClass.name.contains("WebRtcAudioTrack")) {
                                        val instanceId = System.identityHashCode(fieldValue)
                                        if (!patchedWebRtcInstances.contains(instanceId)) {
                                            Log.d("YHLive", "AudioTrack Hook: 发现 WebRtcAudioTrack 实例: ${fieldValue.javaClass.name}@$instanceId")
                                        }
                                        
                                        // 关键：直接改 WebRtcAudioTrack 的 public AudioAttributes audioAttributes
                                        // 让它后续创建 AudioTrack 时天然走媒体属性（反编译里 DEFAULT_USAGE=2）。
                                        try {
                                            val webRtcClass = fieldValue.javaClass
                                            val wrapperAudioAttributesField = try {
                                                webRtcClass.getDeclaredField("audioAttributes")
                                            } catch (e: Exception) {
                                                webRtcClass.getField("audioAttributes")
                                            }
                                            wrapperAudioAttributesField.isAccessible = true
                                            val newWrapperAttributes = AudioAttributes.Builder()
                                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                                .build()
                                            wrapperAudioAttributesField.set(fieldValue, newWrapperAttributes)
                                            if (!patchedWebRtcInstances.contains(instanceId)) {
                                                Log.d("YHLive", "AudioTrack Hook: 已强制 WebRtcAudioTrack.audioAttributes 为媒体 (USAGE_MEDIA)")
                                            }
                                        } catch (e: Exception) {
                                            if (!patchedWebRtcInstances.contains(instanceId)) {
                                                Log.d("YHLive", "AudioTrack Hook: 修改 WebRtcAudioTrack.audioAttributes 失败: ${e.message}")
                                            }
                                        }
                                        
                                        patchedWebRtcInstances.add(instanceId)
                                        
                                        try {
                                            // 获取 WebRtcAudioTrack 内部的 audioTrack 字段
                                            val webRtcClass = fieldValue.javaClass
                                            val audioTrackField = webRtcClass.getDeclaredField("audioTrack")
                                            audioTrackField.isAccessible = true
                                            val realAudioTrack = audioTrackField.get(fieldValue)
                                            
                                            if (realAudioTrack != null && realAudioTrack is AudioTrack) {
                                                Log.d("YHLive", "AudioTrack Hook: 找到内部真实 AudioTrack 实例")
                                                
                                                // 修改真实 AudioTrack 的 mStreamType
                                                try {
                                                    val audioTrackClass = realAudioTrack.javaClass
                                                    val streamTypeField = audioTrackClass.getDeclaredField("mStreamType")
                                                    streamTypeField.isAccessible = true
                                                    val currentStreamType = streamTypeField.getInt(realAudioTrack)
                                                    
                                                    if (currentStreamType == AudioManager.STREAM_VOICE_CALL) {
                                                        streamTypeField.setInt(realAudioTrack, AudioManager.STREAM_MUSIC)
                                                        Log.d("YHLive", "AudioTrack Hook: 成功修改真实 AudioTrack mStreamType: $currentStreamType -> ${AudioManager.STREAM_MUSIC}")
                                                    } else {
                                                        Log.d("YHLive", "AudioTrack Hook: 当前 streamType = $currentStreamType")
                                                    }
                                                } catch (e: Exception) {
                                                    Log.d("YHLive", "AudioTrack Hook: 修改真实 AudioTrack mStreamType 失败: ${e.message}")
                                                }
                                                
                                                // 修改真实 AudioTrack 的 AudioAttributes
                                                try {
                                                    val audioTrackClass = realAudioTrack.javaClass
                                                    val audioAttributesField = audioTrackClass.getDeclaredField("mAudioAttributes")
                                                    audioAttributesField.isAccessible = true
                                                    val currentAttributes = audioAttributesField.get(realAudioTrack)
                                                    
                                                    // 创建新的 AudioAttributes 强制为媒体类型
                                                    val newAudioAttributes = AudioAttributes.Builder()
                                                        .setUsage(AudioAttributes.USAGE_MEDIA)
                                                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                                        .build()
                                                    
                                                    audioAttributesField.set(realAudioTrack, newAudioAttributes)
                                                    Log.d("YHLive", "AudioTrack Hook: 成功修改真实 AudioTrack AudioAttributes 为媒体类型")
                                                } catch (e: Exception) {
                                                    Log.d("YHLive", "AudioTrack Hook: 修改真实 AudioTrack AudioAttributes 失败: ${e.message}")
                                                }
                                            } else {
                                                // audioTrack 在 initPlayout 后才会被创建，这里没拿到很正常，靠上面的 audioAttributes 先解决根因。
                                            }
                                        } catch (e: Exception) {
                                            if (!patchedWebRtcInstances.contains(instanceId)) {
                                                Log.d("YHLive", "AudioTrack Hook: 访问 WebRtcAudioTrack.audioTrack 字段失败: ${e.message}")
                                            }
                                        }
                                    }
                                } catch (e: Exception) {
                                    // 忽略字段访问错误
                                }
                            }
                        } catch (e: Exception) {
                            // 忽略线程访问错误
                        }
                    }
                    
                    kotlinx.coroutines.delay(1000) // 每1秒检查一次
                } catch (e: Exception) {
                    Log.e("YHLive", "AudioTrack Hook 错误: ${e.message}")
                    kotlinx.coroutines.delay(2000)
                }
            }
        }
    }
    
    fun applyAudioRoute(media: Boolean) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val activity = context as? Activity

        if (media) {
            // 启动 AudioTrack Hook 来直接修改 LiveKit 的音频流
            if (!audioTrackHookStarted.value) {
                audioTrackHookStarted.value = true
                hookAudioTrackCreation()
            }
            
            activity?.volumeControlStream = AudioManager.STREAM_MUSIC
            audioManager.mode = AudioManager.MODE_NORMAL
            audioManager.isSpeakerphoneOn = true
            audioManager.stopBluetoothSco()
            audioManager.isBluetoothScoOn = false

            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()

            val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(audioAttributes)
                .setOnAudioFocusChangeListener { focusChange ->
                    Log.d("YHLive", "音频焦点变化: $focusChange")
                    // 如果失去焦点，立刻抢回来
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS || 
                        focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        Log.d("YHLive", "检测到音频焦点丢失，立刻抢回媒体焦点")
                        kotlinx.coroutines.GlobalScope.launch {
                            kotlinx.coroutines.delay(50)
                            applyAudioRoute(true)
                        }
                    }
                }
                .build()
            audioManager.requestAudioFocus(focusRequest)
            
            Log.d("YHLive", "强制设置媒体声道: mode=${audioManager.mode}, stream=${activity?.volumeControlStream}")
        } else {
            activity?.volumeControlStream = AudioManager.STREAM_VOICE_CALL
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        }
    }
    
    // 根据设置切换音频路由：媒体声道 vs 通话
    LaunchedEffect(mediaAudioEnabled) {
        // 注意：LiveKit/WebRTC 在连接时可能会改回通话模式；这里只做一次初始设置。
        applyAudioRoute(mediaAudioEnabled)

        // 终极方案：如果开启媒体声道，启动后台监控协程，每 200ms 检测一次
        // 发现被 LiveKit 改回通话模式就立刻强制改回媒体
        if (mediaAudioEnabled) {
            while (true) {
                kotlinx.coroutines.delay(200)
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                if (audioManager.mode != AudioManager.MODE_NORMAL) {
                    Log.d("YHLive", "检测到音频模式被改为 ${audioManager.mode}，强制改回媒体模式")
                    applyAudioRoute(true)
                }
            }
        }
    }

    // 初始化默认缩放
    LaunchedEffect(defaultScale) {
        scale = defaultScale.coerceIn(0.5f, 2.5f)
    }
    
    DisposableEffect(Unit) {
        onDispose {
            try {
                room?.disconnect()
                room = null
            } catch (_: Throwable) {
            }
            try {
                if (isRendererInitialized) {
                    renderer?.release()
                    isRendererInitialized = false
                }
                renderer = null
            } catch (_: Throwable) {
            }
            
            // 恢复屏幕方向
            if (isFullscreen) {
                val activity = context as? Activity
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            }
        }
    }
    
    fun connectToRoom() {
        scope.launch {
            try {
                val token = context.dataStore.data.first()[stringPreferencesKey("user_token")] ?: ""
                
                status = "获取加入令牌..."
                val joinToken = withContext(Dispatchers.IO) {
                    fetchJoinToken(
                        apiBaseUrl = "https://chat-go.jwzhd.com",
                        token = token,
                        roomId = roomId,
                        chatId = chatId
                    )
                }
                
                status = "连接到直播间..."
                room?.disconnect()
                val liveKitOverrides = LiveKitOverrides(
                    audioOptions = AudioOptions(
                        audioOutputType = AudioType.MediaAudioType(),
                        disableCommunicationModeWorkaround = true
                    )
                )

                val newRoom = LiveKit.create(
                    appContext = context.applicationContext,
                    overrides = liveKitOverrides
                )
                room = newRoom
                
                renderer?.let { r ->
                    // 避免重复初始化
                    if (!isRendererInitialized) {
                        newRoom.initVideoRenderer(r)
                        isRendererInitialized = true
                    }

                    // 画面适配：Fit/Fill
                    r.setScalingType(
                        if (scalingMode == "fill") {
                            RendererCommon.ScalingType.SCALE_ASPECT_FILL
                        } else {
                            RendererCommon.ScalingType.SCALE_ASPECT_FIT
                        }
                    )
                    
                    scope.launch {
                        newRoom.events.collect { event: RoomEvent ->
                            when (event) {
                                is RoomEvent.TrackSubscribed -> {
                                    val track = event.track
                                    if (track is VideoTrack) {
                                        if (attachedTrackSid != track.sid) {
                                            track.addRenderer(r)
                                            attachedTrackSid = track.sid
                                            status = "正在播放"
                                            isPlaying = true

                                            // 订阅到远端轨道后再纠正一次音频路由
                                            if (mediaAudioEnabled) {
                                                Log.d("YHLive", "远端轨道订阅成功，再次强制媒体声道")
                                                applyAudioRoute(true)
                                            }
                                        }
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                    
                    newRoom.connect(
                        url = "wss://livekit.jwznb.com",
                        token = joinToken
                    )

                    // LiveKit connect 过程中可能会把 AudioManager.mode 改回通话。
                    // 这里在 connect 之后做“纠正”，并延迟重复几次压住覆盖。
                    if (mediaAudioEnabled) {
                        applyAudioRoute(true)
                        kotlinx.coroutines.delay(300)
                        applyAudioRoute(true)
                        kotlinx.coroutines.delay(700)
                        applyAudioRoute(true)
                    }
                }
            } catch (t: Throwable) {
                Log.e("YHLive", "Player failed", t)
                status = "播放失败: ${t.message ?: t::class.java.simpleName}"
            }
        }
    }
    
    LaunchedEffect(Unit) {
        connectToRoom()
    }
    
    // 全屏模式处理
    LaunchedEffect(isFullscreen) {
        val activity = context as? Activity
        if (isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }
    
    if (isFullscreen) {
        // 全屏横屏模式
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showControls = !showControls },
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).also { r ->
                        renderer = r
                        r.setScalingType(
                            if (scalingMode == "fill") {
                                RendererCommon.ScalingType.SCALE_ASPECT_FILL
                            } else {
                                RendererCommon.ScalingType.SCALE_ASPECT_FIT
                            }
                        )
                    }
                },
                update = { }
            )
            
            // 全屏状态覆盖
            if (status != "正在播放") {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Card {
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
            
            // 全屏控制器
            if (showControls) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                ) {
                    IconButton(
                        onClick = { isFullscreen = false },
                        modifier = Modifier
                            .background(
                                Color.Black.copy(alpha = 0.5f),
                                CircleShape
                            )
                    ) {
                        Icon(
                            Icons.Default.FullscreenExit,
                            contentDescription = "退出全屏",
                            tint = Color.White
                        )
                    }
                }
                
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .background(
                            Color.Black.copy(alpha = 0.7f),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    IconButton(
                        onClick = {
                            room?.let { r ->
                                if (isPlaying) {
                                    r.disconnect()
                                    isPlaying = false
                                    status = "已暂停"
                                } else {
                                    connectToRoom()
                                }
                            }
                        }
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color.White
                        )
                    }
                    
                    IconButton(
                        onClick = { connectToRoom() }
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "刷新",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    } else {
        // 普通模式
        Column(modifier = Modifier.fillMaxSize()) {
        // Top bar with back button and room name
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .background(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        CircleShape
                    )
            ) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = "返回"
                )
            }
            
            Spacer(modifier = Modifier.width(8.dp))
            
            Text(
                text = "房间 $roomId",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .background(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        RoundedCornerShape(16.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        
        // Video player area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(playerHeightDp.dp)
                .padding(16.dp)
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(0.5f, 3f)
                            offsetX += pan.x
                            offsetY += pan.y
                        }
                    }
                    .clickable { showControls = !showControls },
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).also { r ->
                        renderer = r
                        r.setScalingType(
                            if (scalingMode == "fill") {
                                RendererCommon.ScalingType.SCALE_ASPECT_FILL
                            } else {
                                RendererCommon.ScalingType.SCALE_ASPECT_FIT
                            }
                        )
                    }
                },
                update = { }
            )
        
        
            // Status overlay
            if (status != "正在播放") {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Card {
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
        
        
        // Controls
        if (showControls) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            room?.let { r ->
                                if (isPlaying) {
                                    // 暂停：断开连接
                                    r.disconnect()
                                    isPlaying = false
                                    status = "已暂停"
                                } else {
                                    // 恢复：重新连接
                                    connectToRoom()
                                }
                            }
                        }
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放"
                        )
                    }
                    
                    IconButton(
                        onClick = {
                            // 刷新：重新连接
                            connectToRoom()
                        }
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "刷新"
                        )
                    }
                    
                    IconButton(
                        onClick = {
                            // 重置缩放和位置
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        }
                    ) {
                        Icon(
                            Icons.Default.CenterFocusStrong,
                            contentDescription = "重置视图"
                        )
                    }
                    
                    IconButton(
                        onClick = { isFullscreen = true }
                    ) {
                        Icon(
                            Icons.Default.Fullscreen,
                            contentDescription = "全屏"
                        )
                    }
                    
                    Text(
                        text = "缩放: ${String.format("%.1f", scale)}x",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
    }
}

// Data classes
data class ConversationItem(
    val chatId: String,
    val chatType: Int,
    val name: String,
    val chatContent: String,
    val timestamp: Long,
    val unreadMessage: Int,
    val avatarUrl: String
)

data class UserInfo(
    val id: String,
    val name: String,
    val avatarUrl: String,
    val phone: String,
    val email: String,
    val coin: Double,
    val isVip: Int,
    val invitationCode: String
)

data class LiveRoomItem(
    val roomId: String,
    val chatId: String,
    val title: String,
    val count: Int,
    val duration: Int = 0
)

// Utility functions
fun formatTimestamp(timestamp: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp * 1000))
}

fun formatDuration(seconds: Int): String {
    val minutes = seconds / 60
    val secs = seconds % 60
    return String.format("%02d:%02d", minutes, secs)
}

private fun fetchJoinToken(
    apiBaseUrl: String,
    token: String,
    roomId: String,
    chatId: String,
): String {
    val url = URL("$apiBaseUrl/v1/live/add")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doInput = true
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("token", token)
        connectTimeout = 15_000
        readTimeout = 15_000
    }

    val payload = JSONObject()
        .put("roomId", roomId)
        .put("chatId", chatId)
        .toString()

    BufferedOutputStream(conn.outputStream).use { os ->
        os.write(payload.toByteArray(Charsets.UTF_8))
        os.flush()
    }

    val responseText = try {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    } finally {
        conn.disconnect()
    }

    val json = JSONObject(responseText)
    if (json.optInt("code") != 1) {
        throw IllegalStateException(json.optString("msg", "api error"))
    }

    val data = json.getJSONObject("data")
    val joinToken = data.optString("joinToken")
    if (joinToken.isBlank()) {
        throw IllegalStateException("Missing joinToken in response")
    }

    return joinToken
}

private fun fetchLiveRooms(
    apiBaseUrl: String,
    token: String,
    groupId: String,
): List<LiveRoomItem> {
    val url = URL("$apiBaseUrl/v1/group/live-room")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doInput = true
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("token", token)
        connectTimeout = 15_000
        readTimeout = 15_000
    }

    val payload = JSONObject()
        .put("groupId", groupId)
        .toString()

    BufferedOutputStream(conn.outputStream).use { os ->
        os.write(payload.toByteArray(Charsets.UTF_8))
        os.flush()
    }

    val responseText = try {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    } finally {
        conn.disconnect()
    }

    val json = JSONObject(responseText)
    if (json.optInt("code") != 1) {
        throw IllegalStateException(json.optString("msg", "api error"))
    }

    val data = json.optJSONObject("data") ?: return emptyList()
    val roomsJson = data.optJSONArray("rooms") ?: return emptyList()

    val result = ArrayList<LiveRoomItem>(roomsJson.length())
    for (i in 0 until roomsJson.length()) {
        val item = roomsJson.optJSONObject(i) ?: continue
        val roomId = item.optString("roomId")
        val chatId = item.optString("chatId")
        if (roomId.isBlank() || chatId.isBlank()) continue
        result.add(
            LiveRoomItem(
                roomId = roomId,
                chatId = chatId,
                title = item.optString("title", roomId),
                count = item.optInt("count", 0),
            )
        )
    }

    return result
}

private fun fetchConversationList(
    apiBaseUrl: String,
    token: String
): List<ConversationItem> {
    val url = URL("$apiBaseUrl/v1/conversation/list")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doInput = true
        doOutput = false
        setRequestProperty("Accept", "application/x-protobuf")
        setRequestProperty("token", token)
        connectTimeout = 15_000
        readTimeout = 15_000
    }

    val bytes = try {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        stream.readBytes()
    } finally {
        conn.disconnect()
    }

    val resp = ConversationListResponse.parseFrom(bytes)
    if (resp.status.code != 1L) {
        throw IllegalStateException(resp.status.msg.ifBlank { "api error" })
    }

    return resp.dataList.map { item ->
        ConversationItem(
            chatId = item.chatId,
            chatType = item.chatType.toInt(),
            name = item.name,
            chatContent = item.chatContent,
            timestamp = item.timestamp,
            unreadMessage = item.unreadMessage.toInt(),
            avatarUrl = item.avatarUrl,
        )
    }
}

private fun fetchUserInfo(
    apiBaseUrl: String,
    token: String
): UserInfo {
    val url = URL("$apiBaseUrl/v1/user/info")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        doInput = true
        setRequestProperty("token", token)
        connectTimeout = 15_000
        readTimeout = 15_000
    }

    val bytes = try {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        stream.readBytes()
    } finally {
        conn.disconnect()
    }

    val resp = UserInfoResponse.parseFrom(bytes)
    if (resp.status.code != 1L) {
        throw IllegalStateException(resp.status.msg.ifBlank { "api error" })
    }

    val data = resp.data
    return UserInfo(
        id = data.id,
        name = data.name,
        avatarUrl = data.avatarUrl,
        phone = data.phone,
        email = data.email,
        coin = data.coin,
        isVip = data.isVip,
        invitationCode = data.invitationCode,
    )
}

private fun emailLogin(
    apiBaseUrl: String,
    email: String,
    password: String,
    deviceId: String,
    platform: String,
): String {
    val url = URL("$apiBaseUrl/v1/user/email-login")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doInput = true
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connectTimeout = 15_000
        readTimeout = 15_000
    }

    val payload = JSONObject()
        .put("email", email)
        .put("password", password)
        .put("deviceId", deviceId)
        .put("platform", platform)
        .toString()

    BufferedOutputStream(conn.outputStream).use { os ->
        os.write(payload.toByteArray(Charsets.UTF_8))
        os.flush()
    }

    val responseText = try {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    } finally {
        conn.disconnect()
    }

    val json = JSONObject(responseText)
    if (json.optInt("code") != 1) {
        throw IllegalStateException(json.optString("msg", "api error"))
    }

    val data = json.getJSONObject("data")
    val token = data.optString("token")
    if (token.isBlank()) {
        throw IllegalStateException("Missing token in response")
    }

    return token
}