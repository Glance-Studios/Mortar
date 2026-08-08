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
 * `saveDefaultConfig()` writes the file once and never touches it again, so every option added
 * after a server first installed the plugin is invisible to it - the plugin runs on code defaults
 * while the admin reads a file that does not mention them. That is silent, and it already caught us
 * once on our own test server.
 *
 * The obvious fix, `copyDefaults(true)` plus `saveConfig()`, would merge the missing keys but flatten
 * the file - and these configs' comments *are* their documentation, so a new block arriving with no
 * explanation is barely better than it not arriving at all.
 *
 * So instead: keep the shipped file verbatim, comments and ordering intact, and re-apply whatever
 * values the admin had set. New options arrive fully documented.
 *
 * ⚠️ The trade: the file is re-ordered to match the default, and any comments the admin added
 * themselves are lost. Hence the backup, every time.
 *
 * Lifted from Parcel, which is the only one of these plugins that had it. Motif and Cairn shipped
 * without it and still carry the bug - which is most of the argument for this library existing.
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
