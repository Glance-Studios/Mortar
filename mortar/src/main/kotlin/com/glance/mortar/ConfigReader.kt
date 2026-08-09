package com.glance.mortar

import org.bukkit.configuration.ConfigurationSection
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Reads one mapping, collecting problems instead of throwing them.
 *
 * Two severities: [warn] records a problem and carries on, [fail] abandons this entry and leaves its
 * siblings alone. Every accessor records the key it read, so anything left over is reported as a typo.
 */
class ConfigReader internal constructor(
    private val node: ConfigNode,
    /** Prefix for every message, e.g. `motif 'meadow'`. Rendered ahead of the colon by [Problems]. */
    val where: String,
    private val problems: MutableList<String>,
) {

    private val asked = LinkedHashSet<String>()

    // -- reporting -------------------------------------------------------------------------------

    /** Record a problem and carry on. The entry still loads. */
    fun warn(message: String) {
        problems += "$where: $message"
    }

    /** Record a problem and abandon this entry. Siblings are unaffected. */
    fun fail(reason: String): Nothing {
        problems += "$where: $reason"
        throw Abort()
    }

    /** Declare keys as recognised without reading them, for ones read conditionally. */
    fun accept(vararg keys: String) {
        asked += keys
    }

    /** Whether a key is present. Counts as recognised, so deprecation checks do not self-report. */
    fun has(key: String): Boolean {
        asked += key
        return node.has(key)
    }

    // -- scalars ---------------------------------------------------------------------------------

    fun stringOrNull(key: String): String? = read(key, "text") {
        if (it is Collection<*> || it is Map<*, *> || it is ConfigurationSection) null else it.toString()
    }

    fun string(key: String): String = stringOrNull(key) ?: fail("missing '$key'")

    fun string(key: String, or: String): String = stringOrNull(key) ?: or

    fun doubleOrNull(key: String): Double? = read(key, "a number") { (it as? Number)?.toDouble() }

    fun double(key: String): Double = doubleOrNull(key) ?: fail("missing '$key'")

    fun double(key: String, or: Double): Double = doubleOrNull(key) ?: or

    fun floatOrNull(key: String): Float? = read(key, "a number") { (it as? Number)?.toFloat() }

    fun float(key: String): Float = floatOrNull(key) ?: fail("missing '$key'")

    fun float(key: String, or: Float): Float = floatOrNull(key) ?: or

    fun intOrNull(key: String): Int? = read(key, "a whole number") { (it as? Number)?.toInt() }

    fun int(key: String): Int = intOrNull(key) ?: fail("missing '$key'")

    fun int(key: String, or: Int): Int = intOrNull(key) ?: or

    fun boolOrNull(key: String): Boolean? = read(key, "true or false") { it as? Boolean }

    fun bool(key: String): Boolean = boolOrNull(key) ?: fail("missing '$key'")

    fun bool(key: String, or: Boolean): Boolean = boolOrNull(key) ?: or

    /**
     * A span of time written as `30s`, `3m` or `1h30m`. A bare number is seconds.
     */
    fun durationOrNull(key: String): Duration? {
        val raw = read(key, "a duration like 30s or 3m") {
            when (it) {
                is Number -> it.toDouble().seconds
                is String -> Duration.parseOrNull(it.trim()) ?: it.trim().toDoubleOrNull()?.seconds
                else -> null
            }
        } ?: return null
        if (raw.isNegative()) fail("'$key' cannot be negative")
        return raw
    }

    fun duration(key: String): Duration = durationOrNull(key) ?: fail("missing '$key'")

    fun duration(key: String, or: Duration): Duration = durationOrNull(key) ?: or

    // -- enums -----------------------------------------------------------------------------------

    /**
     * Match a name case-insensitively. With a fallback an unrecognised value is a [warn] and the
     * fallback is used; without one it is a [fail].
     */
    fun <E : Enum<E>> enumIn(key: String, values: Array<E>, or: E?): E {
        val raw = stringOrNull(key)
            ?: return or ?: fail("missing '$key' (expected one of ${options(values)})")

        values.firstOrNull { it.name.equals(raw, ignoreCase = true) }?.let { return it }

        if (or == null) fail("unknown $key '$raw' (expected one of ${options(values)})")
        warn("unknown $key '$raw', using ${or.name.lowercase()} (expected one of ${options(values)})")
        return or
    }

    // Explicit type arguments on both: with `or` absent or null there is nothing else for the
    // compiler to infer E from, and it resolves `enumValues()` to Array<Nothing>.
    inline fun <reified E : Enum<E>> enum(key: String): E = enumIn<E>(key, enumValues<E>(), null)

    inline fun <reified E : Enum<E>> enum(key: String, or: E): E = enumIn<E>(key, enumValues<E>(), or)

    // -- lists and children ----------------------------------------------------------------------

    /** A list of plain values, read as text. Absent means empty. */
    fun strings(key: String): List<String> {
        asked += key
        val raw = node.list(key) ?: run {
            // A key written with nothing under it is null in YAML, not a broken list. Treating that
            // as an error would make emptying a list by hand a config error.
            if (node.has(key) && node.raw(key) != null) fail("'$key' should be a list")
            return emptyList()
        }
        return raw.mapNotNull { it?.toString() }
    }

    /**
     * Whether [key] holds a nested mapping rather than a scalar, for fields that accept either.
     * [child] and [string] both fail on the wrong shape, which is right everywhere else.
     */
    fun isSection(key: String): Boolean {
        asked += key
        return node.child(key) != null
    }

    /**
     * Read a nested mapping of named entries, each with its own scope. Entries are independent, so
     * one that fails is dropped with its reason recorded and the rest still load.
     */
    fun <T : Any> each(key: String, noun: String, block: ConfigReader.(id: String) -> T): List<T> {
        asked += key
        val container = node.child(key) ?: run {
            if (node.has(key)) fail("'$key' should be a section")
            return emptyList()
        }
        return container.keys.mapNotNull { id ->
            val entry = container.child(id)
            if (entry == null) {
                problems += "$where $noun '$id': not a section, skipped"
                return@mapNotNull null
            }
            try {
                ConfigReader(entry, "$where $noun '$id'", problems).scoped { block(id) }
            } catch (_: Abort) {
                null
            }
        }
    }

    /**
     * A nested mapping, read with its own scope and its own unknown-key check.
     *
     * @return null when the key is absent
     */
    fun <T> child(key: String, block: ConfigReader.() -> T): T? {
        asked += key
        val child = node.child(key) ?: run {
            if (node.has(key)) fail("'$key' should be a section")
            return null
        }
        return ConfigReader(child, "$where $key", problems).scoped(block)
    }

    fun <T> requireChild(key: String, block: ConfigReader.() -> T): T =
        child(key, block) ?: fail("missing '$key'")

    /**
     * A list of mappings, each read with its own scope. Indices are zero-based to match how the
     * plugins address list entries elsewhere. An element that is not a mapping is skipped with a
     * warning; one that fails takes the whole entry down.
     */
    fun <T> objects(key: String, noun: String, element: ConfigReader.(index: Int) -> T): List<T> {
        asked += key
        val raw = node.list(key) ?: run {
            // As above: `commands:` with nothing under it is an empty list, which is exactly what
            // deleting the last entry leaves behind.
            if (node.has(key) && node.raw(key) != null) fail("'$key' should be a list")
            return emptyList()
        }
        return raw.mapIndexedNotNull { index, item ->
            val child = ConfigNode.ofAny(item)
            if (child == null) {
                warn("$noun $index is not a section, skipped")
                return@mapIndexedNotNull null
            }
            ConfigReader(child, "$where $noun $index", problems).scoped { element(index) }
        }
    }

    // -- internals -------------------------------------------------------------------------------

    private fun <T : Any> read(key: String, expected: String, convert: (Any) -> T?): T? {
        asked += key
        val raw = node.raw(key) ?: return null
        return convert(raw) ?: fail("'$key' should be $expected but was ${describe(raw)}")
    }

    internal fun <T> scoped(block: ConfigReader.() -> T): T {
        val result = block()
        reportUnknown()
        return result
    }

    /**
     * Name every key nobody asked for, with the nearest recognised one where there is a plausible
     * candidate. Only called on a block that ran to completion, since a [fail] stops early and the
     * keys it never reached would all look unknown.
     */
    internal fun reportUnknown() {
        for (key in node.keys - asked) {
            val nearest = asked.minByOrNull { distance(key.lowercase(), it.lowercase()) }
                ?.takeIf { distance(key.lowercase(), it.lowercase()) <= NEAR }
            problems += if (nearest != null) {
                "$where: unknown key '$key' - did you mean '$nearest'?"
            } else {
                "$where: unknown key '$key', ignored"
            }
        }
    }

    internal class Abort : RuntimeException(null, null, false, false)

    private companion object {

        /** Close enough that it is a typo rather than a different word. Tuned by Motif in practice. */
        const val NEAR = 3

        fun options(values: Array<out Enum<*>>): String =
            values.joinToString(", ") { it.name.lowercase() }

        fun describe(value: Any): String = when (value) {
            is Collection<*> -> "a list"
            is Map<*, *>, is ConfigurationSection -> "a section"
            is Boolean -> "true/false"
            is Number -> "a number"
            else -> "text"
        }

        /** Levenshtein, only ever run over a handful of short config keys. */
        fun distance(a: String, b: String): Int {
            var previous = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val current = IntArray(b.length + 1)
                current[0] = i
                for (j in 1..b.length) {
                    val substitute = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(previous[j] + 1, current[j - 1] + 1, substitute)
                }
                previous = current
            }
            return previous[b.length]
        }
    }
}
