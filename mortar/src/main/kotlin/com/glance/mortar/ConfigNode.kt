package com.glance.mortar

import org.bukkit.configuration.ConfigurationSection

/**
 * One addressable chunk of config, whatever it actually came from.
 *
 * This exists because Bukkit hands the same YAML back in two different shapes and there is no
 * warning about which you will get. A nested mapping reached through `getConfigurationSection` is a
 * [ConfigurationSection]; the *same* mapping reached as an element of `getMapList` is a bare
 * `Map<*, *>` with no Bukkit behaviour on it at all.
 *
 * Motif hits this inside a single file: motifs are sections, their layers are maps, and
 * `MotifConfig` ends up with two parallel parse functions that differ only in how they poke at the
 * data. Both are reading YAML mappings. Only the accessor changed.
 *
 * So the reader works against this instead, and neither the caller nor [ConfigReader] has to know
 * which shape arrived.
 *
 * Deliberately dumb: it answers what is present and hands back raw values. Every judgement about
 * whether a value is the right *type* belongs in [ConfigReader], because that is where the problem
 * list lives and a type mismatch is something an admin needs told about, not something to swallow.
 */
sealed interface ConfigNode {

    /** Immediate child keys, in file order where the underlying shape preserves it. */
    val keys: Set<String>

    fun has(key: String): Boolean

    /** The value as stored, with no coercion at all. */
    fun raw(key: String): Any?

    /** The child mapping at [key], or null when it is absent or is not a mapping. */
    fun child(key: String): ConfigNode?

    /** The list at [key], or null when it is absent or is not a list. */
    fun list(key: String): List<Any?>?

    companion object {

        fun of(section: ConfigurationSection): ConfigNode = SectionNode(section)

        fun of(map: Map<*, *>): ConfigNode = MapNode(map)

        /**
         * Wrap a value pulled out of a list, when it turns out to be a mapping.
         *
         * Returns null for anything else, which is how the reader tells `- {sound: x}` from a bare
         * `- x` without having to match on types at the call site.
         */
        fun ofAny(value: Any?): ConfigNode? = when (value) {
            is ConfigurationSection -> SectionNode(value)
            is Map<*, *> -> MapNode(value)
            else -> null
        }
    }
}

private class SectionNode(private val section: ConfigurationSection) : ConfigNode {

    override val keys: Set<String> get() = section.getKeys(false)

    override fun has(key: String): Boolean = section.contains(key)

    override fun raw(key: String): Any? = section.get(key)

    override fun child(key: String): ConfigNode? = ConfigNode.ofAny(section.get(key))

    override fun list(key: String): List<Any?>? = section.get(key) as? List<Any?>
}

/**
 * A mapping that arrived without Bukkit's wrapper - typically an element of `getMapList`.
 *
 * Keys are stringified because YAML will happily give you `1:` as an Integer key, and a config
 * reader that answered "no such key" for `"1"` would be technically right and useless.
 */
private class MapNode(private val map: Map<*, *>) : ConfigNode {

    override val keys: Set<String> get() = map.keys.mapTo(LinkedHashSet()) { it.toString() }

    override fun has(key: String): Boolean = keys.contains(key)

    override fun raw(key: String): Any? = map.entries.firstOrNull { it.key.toString() == key }?.value

    override fun child(key: String): ConfigNode? = ConfigNode.ofAny(raw(key))

    override fun list(key: String): List<Any?>? = raw(key) as? List<Any?>
}
