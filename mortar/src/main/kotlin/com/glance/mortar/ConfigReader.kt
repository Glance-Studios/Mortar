package com.glance.mortar

import org.bukkit.configuration.ConfigurationSection
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Reads one mapping, collecting problems instead of throwing them.
 *
 * The shape this exists to support is the one Motif, Parcel and Cairn each arrived at separately:
 * **lenient per entry, strict within one.** A file of thirteen motifs with one bad entry should load
 * twelve motifs and one clear sentence about the thirteenth - not zero motifs and a stack trace, and
 * not thirteen motifs one of which silently does nothing.
 *
 * That gives two severities, and choosing between them is the only real decision at a call site:
 *
 * - [warn] - something is off, but there is a defensible value to carry on with. Recorded, parsing
 *   continues, the entry still loads.
 * - [fail] - this entry cannot be built. Recorded, parsing of *this entry* stops, siblings are
 *   unaffected.
 *
 * ### Unknown keys come for free
 *
 * Every accessor records the key it looked at, so by the end of a block the reader knows exactly
 * which keys were meaningful. Anything left over is a typo, and it can say so with a suggestion.
 *
 * This is the part worth having a library for. Motif and Cairn both maintain a hand-written set of
 * valid keys next to the parse code, and nothing keeps the two in step - add a field, forget the
 * set, and the typo check quietly stops covering it. Here the set *is* the parse code.
 *
 * ⚠️ The one caveat: a key read conditionally (only when some other key is set) looks unknown on the
 * runs where it is not read. Declare those with [accept].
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

    /**
     * Declare keys as recognised without reading them.
     *
     * For keys read conditionally, and for keys deliberately tolerated - a removed option you want
     * to ignore quietly rather than flag on every load.
     */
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
     * A span of time, written the way an admin would write it: `30s`, `3m`, `1h30m`, `500ms`.
     *
     * A bare number is seconds. Spelling the unit out is not required, but a config that says `3`
     * where it means three minutes is a bug report waiting to happen, so the unit is worth
     * encouraging in the shipped defaults.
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
     * Match a name case-insensitively.
     *
     * With a fallback, an unrecognised value is a [warn] and the fallback is used - the entry still
     * works, and the admin is told their word was not understood rather than left wondering why the
     * setting has no effect. Without one, it is a [fail].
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
            if (node.has(key)) fail("'$key' should be a list")
            return emptyList()
        }
        return raw.mapNotNull { it?.toString() }
    }

    /**
     * Whether [key] holds a nested mapping rather than a scalar.
     *
     * For fields that legitimately accept either shape - `item: "nexo:coin"` as shorthand for the
     * fuller `item: { material: ..., item_model: ... }`. Without this the call site has to try one
     * and recover, and [child] and [string] both *fail* on the wrong shape by design, because
     * everywhere else the wrong shape is an error worth reporting rather than a branch.
     */
    fun isSection(key: String): Boolean {
        asked += key
        return node.child(key) != null
    }

    /**
     * Read a nested mapping of named entries, each with its own scope.
     *
     * The same shape as [readEach] but one level in, for a kind's `variants:` or anything else where
     * the key is the id:
     *
     * ```yaml
     * variants:
     *   orange:    { item: "nexo:orange", weight: 10 }
     *   pineapple: { item: "nexo:pineapple", weight: 1 }
     * ```
     *
     * Entries are independent: one that [fail]s is dropped with its reason recorded and the rest
     * still load. A single bad variant should cost you that variant, not the whole kind.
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
     * A nested mapping, read with its own scope.
     *
     * The child gets its own [where] prefix and its own unknown-key check, so a typo inside
     * `display:` is reported against `display` rather than against the whole entry.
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
     * A list of mappings, each read with its own scope.
     *
     * Indices are zero-based to match how the plugins already address list entries in their edit
     * commands - `/ambience layer remove 0` names the same thing this message does.
     *
     * An element that is not a mapping is skipped with a warning; an element that [fail]s takes the
     * whole entry down, which is the "strict within one" half of the contract.
     */
    fun <T> objects(key: String, noun: String, element: ConfigReader.(index: Int) -> T): List<T> {
        asked += key
        val raw = node.list(key) ?: run {
            if (node.has(key)) fail("'$key' should be a list")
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
     * candidate.
     *
     * A misspelled key is the worst kind of config error precisely because nothing goes wrong: the
     * file reads as though it configures something and the plugin quietly uses the default.
     *
     * Only ever called on a block that ran to completion. On a [fail] the block stopped early, so
     * the keys it had not reached yet would all look unknown - a wall of nonsense on top of the real
     * error.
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
