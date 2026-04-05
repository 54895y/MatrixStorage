package com.y54895.matrixstorage.api

import com.y54895.matrixstorage.api.model.MatrixStorageBlockWarehouseSnapshot
import com.y54895.matrixstorage.api.model.MatrixStorageDefinitionSnapshot
import com.y54895.matrixstorage.api.model.MatrixStorageMailboxMessageSnapshot
import com.y54895.matrixstorage.api.model.MatrixStorageProfileSnapshot
import com.y54895.matrixstorage.api.model.MatrixStorageStatusSnapshot
import com.y54895.matrixstorage.bridge.MatrixShopBridge
import com.y54895.matrixstorage.service.StorageConfig
import com.y54895.matrixstorage.service.StoragePersistenceService
import com.y54895.matrixstorage.service.StorageStateService
import org.bukkit.Bukkit
import org.bukkit.Location
import java.util.UUID

/**
 * Stable MatrixStorage facade for other Matrix plugins and third-party integrations.
 */
/**
 * Stable MatrixStorage facade for other Matrix plugins and third-party integrations.
 */
object MatrixStorageApi {

    /**
     * Whether MatrixStorage is currently enabled on this server.
     */
    fun isAvailable(): Boolean {
        return Bukkit.getPluginManager().getPlugin("MatrixStorage")?.isEnabled == true
    }

    /**
     * Return the current MatrixStorage runtime summary snapshot.
     */
    fun status(): MatrixStorageStatusSnapshot {
        return MatrixStorageStatusSnapshot(
            backendDescription = StoragePersistenceService.backendDescription(),
            mailboxCount = StorageStateService.mailboxCount(),
            blockWarehouseCount = StorageStateService.blockWarehouseCount(),
            definitionCount = StorageConfig.allDefinitions().size,
            matrixShopBridge = MatrixShopBridge.statusSummary()
        )
    }

    /**
     * Return all configured warehouse definition snapshots.
     */
    fun definitions(): List<MatrixStorageDefinitionSnapshot> {
        return StorageConfig.allDefinitions().map { definition ->
            MatrixStorageDefinitionSnapshot(
                key = definition.key,
                source = definition.source,
                type = definition.type,
                mode = definition.mode,
                id = definition.id,
                displayName = definition.displayName,
                inventorySize = definition.inventorySize
            )
        }
    }

    /**
     * Return current mailbox message snapshots for an owner.
     */
    fun mailbox(ownerId: UUID): List<MatrixStorageMailboxMessageSnapshot> {
        return StorageStateService.mailbox(ownerId).map { message ->
            MatrixStorageMailboxMessageSnapshot(
                id = message.id,
                ownerId = message.ownerId,
                ownerName = message.ownerName,
                senderId = message.senderId,
                senderName = message.senderName,
                sourceModule = message.sourceModule,
                sourceId = message.sourceId,
                text = message.text,
                hasAttachedItem = message.attachedItem != null,
                money = message.money,
                currencyKey = message.currencyKey,
                createdAt = message.createdAt,
                claimed = message.claimed,
                archived = message.archived
            )
        }
    }

    /**
     * Return the storage profile snapshot for an owner.
     */
    fun profile(ownerId: UUID, ownerName: String = ownerId.toString()): MatrixStorageProfileSnapshot {
        val profile = StorageStateService.profile(ownerId, ownerName)
        return MatrixStorageProfileSnapshot(
            ownerId = profile.ownerId,
            ownerName = profile.ownerName,
            warehouseSize = profile.warehouseContents.size,
            pendingSize = profile.pendingContents.size,
            warehouseUsedSlots = profile.warehouseContents.count { it != null && it.type.name != "AIR" },
            pendingUsedSlots = profile.pendingContents.count { it != null && it.type.name != "AIR" },
            unlockedWarehouseSlots = profile.unlockedWarehouseSlots,
            unlockedMailboxSlots = profile.unlockedMailboxSlots
        )
    }

    /**
     * Resolve a block warehouse snapshot by id.
     */
    fun blockWarehouse(id: String): MatrixStorageBlockWarehouseSnapshot? {
        return StorageStateService.blockWarehouse(id)?.let(::snapshot)
    }

    /**
     * Resolve a block warehouse snapshot by location.
     */
    fun blockWarehouse(location: Location): MatrixStorageBlockWarehouseSnapshot? {
        return StorageStateService.blockWarehouse(location)?.let(::snapshot)
    }

    /**
     * List all block warehouse snapshots owned by a player.
     */
    fun ownedBlockWarehouses(ownerId: UUID): List<MatrixStorageBlockWarehouseSnapshot> {
        return StorageStateService.ownedBlockWarehouses(ownerId).map(::snapshot)
    }

    private fun snapshot(record: com.y54895.matrixstorage.model.BlockWarehouseRecord): MatrixStorageBlockWarehouseSnapshot {
        return MatrixStorageBlockWarehouseSnapshot(
            id = record.id,
            definitionKey = record.definitionKey,
            ownerId = record.ownerId,
            ownerName = record.ownerName,
            worldName = record.worldName,
            x = record.x,
            y = record.y,
            z = record.z,
            source = record.source,
            type = record.type,
            displayId = record.displayId,
            inventorySize = record.inventorySize,
            displayName = record.displayName,
            trustedPlayers = record.trust.toSet(),
            allowHopperInsert = record.allowHopperInsert,
            allowHopperExtract = record.allowHopperExtract,
            comparatorEnabled = record.comparatorEnabled,
            usesNativeInventory = record.usesNativeInventory
        )
    }
}
