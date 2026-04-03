package com.y54895.matrixstorage.ui

import com.y54895.matrixlib.api.economy.MatrixEconomy
import com.y54895.matrixlib.api.text.MatrixText
import com.y54895.matrixstorage.MatrixStorageMessages
import com.y54895.matrixstorage.model.BlockWarehouseRecord
import com.y54895.matrixstorage.model.UnlockTarget
import com.y54895.matrixstorage.service.BlockWarehouseService
import com.y54895.matrixstorage.service.MailboxService
import com.y54895.matrixstorage.service.SlotUnlockConfig
import com.y54895.matrixstorage.service.SlotUnlockService
import com.y54895.matrixstorage.service.StorageConfig
import com.y54895.matrixstorage.service.StorageStateService
import com.y54895.matrixstorage.service.WarehouseService
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.function.Consumer

class StorageMenuHolder(
    private val ownerId: UUID,
    private val titleText: String
) : InventoryHolder {

    lateinit var backingInventory: Inventory
    val clickHandlers = hashMapOf<Int, Consumer<InventoryClickEvent>>()
    var closeHandler: (() -> Unit)? = null

    override fun getInventory(): Inventory = backingInventory

    fun isOwner(player: Player): Boolean = player.uniqueId == ownerId

    fun title(): String = titleText
}

object StorageMenus {

    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

    fun openOverview(player: Player, ownerId: UUID = player.uniqueId, ownerName: String = player.name, page: Int = 0) {
        val owner = if (ownerId == player.uniqueId) player.name else ownerName
        val holder = createHolder(player, StorageConfig.overviewSize, "&8仓库总览 - $owner")
        val inventory = holder.backingInventory
        val profile = WarehouseService.profile(ownerId, ownerName)
        inventory.setItem(10, icon(Material.CHEST, "&6个人仓库", listOf(
            "&7当前解锁: &f${SlotUnlockService.currentUnlocked(profile, UnlockTarget.WAREHOUSE)} 格",
            "&7点击打开个人仓库"
        )))
        inventory.setItem(12, icon(Material.HOPPER, "&e待收区", listOf("&7点击查看系统投递与溢出物品")))
        inventory.setItem(14, icon(Material.BOOK_AND_QUILL, "&b邮箱", listOf(
            "&7当前解锁: &f${SlotUnlockService.currentUnlocked(profile, UnlockTarget.MAILBOX)} 格",
            "&7点击查看收件箱"
        )))
        inventory.setItem(16, icon(Material.COMPASS, "&a刷新", listOf("&7重新加载当前总览页")))
        if (ownerId == player.uniqueId) {
            inventory.setItem(18, icon(Material.TRIPWIRE_HOOK, "&e仓库扩容", SlotUnlockService.describeNextRule(profile, UnlockTarget.WAREHOUSE)))
            inventory.setItem(20, icon(Material.PAPER, "&e邮箱扩容", SlotUnlockService.describeNextRule(profile, UnlockTarget.MAILBOX)))
            holder.clickHandlers[18] = Consumer { openUnlockMenu(player, UnlockTarget.WAREHOUSE) }
            holder.clickHandlers[20] = Consumer { openUnlockMenu(player, UnlockTarget.MAILBOX) }
        }

        holder.clickHandlers[10] = Consumer {
            openWarehouseInventory(player, ownerId, ownerName, pending = false)
        }
        holder.clickHandlers[12] = Consumer {
            openWarehouseInventory(player, ownerId, ownerName, pending = true)
        }
        holder.clickHandlers[14] = Consumer {
            openMailbox(player, ownerId, ownerName, 0)
        }
        holder.clickHandlers[16] = Consumer {
            openOverview(player, ownerId, ownerName, page)
        }

        val blockSlots = (27 until inventory.size).toList()
        val blocks = BlockWarehouseService.ownedBlocks(ownerId)
        val pageSize = blockSlots.size
        val fromIndex = (page * pageSize).coerceAtMost(blocks.size)
        val toIndex = (fromIndex + pageSize).coerceAtMost(blocks.size)
        blocks.subList(fromIndex, toIndex).forEachIndexed { index, record ->
            val slot = blockSlots[index]
            inventory.setItem(slot, icon(
                material = if (record.usesNativeInventory) Material.CHEST else Material.ENDER_CHEST,
                name = record.displayName,
                lore = listOf(
                    "&7ID: &f${record.id.take(8)}",
                    "&7坐标: &f${record.worldName} ${record.x},${record.y},${record.z}",
                    "&7来源: &f${record.source.name.lowercase()} / ${record.type.name.lowercase()}",
                    "&7左键打开仓库",
                    "&7右键打开设置"
                )
            ))
            holder.clickHandlers[slot] = Consumer { event ->
                if (event.click == ClickType.RIGHT) {
                    openBlockSettings(player, record)
                } else {
                    openManagedBlockWarehouse(player, record)
                }
            }
        }

        if (page > 0) {
            inventory.setItem(45, icon(Material.ARROW, "&e上一页", listOf("&7返回上一页仓库列表")))
            holder.clickHandlers[45] = Consumer { openOverview(player, ownerId, ownerName, page - 1) }
        }
        if (toIndex < blocks.size) {
            inventory.setItem(53, icon(Material.ARROW, "&e下一页", listOf("&7查看下一页仓库列表")))
            holder.clickHandlers[53] = Consumer { openOverview(player, ownerId, ownerName, page + 1) }
        }
        player.openInventory(inventory)
    }

    fun openMailbox(player: Player, ownerId: UUID = player.uniqueId, ownerName: String = player.name, page: Int = 0) {
        val profile = WarehouseService.profile(ownerId, ownerName)
        val unlockedSlots = SlotUnlockService.currentUnlocked(profile, UnlockTarget.MAILBOX).coerceAtLeast(9)
        val inventorySize = (unlockedSlots + 9).coerceAtMost(54)
        val holder = createHolder(player, inventorySize, "&8邮箱 - $ownerName")
        val inventory = holder.backingInventory
        val pageSize = (inventory.size - 9).coerceAtLeast(9)
        val blockSlots = (0 until pageSize).toList()
        val messages = StorageStateService.mailbox(ownerId)
        val fromIndex = (page * pageSize).coerceAtMost(messages.size)
        val toIndex = (fromIndex + pageSize).coerceAtMost(messages.size)
        messages.subList(fromIndex, toIndex).forEachIndexed { index, message ->
            val slot = blockSlots[index]
            val lore = mutableListOf(
                "&7来自: &f${message.senderName}",
                "&7来源: &f${message.sourceModule}",
                "&7时间: &f${timeFormat.format(Date(message.createdAt))}",
                "&7文字: &f${if (message.text.isBlank()) "(空)" else message.text}",
                "&7附件物品: &f${message.attachedItem?.type?.name ?: "无"}",
                "&7金额附件: &f${if (message.money > 0.0) message.money else "无"}"
            )
            if (!message.claimed) {
                lore += "&a左键领取"
            }
            lore += "&e右键归档"
            inventory.setItem(slot, icon(
                material = if (message.claimed) Material.BOOK else Material.PAPER,
                name = "&b${message.sourceModule} &7#${message.id.take(6)}",
                lore = lore
            ))
            holder.clickHandlers[slot] = Consumer { event ->
                if (event.click == ClickType.RIGHT) {
                    if (MailboxService.archive(player, message.id)) {
                        MatrixStorageMessages.send(player, "mailbox.archived")
                    }
                } else if (MailboxService.claim(player, message.id)) {
                    MatrixStorageMessages.send(player, "mailbox.claimed")
                }
                openMailbox(player, ownerId, ownerName, page)
            }
        }

        val backSlot = inventory.size - 5
        inventory.setItem(backSlot, icon(Material.BARRIER, "&c返回总览", listOf("&7回到仓库总览")))
        holder.clickHandlers[backSlot] = Consumer { openOverview(player, ownerId, ownerName) }
        if (ownerId == player.uniqueId) {
            val unlockSlot = inventory.size - 7
            inventory.setItem(unlockSlot, icon(Material.PAPER, "&e邮箱扩容", SlotUnlockService.describeNextRule(profile, UnlockTarget.MAILBOX)))
            holder.clickHandlers[unlockSlot] = Consumer { openUnlockMenu(player, UnlockTarget.MAILBOX) }
        }

        if (page > 0) {
            val prevSlot = inventory.size - 9
            inventory.setItem(prevSlot, icon(Material.ARROW, "&e上一页", listOf("&7查看上一页邮件")))
            holder.clickHandlers[prevSlot] = Consumer { openMailbox(player, ownerId, ownerName, page - 1) }
        }
        if (toIndex < messages.size) {
            val nextSlot = inventory.size - 1
            inventory.setItem(nextSlot, icon(Material.ARROW, "&e下一页", listOf("&7查看下一页邮件")))
            holder.clickHandlers[nextSlot] = Consumer { openMailbox(player, ownerId, ownerName, page + 1) }
        }

        player.openInventory(inventory)
    }

    fun openWarehouseInventory(player: Player, ownerId: UUID, ownerName: String, pending: Boolean) {
        val profile = WarehouseService.profile(ownerId, ownerName)
        val size = if (pending) profile.pendingContents.size else SlotUnlockService.currentUnlocked(profile, UnlockTarget.WAREHOUSE)
        val title = if (pending) "&8待收区 - $ownerName" else "&8个人仓库 - $ownerName"
        val holder = createHolder(player, size, title)
        val inventory = holder.backingInventory
        inventory.contents = if (pending) profile.pendingContents.copyOf(size) else profile.warehouseContents.copyOf(size)
        holder.closeHandler = {
            if (pending) {
                profile.pendingContents = inventory.contents.copyOf(profile.pendingContents.size)
            } else {
                val updated = profile.warehouseContents.copyOf()
                repeat(size.coerceAtMost(updated.size)) { index ->
                    updated[index] = inventory.contents[index]
                }
                profile.warehouseContents = updated
            }
            StorageStateService.saveProfile(profile)
        }
        player.openInventory(inventory)
    }

    fun openManagedBlockWarehouse(player: Player, record: BlockWarehouseRecord) {
        if (!BlockWarehouseService.canAccess(player, record)) {
            MatrixStorageMessages.send(player, "warehouse.not-owner")
            return
        }
        val native = record.resolveNativeHolder()
        if (record.usesNativeInventory && native != null) {
            player.openInventory(native.inventory)
            return
        }
        val holder = createHolder(player, record.inventorySize, "&8${record.displayName}")
        val inventory = holder.backingInventory
        inventory.contents = record.inventoryData.copyOf(record.inventorySize)
        holder.closeHandler = {
            BlockWarehouseService.saveVirtualInventory(record, inventory.contents.copyOf(record.inventorySize))
        }
        player.openInventory(inventory)
    }

    fun openBlockSettings(player: Player, record: BlockWarehouseRecord) {
        if (!BlockWarehouseService.canAccess(player, record)) {
            MatrixStorageMessages.send(player, "warehouse.not-owner")
            return
        }
        val holder = createHolder(player, 27, "&8仓库设置")
        val inventory = holder.backingInventory
        inventory.setItem(10, icon(Material.NAME_TAG, "&b${record.displayName}", listOf(
            "&7世界: &f${record.worldName}",
            "&7坐标: &f${record.x},${record.y},${record.z}",
            "&7仓库 ID: &f${record.id}"
        )))
        inventory.setItem(12, icon(Material.HOPPER, "&e漏斗插入", listOf("&7当前: &f${toggleText(record.allowHopperInsert)}", "&7点击切换")))
        inventory.setItem(14, icon(Material.HOPPER, "&e漏斗抽取", listOf("&7当前: &f${toggleText(record.allowHopperExtract)}", "&7点击切换")))
        inventory.setItem(16, icon(Material.REDSTONE_COMPARATOR_ON, "&e比较器输出", listOf("&7当前: &f${toggleText(record.comparatorEnabled)}", "&7点击切换")))
        inventory.setItem(22, icon(Material.PAPER, "&a信任列表", buildTrustLore(record)))
        inventory.setItem(26, icon(Material.CHEST, "&6打开仓库", listOf("&7立即打开这个仓库")))

        holder.clickHandlers[12] = Consumer {
            BlockWarehouseService.toggleInsert(record)
            openBlockSettings(player, record)
        }
        holder.clickHandlers[14] = Consumer {
            BlockWarehouseService.toggleExtract(record)
            openBlockSettings(player, record)
        }
        holder.clickHandlers[16] = Consumer {
            BlockWarehouseService.cycleComparator(record)
            openBlockSettings(player, record)
        }
        holder.clickHandlers[26] = Consumer {
            openManagedBlockWarehouse(player, record)
        }
        player.openInventory(inventory)
    }

    fun openUnlockMenu(player: Player, target: UnlockTarget) {
        val profile = WarehouseService.profile(player.uniqueId, player.name)
        val currentSlots = SlotUnlockService.currentUnlocked(profile, target)
        val nextRule = SlotUnlockConfig.nextRule(target, currentSlots)
        val title = if (target == UnlockTarget.WAREHOUSE) "&8仓库扩容" else "&8邮箱扩容"
        val holder = createHolder(player, 27, title)
        val inventory = holder.backingInventory
        inventory.setItem(11, icon(Material.CHEST, "&b当前容量", listOf("&7已解锁: &f$currentSlots 格")))
        if (nextRule == null) {
            inventory.setItem(15, icon(Material.EMERALD_BLOCK, "&a已达最大容量", listOf("&7当前没有可继续解锁的档位")))
        } else {
            inventory.setItem(15, icon(Material.TRIPWIRE_HOOK, "&e下一档 ${nextRule.slots} 格", buildList {
                addAll(SlotUnlockService.describeNextRule(profile, target))
                add("&a点击立即解锁")
            }))
            holder.clickHandlers[15] = Consumer {
                val attempt = SlotUnlockService.tryUnlock(player, target)
                when (attempt.reason) {
                    "success" -> MatrixStorageMessages.send(player, "unlock.success", mapOf("slots" to attempt.unlockedSlots.toString(), "target" to targetLabel(target)))
                    "conditions" -> MatrixStorageMessages.send(player, "unlock.conditions-failed")
                    "price" -> MatrixStorageMessages.send(player, "unlock.price-failed")
                    "maxed" -> MatrixStorageMessages.send(player, "unlock.maxed")
                }
                openUnlockMenu(player, target)
            }
        }
        inventory.setItem(22, icon(Material.BARRIER, "&c返回总览", listOf("&7回到仓库总览")))
        holder.clickHandlers[22] = Consumer { openOverview(player) }
        player.openInventory(inventory)
    }

    private fun buildTrustLore(record: BlockWarehouseRecord): List<String> {
        val players = record.trust.mapNotNull(Bukkit::getOfflinePlayer).map(OfflinePlayer::getName)
        return buildList {
            add("&7使用命令管理信任列表:")
            add("&f/warehouse trust ${record.id} <player>")
            add("&f/warehouse untrust ${record.id} <player>")
            if (players.isEmpty()) {
                add("&7当前没有受信任玩家")
            } else {
                add("&7当前信任:")
                players.forEach { add("&f- $it") }
            }
        }
    }

    private fun toggleText(value: Boolean): String {
        return if (value) "&a开启" else "&c关闭"
    }

    private fun targetLabel(target: UnlockTarget): String {
        return if (target == UnlockTarget.WAREHOUSE) "仓库" else "邮箱"
    }

    private fun createHolder(player: Player, size: Int, title: String): StorageMenuHolder {
        val holder = StorageMenuHolder(player.uniqueId, MatrixText.color(title))
        holder.backingInventory = Bukkit.createInventory(holder, size, MatrixText.color(title))
        return holder
    }

    private fun icon(material: Material, name: String, lore: List<String>): ItemStack {
        val stack = ItemStack(material, 1)
        val meta = stack.itemMeta
        if (meta != null) {
            meta.setDisplayName(MatrixText.color(name))
            meta.lore = MatrixText.apply(lore)
            meta.addItemFlags(*ItemFlag.values())
            stack.itemMeta = meta
        }
        return stack
    }
}

object StorageMenuEvents {

    fun onClick(event: InventoryClickEvent) {
        val holder = event.inventory.holder as? StorageMenuHolder ?: return
        val player = event.whoClicked as? Player ?: return
        if (!holder.isOwner(player)) {
            event.isCancelled = true
            return
        }
        if (event.clickedInventory == null || event.clickedInventory != event.view.topInventory) {
            return
        }
        event.isCancelled = true
        holder.clickHandlers[event.rawSlot]?.accept(event)
    }

    fun onClose(event: InventoryCloseEvent) {
        val holder = event.inventory.holder as? StorageMenuHolder ?: return
        holder.closeHandler?.invoke()
    }
}
