package com.orbit.app.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.orbit.app.MainActivity
import com.orbit.app.core.designsystem.components.AgentOrb
import com.orbit.app.core.designsystem.components.GlassCard
import com.orbit.app.core.designsystem.components.OrbitTextField
import com.orbit.app.core.designsystem.theme.OrbitTheme
import com.orbit.app.core.domain.model.AgentEvent
import com.orbit.app.core.domain.model.AgentState
import com.orbit.app.core.domain.model.ChatMessage
import com.orbit.app.core.domain.model.ChatMessageRole
import com.orbit.app.core.domain.model.ChatMessageStatus
import com.orbit.app.core.domain.model.VoiceInputEvent
import com.orbit.app.core.domain.model.VoiceInputState
import com.orbit.app.core.domain.model.VoiceLocale
import com.orbit.app.core.domain.repository.AgentGateway
import com.orbit.app.core.domain.repository.ChatRepository
import com.orbit.app.core.domain.repository.SpeechOutputController
import com.orbit.app.core.domain.repository.VoiceInputController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

enum class OverlayState {
    COLLAPSED,  // Floating 58dp 3D Orb
    MINI,       // Compact 320dp x 260dp Panel
    EXPANDED    // Full 340dp x 460dp Panel
}

@AndroidEntryPoint
class QuickAssistService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    @javax.inject.Inject
    lateinit var agentGateway: AgentGateway

    @javax.inject.Inject
    lateinit var voiceInputController: VoiceInputController

    @javax.inject.Inject
    lateinit var speechOutputController: SpeechOutputController

    @javax.inject.Inject
    lateinit var chatRepository: ChatRepository

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main)

    private var overlayState = mutableStateOf(OverlayState.COLLAPSED)
    private var windowParams: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.STARTED

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundNotification()
        createFloatingOverlay()
    }

    private fun startForegroundNotification() {
        val channelId = "orbit_anywhere_channel"
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Orbit Anywhere Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Running Orbit floating assistant over other applications"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val stopIntent = Intent(this, QuickAssistService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openAppIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            1,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Orbit Anywhere Active")
            .setContentText("Floating AI assistant is running over other apps")
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Assistant", stopPendingIntent)
            .build()

        startForeground(901, notification)
    }

    private fun createFloatingOverlay() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 80
            y = 280
        }
        windowParams = params

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@QuickAssistService)
            setViewTreeViewModelStoreOwner(this@QuickAssistService)
            setViewTreeSavedStateRegistryOwner(this@QuickAssistService)

            setContent {
                OrbitTheme(darkTheme = true) {
                    val currentState by overlayState

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(32.dp))
                            .background(androidx.compose.ui.graphics.Color.Transparent)
                    ) {
                        when (currentState) {
                            OverlayState.COLLAPSED -> CollapsedOrbView(
                                onOrbTap = { updateOverlayState(OverlayState.MINI) },
                                onDragMove = { dx, dy -> updatePosition(dx, dy) },
                                onDragEnd = { snapToEdge() }
                            )
                            OverlayState.MINI -> MiniAssistantPanel(
                                onExpand = { updateOverlayState(OverlayState.EXPANDED) },
                                onMinimize = { updateOverlayState(OverlayState.COLLAPSED) },
                                onClose = { stopSelf() }
                            )
                            OverlayState.EXPANDED -> ExpandedAssistantPanel(
                                onMinimize = { updateOverlayState(OverlayState.MINI) },
                                onClose = { stopSelf() }
                            )
                        }
                    }
                }
            }
        }

        composeView = view
        try {
            windowManager?.addView(view, params)
        } catch (_: Exception) {}
    }

    private fun updateOverlayState(newState: OverlayState) {
        overlayState.value = newState
        val params = windowParams ?: return

        when (newState) {
            OverlayState.COLLAPSED -> {
                params.width = WindowManager.LayoutParams.WRAP_CONTENT
                params.height = WindowManager.LayoutParams.WRAP_CONTENT
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            OverlayState.MINI -> {
                params.width = (320 * resources.displayMetrics.density).toInt()
                params.height = (260 * resources.displayMetrics.density).toInt()
                params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            OverlayState.EXPANDED -> {
                params.width = (340 * resources.displayMetrics.density).toInt()
                params.height = (460 * resources.displayMetrics.density).toInt()
                params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
        }

        try {
            windowManager?.updateViewLayout(composeView, params)
        } catch (_: Exception) {}
    }

    private fun updatePosition(dx: Int, dy: Int) {
        val params = windowParams ?: return
        params.x += dx
        params.y += dy
        try {
            windowManager?.updateViewLayout(composeView, params)
        } catch (_: Exception) {}
    }

    private fun snapToEdge() {
        val params = windowParams ?: return
        val screenWidth = resources.displayMetrics.widthPixels
        val mid = screenWidth / 2
        params.x = if (params.x < mid) 16 else screenWidth - (80 * resources.displayMetrics.density).toInt()
        try {
            windowManager?.updateViewLayout(composeView, params)
        } catch (_: Exception) {}
    }

    @Composable
    private fun CollapsedOrbView(
        onOrbTap: () -> Unit,
        onDragMove: (Int, Int) -> Unit,
        onDragEnd: () -> Unit
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        val voiceState by voiceInputController.state.collectAsStateWithLifecycle()
        val amplitude = (voiceState as? VoiceInputState.Listening)?.amplitude ?: 0f

        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(androidx.compose.ui.graphics.Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            val composeViewRef = androidx.compose.ui.platform.LocalView.current
            DisposableEffect(Unit) {
                composeViewRef.setOnTouchListener { v, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            initialX = windowParams?.x ?: 0
                            initialY = windowParams?.y ?: 0
                            initialTouchX = event.rawX
                            initialTouchY = event.rawY
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = (event.rawX - initialTouchX).toInt()
                            val dy = (event.rawY - initialTouchY).toInt()
                            onDragMove(dx, dy)
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            val diffX = Math.abs(event.rawX - initialTouchX)
                            val diffY = Math.abs(event.rawY - initialTouchY)
                            if (diffX < 12 && diffY < 12) {
                                v.performClick()
                                onOrbTap()
                            } else {
                                onDragEnd()
                            }
                            true
                        }
                        else -> false
                    }
                }
                onDispose { composeViewRef.setOnTouchListener(null) }
            }

            AgentOrb(
                state = AgentState.Idle,
                amplitude = amplitude,
                size = 58.dp
            )
        }
    }

    @Composable
    private fun MiniAssistantPanel(
        onExpand: () -> Unit,
        onMinimize: () -> Unit,
        onClose: () -> Unit
    ) {
        var inputText by remember { mutableStateOf("") }
        var responseText by remember { mutableStateOf("") }
        val voiceState by voiceInputController.state.collectAsStateWithLifecycle()
        val isListening = voiceState is VoiceInputState.Listening

        fun sendPrompt(prompt: String) {
            if (prompt.isBlank()) return
            speechOutputController.stop()
            responseText = "Processing..."
            inputText = ""

            serviceScope.launch {
                chatRepository.addMessage(ChatMessage(id = UUID.randomUUID().toString(), role = ChatMessageRole.User, content = prompt))

                var accText = ""
                agentGateway.send(prompt).collect { event ->
                    when (event) {
                        is AgentEvent.TextDelta -> {
                            accText += event.delta
                            responseText = accText
                        }
                        is AgentEvent.Completed -> {
                            if (accText.isNotBlank()) {
                                speechOutputController.speak(accText, VoiceLocale.ENGLISH)
                            }
                        }
                        else -> {}
                    }
                }
            }
        }

        LaunchedEffect(Unit) {
            voiceInputController.events.collect { event ->
                if (event is VoiceInputEvent.FinalResult) {
                    sendPrompt(event.text)
                }
            }
        }

        GlassCard(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            ) {
                // Header Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Orbit Anywhere", style = MaterialTheme.typography.titleSmall, color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                    Row {
                        IconButton(onClick = onMinimize, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Minimize, contentDescription = "Minimize", tint = androidx.compose.ui.graphics.Color.White)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(onClick = onExpand, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Expand", tint = androidx.compose.ui.graphics.Color.White)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Center Orb & Live Response Text
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AgentOrb(state = AgentState.Idle, size = 64.dp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (responseText.isNotEmpty()) responseText else "Ask Orbit anything...",
                        style = MaterialTheme.typography.bodySmall,
                        color = androidx.compose.ui.graphics.Color.White,
                        fontSize = 12.sp,
                        maxLines = 3
                    )
                }

                // Input Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OrbitTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = "Ask Orbit...",
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    if (inputText.isNotBlank()) {
                        IconButton(onClick = { sendPrompt(inputText) }) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = androidx.compose.ui.graphics.Color(0xFFFF5500))
                        }
                    } else {
                        IconButton(onClick = {
                            if (isListening) voiceInputController.stop() else voiceInputController.start(VoiceLocale.ENGLISH)
                        }) {
                            Icon(Icons.Default.Mic, contentDescription = "Mic", tint = if (isListening) androidx.compose.ui.graphics.Color(0xFFFF8800) else androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ExpandedAssistantPanel(
        onMinimize: () -> Unit,
        onClose: () -> Unit
    ) {
        var inputText by remember { mutableStateOf("") }
        val messages by chatRepository.messages.collectAsStateWithLifecycle(initialValue = emptyList())
        val listState = rememberLazyListState()

        val voiceState by voiceInputController.state.collectAsStateWithLifecycle()
        val isListening = voiceState is VoiceInputState.Listening

        fun sendPrompt(prompt: String) {
            if (prompt.isBlank()) return
            speechOutputController.stop()
            inputText = ""

            serviceScope.launch {
                chatRepository.addMessage(ChatMessage(id = UUID.randomUUID().toString(), role = ChatMessageRole.User, content = prompt))

                val agentMsgId = UUID.randomUUID().toString()
                chatRepository.addMessage(ChatMessage(id = agentMsgId, role = ChatMessageRole.Agent, content = "", status = ChatMessageStatus.Streaming))

                var accText = ""
                agentGateway.send(prompt).collect { event ->
                    when (event) {
                        is AgentEvent.TextDelta -> {
                            accText += event.delta
                            chatRepository.updateMessage(agentMsgId) { it.copy(content = accText) }
                        }
                        is AgentEvent.Completed -> {
                            chatRepository.updateMessage(agentMsgId) { it.copy(status = ChatMessageStatus.Complete) }
                            if (accText.isNotBlank()) {
                                speechOutputController.speak(accText, VoiceLocale.ENGLISH)
                            }
                        }
                        else -> {}
                    }
                }
            }
        }

        LaunchedEffect(messages.size) {
            if (messages.isNotEmpty()) {
                listState.animateScrollToItem(messages.size - 1)
            }
        }

        GlassCard(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            ) {
                // Header Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AgentOrb(state = AgentState.Idle, size = 28.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Orbit Anywhere", style = MaterialTheme.typography.titleMedium, color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                    }
                    Row {
                        IconButton(onClick = onMinimize, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Minimize, contentDescription = "Minimize", tint = androidx.compose.ui.graphics.Color.White)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Scrollable Chat Message History
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(items = messages, key = { it.id }) { msg ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            contentAlignment = if (msg.role == ChatMessageRole.User) Alignment.CenterEnd else Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (msg.role == ChatMessageRole.User) androidx.compose.ui.graphics.Color(0xFFFF5500) else androidx.compose.ui.graphics.Color(0x33120805)
                                    )
                                    .padding(8.dp)
                            ) {
                                Text(
                                    text = msg.content,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = androidx.compose.ui.graphics.Color.White
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Input Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OrbitTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = "Ask Orbit anything...",
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    if (inputText.isNotBlank()) {
                        IconButton(onClick = { sendPrompt(inputText) }) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = androidx.compose.ui.graphics.Color(0xFFFF5500))
                        }
                    } else {
                        IconButton(onClick = {
                            if (isListening) voiceInputController.stop() else voiceInputController.start(VoiceLocale.ENGLISH)
                        }) {
                            Icon(Icons.Default.Mic, contentDescription = "Mic", tint = if (isListening) androidx.compose.ui.graphics.Color(0xFFFF8800) else androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        speechOutputController.stop()
        voiceInputController.stop()
        if (composeView != null) {
            try {
                windowManager?.removeView(composeView)
            } catch (_: Exception) {}
        }
    }

    companion object {
        const val ACTION_STOP_SERVICE = "com.orbit.app.ACTION_STOP_SERVICE"
    }
}
