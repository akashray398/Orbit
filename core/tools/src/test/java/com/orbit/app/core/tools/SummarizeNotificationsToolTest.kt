package com.orbit.app.core.tools

import com.orbit.app.core.data.database.daos.NotificationDao
import com.orbit.app.core.data.database.entities.NotificationEntity
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SummarizeNotificationsToolTest {

    private inner class FakeNotificationDao(
        private val notifications: MutableList<NotificationEntity> = mutableListOf()
    ) : NotificationDao {

        override fun observeRecentNotifications(cutoffTimestamp: Long, limit: Int): Flow<List<NotificationEntity>> {
            return flowOf(notifications.filter { it.postedAt >= cutoffTimestamp }.take(limit))
        }

        override suspend fun getRecentNotifications(cutoffTimestamp: Long, limit: Int): List<NotificationEntity> {
            return notifications.filter { it.postedAt >= cutoffTimestamp }.sortedByDescending { it.postedAt }.take(limit)
        }

        override fun observeCount(): Flow<Int> = flowOf(notifications.size)

        override suspend fun insertNotification(notification: NotificationEntity) {
            notifications.add(notification)
        }

        override suspend fun purgeOlderThan(cutoffTimestamp: Long): Int {
            val before = notifications.size
            notifications.removeAll { it.postedAt < cutoffTimestamp }
            return before - notifications.size
        }

        override suspend fun clearAllNotifications() {
            notifications.clear()
        }
    }

    @Test
    fun execute_returnsEmptyNotice_whenNoNotificationsExist() = runTest {
        val fakeDao = FakeNotificationDao()
        val tool = SummarizeNotificationsTool(fakeDao)

        val args = ToolArguments.fromJsonString("{\"sinceHours\":24}")
        val ctx = ToolContext(messageId = UUID.randomUUID().toString())

        val result = tool.execute(args, ctx)
        assertTrue(result is ToolResult.Success)
        val summary = (result as ToolResult.Success).summary
        assertTrue(summary.contains("No notifications captured yet"))
    }

    @Test
    fun execute_summarizesRecentNotifications_categorized() = runTest {
        val now = System.currentTimeMillis()
        val fakeDao = FakeNotificationDao(
            mutableListOf(
                NotificationEntity("1", "com.whatsapp", "WhatsApp", "Alice", "Hey how are you?", now - 1000),
                NotificationEntity("2", "com.zomato", "Zomato", "Order Update", "Driver is arriving", now - 2000),
                NotificationEntity("3", "com.instagram.android", "Instagram", "Liked", "Bob liked your photo", now - 3000)
            )
        )
        val tool = SummarizeNotificationsTool(fakeDao)

        val args = ToolArguments.fromJsonString("{\"sinceHours\":24}")
        val ctx = ToolContext(messageId = UUID.randomUUID().toString())

        val result = tool.execute(args, ctx)
        assertTrue(result is ToolResult.Success)
        val summary = (result as ToolResult.Success).summary

        assertTrue(summary.contains("Messages & Calls"))
        assertTrue(summary.contains("WhatsApp"))
        assertTrue(summary.contains("Zomato"))
        assertTrue(summary.contains("Instagram"))
    }

    @Test
    fun execute_fallsBackToOlderNotifications_whenNoNewIn24Hours() = runTest {
        val now = System.currentTimeMillis()
        val oldTimestamp = now - (30 * 3600000L) // 30 hours ago
        val fakeDao = FakeNotificationDao(
            mutableListOf(
                NotificationEntity("1", "com.whatsapp", "WhatsApp", "Bob", "Hello yesterday", oldTimestamp)
            )
        )
        val tool = SummarizeNotificationsTool(fakeDao)

        val args = ToolArguments.fromJsonString("{\"sinceHours\":24}")
        val ctx = ToolContext(messageId = UUID.randomUUID().toString())

        val result = tool.execute(args, ctx)
        assertTrue(result is ToolResult.Success)
        val summary = (result as ToolResult.Success).summary

        assertTrue(summary.contains("No new alerts in last 24h"))
        assertTrue(summary.contains("WhatsApp"))
    }
}
