package com.y54895.matrixstorage.service

import com.y54895.matrixlib.api.economy.MatrixCurrencyPrice
import com.y54895.matrixlib.api.economy.MatrixEconomy
import com.y54895.matrixstorage.MatrixStorageMessages
import com.y54895.matrixstorage.MatrixStoragePlatform
import com.y54895.matrixstorage.model.BlockWarehouseRecord
import com.y54895.matrixstorage.model.DatabaseSettings
import com.y54895.matrixstorage.model.InventoryCodec
import com.y54895.matrixstorage.model.MailboxMessage
import com.y54895.matrixstorage.model.PlacementMode
import com.y54895.matrixstorage.model.PlacementSource
import com.y54895.matrixstorage.model.PlacementType
import com.y54895.matrixstorage.model.PlayerWarehouseProfile
import com.y54895.matrixstorage.model.SnapshotBlockWarehouse
import com.y54895.matrixstorage.model.SnapshotMailboxMessage
import com.y54895.matrixstorage.model.SnapshotWarehouseProfile
import com.y54895.matrixstorage.model.StorageSnapshot
import com.y54895.matrixstorage.model.WarehouseDefinition
import com.y54895.matrixstorage.storage.StorageBackend
import com.y54895.matrixstorage.storage.StorageBackendFactory
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import taboolib.common.platform.function.submit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object StorageConfig {

    var debug: Boolean = false
        private set

    var warehouseSize: Int = 54
        private set

    var pendingSize: Int = 27
        private set

    var mailboxSize: Int = 27
        private set

    var overviewSize: Int = 54
        private set

    lateinit var database: DatabaseSettings
        private set

    private val definitions = linkedMapOf<String, WarehouseDefinition>()
    private val definitionsByPlacement = linkedMapOf<String, WarehouseDefinition>()

    fun reload() {
        listOf(
            "config.yml",
            "database.yml",
            "module.yml",
            "messages.yml",
            "BlockWarehouse/settings.yml",
            "Mailbox/settings.yml",
            "Warehouse/settings.yml",
            "Economy/currency.yml"
        ).forEach(MatrixStoragePlatform::saveResourceIfAbsent)
        MatrixEconomy.reload()
        MatrixStorageMessages.reload()

        val config = YamlConfiguration.loadConfiguration(MatrixStoragePlatform.dataFile("config.yml"))
        debug = config.getBoolean("debug", false)
        warehouseSize = config.getInt("warehouse.default-size", 54).coerceAtLeast(9)
        pendingSize = config.getInt("warehouse.pending-size", 27).coerceAtLeast(9)
        mailboxSize = config.getInt("mailbox.default-size", 27).coerceAtLeast(9)
        overviewSize = config.getInt("block-warehouse.overview-size", 54).coerceAtLeast(27)

        val databaseYaml = YamlConfiguration.loadConfiguration(MatrixStoragePlatform.dataFile("database.yml"))
        database = DatabaseSettings(
            type = databaseYaml.getString("type", "sqlite").orEmpty(),
            sqliteFile = databaseYaml.getString("sqlite.file", "data/matrixstorage.db").orEmpty(),
            mysqlHost = databaseYaml.getString("mysql.host", "127.0.0.1").orEmpty(),
            mysqlPort = databaseYaml.getInt("mysql.port", 3306),
            mysqlDatabase = databaseYaml.getString("mysql.database", "matrixstorage").orEmpty(),
            mysqlUsername = databaseYaml.getString("mysql.username", "root").orEmpty(),
            mysqlPassword = databaseYaml.getString("mysql.password", "").orEmpty(),
            mysqlParams = databaseYaml.getString("mysql.params", "useSSL=false&characterEncoding=utf8&serverTimezone=Asia/Shanghai").orEmpty(),
            redisHost = databaseYaml.getString("redis.host", "127.0.0.1").orEmpty(),
            redisPort = databaseYaml.getInt("redis.port", 6379),
            redisUsername = databaseYaml.getString("redis.username", "").orEmpty(),
            redisPassword = databaseYaml.getString("redis.password", "").orEmpty(),
            redisDatabase = databaseYaml.getInt("redis.database", 0),
            redisTimeout = databaseYaml.getInt("redis.timeout", 2000),
            redisKey = databaseYaml.getString("redis.key", "matrixstorage:state").orEmpty(),
            yamlFile = databaseYaml.getString("yaml.file", "data/storage.yml").orEmpty()
        )

        definitions.clear()
        definitionsByPlacement.clear()
        val blockYaml = YamlConfiguration.loadConfiguration(MatrixStoragePlatform.dataFile("BlockWarehouse/settings.yml"))
        val section = blockYaml.getConfigurationSection("definitions") ?: return
        section.getKeys(false).forEach { key ->
            val child = section.getConfigurationSection(key) ?: return@forEach
            val definition = WarehouseDefinition(
                key = key,
                source = runCatching { PlacementSource.valueOf(child.getString("source", "minecraft").orEmpty().uppercase()) }.getOrDefault(PlacementSource.MINECRAFT),
                type = runCatching { PlacementType.valueOf(child.getString("type", "block").orEmpty().uppercase()) }.getOrDefault(PlacementType.BLOCK),
                mode = runCatching { PlacementMode.valueOf(child.getString("mode", "location").orEmpty().uppercase()) }.getOrDefault(PlacementMode.LOCATION),
                id = child.getString("id").orEmpty(),
                displayName = child.getString("display-name", key).orEmpty(),
                inventorySize = child.getInt("inventory-size", warehouseSize).coerceAtLeast(9)
            )
            definitions[key] = definition
            definitionsByPlacement[placementKey(definition.source, definition.type, definition.id)] = definition
        }
    }

    fun allDefinitions(): List<WarehouseDefinition> = definitions.values.toList()

    fun definition(key: String): WarehouseDefinition? = definitions[key]

    fun findDefinition(source: PlacementSource, type: PlacementType, id: String): WarehouseDefinition? {
        return definitionsByPlacement[placementKey(source, type, id)]
    }

    private fun placementKey(source: PlacementSource, type: PlacementType, id: String): String {
        return "${source.name}:${type.name}:${id.lowercase()}"
    }
}

object StorageStateService {

    private val mailboxMessages = ConcurrentHashMap<String, MailboxMessage>()
    private val warehouseProfiles = ConcurrentHashMap<UUID, PlayerWarehouseProfile>()
    private val blockWarehouses = ConcurrentHashMap<String, BlockWarehouseRecord>()
    private val blockWarehousesByLocation = ConcurrentHashMap<String, String>()

    fun applySnapshot(snapshot: StorageSnapshot) {
        mailboxMessages.clear()
        warehouseProfiles.clear()
        blockWarehouses.clear()
        blockWarehousesByLocation.clear()

        snapshot.mailbox.forEach { raw ->
            val ownerId = runCatching { UUID.fromString(raw.ownerId) }.getOrNull() ?: return@forEach
            val senderId = raw.senderId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            mailboxMessages[raw.id] = MailboxMessage(
                id = raw.id,
                ownerId = ownerId,
                ownerName = raw.ownerName,
                senderId = senderId,
                senderName = raw.senderName,
                sourceModule = raw.sourceModule,
                sourceId = raw.sourceId,
                text = raw.text,
                attachedItem = InventoryCodec.decodeItem(raw.attachedItem),
                money = raw.money,
                currencyKey = raw.currencyKey,
                createdAt = raw.createdAt,
                claimed = raw.claimed,
                archived = raw.archived
            )
        }

        snapshot.warehouseProfiles.forEach { raw ->
            val ownerId = runCatching { UUID.fromString(raw.ownerId) }.getOrNull() ?: return@forEach
            warehouseProfiles[ownerId] = PlayerWarehouseProfile(
                ownerId = ownerId,
                ownerName = raw.ownerName,
                warehouseContents = InventoryCodec.decodeArray(raw.warehouseContents, StorageConfig.warehouseSize),
                pendingContents = InventoryCodec.decodeArray(raw.pendingContents, StorageConfig.pendingSize),
                unlockedWarehouseSlots = raw.unlockedWarehouseSlots.takeIf { it > 0 } ?: SlotUnlockConfig.warehouseBaseSlots,
                unlockedMailboxSlots = raw.unlockedMailboxSlots.takeIf { it > 0 } ?: SlotUnlockConfig.mailboxBaseSlots
            )
        }

        snapshot.blockWarehouses.forEach { raw ->
            val ownerId = runCatching { UUID.fromString(raw.ownerId) }.getOrNull() ?: return@forEach
            val record = BlockWarehouseRecord(
                id = raw.id,
                definitionKey = raw.definitionKey,
                ownerId = ownerId,
                ownerName = raw.ownerName,
                worldName = raw.worldName,
                x = raw.x,
                y = raw.y,
                z = raw.z,
                source = runCatching { PlacementSource.valueOf(raw.source) }.getOrDefault(PlacementSource.MINECRAFT),
                type = runCatching { PlacementType.valueOf(raw.type) }.getOrDefault(PlacementType.BLOCK),
                displayId = raw.displayId,
                inventorySize = raw.inventorySize,
                displayName = raw.displayName,
                trust = raw.trust.mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }.toMutableSet(),
                allowHopperInsert = raw.allowHopperInsert,
                allowHopperExtract = raw.allowHopperExtract,
                comparatorEnabled = raw.comparatorEnabled,
                usesNativeInventory = raw.usesNativeInventory,
                inventoryData = InventoryCodec.decodeArray(raw.inventoryData, raw.inventorySize)
            )
            blockWarehouses[record.id] = record
            blockWarehousesByLocation[record.locationKey()] = record.id
            if (record.usesNativeInventory) {
                record.resolveNativeHolder()?.inventory?.let { inventory ->
                    if (inventory.contents.all { it == null || it.type == Material.AIR }) {
                        inventory.contents = record.inventoryData.copyOf(inventory.size)
                    }
                }
            }
        }
    }

    fun snapshot(): StorageSnapshot {
        return StorageSnapshot(
            mailbox = mailboxMessages.values.sortedBy { it.createdAt }.map { message ->
                SnapshotMailboxMessage(
                    id = message.id,
                    ownerId = message.ownerId.toString(),
                    ownerName = message.ownerName,
                    senderId = message.senderId?.toString(),
                    senderName = message.senderName,
                    sourceModule = message.sourceModule,
                    sourceId = message.sourceId,
                    text = message.text,
                    attachedItem = InventoryCodec.encodeItem(message.attachedItem),
                    money = message.money,
                    currencyKey = message.currencyKey,
                    createdAt = message.createdAt,
                    claimed = message.claimed,
                    archived = message.archived
                )
            },
            warehouseProfiles = warehouseProfiles.values.sortedBy { it.ownerName.lowercase() }.map { profile ->
                SnapshotWarehouseProfile(
                    ownerId = profile.ownerId.toString(),
                    ownerName = profile.ownerName,
                    warehouseContents = InventoryCodec.encodeArray(profile.warehouseContents),
                    pendingContents = InventoryCodec.encodeArray(profile.pendingContents),
                    unlockedWarehouseSlots = profile.unlockedWarehouseSlots,
                    unlockedMailboxSlots = profile.unlockedMailboxSlots
                )
            },
            blockWarehouses = blockWarehouses.values.sortedBy { it.id }.map { record ->
                val inventoryData = if (record.usesNativeInventory) {
                    record.resolveNativeHolder()?.inventory?.contents ?: record.inventoryData
                } else {
                    record.inventoryData
                }
                SnapshotBlockWarehouse(
                    id = record.id,
                    definitionKey = record.definitionKey,
                    ownerId = record.ownerId.toString(),
                    ownerName = record.ownerName,
                    worldName = record.worldName,
                    x = record.x,
                    y = record.y,
                    z = record.z,
                    source = record.source.name,
                    type = record.type.name,
                    displayId = record.displayId,
                    inventorySize = record.inventorySize,
                    displayName = record.displayName,
                    trust = record.trust.map(UUID::toString),
                    allowHopperInsert = record.allowHopperInsert,
                    allowHopperExtract = record.allowHopperExtract,
                    comparatorEnabled = record.comparatorEnabled,
                    usesNativeInventory = record.usesNativeInventory,
                    inventoryData = InventoryCodec.encodeArray(inventoryData)
                )
            }
        )
    }

    fun mailboxCount(): Int = mailboxMessages.size

    fun blockWarehouseCount(): Int = blockWarehouses.size

    fun summaryLine(): String {
        return "mailbox=${mailboxMessages.size}, profiles=${warehouseProfiles.size}, blocks=${blockWarehouses.size}"
    }

    fun mailbox(ownerId: UUID): List<MailboxMessage> {
        return mailboxMessages.values
            .filter { it.ownerId == ownerId && !it.archived }
            .sortedByDescending { it.createdAt }
    }

    fun mailboxMessage(id: String): MailboxMessage? = mailboxMessages[id]

    fun addMailboxMessage(message: MailboxMessage) {
        mailboxMessages[message.id] = message
        StoragePersistenceService.requestSave()
    }

    fun profile(ownerId: UUID, ownerName: String): PlayerWarehouseProfile {
        return warehouseProfiles.computeIfAbsent(ownerId) {
            PlayerWarehouseProfile(
                ownerId = ownerId,
                ownerName = ownerName,
                warehouseContents = arrayOfNulls(StorageConfig.warehouseSize),
                pendingContents = arrayOfNulls(StorageConfig.pendingSize),
                unlockedWarehouseSlots = SlotUnlockConfig.warehouseBaseSlots,
                unlockedMailboxSlots = SlotUnlockConfig.mailboxBaseSlots
            )
        }.also {
            it.ownerName = ownerName
            if (it.unlockedWarehouseSlots <= 0) {
                it.unlockedWarehouseSlots = SlotUnlockConfig.warehouseBaseSlots
            }
            if (it.unlockedMailboxSlots <= 0) {
                it.unlockedMailboxSlots = SlotUnlockConfig.mailboxBaseSlots
            }
        }
    }

    fun saveProfile(profile: PlayerWarehouseProfile) {
        warehouseProfiles[profile.ownerId] = profile
        StoragePersistenceService.requestSave()
    }

    fun blockWarehouse(id: String): BlockWarehouseRecord? = blockWarehouses[id]

    fun blockWarehouse(location: Location): BlockWarehouseRecord? {
        return blockWarehousesByLocation[BlockWarehouseRecord.locationKey(location)]?.let(blockWarehouses::get)
    }

    fun ownedBlockWarehouses(ownerId: UUID): List<BlockWarehouseRecord> {
        return blockWarehouses.values
            .filter { it.ownerId == ownerId }
            .sortedWith(compareBy({ it.worldName }, { it.x }, { it.y }, { it.z }))
    }

    fun addBlockWarehouse(record: BlockWarehouseRecord) {
        blockWarehouses[record.id] = record
        blockWarehousesByLocation[record.locationKey()] = record.id
        StoragePersistenceService.requestSave()
    }

    fun removeBlockWarehouse(record: BlockWarehouseRecord) {
        blockWarehouses.remove(record.id)
        blockWarehousesByLocation.remove(record.locationKey())
        StoragePersistenceService.requestSave()
    }

    fun pruneInvalidBlockWarehouses() {
        val toRemove = blockWarehouses.values.filter { it.location() == null || StorageConfig.definition(it.definitionKey) == null }
        toRemove.forEach(::removeBlockWarehouse)
    }
}

object StoragePersistenceService {

    private var backend: StorageBackend? = null
    private val saveRunning = AtomicBoolean(false)
    private val dirty = AtomicBoolean(false)

    fun reload() {
        backend?.close()
        backend = StorageBackendFactory.create(StorageConfig.database)
        StorageStateService.applySnapshot(backend?.load() ?: StorageSnapshot())
    }

    fun backendDescription(): String {
        return backend?.description ?: "uninitialized"
    }

    fun requestSave() {
        dirty.set(true)
        if (!saveRunning.compareAndSet(false, true)) {
            return
        }
        submit(async = true) {
            try {
                while (dirty.compareAndSet(true, false)) {
                    backend?.save(StorageStateService.snapshot())
                }
            } finally {
                saveRunning.set(false)
                if (dirty.get()) {
                    requestSave()
                }
            }
        }
    }

    fun shutdown() {
        if (dirty.get()) {
            backend?.save(StorageStateService.snapshot())
        }
        backend?.close()
        backend = null
    }
}

object MailboxService {

    fun reload() = Unit

    fun sendText(sender: Player, target: Player, text: String): Boolean {
        if (!SlotUnlockService.canReceivePlayerMail(target.uniqueId, target.name)) {
            return false
        }
        StorageStateService.addMailboxMessage(
            MailboxMessage(
                id = UUID.randomUUID().toString(),
                ownerId = target.uniqueId,
                ownerName = target.name,
                senderId = sender.uniqueId,
                senderName = sender.name,
                sourceModule = "player-mail",
                sourceId = sender.uniqueId.toString(),
                text = text,
                attachedItem = null,
                money = 0.0,
                currencyKey = "vault"
            )
        )
        return true
    }

    fun sendItem(sender: Player, target: Player, text: String) : Boolean {
        if (!SlotUnlockService.canReceivePlayerMail(target.uniqueId, target.name)) {
            return false
        }
        val item = sender.inventory.itemInMainHand ?: return false
        if (item.type == Material.AIR || item.amount <= 0) {
            return false
        }
        val clone = item.clone()
        sender.inventory.setItemInMainHand(ItemStack(Material.AIR))
        StorageStateService.addMailboxMessage(
            MailboxMessage(
                id = UUID.randomUUID().toString(),
                ownerId = target.uniqueId,
                ownerName = target.name,
                senderId = sender.uniqueId,
                senderName = sender.name,
                sourceModule = "player-item-mail",
                sourceId = sender.uniqueId.toString(),
                text = text,
                attachedItem = clone,
                money = 0.0,
                currencyKey = "vault"
            )
        )
        return true
    }

    fun sendMoney(sender: Player, target: Player, amount: Double, text: String): Boolean {
        if (!SlotUnlockService.canReceivePlayerMail(target.uniqueId, target.name)) {
            return false
        }
        if (!MatrixEconomy.isAvailable("vault")) {
            return false
        }
        val charge = MatrixEconomy.charge(sender, listOf(MatrixCurrencyPrice("vault", amount)), mapOf("target" to target.name))
        if (!charge.success) {
            return false
        }
        StorageStateService.addMailboxMessage(
            MailboxMessage(
                id = UUID.randomUUID().toString(),
                ownerId = target.uniqueId,
                ownerName = target.name,
                senderId = sender.uniqueId,
                senderName = sender.name,
                sourceModule = "player-money-mail",
                sourceId = sender.uniqueId.toString(),
                text = text,
                attachedItem = null,
                money = amount,
                currencyKey = "vault"
            )
        )
        return true
    }

    fun createSystemMoneyMessage(ownerId: UUID, ownerName: String, sourceModule: String, sourceId: String, amount: Double, currencyKey: String, text: String) {
        if (amount <= 0.0) {
            return
        }
        StorageStateService.addMailboxMessage(
            MailboxMessage(
                id = UUID.randomUUID().toString(),
                ownerId = ownerId,
                ownerName = ownerName,
                senderId = null,
                senderName = "System",
                sourceModule = sourceModule,
                sourceId = sourceId,
                text = text,
                attachedItem = null,
                money = amount,
                currencyKey = currencyKey
            )
        )
    }

    fun createSystemItemMessage(ownerId: UUID, ownerName: String, sourceModule: String, sourceId: String, item: ItemStack, text: String) {
        if (item.type == Material.AIR || item.amount <= 0) {
            return
        }
        if (!SlotUnlockService.canReceivePlayerMail(ownerId, ownerName)) {
            WarehouseService.pushPendingItems(ownerId, ownerName, item.clone())
            return
        }
        StorageStateService.addMailboxMessage(
            MailboxMessage(
                id = UUID.randomUUID().toString(),
                ownerId = ownerId,
                ownerName = ownerName,
                senderId = null,
                senderName = "System",
                sourceModule = sourceModule,
                sourceId = sourceId,
                text = text,
                attachedItem = item.clone(),
                money = 0.0,
                currencyKey = "vault"
            )
        )
    }

    fun claim(player: Player, messageId: String): Boolean {
        val message = StorageStateService.mailboxMessage(messageId) ?: return false
        if (message.ownerId != player.uniqueId || message.claimed) {
            return false
        }
        if (message.money > 0.0) {
            if (!MatrixEconomy.deposit(player, message.currencyKey, message.money, mapOf("source" to message.sourceModule))) {
                return false
            }
            message.money = 0.0
        }
        message.attachedItem?.let { item ->
            WarehouseService.pushPendingItems(player.uniqueId, player.name, item.clone())
            message.attachedItem = null
        }
        message.claimed = true
        StoragePersistenceService.requestSave()
        return true
    }

    fun archive(player: Player, messageId: String): Boolean {
        val message = StorageStateService.mailboxMessage(messageId) ?: return false
        if (message.ownerId != player.uniqueId) {
            return false
        }
        message.archived = true
        StoragePersistenceService.requestSave()
        return true
    }
}

object WarehouseService {

    fun reload() = Unit

    fun profile(ownerId: UUID, ownerName: String): PlayerWarehouseProfile {
        return StorageStateService.profile(ownerId, ownerName)
    }

    fun pendingCount(ownerId: UUID, ownerName: String = ownerId.toString()): Int {
        return profile(ownerId, ownerName).pendingContents.count { it != null && it.type != Material.AIR }
    }

    fun pushPendingItems(ownerId: UUID, ownerName: String, item: ItemStack) {
        val profile = profile(ownerId, ownerName)
        val pending = profile.pendingContents.copyOf()
        val targetSlot = pending.indexOfFirst { it == null || it.type == Material.AIR }
        if (targetSlot == -1) {
            return
        }
        pending[targetSlot] = item
        profile.pendingContents = pending
        StorageStateService.saveProfile(profile)
    }
}

object BlockWarehouseService {

    fun reload() = Unit

    fun create(player: Player, definition: WarehouseDefinition, location: Location): BlockWarehouseRecord? {
        if (definition.mode != PlacementMode.LOCATION) {
            return null
        }
        if (StorageStateService.blockWarehouse(location) != null) {
            return null
        }
        val usesNativeInventory = location.block.state is org.bukkit.inventory.InventoryHolder
        val inventorySize = (location.block.state as? org.bukkit.inventory.InventoryHolder)?.inventory?.size ?: definition.inventorySize
        val record = BlockWarehouseRecord(
            id = UUID.randomUUID().toString(),
            definitionKey = definition.key,
            ownerId = player.uniqueId,
            ownerName = player.name,
            worldName = location.world?.name ?: return null,
            x = location.blockX,
            y = location.blockY,
            z = location.blockZ,
            source = definition.source,
            type = definition.type,
            displayId = definition.id,
            inventorySize = inventorySize,
            displayName = definition.displayName,
            usesNativeInventory = usesNativeInventory,
            inventoryData = arrayOfNulls(inventorySize)
        )
        StorageStateService.addBlockWarehouse(record)
        return record
    }

    fun definitionFor(source: PlacementSource, type: PlacementType, id: String): WarehouseDefinition? {
        return StorageConfig.findDefinition(source, type, id)
    }

    fun block(location: Location): BlockWarehouseRecord? = StorageStateService.blockWarehouse(location)

    fun block(id: String): BlockWarehouseRecord? = StorageStateService.blockWarehouse(id)

    fun ownedBlocks(ownerId: UUID): List<BlockWarehouseRecord> = StorageStateService.ownedBlockWarehouses(ownerId)

    fun canAccess(player: Player, record: BlockWarehouseRecord): Boolean {
        return player.uniqueId == record.ownerId || player.uniqueId in record.trust || player.hasPermission("matrixstorage.admin")
    }

    fun saveVirtualInventory(record: BlockWarehouseRecord, contents: Array<ItemStack?>) {
        if (record.usesNativeInventory) {
            return
        }
        record.inventoryData = contents.copyOf(record.inventorySize)
        StoragePersistenceService.requestSave()
    }

    fun addTrust(record: BlockWarehouseRecord, target: UUID) {
        record.trust.add(target)
        StoragePersistenceService.requestSave()
    }

    fun removeTrust(record: BlockWarehouseRecord, target: UUID) {
        record.trust.remove(target)
        StoragePersistenceService.requestSave()
    }

    fun toggleInsert(record: BlockWarehouseRecord): Boolean {
        record.allowHopperInsert = !record.allowHopperInsert
        StoragePersistenceService.requestSave()
        return record.allowHopperInsert
    }

    fun toggleExtract(record: BlockWarehouseRecord): Boolean {
        record.allowHopperExtract = !record.allowHopperExtract
        StoragePersistenceService.requestSave()
        return record.allowHopperExtract
    }

    fun cycleComparator(record: BlockWarehouseRecord): Boolean {
        record.comparatorEnabled = !record.comparatorEnabled
        StoragePersistenceService.requestSave()
        return record.comparatorEnabled
    }

    fun rename(record: BlockWarehouseRecord, value: String) {
        record.displayName = value
        StoragePersistenceService.requestSave()
    }

    fun remove(record: BlockWarehouseRecord) {
        StorageStateService.removeBlockWarehouse(record)
    }
}
