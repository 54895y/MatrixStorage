package com.y54895.matrixstorage

import com.y54895.matrixlib.api.brand.MatrixBranding
import com.y54895.matrixlib.api.resource.MatrixResourceFiles
import com.y54895.matrixlib.api.text.MatrixText
import com.y54895.matrixlib.api.text.MatrixYamlBundle
import org.bukkit.command.CommandSender
import taboolib.platform.BukkitPlugin
import java.io.File

object MatrixStoragePlatform {

    val branding = MatrixBranding(
        displayName = "MatrixStorage",
        rootCommand = "/matrixstorage",
        adminCommand = "/matrixstorageadmin",
        runtimeName = "MatrixStorage 仓储运行时"
    )

    fun plugin() = BukkitPlugin.getInstance()

    fun dataFile(path: String): File {
        return MatrixResourceFiles.dataFile(plugin(), path)
    }

    fun saveResourceIfAbsent(path: String) {
        MatrixResourceFiles.saveResourceIfAbsent(plugin(), path)
    }
}

object MatrixStorageMessages {

    private lateinit var bundle: MatrixYamlBundle

    fun reload() {
        bundle = MatrixYamlBundle(
            plugin = MatrixStoragePlatform.plugin(),
            branding = MatrixStoragePlatform.branding,
            resourcePath = "messages.yml"
        )
    }

    fun raw(path: String, placeholders: Map<String, String> = emptyMap()): String {
        return bundle.raw(path, placeholders)
    }

    fun send(sender: CommandSender, path: String, placeholders: Map<String, String> = emptyMap()) {
        sender.sendMessage(bundle.message(path, placeholders))
    }

    fun sendRaw(sender: CommandSender, text: String, placeholders: Map<String, String> = emptyMap()) {
        sender.sendMessage(MatrixText.raw(text, placeholders))
    }
}

