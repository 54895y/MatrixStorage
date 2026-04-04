package com.y54895.matrixstorage.metrics

import com.y54895.matrixlib.api.metrics.MatrixBStats
import com.y54895.matrixstorage.MatrixStoragePlatform
import com.y54895.matrixstorage.bridge.MatrixShopBridge
import com.y54895.matrixstorage.service.StorageConfig
import com.y54895.matrixstorage.service.StoragePersistenceService
import com.y54895.matrixstorage.service.StorageStateService
import java.util.Locale

object BStatsMetrics {

    private const val PLUGIN_ID = 30559

    fun initialize() {
        MatrixBStats.initialize(
            MatrixStoragePlatform.plugin(),
            PLUGIN_ID,
            MatrixBStats.simplePie("storage_backend") {
                StoragePersistenceService.backendDescription()
                    .substringBefore('(')
                    .trim()
                    .ifBlank { "unknown" }
                    .lowercase(Locale.ROOT)
            },
            MatrixBStats.simplePie("matrixshop_bridge") {
                if (MatrixShopBridge.isReady()) {
                    "enabled"
                } else {
                    "disabled"
                }
            },
            MatrixBStats.singleLine("warehouse_definition_count") {
                StorageConfig.allDefinitions().size
            },
            MatrixBStats.singleLine("mailbox_count") {
                StorageStateService.mailboxCount()
            },
            MatrixBStats.singleLine("block_warehouse_count") {
                StorageStateService.blockWarehouseCount()
            },
            MatrixBStats.advancedPie("warehouse_definition_sources") {
                StorageConfig.allDefinitions()
                    .groupingBy { it.source.name.lowercase(Locale.ROOT) }
                    .eachCount()
                    .toSortedMap()
            }
        )
    }
}
