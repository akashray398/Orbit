package com.orbit.app.core.domain.model

data class UserMemory(
    val id: String,
    val keyConcept: String,
    val factText: String,
    val category: String = "PERSONAL",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class PersonalContextSnapshot(
    val memories: List<UserMemory> = emptyList(),
    val dueTodayTasks: List<Task> = emptyList(),
    val upcomingReminders: List<Reminder> = emptyList()
) {
    val isEmpty: Boolean
        get() = memories.isEmpty() && dueTodayTasks.isEmpty() && upcomingReminders.isEmpty()
}
