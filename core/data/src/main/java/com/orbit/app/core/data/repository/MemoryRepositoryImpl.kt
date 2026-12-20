package com.orbit.app.core.data.repository

import com.orbit.app.core.common.result.safeCall
import com.orbit.app.core.data.database.daos.UserMemoryDao
import com.orbit.app.core.data.mapper.toDomain
import com.orbit.app.core.data.mapper.toEntity
import com.orbit.app.core.domain.model.UserMemory
import com.orbit.app.core.domain.repository.MemoryRepository
import com.orbit.app.core.domain.result.Result
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemoryRepositoryImpl @Inject constructor(
    private val userMemoryDao: UserMemoryDao
) : MemoryRepository {

    override val memories: Flow<List<UserMemory>> =
        userMemoryDao.observeMemories().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllMemories(): List<UserMemory> =
        userMemoryDao.getAllMemories().map { it.toDomain() }

    override suspend fun searchMemories(query: String): List<UserMemory> =
        userMemoryDao.searchMemories(query).map { it.toDomain() }

    override suspend fun saveMemory(
        keyConcept: String,
        factText: String,
        category: String
    ): Result<UserMemory> = safeCall {
        val now = System.currentTimeMillis()
        val memory = UserMemory(
            id = UUID.randomUUID().toString(),
            keyConcept = keyConcept,
            factText = factText,
            category = category,
            createdAt = now,
            updatedAt = now
        )
        userMemoryDao.insertMemory(memory.toEntity())
        memory
    }

    override suspend fun deleteMemory(id: String): Result<Unit> = safeCall {
        userMemoryDao.deleteMemory(id)
    }

    override suspend fun clearAllMemories(): Result<Unit> = safeCall {
        userMemoryDao.clearAllMemories()
    }
}
