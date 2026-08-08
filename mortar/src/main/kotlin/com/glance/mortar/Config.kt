package com.glance.mortar

import org.bukkit.configuration.ConfigurationSection

/**
 * Whatever loaded, and everything worth telling the operator about.
 *
 * Both halves always come back. A load that produced problems still produced a value, and a load
 * that produced nothing still owes an explanation - so there is no success/failure branch here,
 * only a value and a list that is usually empty.
 *
 * The list is human-readable lines, already ordered for logging. Deliberately not a structured type:
 * these are written to be read by whoever is fixing the file, and every consumer of them - the log,
 * `/x problems`, the join notice - wants the sentence, not its parts.
 */
data class Loaded<T>(val value: T, val problems: List<String>) {

    fun <R> map(transform: (T) -> R): Loaded<R> = Loaded(transform(value), problems)
}

/**
 * Read one mapping into a [T].
 *
 * @param where message prefix, e.g. `motif 'meadow'`
 * @return the value, or null when the block called [ConfigReader.fail] - the reason is already in
 *   [problems]
 */
fun <T : Any> ConfigurationSection.read(
    where: String,
    problems: MutableList<String>,
    block: ConfigReader.() -> T,
): T? = ConfigNode.of(this).read(where, problems, block)

/** As [read], for a mapping that arrived as a bare map - typically an element of `getMapList`. */
fun <T : Any> Map<*, *>.read(
    where: String,
    problems: MutableList<String>,
    block: ConfigReader.() -> T,
): T? = ConfigNode.of(this).read(where, problems, block)

private fun <T : Any> ConfigNode.read(
    where: String,
    problems: MutableList<String>,
    block: ConfigReader.() -> T,
): T? = try {
    ConfigReader(this, where, problems).scoped(block)
} catch (_: ConfigReader.Abort) {
    null
}

/**
 * Read every child of this section as one entry, keyed by its own name.
 *
 * This is the shape every one of these plugins has: a file of named things, where the name is the
 * id and the value is the definition.
 *
 * ```yaml
 * motifs:
 *   meadow: { ... }
 *   cave:   { ... }
 * ```
 *
 * Entries are independent. One that fails is dropped with its reason recorded and the rest load
 * normally - the "lenient per entry" half of the contract, in the one place that can enforce it
 * rather than at every call site that remembers to.
 *
 * @param noun singular, for messages - `motif` gives `motif 'meadow': ...`
 */
fun <T : Any> ConfigurationSection.readEach(
    noun: String,
    problems: MutableList<String>,
    block: ConfigReader.(id: String) -> T,
): List<T> = getKeys(false).mapNotNull { id ->
    val child = getConfigurationSection(id)
    if (child == null) {
        problems += "$noun '$id': not a section, skipped"
        return@mapNotNull null
    }
    child.read("$noun '$id'", problems) { block(id) }
}
