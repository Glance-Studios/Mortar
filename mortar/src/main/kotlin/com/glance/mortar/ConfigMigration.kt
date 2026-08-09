package com.glance.mortar

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Brings an existing config file up to date with the one shipped in the jar.
 *
 * Writes the shipped file verbatim then re-applies the admin's values, so options added since they
 * installed arrive with their comments. The file is re-ordered to match the default and any comments
 * they added themselves are lost, hence the backup.
 */
object ConfigMigration {

    /**
     * @param name the resource, and the file inside the data folder. Defaults to `config.yml`
     * @return the keys that were added, empty when the file was already current or absent
     */
    fun run(plugin: JavaPlugin, name: String = "config.yml"): List<String> {
        val file = File(plugin.dataFolder, name)
        if (!file.isFile) return emptyList()

        val shippedText = plugin.getResource(name)
            ?.use { InputStreamReader(it, StandardCharsets.UTF_8).readText() }
            ?: return emptyList()

        val live = YamlConfiguration.loadConfiguration(file)
        val shipped = YamlConfiguration.loadConfiguration(shippedText.reader())

        // Only leaf keys matter: a missing section is reported through its children anyway, and
        // treating sections as values would try to copy them over each other.
        val shippedLeaves = shipped.getKeys(true).filterNot { shipped.get(it) is ConfigurationSection }
        val missing = shippedLeaves.filterNot { live.contains(it) }
        if (missing.isEmpty()) return emptyList()

        val backup = File(plugin.dataFolder, "$name.bak")
        file.copyTo(backup, overwrite = true)

        // Write the shipped file as-is, then put the admin's values back on top of it.
        file.writeText(shippedText, StandardCharsets.UTF_8)
        val merged = YamlConfiguration.loadConfiguration(file)
        shippedLeaves
            .filter { live.contains(it) }
            .forEach { merged.set(it, live.get(it)) }
        merged.save(file)

        plugin.logger.info(
            "$name updated with ${missing.size} new option(s), previous file kept as $name.bak"
        )
        missing.forEach { plugin.logger.info("  added: $it") }
        return missing
    }
}
