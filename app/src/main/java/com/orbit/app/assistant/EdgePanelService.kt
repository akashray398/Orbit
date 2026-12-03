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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.orbit.app.MainActivity
import com.orbit.app.core.designsystem.components.AgentOrb
import com.orbit.app.core.designsystem.components.GlassCard
import com.orbit.app.core.designsystem.theme.OrbitTheme
import com.orbit.app.core.domain.model.AgentEvent
import com.orbit.app.core.domain.model.AgentState
import com.orbit.app.core.domain.model.ChatMessage
import com.orbit.app.core.domain.model.ChatMessageRole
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
import javax.inject.Inject

@AndroidEntryPoint
class EdgePanelService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    @Inject
    lateinit var agentGateway: AgentGateway

    @Inject
    lateinit var voiceInputController: VoiceInputController

    @Inject
    lateinit var speechOutputController: SpeechOutputController

    @Inject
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

    private var isExpanded = mutableStateOf(false)
    private var windowParams: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.STARTED

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundNotification()
        createEdgePanelOverlay()
    }

    private fun startForegroundNotification() {
        val channelId = "orbit_edge_panel_channel"
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Orbit Edge Panel Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Running Orbit Edge Panel sidebar over other apps"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val openAppIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            1,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Orbit Edge Sidebar Active")
            .setContentText("Swipe edge handle to open Orbit AI Assistant")
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .build()

        startForeground(902, notification)
    }

    private fun createEdgePanelOverlay() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 0
            y = 0
        }
        windowParams = params

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@EdgePanelService)
            setViewTreeViewModelStoreOwner(this@EdgePanelService)
            setViewTreeSavedStateRegistryOwner(this@EdgePanelService)

            setContent {
                OrbitTheme(darkTheme = true) {
                    val expanded by isExpanded

                    Row(
                        modifier = Modifier.fillMaxHeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Collapsed Handle Trigger
                        if (!expanded) {
                            Box(
                                modifier = Modifier
                                    .width(12.dp)
                                    .height(110.dp)
                                    .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                                    .background(Color(0xCCFF5500))
                                    .clickable { updateExpanded(true) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Expand Sidebar", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }

                        // Expanded Glass Sidebar Panel
                        AnimatedVisibility(
                            visible = expanded,
                            enter = slideInHorizontally(initialOffsetX = { it }),
                            exit = slideOutHorizontally(targetOffsetX = { it })
                        ) {
                            ExpandedSidebarContent(
                                onClose = { updateExpanded(false) },
                                onActionExecute = { prompt ->
                                    executeAction(prompt)
                                    updateExpanded(false)
                                }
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

    private fun updateExpanded(expanded: Boolean) {
        isExpanded.value = expanded
        val params = windowParams ?: return

        if (expanded) {
            params.width = (240 * resources.displayMetrics.density).toInt()
            params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }

        try {
            windowManager?.updateViewLayout(composeView, params)
        } catch (_: Exception) {}
    }

    private fun executeAction(prompt: String) {
        speechOutputController.stop()
        serviceScope.launch {
            chatRepository.addMessage(ChatMessage(id = UUID.randomUUID().toString(), role = ChatMessageRole.User, content = prompt))
            var accText = ""
            agentGateway.send(prompt).collect { event ->
                when (event) {
                    is AgentEvent.TextDelta -> accText += event.delta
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

    @Composable
    private fun ExpandedSidebarContent(
        onClose: () -> Unit,
        onActionExecute: (String) -> Unit
    ) {
        GlassCard(
            modifier = Modifier
                .width(230.dp)
                .fillMaxHeight()
                .padding(vertical = 12.dp),
            shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AgentOrb(state = AgentState.Idle, size = 32.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Orbit Sidebar", style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Close", tint = Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text("Quick Assistant Actions", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFF8800))
                Spacer(modifier = Modifier.height(10.dp))

                val actions = listOf(
                    "📅 Plan my day" to "Plan my day",
                    "🎙️ Voice Note" to "Record voice note",
                    "🛡️ Spam Guard" to "Filter notification spam",
                    "⚡ Focus Mode" to "Activate focus mode",
                    "🗺️ Petrol Pumps" to "Search petrol pumps near me",
                    "☀️ Today's Weather" to "What's the weather like in Mumbai today?"
                )

                actions.forEach { (label, prompt) ->
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable { onActionExecute(prompt) },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Launch Full App Intent
                IconButton(
                    onClick = {
                        val intent = Intent(this@EdgePanelService, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                        startActivity(intent)
                        onClose()
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Open Full Orbit", tint = Color(0xFFFF5500), modifier = Modifier.size(28.dp))
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        if (composeView != null) {
            try {
                windowManager?.removeView(composeView)
            } catch (_: Exception) {}
        }
    }
}
