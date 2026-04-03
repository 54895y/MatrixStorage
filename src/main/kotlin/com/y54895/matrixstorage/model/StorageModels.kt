package com.y54895.matrixstorage.model

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.util.io.BukkitObjectInputStream
import org.bukkit.util.io.BukkitObjectOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.UUID
import com.y54895.matrixlib.api.economy.MatrixCurrencyPrice

enum class PlacementSource {
    MINECRAFT,
    CRAFTENGINE,
    ITEMSADDER,
    NEXO
}

enum class PlacementType {
    BLOCK,
    FURNITURE
}

enum class PlacementMode {
    TERMINAL,
    LOCATION
}

data class WarehouseDefinition(
    val key: String,
    val source: PlacementSource,
    val type: PlacementType,
    val mode: PlacementMode,
    val id: String,
    val displayName: String,
    val inventorySize: Int
)

data class DatabaseSettings(
    val type: String,
    val sqliteFile: String,
    val mysqlHost: String,
    val mysqlPort: Int,
    val mysqlDatabase: String,
    val mysqlUsername: String,
    val mysqlPassword: String,
    val mysqlParams: String,
    val redisHost: String,
    val redisPort: Int,
    val redisUsername: String,
    val redisPassword: String,
    val redisDatabase: Int,
    val redisTimeout: Int,
    val redisKey: String,
    val yamlFile: String
)

data class MailboxMessage(
    val id: String,
    val ownerId: UUID,
    var ownerName: String,
    val senderId: UUID?,
    val senderName: String,
    val sourceModule: String,
    val sourceId: String,
    var text: String,
    var attachedItem: ItemStack?,
    var money: Double,
    val currencyKey: String,
    val createdAt: Long = System.currentTimeMillis(),
    var claimed: Boolean = false,
    var archived: Boolean = false
)

data class PlayerWarehouseProfile(
    val ownerId: UUID,
    var ownerName: String,
    var warehouseContents: Array<ItemStack?>,
    var pendingContents: Array<ItemStack?>,
    var unlockedWarehouseSlots: Int = 0,
    var unlockedMailboxSlots: Int = 0
)

enum class UnlockTarget {
    WAREHOUSE,
    MAILBOX
}

data class SlotUnlockRule(
    val id: String,
    val target: UnlockTarget,
    val slots: Int,
    val conditions: List<String> = emptyList(),
    val prices: List<MatrixCurrencyPrice> = emptyList()
)

data class BlockWarehouseRecord(
    val id: String,
    val definitionKey: String,
    val ownerId: UUID,
    var ownerName: String,
    val worldName: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val source: PlacementSource,
    val type: PlacementType,
    val displayId: String,
    val inventorySize: Int,
    var displayName: String,
    var trust: MutableSet<UUID> = linkedSetOf(),
    var allowHopperInsert: Boolean = true,
    var allowHopperExtract: Boolean = true,
    var comparatorEnabled: Boolean = true,
    var usesNativeInventory: Boolean = false,
    var inventoryData: Array<ItemStack?> = arrayOfNulls(27)
) {
    fun location(): Location? {
        val world = Bukkit.getWorld(worldName) ?: return null
        return Location(world, x.toDouble(), y.toDouble(), z.toDouble())
    }

    fun locationKey(): String = locationKey(worldName, x, y, z)

    fun resolveNativeHolder(): InventoryHolder? {
        val location = location() ?: return null
        return location.block.state as? InventoryHolder
    }

    companion object {
        fun locationKey(location: Location): String {
            val world = location.world?.name ?: return "unknown:${location.blockX}:${location.blockY}:${location.blockZ}"
            return locationKey(world, location.blockX, location.blockY, location.blockZ)
        }

        fun locationKey(world: World, x: Int, y: Int, z: Int): String {
            return locationKey(world.name, x, y, z)
        }

        fun locationKey(world: String, x: Int, y: Int, z: Int): String {
            return "$world:$x:$y:$z"
        }
    }
}

data class SnapshotMailboxMessage(
    val id: String,
    val ownerId: String,
    val ownerName: String,
    val senderId: String?,
    val senderName: String,
    val sourceModule: String,
    val sourceId: String,
    val text: String,
    val attachedItem: String?,
    val money: Double,
    val currencyKey: String,
    val createdAt: Long,
    val claimed: Boolean,
    val archived: Boolean
)

data class SnapshotWarehouseProfile(
    val ownerId: String,
    val ownerName: String,
    val warehouseContents: String,
    val pendingContents: String,
    val unlockedWarehouseSlots: Int = 0,
    val unlockedMailboxSlots: Int = 0
)

data class SnapshotBlockWarehouse(
    val id: String,
    val definitionKey: String,
    val ownerId: String,
    val ownerName: String,
    val worldName: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val source: String,
    val type: String,
    val displayId: String,
    val inventorySize: Int,
    val displayName: String,
    val trust: List<String>,
    val allowHopperInsert: Boolean,
    val allowHopperExtract: Boolean,
    val comparatorEnabled: Boolean,
    val usesNativeInventory: Boolean,
    val inventoryData: String
)

data class StorageSnapshot(
    val version: Int = 2,
    val mailbox: List<SnapshotMailboxMessage> = emptyList(),
    val warehouseProfiles: List<SnapshotWarehouseProfile> = emptyList(),
    val blockWarehouses: List<SnapshotBlockWarehouse> = emptyList()
)

object InventoryCodec {

    fun encodeItem(item: ItemStack?): String? {
        if (item == null) {
            return null
        }
        return encodeArray(arrayOf(item))
    }

    fun decodeItem(encoded: String?): ItemStack? {
        if (encoded.isNullOrBlank()) {
            return null
        }
        return decodeArray(encoded).firstOrNull()
    }

    fun encodeArray(items: Array<ItemStack?>): String {
        return try {
            val output = ByteArrayOutputStream()
            BukkitObjectOutputStream(output).use { stream ->
                stream.writeInt(items.size)
                items.forEach { stream.writeObject(it) }
            }
            Base64.getEncoder().encodeToString(output.toByteArray())
        } catch (ex: IOException) {
            ""
        }
    }

    fun decodeArray(encoded: String, expectedSize: Int = -1): Array<ItemStack?> {
        if (encoded.isBlank()) {
            return arrayOfNulls(if (expectedSize > 0) expectedSize else 0)
        }
        return try {
            val input = ByteArrayInputStream(Base64.getDecoder().decode(encoded))
            BukkitObjectInputStream(input).use { stream ->
                val size = stream.readInt()
                val targetSize = if (expectedSize > 0) expectedSize else size
                val array = arrayOfNulls<ItemStack?>(targetSize)
                repeat(size.coerceAtMost(targetSize)) { index ->
                    array[index] = stream.readObject() as? ItemStack
                }
                array
            }
        } catch (_: Throwable) {
            arrayOfNulls(if (expectedSize > 0) expectedSize else 0)
        }
    }
}
