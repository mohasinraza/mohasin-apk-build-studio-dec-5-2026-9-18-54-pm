package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM imported_projects ORDER BY updatedAt DESC")
    fun observeAllProjects(): Flow<List<ImportedProjectEntity>>

    @Query("SELECT * FROM imported_projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: Long): ImportedProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: ImportedProjectEntity): Long

    @Update
    suspend fun updateProject(project: ImportedProjectEntity)

    @Query("DELETE FROM imported_projects WHERE id = :id")
    suspend fun deleteProjectById(id: Long)
}

@Dao
interface BuildHistoryDao {
    @Query("SELECT * FROM build_history ORDER BY buildDate DESC")
    fun observeAllBuilds(): Flow<List<BuildHistoryEntity>>

    @Query("SELECT * FROM build_history WHERE projectId = :projectId ORDER BY buildDate DESC")
    fun observeBuildsForProject(projectId: Long): Flow<List<BuildHistoryEntity>>

    @Query("SELECT * FROM build_history WHERE id = :id LIMIT 1")
    suspend fun getBuildById(id: Long): BuildHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBuild(build: BuildHistoryEntity): Long

    @Update
    suspend fun updateBuild(build: BuildHistoryEntity)
}

@Dao
interface RepairHistoryDao {
    @Query("SELECT * FROM repair_history ORDER BY createdAt DESC")
    fun observeAllRepairs(): Flow<List<RepairHistoryEntity>>

    @Query("SELECT * FROM repair_history WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observeRepairsForProject(projectId: Long): Flow<List<RepairHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRepair(repair: RepairHistoryEntity): Long

    @Update
    suspend fun updateRepair(repair: RepairHistoryEntity)

    @Query("SELECT * FROM repair_history WHERE id = :id LIMIT 1")
    suspend fun getRepairById(id: Long): RepairHistoryEntity?
}
