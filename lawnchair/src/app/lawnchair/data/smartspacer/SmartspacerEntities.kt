/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Inbuilt Shashwat Smartspace target and plugin registry entities.
 */

package app.lawnchair.data.smartspacer

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "SmartspacerTargets")
data class SmartspacerTargetEntity(
    @PrimaryKey val id: String,
    val authority: String,
    val packageName: String,
    val label: String,
    val configurationJson: String = "",
    val enabled: Boolean = true,
    val rank: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "SmartspacerComplications")
data class SmartspacerComplicationEntity(
    @PrimaryKey val id: String,
    val authority: String,
    val packageName: String,
    val label: String,
    val configurationJson: String = "",
    val enabled: Boolean = true,
    val rank: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "SmartspacerRequirements",
    indices = [Index(value = ["authority", "targetId"])],
)
data class SmartspacerRequirementEntity(
    @PrimaryKey val id: String,
    val authority: String,
    val targetId: String,
    val requirementType: String,
    val configurationJson: String = "",
    val enabled: Boolean = true,
)

@Entity(tableName = "SmartspacerPlugins")
data class SmartspacerPluginEntity(
    @PrimaryKey val packageName: String,
    val authorityPrefix: String,
    val label: String,
    val enabled: Boolean = true,
    val compatibilityJson: String = "{}",
    val updatedAt: Long = System.currentTimeMillis(),
)
