package com.y54895.matrixstorage

import com.y54895.matrixlib.api.console.MatrixConsoleFact
import com.y54895.matrixlib.api.console.MatrixConsoleVisuals
import com.y54895.matrixlib.api.update.MatrixPluginUpdates
import com.y54895.matrixstorage.bridge.MatrixShopBridge
import com.y54895.matrixstorage.command.MatrixStorageCommands
import com.y54895.matrixstorage.integration.ExternalPlacementSupport
import com.y54895.matrixstorage.metrics.BStatsMetrics
import com.y54895.matrixstorage.service.BlockWarehouseService
import com.y54895.matrixstorage.service.MailboxService
import com.y54895.matrixstorage.service.SlotUnlockConfig
import com.y54895.matrixstorage.service.StorageConfig
import com.y54895.matrixstorage.service.StoragePersistenceService
import com.y54895.matrixstorage.service.StorageStateService
import com.y54895.matrixstorage.service.WarehouseService
import taboolib.common.platform.Plugin
import taboolib.common.platform.function.pluginVersion
import taboolib.common.platform.function.warning

object MatrixStorage : Plugin() {

    override fun onLoad() {
        MatrixConsoleVisuals.renderBoot(
            branding = MatrixStoragePlatform.branding,
            headline = "正在装载仓储运行时与外部桥接",
            details = listOf(
                MatrixConsoleFact("模块", "mailbox / warehouse / block-warehouse"),
                MatrixConsoleFact("前置", "MatrixLib"),
                MatrixConsoleFact("外部桥接", "MatrixShop / CraftEngine / ItemsAdder / Nexo")
            )
        )
    }

    override fun onEnable() {
        try {
            StorageConfig.reload()
            SlotUnlockConfig.reload()
            StoragePersistenceService.reload()
            StorageStateService.pruneInvalidBlockWarehouses()
            BlockWarehouseService.reload()
            MailboxService.reload()
            WarehouseService.reload()
            ExternalPlacementSupport.reload()
            MatrixShopBridge.reload()
            MatrixPluginUpdates.register(
                plugin = MatrixStoragePlatform.plugin(),
                displayName = "MatrixStorage",
                repoOwner = "54895y",
                repoName = "MatrixStorage",
                assetNamePattern = "MatrixStorage-.*-all\\.jar",
                commandHint = "/matrixstorage"
            )
            runCatching { BStatsMetrics.initialize() }
                .onFailure {
                    warning("Failed to initialize bStats metrics: ${it.message ?: it.javaClass.simpleName}")
                }

            MatrixConsoleVisuals.renderReady(
                branding = MatrixStoragePlatform.branding,
                version = pluginVersion,
                details = listOf(
                    MatrixConsoleFact("后端", StoragePersistenceService.backendDescription()),
                    MatrixConsoleFact("邮件", StorageStateService.mailboxCount().toString()),
                    MatrixConsoleFact("实体仓库", StorageStateService.blockWarehouseCount().toString()),
                    MatrixConsoleFact("桥接", MatrixShopBridge.statusSummary())
                )
            )
        } catch (throwable: Throwable) {
            MatrixConsoleVisuals.renderFailure(
                branding = MatrixStoragePlatform.branding,
                reason = throwable.message ?: throwable.javaClass.simpleName
            )
            throw throwable
        }
    }

    override fun onActive() {
        MatrixStorageCommands.register()
    }

    override fun onDisable() {
        StoragePersistenceService.shutdown()
        MatrixConsoleVisuals.renderShutdown(
            branding = MatrixStoragePlatform.branding,
            details = listOf(
                MatrixConsoleFact("已保存数据", StorageStateService.summaryLine())
            )
        )
    }
}
