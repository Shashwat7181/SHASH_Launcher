/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Inbuilt Shashwat Smartspace registry persistence.
 */

package app.lawnchair.data.smartspacer

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface SmartspacerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTarget(target: SmartspacerTargetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTargets(targets: List<SmartspacerTargetEntity>)

    @Query("DELETE FROM SmartspacerTargets WHERE id = :id")
    suspend fun deleteTarget(id: String)

    @Query("SELECT * FROM SmartspacerTargets WHERE enabled = 1 ORDER BY rank ASC, updatedAt DESC")
    fun getEnabledTargets(): Flow<List<SmartspacerTargetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComplication(complication: SmartspacerComplicationEntity)

    @Query("DELETE FROM SmartspacerComplications WHERE id = :id")
    suspend fun deleteComplication(id: String)

    @Query("SELECT * FROM SmartspacerComplications WHERE enabled = 1 ORDER BY rank ASC, updatedAt DESC")
    fun getEnabledComplications(): Flow<List<SmartspacerComplicationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRequirement(requirement: SmartspacerRequirementEntity)

    @Query("DELETE FROM SmartspacerRequirements WHERE targetId = :targetId")
    suspend fun deleteRequirements(targetId: String)

    @Query("SELECT * FROM SmartspacerRequirements WHERE enabled = 1 AND targetId = :targetId")
    fun getRequirements(targetId: String): Flow<List<SmartspacerRequirementEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlugin(plugin: SmartspacerPluginEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlugins(plugins: List<SmartspacerPluginEntity>)

    @Query("DELETE FROM SmartspacerPlugins")
    suspend fun deleteAllPlugins()

    @Transaction
    suspend fun replacePlugins(plugins: List<SmartspacerPluginEntity>) {
        deleteAllPlugins()
        upsertPlugins(plugins)
    }

    @Query("DELETE FROM SmartspacerPlugins WHERE packageName = :packageName")
    suspend fun deletePlugin(packageName: String)

    @Query("SELECT * FROM SmartspacerPlugins WHERE enabled = 1 ORDER BY label ASC")
    fun getEnabledPlugins(): Flow<List<SmartspacerPluginEntity>>

    @RawQuery
    suspend fun checkpoint(supportSQLiteQuery: SupportSQLiteQuery): Int
}
