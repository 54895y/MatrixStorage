package com.y54895.matrixstorage.integration

import com.y54895.matrixstorage.MatrixStorageMessages
import com.y54895.matrixstorage.MatrixStoragePlatform
import com.y54895.matrixstorage.model.PlacementMode
import com.y54895.matrixstorage.model.PlacementSource
import com.y54895.matrixstorage.model.PlacementType
import com.y54895.matrixstorage.service.BlockWarehouseService
import com.y54895.matrixstorage.ui.StorageMenus
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.EventException
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.plugin.EventExecutor
import java.lang.reflect.Method

object ExternalPlacementSupport {

    private val listener = object : Listener {}
    private var registered = false

    fun reload() {
        if (registered) {
            return
        }
        registerCraftEngine()
        registerItemsAdder()
        registerNexo()
        registered = true
    }

    private fun registerCraftEngine() {
        if (!Bukkit.getPluginManager().isPluginEnabled("CraftEngine")) {
            return
        }
        registerReflectiveEvent("net.momirealms.craftengine.bukkit.api.event.CustomBlockPlaceEvent") { event ->
            val id = invokeChain(event, "customBlock", "id")?.toString() ?: return@registerReflectiveEvent
            val location = invoke(event, "location") as? Location ?: return@registerReflectiveEvent
            val player = resolvePlayer(invoke(event, "player")) ?: return@registerReflectiveEvent
            handlePlace(event, PlacementSource.CRAFTENGINE, PlacementType.BLOCK, id, location, player)
        }
        registerReflectiveEvent("net.momirealms.craftengine.bukkit.api.event.CustomBlockBreakEvent") { event ->
            handleBreakOrInteract(event, true, PlacementSource.CRAFTENGINE, PlacementType.BLOCK, invoke(event, "location") as? Location, resolvePlayer(invoke(event, "player")))
        }
        registerReflectiveEvent("net.momirealms.craftengine.bukkit.api.event.CustomBlockInteractEvent") { event ->
            handleBreakOrInteract(event, false, PlacementSource.CRAFTENGINE, PlacementType.BLOCK, invoke(event, "location") as? Location, resolvePlayer(invoke(event, "player")))
        }
        registerReflectiveEvent("net.momirealms.craftengine.bukkit.api.event.FurniturePlaceEvent") { event ->
            val id = invokeChain(event, "furniture", "id")?.toString() ?: return@registerReflectiveEvent
            val location = invoke(event, "location") as? Location ?: return@registerReflectiveEvent
            val player = resolvePlayer(invoke(event, "player")) ?: return@registerReflectiveEvent
            handlePlace(event, PlacementSource.CRAFTENGINE, PlacementType.FURNITURE, id, location, player)
        }
        registerReflectiveEvent("net.momirealms.craftengine.bukkit.api.event.FurnitureBreakEvent") { event ->
            handleBreakOrInteract(event, true, PlacementSource.CRAFTENGINE, PlacementType.FURNITURE, invoke(event, "location") as? Location, resolvePlayer(invoke(event, "player")))
        }
        registerReflectiveEvent("net.momirealms.craftengine.bukkit.api.event.FurnitureInteractEvent") { event ->
            handleBreakOrInteract(event, false, PlacementSource.CRAFTENGINE, PlacementType.FURNITURE, invoke(event, "location") as? Location, resolvePlayer(invoke(event, "player")))
        }
    }

    private fun registerItemsAdder() {
        if (!Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) {
            return
        }
        registerReflectiveEvent("dev.lone.itemsadder.api.Events.CustomBlockPlaceEvent") { event ->
            val id = invoke(event, "getNamespacedID")?.toString() ?: invoke(event, "namespacedID")?.toString() ?: return@registerReflectiveEvent
            val block = invoke(event, "getBlock") ?: invoke(event, "block")
            val location = invoke(block, "getLocation") as? Location ?: return@registerReflectiveEvent
            val player = resolvePlayer(invoke(event, "getPlayer") ?: invoke(event, "player")) ?: return@registerReflectiveEvent
            handlePlace(event, PlacementSource.ITEMSADDER, PlacementType.BLOCK, id, location, player)
        }
        registerReflectiveEvent("dev.lone.itemsadder.api.Events.CustomBlockBreakEvent") { event ->
            val block = invoke(event, "getBlock") ?: invoke(event, "block")
            handleBreakOrInteract(event, true, PlacementSource.ITEMSADDER, PlacementType.BLOCK, invoke(block, "getLocation") as? Location, resolvePlayer(invoke(event, "getPlayer") ?: invoke(event, "player")))
        }
        registerReflectiveEvent("dev.lone.itemsadder.api.Events.CustomBlockInteractEvent") { event ->
            val block = invoke(event, "getBlockClicked") ?: invoke(event, "blockClicked")
            handleBreakOrInteract(event, false, PlacementSource.ITEMSADDER, PlacementType.BLOCK, invoke(block, "getLocation") as? Location, resolvePlayer(invoke(event, "getPlayer") ?: invoke(event, "player")))
        }
        registerReflectiveEvent("dev.lone.itemsadder.api.Events.FurniturePlacedEvent") { event ->
            val id = invoke(event, "getNamespacedID")?.toString() ?: invoke(event, "namespacedID")?.toString() ?: return@registerReflectiveEvent
            val entity = invoke(event, "getBukkitEntity") ?: invoke(event, "bukkitEntity")
            val location = invoke(entity, "getLocation") as? Location ?: return@registerReflectiveEvent
            val player = resolvePlayer(invoke(event, "getPlayer") ?: invoke(event, "player")) ?: return@registerReflectiveEvent
            handlePlace(event, PlacementSource.ITEMSADDER, PlacementType.FURNITURE, id, location, player)
        }
        registerReflectiveEvent("dev.lone.itemsadder.api.Events.FurnitureBreakEvent") { event ->
            val entity = invoke(event, "getBukkitEntity") ?: invoke(event, "bukkitEntity")
            handleBreakOrInteract(event, true, PlacementSource.ITEMSADDER, PlacementType.FURNITURE, invoke(entity, "getLocation") as? Location, resolvePlayer(invoke(event, "getPlayer") ?: invoke(event, "player")))
        }
        registerReflectiveEvent("dev.lone.itemsadder.api.Events.FurnitureInteractEvent") { event ->
            val entity = invoke(event, "getBukkitEntity") ?: invoke(event, "bukkitEntity")
            handleBreakOrInteract(event, false, PlacementSource.ITEMSADDER, PlacementType.FURNITURE, invoke(entity, "getLocation") as? Location, resolvePlayer(invoke(event, "getPlayer") ?: invoke(event, "player")))
        }
    }

    private fun registerNexo() {
        if (!Bukkit.getPluginManager().isPluginEnabled("Nexo")) {
            return
        }
        registerReflectiveEvent("com.nexomc.nexo.api.events.custom_block.NexoBlockPlaceEvent") { event ->
            val mechanic = invoke(event, "getMechanic") ?: return@registerReflectiveEvent
            val id = invoke(mechanic, "getItemID")?.toString() ?: return@registerReflectiveEvent
            val block = invoke(event, "getBlock") ?: return@registerReflectiveEvent
            val location = invoke(block, "getLocation") as? Location ?: return@registerReflectiveEvent
            val player = resolvePlayer(invoke(event, "getPlayer")) ?: return@registerReflectiveEvent
            handlePlace(event, PlacementSource.NEXO, PlacementType.BLOCK, id, location, player)
        }
        registerReflectiveEvent("com.nexomc.nexo.api.events.custom_block.NexoBlockBreakEvent") { event ->
            val block = invoke(event, "getBlock")
            handleBreakOrInteract(event, true, PlacementSource.NEXO, PlacementType.BLOCK, invoke(block, "getLocation") as? Location, resolvePlayer(invoke(event, "getPlayer")))
        }
        registerReflectiveEvent("com.nexomc.nexo.api.events.custom_block.NexoBlockInteractEvent") { event ->
            val block = invoke(event, "getBlock")
            handleBreakOrInteract(event, false, PlacementSource.NEXO, PlacementType.BLOCK, invoke(block, "getLocation") as? Location, resolvePlayer(invoke(event, "getPlayer")))
        }
        registerReflectiveEvent("com.nexomc.nexo.api.events.furniture.NexoFurniturePlaceEvent") { event ->
            val mechanic = invoke(event, "getMechanic") ?: return@registerReflectiveEvent
            val id = invoke(mechanic, "getItemID")?.toString() ?: return@registerReflectiveEvent
            val block = invoke(event, "getBlock") ?: return@registerReflectiveEvent
            val location = invoke(block, "getLocation") as? Location ?: return@registerReflectiveEvent
            val player = resolvePlayer(invoke(event, "getPlayer")) ?: return@registerReflectiveEvent
            handlePlace(event, PlacementSource.NEXO, PlacementType.FURNITURE, id, location, player)
        }
        registerReflectiveEvent("com.nexomc.nexo.api.events.furniture.NexoFurnitureBreakEvent") { event ->
            val block = invoke(event, "getBlock")
            handleBreakOrInteract(event, true, PlacementSource.NEXO, PlacementType.FURNITURE, invoke(block, "getLocation") as? Location, resolvePlayer(invoke(event, "getPlayer")))
        }
        registerReflectiveEvent("com.nexomc.nexo.api.events.furniture.NexoFurnitureInteractEvent") { event ->
            val block = invoke(event, "getBlock")
            handleBreakOrInteract(event, false, PlacementSource.NEXO, PlacementType.FURNITURE, invoke(block, "getLocation") as? Location, resolvePlayer(invoke(event, "getPlayer")))
        }
    }

    private fun handlePlace(event: Any, source: PlacementSource, type: PlacementType, id: String, location: Location, player: Player) {
        val definition = BlockWarehouseService.definitionFor(source, type, id) ?: return
        if (definition.mode == PlacementMode.LOCATION) {
            BlockWarehouseService.create(player, definition, location)?.let {
                MatrixStorageMessages.send(player, "warehouse.block-created", mapOf("name" to it.displayName))
            }
        }
    }

    private fun handleBreakOrInteract(event: Any, breaking: Boolean, source: PlacementSource, type: PlacementType, location: Location?, player: Player?) {
        if (location == null || player == null) {
            return
        }
        val record = BlockWarehouseService.block(location) ?: return
        if (!BlockWarehouseService.canAccess(player, record)) {
            (event as? Cancellable)?.isCancelled = true
            MatrixStorageMessages.send(player, "warehouse.not-owner")
            return
        }
        if (breaking) {
            if (!record.usesNativeInventory) {
                record.inventoryData.filterNotNull().forEach {
                    if (it.amount > 0) {
                        location.world?.dropItemNaturally(location, it.clone())
                    }
                }
            }
            BlockWarehouseService.remove(record)
        } else {
            (event as? Cancellable)?.isCancelled = true
            StorageMenus.openManagedBlockWarehouse(player, record)
        }
    }

    private fun registerReflectiveEvent(className: String, handler: (Event) -> Unit) {
        val eventClass = runCatching {
            Class.forName(className).asSubclass(Event::class.java)
        }.getOrNull() ?: return
        Bukkit.getPluginManager().registerEvent(
            eventClass,
            listener,
            EventPriority.NORMAL,
            EventExecutor { _, event ->
                try {
                    handler(event)
                } catch (_: EventException) {
                } catch (_: Throwable) {
                }
            },
            MatrixStoragePlatform.plugin()
        )
    }

    private fun resolvePlayer(value: Any?): Player? {
        return when (value) {
            is Player -> value
            null -> null
            else -> {
                invoke(value, "platformPlayer") as? Player
                    ?: invoke(value, "getPlatformPlayer") as? Player
                    ?: invoke(value, "player") as? Player
                    ?: invoke(value, "getPlayer") as? Player
            }
        }
    }

    private fun invoke(target: Any?, methodName: String): Any? {
        if (target == null) {
            return null
        }
        return runCatching {
            target.javaClass.methods.firstOrNull { it.name == methodName && it.parameterCount == 0 }?.invoke(target)
        }.getOrNull()
    }

    private fun invokeChain(target: Any?, vararg methods: String): Any? {
        var current = target
        methods.forEach { method ->
            current = invoke(current, method)
        }
        return current
    }
}
