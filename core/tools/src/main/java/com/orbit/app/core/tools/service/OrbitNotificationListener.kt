package com.orbit.app.core.tools.service

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.orbit.app.core.data.database.daos.NotificationDao
import com.orbit.app.core.data.database.entities.NotificationEntity
import com.orbit.app.core.domain.model.Redactor
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class OrbitNotificationListener : NotificationListenerService() {

    @Inject
    lateinit var notificationDao: NotificationDao

    private val scope = CoroutineScope(Dispatchers.IO)
    private val sensitivePackageKeywords = listOf("bank", "upi", "wallet", "paytm", "gpay", "pass", "vault", "auth")

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        try {
            requestRebind(ComponentName(this, OrbitNotificationListener::class.java))
        } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val packageName = sbn.packageName ?: return
        if (packageName == applicationContext.packageName) return

        if (sensitivePackageKeywords.any { packageName.lowercase().contains(it) }) return

        scope.launch {
            val notification = sbn.notification ?: return@launch
            val extras = notification.extras ?: return@launch

            val rawTitle = extras.getCharSequence("android.title")?.toString()
                ?: extras.getCharSequence("android.titleBig")?.toString()
                ?: extras.getCharSequence("android.conversationTitle")?.toString()
                ?: ""

            val rawText = extras.getCharSequence("android.text")?.toString()
                ?: extras.getCharSequence("android.bigText")?.toString()
                ?: extras.getCharSequence("android.subText")?.toString()
                ?: extras.getCharSequenceArray("android.textLines")?.joinToString("; ")
                ?: notification.tickerText?.toString()
                ?: ""

            if (rawTitle.isBlank() && rawText.isBlank()) return@launch

            val appLabelStr = packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
            val cleanTitle = Redactor.redact(rawTitle.ifBlank { appLabelStr }).take(100)
            val cleanText = Redactor.redact(rawText).take(300)

            val postTime = if (sbn.postTime > 0) sbn.postTime else System.currentTimeMillis()
            val tagStr = sbn.tag ?: ""
            val uniqueId = "${packageName}_${sbn.id}_${tagStr}_${postTime}_${UUID.randomUUID().toString().take(6)}"

            val entity = NotificationEntity(
                id = uniqueId,
                packageName = packageName,
                appLabel = appLabelStr,
                title = cleanTitle,
                text = cleanText,
                postedAt = postTime
            )

            notificationDao.insertNotification(entity)
        }
    }
}
