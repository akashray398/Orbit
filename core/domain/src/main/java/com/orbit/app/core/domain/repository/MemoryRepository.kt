package com.orbit.app.core.domain.repository

import com.orbit.app.core.domain.model.UserMemory
import com.orbit.app.core.domain.result.Result
import kotlinx.coroutines.flow.Flow

interface MemoryRepository {
    val memories: Flow<List<UserMemory>>
    suspend fun getAllMemories(): List<UserMemory>
    suspend fun searchMemories(query: String): List<UserMemory>
    suspend fun saveMemory(
        keyConcept: String,
        factText: String,
        category: String = "PERSONAL"
    ): Result<UserMemory>
    suspend fun deleteMemory(id: String): Result<Unit>
    suspend fun clearAllMemories(): Result<Unit>
}
