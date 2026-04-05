package com.y54895.matrixstorage.api.model

import com.y54895.matrixstorage.model.PlacementMode
import com.y54895.matrixstorage.model.PlacementSource
import com.y54895.matrixstorage.model.PlacementType
import java.util.UUID

/**
 * Immutable runtime summary snapshot exposed by the stable MatrixStorage API.
 */
data class MatrixStorageStatusSnapshot(
    val backendDescription: String,
    val mailboxCount: Int,
    val blockWarehouseCount: Int,
    val definitionCount: Int,
    val matrixShopBridge: String
)

/**
 * Immutable warehouse-definition snapshot exposed by the stable MatrixStorage API.
 */
data class MatrixStorageDefinitionSnapshot(
    val key: String,
    val source: PlacementSource,
    val type: PlacementType,
    val mode: PlacementMode,
    val id: String,
    val displayName: String,
    val inventorySize: Int
)

/**
 * Immutable mailbox-message snapshot exposed by the stable MatrixStorage API.
 */
data class MatrixStorageMailboxMessageSnapshot(
    val id: String,
    val ownerId: UUID,
    val ownerName: String,
    val senderId: UUID?,
    val senderName: String,
    val sourceModule: String,
    val sourceId: String,
    val text: String,
    val hasAttachedItem: Boolean,
    val money: Double,
    val currencyKey: String,
    val createdAt: Long,
    val claimed: Boolean,
    val archived: Boolean
)

/**
 * Immutable warehouse-profile snapshot exposed by the stable MatrixStorage API.
 */
data class MatrixStorageProfileSnapshot(
    val ownerId: UUID,
    val ownerName: String,
    val warehouseSize: Int,
    val pendingSize: Int,
    val warehouseUsedSlots: Int,
    val pendingUsedSlots: Int,
    val unlockedWarehouseSlots: Int,
    val unlockedMailboxSlots: Int
)

/**
 * Immutable block-warehouse snapshot exposed by the stable MatrixStorage API.
 */
data class MatrixStorageBlockWarehouseSnapshot(
    val id: String,
    val definitionKey: String,
    val ownerId: UUID,
    val ownerName: String,
    val worldName: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val source: PlacementSource,
    val type: PlacementType,
    val displayId: String,
    val inventorySize: Int,
    val displayName: String,
    val trustedPlayers: Set<UUID>,
    val allowHopperInsert: Boolean,
    val allowHopperExtract: Boolean,
    val comparatorEnabled: Boolean,
    val usesNativeInventory: Boolean
)
