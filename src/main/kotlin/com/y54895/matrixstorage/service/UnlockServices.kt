package com.y54895.matrixstorage.service

import com.y54895.matrixlib.api.economy.MatrixChargeResult
import com.y54895.matrixlib.api.economy.MatrixCurrencyPrice
import com.y54895.matrixlib.api.economy.MatrixEconomy
import com.y54895.matrixstorage.MatrixStorageMessages
import com.y54895.matrixstorage.MatrixStoragePlatform
import com.y54895.matrixstorage.model.PlayerWarehouseProfile
import com.y54895.matrixstorage.model.SlotUnlockRule
import com.y54895.matrixstorage.model.UnlockTarget
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import taboolib.module.kether.KetherShell
import taboolib.module.kether.ScriptOptions
import java.util.concurrent.TimeUnit

data class SlotUnlockAttempt(
    val success: Boolean,
    val reason: String,
    val chargeResult: MatrixChargeResult? = null,
    val unlockedSlots: Int = 0
)

object SlotUnlockConfig {

    var warehouseBaseSlots: Int = 27
        private set
    var mailboxBaseSlots: Int = 9
        private set

    private val rules = linkedMapOf<UnlockTarget, MutableList<SlotUnlockRule>>(
        UnlockTarget.WAREHOUSE to mutableListOf(),
        UnlockTarget.MAILBOX to mutableListOf()
    )

    fun reload() {
        rules.values.forEach(MutableList<SlotUnlockRule>::clear)

        val warehouseYaml = YamlConfiguration.loadConfiguration(MatrixStoragePlatform.dataFile("Warehouse/settings.yml"))
        warehouseBaseSlots = warehouseYaml.getInt("unlock.base-slots", 27).coerceIn(9, StorageConfig.warehouseSize)
        loadRules(warehouseYaml, UnlockTarget.WAREHOUSE, StorageConfig.warehouseSize)

        val mailboxYaml = YamlConfiguration.loadConfiguration(MatrixStoragePlatform.dataFile("Mailbox/settings.yml"))
        mailboxBaseSlots = mailboxYaml.getInt("unlock.base-slots", 9).coerceIn(9, StorageConfig.mailboxSize)
        loadRules(mailboxYaml, UnlockTarget.MAILBOX, StorageConfig.mailboxSize)
    }

    fun baseSlots(target: UnlockTarget): Int {
        return when (target) {
            UnlockTarget.WAREHOUSE -> warehouseBaseSlots
            UnlockTarget.MAILBOX -> mailboxBaseSlots
        }
    }

    fun rules(target: UnlockTarget): List<SlotUnlockRule> {
        return rules[target].orEmpty()
    }

    fun nextRule(target: UnlockTarget, currentSlots: Int): SlotUnlockRule? {
        return rules(target).firstOrNull { it.slots > currentSlots }
    }

    private fun loadRules(yaml: YamlConfiguration, target: UnlockTarget, maxSlots: Int) {
        val section = yaml.getConfigurationSection("unlock.rules") ?: return
        section.getKeys(false).forEach { id ->
            val child = section.getConfigurationSection(id) ?: return@forEach
            val slots = child.getInt("Slots", child.getInt("slots", 0)).coerceIn(0, maxSlots)
            if (slots <= 0) {
                return@forEach
            }
            rules.getValue(target) += SlotUnlockRule(
                id = id,
                target = target,
                slots = slots,
                conditions = readStringList(child, "Conditions", "Condition", "conditions", "condition"),
                prices = parsePrices(child)
            )
        }
        rules.getValue(target).sortBy { it.slots }
    }

    private fun parsePrices(section: ConfigurationSection): List<MatrixCurrencyPrice> {
        val stringPrices = section.getStringList("Prices")
            .mapNotNull { raw ->
                val split = raw.split(':', limit = 2)
                val amount = split.getOrNull(1)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
                val key = split.getOrNull(0)?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                MatrixCurrencyPrice(key, amount)
            }
        if (stringPrices.isNotEmpty()) {
            return stringPrices
        }
        return section.getMapList("Prices").mapNotNull { entry ->
            val key = entry["Currency"]?.toString()?.trim()?.ifBlank { null }
                ?: entry["Key"]?.toString()?.trim()?.ifBlank { null }
                ?: return@mapNotNull null
            val amount = entry["Amount"]?.toString()?.toDoubleOrNull() ?: return@mapNotNull null
            MatrixCurrencyPrice(key, amount)
        }
    }

    private fun readStringList(section: ConfigurationSection, vararg keys: String): List<String> {
        keys.forEach { key ->
            val list = section.getStringList(key).mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
            if (list.isNotEmpty()) {
                return list
            }
            val single = section.getString(key)?.trim()?.takeIf(String::isNotBlank)
            if (single != null) {
                return listOf(single)
            }
        }
        return emptyList()
    }
}

object SlotUnlockService {

    fun currentUnlocked(profile: PlayerWarehouseProfile, target: UnlockTarget): Int {
        val base = SlotUnlockConfig.baseSlots(target)
        return when (target) {
            UnlockTarget.WAREHOUSE -> profile.unlockedWarehouseSlots.takeIf { it > 0 } ?: base
            UnlockTarget.MAILBOX -> profile.unlockedMailboxSlots.takeIf { it > 0 } ?: base
        }
    }

    fun currentUnlocked(ownerId: java.util.UUID, ownerName: String, target: UnlockTarget): Int {
        return currentUnlocked(StorageStateService.profile(ownerId, ownerName), target)
    }

    fun nextRule(profile: PlayerWarehouseProfile, target: UnlockTarget): SlotUnlockRule? {
        return SlotUnlockConfig.nextRule(target, currentUnlocked(profile, target))
    }

    fun tryUnlock(player: Player, target: UnlockTarget): SlotUnlockAttempt {
        val profile = StorageStateService.profile(player.uniqueId, player.name)
        val nextRule = nextRule(profile, target) ?: return SlotUnlockAttempt(false, "maxed")
        if (!conditionsPass(player, nextRule)) {
            return SlotUnlockAttempt(false, "conditions")
        }
        val charge = MatrixEconomy.charge(player, nextRule.prices, mapOf("target" to target.name.lowercase(), "slots" to nextRule.slots.toString()))
        if (!charge.success) {
            return SlotUnlockAttempt(false, "price", charge)
        }
        when (target) {
            UnlockTarget.WAREHOUSE -> profile.unlockedWarehouseSlots = nextRule.slots
            UnlockTarget.MAILBOX -> profile.unlockedMailboxSlots = nextRule.slots
        }
        StorageStateService.saveProfile(profile)
        return SlotUnlockAttempt(true, "success", unlockedSlots = nextRule.slots)
    }

    fun canReceivePlayerMail(ownerId: java.util.UUID, ownerName: String): Boolean {
        val allowed = currentUnlocked(ownerId, ownerName, UnlockTarget.MAILBOX)
        return StorageStateService.mailbox(ownerId).size < allowed
    }

    fun describeNextRule(profile: PlayerWarehouseProfile, target: UnlockTarget): List<String> {
        val nextRule = nextRule(profile, target) ?: return listOf("&7已达到最大解锁格数")
        val lines = mutableListOf(
            "&7下一档: &f${nextRule.slots} 格"
        )
        if (nextRule.conditions.isEmpty()) {
            lines += "&7条件: &a无额外限制"
        } else {
            lines += "&7条件: &e${nextRule.conditions.size} 条"
        }
        if (nextRule.prices.isEmpty()) {
            lines += "&7价格: &a免费"
        } else {
            lines += "&7价格:"
            nextRule.prices.forEach { price ->
                lines += "&f- ${MatrixEconomy.displayName(price.currencyKey)}: ${MatrixEconomy.formatAmount(price.currencyKey, price.amount)}"
            }
        }
        return lines
    }

    private fun conditionsPass(player: Player, rule: SlotUnlockRule): Boolean {
        if (rule.conditions.isEmpty()) {
            return true
        }
        return rule.conditions.all { condition ->
            runCatching {
                val options = ScriptOptions.builder()
                    .sender(player)
                    .set("player", player)
                    .set("target", rule.target.name.lowercase())
                    .set("slots", rule.slots)
                    .detailError(true)
                    .build()
                val result = KetherShell.eval(condition, options).get(3, TimeUnit.SECONDS)
                when (result) {
                    is Boolean -> result
                    is Number -> result.toInt() != 0
                    else -> result?.toString()?.equals("true", true) == true
                }
            }.getOrDefault(false)
        }
    }
}

