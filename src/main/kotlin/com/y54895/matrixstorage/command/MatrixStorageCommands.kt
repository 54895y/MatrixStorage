package com.y54895.matrixstorage.command

import com.y54895.matrixlib.api.economy.MatrixEconomy
import com.y54895.matrixstorage.MatrixStorageMessages
import com.y54895.matrixstorage.MatrixStoragePlatform
import com.y54895.matrixstorage.model.UnlockTarget
import com.y54895.matrixstorage.service.BlockWarehouseService
import com.y54895.matrixstorage.service.MailboxService
import com.y54895.matrixstorage.service.SlotUnlockConfig
import com.y54895.matrixstorage.service.SlotUnlockService
import com.y54895.matrixstorage.service.StorageConfig
import com.y54895.matrixstorage.service.StoragePersistenceService
import com.y54895.matrixstorage.service.StorageStateService
import com.y54895.matrixstorage.ui.StorageMenus
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.command.Command
import org.bukkit.command.CommandMap
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.lang.reflect.Field
import java.util.Locale
import java.util.UUID

object MatrixStorageCommands {

    private var registered = false

    fun register() {
        if (registered) {
            return
        }
        registered = true
        registerCommand("matrixstorage", listOf("mstorage"), "MatrixStorage main command", "/matrixstorage") { sender, _, args ->
            handleMain(sender, args)
        }
        registerCommand("matrixstorageadmin", listOf("msa2"), "MatrixStorage admin command", "/matrixstorageadmin", "matrixstorage.admin") { sender, _, args ->
            handleAdmin(sender, args)
        }
        registerCommand("mailbox", emptyList(), "MatrixStorage mailbox", "/mailbox") { sender, _, args ->
            handleMailbox(sender, args)
        }
        registerCommand("warehouse", emptyList(), "MatrixStorage warehouse", "/warehouse") { sender, _, args ->
            handleWarehouse(sender, args)
        }
    }

    private fun handleMain(sender: CommandSender, args: Array<out String>): Boolean {
        if (args.isNotEmpty() && args[0].equals("reload", true) && sender.hasPermission("matrixstorage.admin")) {
            StorageConfig.reload()
            SlotUnlockConfig.reload()
            StoragePersistenceService.reload()
            MatrixStorageMessages.send(sender, "general.reloaded")
            return true
        }
        val player = sender as? Player ?: run {
            MatrixStorageMessages.send(sender, "general.player-only")
            return true
        }
        StorageMenus.openOverview(player)
        return true
    }

    private fun handleAdmin(sender: CommandSender, args: Array<out String>): Boolean {
        if (!sender.hasPermission("matrixstorage.admin")) {
            MatrixStorageMessages.send(sender, "general.no-permission")
            return true
        }
        if (args.isEmpty()) {
            sendStatus(sender)
            return true
        }
        when (args[0].lowercase(Locale.ROOT)) {
            "reload" -> {
                StorageConfig.reload()
                SlotUnlockConfig.reload()
                StoragePersistenceService.reload()
                MatrixStorageMessages.send(sender, "general.reloaded")
            }
            "status" -> sendStatus(sender)
            "warehouse" -> {
                val targetName = args.getOrNull(2)
                if (args.getOrNull(1)?.equals("open", true) != true || targetName.isNullOrBlank()) {
                    MatrixStorageMessages.sendRaw(sender, "&e用法: /matrixstorageadmin warehouse open <player>")
                    return true
                }
                val target = Bukkit.getPlayerExact(targetName)
                val viewer = sender as? Player ?: return true
                if (target == null) {
                    MatrixStorageMessages.send(sender, "general.unknown-player")
                    return true
                }
                StorageMenus.openWarehouseInventory(viewer, target.uniqueId, target.name, pending = false)
            }
            "mailbox" -> {
                val targetName = args.getOrNull(2)
                if (args.getOrNull(1)?.equals("open", true) != true || targetName.isNullOrBlank()) {
                    MatrixStorageMessages.sendRaw(sender, "&e用法: /matrixstorageadmin mailbox open <player>")
                    return true
                }
                val target = Bukkit.getPlayerExact(targetName)
                val viewer = sender as? Player ?: return true
                if (target == null) {
                    MatrixStorageMessages.send(sender, "general.unknown-player")
                    return true
                }
                StorageMenus.openMailbox(viewer, target.uniqueId, target.name)
            }
            "block" -> {
                if (!args.getOrNull(1).equals("inspect", true)) {
                    MatrixStorageMessages.sendRaw(sender, "&e用法: /matrixstorageadmin block inspect <world> <x> <y> <z>")
                    return true
                }
                val world = Bukkit.getWorld(args.getOrNull(2).orEmpty())
                val x = args.getOrNull(3)?.toIntOrNull()
                val y = args.getOrNull(4)?.toIntOrNull()
                val z = args.getOrNull(5)?.toIntOrNull()
                if (world == null || x == null || y == null || z == null) {
                    MatrixStorageMessages.sendRaw(sender, "&e用法: /matrixstorageadmin block inspect <world> <x> <y> <z>")
                    return true
                }
                inspectBlock(sender, world, x, y, z)
            }
            else -> sendStatus(sender)
        }
        return true
    }

    private fun handleMailbox(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as? Player ?: run {
            MatrixStorageMessages.send(sender, "general.player-only")
            return true
        }
        if (args.isEmpty()) {
            StorageMenus.openMailbox(player)
            return true
        }
        when (args[0].lowercase(Locale.ROOT)) {
            "send" -> {
                val target = Bukkit.getPlayerExact(args.getOrNull(1).orEmpty())
                val text = args.drop(2).joinToString(" ").ifBlank { "无标题邮件" }
                if (target == null) {
                    MatrixStorageMessages.send(player, "general.unknown-player")
                    return true
                }
                if (!MailboxService.sendText(player, target, text)) {
                    MatrixStorageMessages.send(player, "mailbox.full")
                    return true
                }
                MatrixStorageMessages.send(player, "mailbox.sent", mapOf("target" to target.name))
            }
            "senditem" -> {
                val target = Bukkit.getPlayerExact(args.getOrNull(1).orEmpty())
                val text = args.drop(2).joinToString(" ").ifBlank { "附带物品邮件" }
                if (target == null) {
                    MatrixStorageMessages.send(player, "general.unknown-player")
                    return true
                }
                if (!MailboxService.sendItem(player, target, text)) {
                    MatrixStorageMessages.send(player, if (player.inventory.itemInMainHand.type == org.bukkit.Material.AIR) "mailbox.empty-hand" else "mailbox.full")
                    return true
                }
                MatrixStorageMessages.send(player, "mailbox.sent", mapOf("target" to target.name))
            }
            "sendmoney" -> {
                val target = Bukkit.getPlayerExact(args.getOrNull(1).orEmpty())
                val amount = args.getOrNull(2)?.toDoubleOrNull()
                val text = args.drop(3).joinToString(" ").ifBlank { "附带金额邮件" }
                if (target == null) {
                    MatrixStorageMessages.send(player, "general.unknown-player")
                    return true
                }
                if (amount == null) {
                    MatrixStorageMessages.send(player, "general.invalid-number")
                    return true
                }
                if (!SlotUnlockService.canReceivePlayerMail(target.uniqueId, target.name)) {
                    MatrixStorageMessages.send(player, "mailbox.full")
                    return true
                }
                if (!MatrixEconomy.isAvailable("vault")) {
                    MatrixStorageMessages.send(player, "mailbox.vault-missing")
                    return true
                }
                if (!MatrixEconomy.has(player, "vault", amount)) {
                    val shortage = MatrixEconomy.shortage(player, "vault", amount, mapOf("target" to target.name))
                    if (!shortage.denyHandled) {
                        MatrixStorageMessages.send(player, "mailbox.not-enough-money")
                    }
                    return true
                }
                if (!MailboxService.sendMoney(player, target, amount, text)) {
                    MatrixStorageMessages.send(player, "mailbox.vault-missing")
                    return true
                }
                MatrixStorageMessages.send(player, "mailbox.sent", mapOf("target" to target.name))
            }
            "unlock" -> StorageMenus.openUnlockMenu(player, UnlockTarget.MAILBOX)
            else -> StorageMenus.openMailbox(player)
        }
        return true
    }

    private fun handleWarehouse(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as? Player ?: run {
            MatrixStorageMessages.send(sender, "general.player-only")
            return true
        }
        if (args.isEmpty()) {
            StorageMenus.openOverview(player)
            return true
        }
        when (args[0].lowercase(Locale.ROOT)) {
            "personal" -> StorageMenus.openWarehouseInventory(player, player.uniqueId, player.name, pending = false)
            "pending" -> StorageMenus.openWarehouseInventory(player, player.uniqueId, player.name, pending = true)
            "unlock" -> StorageMenus.openUnlockMenu(player, UnlockTarget.WAREHOUSE)
            "open" -> {
                val record = BlockWarehouseService.block(args.getOrNull(1).orEmpty())
                if (record == null) {
                    MatrixStorageMessages.send(player, "warehouse.no-block")
                    return true
                }
                StorageMenus.openManagedBlockWarehouse(player, record)
            }
            "settings" -> {
                val record = BlockWarehouseService.block(args.getOrNull(1).orEmpty())
                if (record == null) {
                    MatrixStorageMessages.send(player, "warehouse.no-block")
                    return true
                }
                StorageMenus.openBlockSettings(player, record)
            }
            "trust" -> {
                val record = BlockWarehouseService.block(args.getOrNull(1).orEmpty())
                val target = Bukkit.getPlayerExact(args.getOrNull(2).orEmpty())
                if (record == null || target == null) {
                    MatrixStorageMessages.sendRaw(player, "&e用法: /warehouse trust <block-id> <player>")
                    return true
                }
                BlockWarehouseService.addTrust(record, target.uniqueId)
                MatrixStorageMessages.send(player, "warehouse.trust-added", mapOf("target" to target.name))
            }
            "untrust" -> {
                val record = BlockWarehouseService.block(args.getOrNull(1).orEmpty())
                val target = Bukkit.getPlayerExact(args.getOrNull(2).orEmpty())
                if (record == null || target == null) {
                    MatrixStorageMessages.sendRaw(player, "&e用法: /warehouse untrust <block-id> <player>")
                    return true
                }
                BlockWarehouseService.removeTrust(record, target.uniqueId)
                MatrixStorageMessages.send(player, "warehouse.trust-removed", mapOf("target" to target.name))
            }
            else -> StorageMenus.openOverview(player)
        }
        return true
    }

    private fun sendStatus(sender: CommandSender) {
        MatrixStorageMessages.sendRaw(sender, "&8[&bMatrixStorage&8] &f状态")
        statusLine(sender, "后端", StoragePersistenceService.backendDescription())
        statusLine(sender, "邮件数", StorageStateService.mailboxCount().toString())
        statusLine(sender, "实体仓库数", StorageStateService.blockWarehouseCount().toString())
        statusLine(sender, "定义数", StorageConfig.allDefinitions().size.toString())
    }

    private fun inspectBlock(sender: CommandSender, world: World, x: Int, y: Int, z: Int) {
        val location = world.getBlockAt(x, y, z).location
        val record = BlockWarehouseService.block(location)
        if (record == null) {
            MatrixStorageMessages.sendRaw(sender, "&c该坐标没有 MatrixStorage 仓库记录。")
            return
        }
        statusLine(sender, "仓库 ID", record.id)
        statusLine(sender, "拥有者", record.ownerName)
        statusLine(sender, "来源", "${record.source.name.lowercase()} / ${record.type.name.lowercase()}")
        statusLine(sender, "定义", record.definitionKey)
        statusLine(sender, "原生库存", record.usesNativeInventory.toString())
    }

    private fun statusLine(sender: CommandSender, label: String, value: String) {
        MatrixStorageMessages.send(sender, "admin.status-line", mapOf("label" to label, "value" to value))
    }

    private fun registerCommand(
        name: String,
        aliases: List<String>,
        description: String,
        usage: String,
        permission: String? = null,
        executor: (CommandSender, String, Array<out String>) -> Boolean
    ) {
        val command = MatrixRoutingCommand(name, description, usage, permission, executor) { _, _, _ -> emptyList() }
        command.aliases = aliases
        BukkitCommandRegistrar.register(command)
    }
}

internal object BukkitCommandRegistrar {

    fun register(command: Command) {
        commandMap()?.register(command.name.lowercase(), command)
        syncCommands()
    }

    private fun commandMap(): CommandMap? {
        return runCatching {
            val server = Bukkit.getServer()
            val field = findCommandMapField(server.javaClass)
            field.isAccessible = true
            field.get(server) as? CommandMap
        }.getOrNull()
    }

    private fun findCommandMapField(type: Class<*>): Field {
        var current: Class<*>? = type
        while (current != null) {
            try {
                return current.getDeclaredField("commandMap")
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        throw NoSuchFieldException("commandMap")
    }

    private fun syncCommands() {
        runCatching {
            val method = Bukkit.getServer().javaClass.methods.firstOrNull {
                it.name == "syncCommands" && it.parameterCount == 0
            } ?: return
            method.invoke(Bukkit.getServer())
        }
    }
}

internal class MatrixRoutingCommand(
    name: String,
    description: String,
    usage: String,
    permissionNode: String? = null,
    private val executeHandler: (CommandSender, String, Array<out String>) -> Boolean,
    private val tabHandler: (CommandSender, String, Array<out String>) -> List<String>
) : Command(name) {

    init {
        this.description = description
        this.usageMessage = usage
        this.permission = permissionNode
    }

    override fun execute(sender: CommandSender, commandLabel: String, args: Array<out String>): Boolean {
        return executeHandler(sender, commandLabel, args)
    }

    override fun tabComplete(sender: CommandSender, alias: String, args: Array<out String>): MutableList<String> {
        return tabHandler(sender, alias, args).toMutableList()
    }
}
