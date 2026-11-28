package com.orbit.app.core.data.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "user_memories",
    indices = [
        Index(value = ["category"]),
        Index(value = ["createdAt"])
    ]
)
data class UserMemoryEntity(
    @PrimaryKey val id: String,
    val keyConcept: String,
    val factText: String,
    val category: String = "PERSONAL", // CAREER, PREFERENCE, GOAL, PERSONAL
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
