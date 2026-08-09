package com.glance.mortar

import org.bukkit.configuration.ConfigurationSection

/**
 * One addressable chunk of config, whatever it came from.
 *
 * Bukkit hands back a nested mapping as a [ConfigurationSection] through `getConfigurationSection`
 * but as a bare `Map` through `getMapList`. This hides the difference so [ConfigReader] has one
 * shape to read. Deliberately dumb: judgements about types belong in the reader, where the problem
 * list is.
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

        /** Wrap a list element when it turns out to be a mapping, else null. */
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
 * A mapping without Bukkit's wrapper, typically an element of `getMapList`. Keys are stringified
 * because YAML will give `1:` as an Integer.
 */
private class MapNode(private val map: Map<*, *>) : ConfigNode {

    override val keys: Set<String> get() = map.keys.mapTo(LinkedHashSet()) { it.toString() }

    override fun has(key: String): Boolean = keys.contains(key)

    override fun raw(key: String): Any? = map.entries.firstOrNull { it.key.toString() == key }?.value

    override fun child(key: String): ConfigNode? = ConfigNode.ofAny(raw(key))

    override fun list(key: String): List<Any?>? = raw(key) as? List<Any?>
}
