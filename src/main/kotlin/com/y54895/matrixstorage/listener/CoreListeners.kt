package com.y54895.matrixstorage.listener

import com.y54895.matrixstorage.MatrixStorageMessages
import com.y54895.matrixstorage.model.BlockWarehouseRecord
import com.y54895.matrixstorage.model.PlacementMode
import com.y54895.matrixstorage.model.PlacementSource
import com.y54895.matrixstorage.model.PlacementType
import com.y54895.matrixstorage.service.BlockWarehouseService
import com.y54895.matrixstorage.service.StorageConfig
import com.y54895.matrixstorage.ui.StorageMenuEvents
import com.y54895.matrixstorage.ui.StorageMenus
import org.bukkit.Location
import org.bukkit.block.BlockState
import org.bukkit.entity.Player
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.inventory.DoubleChestInventory
import org.bukkit.inventory.InventoryHolder
import taboolib.common.platform.Awake
import taboolib.common.platform.event.EventPriority
import taboolib.common.platform.event.SubscribeEvent
import taboolib.common.platform.function.submit

@Awake
object CoreListeners {

    @SubscribeEvent
    fun onInventoryClick(event: InventoryClickEvent) {
        StorageMenuEvents.onClick(event)
    }

    @SubscribeEvent
    fun onInventoryClose(event: InventoryCloseEvent) {
        StorageMenuEvents.onClose(event)
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val block = event.blockPlaced
        val definition = BlockWarehouseService.definitionFor(PlacementSource.MINECRAFT, PlacementType.BLOCK, block.type.name) ?: return
        if (definition.mode == PlacementMode.LOCATION) {
            val record = BlockWarehouseService.create(event.player, definition, block.location) ?: return
            MatrixStorageMessages.send(event.player, "warehouse.block-created", mapOf("name" to record.displayName))
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun onBlockBreak(event: BlockBreakEvent) {
        val record = BlockWarehouseService.block(event.block.location) ?: return
        if (!BlockWarehouseService.canAccess(event.player, record)) {
            event.isCancelled = true
            MatrixStorageMessages.send(event.player, "warehouse.not-owner")
            return
        }
        if (!record.usesNativeInventory) {
            dropVirtualContents(record)
        }
        scheduleRemove(record)
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onInteract(event: org.bukkit.event.player.PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK) {
            return
        }
        val player = event.player
        val block = event.clickedBlock ?: return
        val location = block.location
        val record = BlockWarehouseService.block(location)
        if (record != null) {
            if (!BlockWarehouseService.canAccess(player, record)) {
                event.isCancelled = true
                MatrixStorageMessages.send(player, "warehouse.not-owner")
                return
            }
            if (player.isSneaking) {
                event.isCancelled = true
                StorageMenus.openBlockSettings(player, record)
                return
            }
            if (!record.usesNativeInventory) {
                event.isCancelled = true
                StorageMenus.openManagedBlockWarehouse(player, record)
            }
            return
        }

        val definition = StorageConfig.findDefinition(PlacementSource.MINECRAFT, PlacementType.BLOCK, block.type.name) ?: return
        if (definition.mode == PlacementMode.TERMINAL) {
            event.isCancelled = true
            StorageMenus.openOverview(player)
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onInventoryOpen(event: InventoryOpenEvent) {
        val player = event.player as? Player ?: return
        val record = warehouseByHolder(event.inventory.holder) ?: return
        if (!BlockWarehouseService.canAccess(player, record)) {
            event.isCancelled = true
            MatrixStorageMessages.send(player, "warehouse.not-owner")
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onInventoryMove(event: InventoryMoveItemEvent) {
        val sourceRecord = warehouseByHolder(event.source.holder)
        if (sourceRecord != null && !sourceRecord.allowHopperExtract) {
            event.isCancelled = true
            return
        }
        val destinationRecord = warehouseByHolder(event.destination.holder)
        if (destinationRecord != null && !destinationRecord.allowHopperInsert) {
            event.isCancelled = true
        }
    }

    private fun warehouseByHolder(holder: InventoryHolder?): BlockWarehouseRecord? {
        return when (holder) {
            is BlockState -> BlockWarehouseService.block(holder.location)
            is org.bukkit.block.DoubleChest -> BlockWarehouseService.block(holder.location)
            null -> null
            else -> {
                val inventory = when (holder) {
                    is DoubleChestInventory -> holder
                    else -> null
                }
                inventory?.location?.let(BlockWarehouseService::block)
            }
        }
    }

    private fun dropVirtualContents(record: BlockWarehouseRecord) {
        val location = record.location() ?: return
        record.inventoryData.filterNotNull().forEach { item ->
            if (item.amount > 0) {
                location.world?.dropItemNaturally(location, item.clone())
            }
        }
    }

    private fun scheduleRemove(record: BlockWarehouseRecord) {
        submit(delay = 1L) {
            BlockWarehouseService.remove(record)
        }
    }
}
