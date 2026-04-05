package com.y54895.matrixstorage.bridge

import com.y54895.matrixstorage.service.MailboxService
import com.y54895.matrixstorage.service.WarehouseService
import com.y54895.matrixstorage.ui.StorageMenus
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.server.PluginEnableEvent
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.ServicePriority
import taboolib.common.platform.Awake
import taboolib.common.platform.event.SubscribeEvent
import java.lang.reflect.Proxy
import java.util.UUID

@Awake
object MatrixShopBridge {

    private var registered = false

    fun isReady(): Boolean = registered

    fun reload() {
        registered = false
        registerIfPresent()
    }

    fun statusSummary(): String {
        return if (registered) "MatrixShop ready" else "MatrixShop optional"
    }

    @SubscribeEvent
    fun onPluginEnable(event: PluginEnableEvent) {
        if (event.plugin.name.equals("MatrixShop", true)) {
            registerIfPresent()
        }
    }

    private fun registerIfPresent() {
        if (registered) {
            return
        }
        val plugin = Bukkit.getPluginManager().getPlugin("MatrixShop") ?: return
        val providerInterfaces = listOf(
            "com.y54895.matrixshop.api.warehouse.CommerceWarehouseProvider",
            "com.y54895.matrixshop.core.warehouse.CommerceWarehouseProvider"
        ).mapNotNull { className ->
            runCatching { plugin.javaClass.classLoader.loadClass(className) }.getOrNull()
        }.distinctBy(Class<*>::getName)
        if (providerInterfaces.isEmpty()) {
            return
        }

        val proxy = Proxy.newProxyInstance(
            providerInterfaces.first().classLoader,
            providerInterfaces.toTypedArray()
        ) { _, method, args ->
            when (method.name) {
                "getProviderId" -> "matrixstorage"
                "store" -> {
                    handleStore(args?.getOrNull(0))
                }
                "openWarehouse" -> {
                    val viewer = args?.getOrNull(0) as? Player ?: return@newProxyInstance false
                    val ownerId = args.getOrNull(1) as? UUID ?: viewer.uniqueId
                    val ownerName = Bukkit.getOfflinePlayer(ownerId).name ?: ownerId.toString()
                    StorageMenus.openWarehouseInventory(viewer, ownerId, ownerName, pending = false)
                    true
                }
                "pendingCount" -> {
                    val ownerId = args?.getOrNull(0) as? UUID ?: return@newProxyInstance 0
                    val ownerName = Bukkit.getOfflinePlayer(ownerId).name ?: ownerId.toString()
                    WarehouseService.pendingCount(ownerId, ownerName)
                }
                else -> null
            }
        }

        providerInterfaces.forEach { providerInterface ->
            @Suppress("UNCHECKED_CAST")
            Bukkit.getServicesManager().register(
                providerInterface as Class<Any>,
                proxy,
                com.y54895.matrixstorage.MatrixStoragePlatform.plugin(),
                ServicePriority.Normal
            )
        }
        registered = true
    }

    private fun handleStore(request: Any?): Boolean {
        if (request == null) {
            return false
        }
        val ownerId = getter(request, "getOwnerId") as? UUID ?: return false
        val ownerName = getter(request, "getOwnerName")?.toString() ?: ownerId.toString()
        val sourceModule = getter(request, "getSourceModule")?.toString() ?: "matrixshop"
        val sourceId = getter(request, "getSourceId")?.toString() ?: UUID.randomUUID().toString()
        val reason = getter(request, "getReason")?.toString() ?: "store"
        val item = getter(request, "getItem") as? org.bukkit.inventory.ItemStack
        val money = (getter(request, "getMoney") as? Number)?.toDouble() ?: 0.0
        val currencyKey = getter(request, "getCurrencyKey")?.toString() ?: "vault"
        val metadata = getter(request, "getMetadata") as? Map<*, *>
        val target = metadata?.get("delivery-target")?.toString()?.lowercase()
        if (item != null && item.type != org.bukkit.Material.AIR && item.amount > 0) {
            if (target == "mailbox") {
                MailboxService.createSystemItemMessage(ownerId, ownerName, sourceModule, sourceId, item.clone(), "来自 $sourceModule 的物品投递: $reason")
            } else {
                WarehouseService.pushPendingItems(ownerId, ownerName, item.clone())
            }
        }
        if (money > 0.0) {
            MailboxService.createSystemMoneyMessage(ownerId, ownerName, sourceModule, sourceId, money, currencyKey, "来自 $sourceModule 的仓库投递: $reason")
        }
        return true
    }

    private fun getter(target: Any, name: String): Any? {
        return runCatching {
            target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }?.invoke(target)
        }.getOrNull()
    }
}
