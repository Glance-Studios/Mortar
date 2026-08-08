package com.glance.mortar

/**
 * Sets and removes single values in a YAML file without reformatting it.
 *
 * A round-trip through a config object is the obvious approach and is the wrong one: these files are
 * hand-authored and heavily commented, and loading one then saving it back reformats the file and
 * drops every comment explaining it. An in-game command that tunes one sound should not quietly
 * strip a file bare.
 *
 * So this is a text transform over lines rather than a parse. It locates a key by walking
 * indentation, rewrites just the value, keeps the leading whitespace and any trailing comment, and
 * creates the block when the key is not there yet.
 *
 * Kept pure and tested for a specific reason: the failure mode of getting it wrong is a corrupted
 * config, which is worth a unit test rather than a hope.
 *
 * ⚠️ Deliberately narrow. It edits **scalar values at a known path**. It does not understand lists,
 * anchors, multi-line strings or flow mappings, and it does not try - every uncertainty returns null
 * rather than guessing, because a refusal costs a copy-paste and a bad guess costs the file.
 */
object YamlEdit {

    /**
     * Set `path` to `value`, creating any missing levels.
     *
     * @return the rewritten lines, or null when the path could not be reached confidently
     */
    fun set(lines: List<String>, path: List<String>, value: String): List<String>? {
        if (path.isEmpty()) return null

        var start = 0
        var end = lines.size
        var indent = 0

        for ((depth, segment) in path.withIndex()) {
            val at = findKey(lines, start, end, segment, indent)

            if (at == null) {
                // Nothing at this level, so everything from here down has to be written. Inserted at
                // the end of the parent's block rather than at the top, so an added key reads as an
                // addition instead of displacing whatever the author put first.
                return insert(lines, end, indent, path.drop(depth), value)
            }
            if (depth == path.lastIndex) {
                return lines.toMutableList().apply { this[at] = rewrite(this[at], value) }
            }

            start = at + 1
            end = endOfBlock(lines, at, indent)
            indent = childIndent(lines, start, end, indent)
        }
        return null
    }

    /**
     * Remove `path` and everything nested under it.
     *
     * @return the rewritten lines, or null when the path does not exist
     */
    fun remove(lines: List<String>, path: List<String>): List<String>? {
        if (path.isEmpty()) return null

        var start = 0
        var end = lines.size
        var indent = 0

        for ((depth, segment) in path.withIndex()) {
            val at = findKey(lines, start, end, segment, indent) ?: return null

            if (depth == path.lastIndex) {
                val last = endOfBlock(lines, at, indent)
                // Comments sitting directly above a key describe it, so they go with it. Anything
                // separated by a blank line belongs to the section, not the key.
                var from = at
                while (from > 0 && lines[from - 1].trim().startsWith("#")) from--
                return lines.toMutableList().apply { subList(from, last).clear() }
            }

            start = at + 1
            end = endOfBlock(lines, at, indent)
            indent = childIndent(lines, start, end, indent)
        }
        return null
    }

    /** The line declaring [key] at exactly [indent], between [from] and [to]. */
    private fun findKey(lines: List<String>, from: Int, to: Int, key: String, indent: Int): Int? {
        for (i in from until minOf(to, lines.size)) {
            val line = lines[i]
            if (skippable(line)) continue
            val at = indentOf(line)
            // Shallower means the block ended; deeper means it belongs to a sibling's subtree.
            if (at < indent) return null
            if (at > indent) continue

            val trimmed = line.trimStart()
            if (trimmed.startsWith("$key:") &&
                trimmed.getOrNull(key.length + 1).let { it == null || it == ' ' }
            ) {
                return i
            }
        }
        return null
    }

    /**
     * The indent this block's children sit at.
     *
     * Read off the file rather than assumed, so a file written with four spaces stays written with
     * four. Falls back to two past the parent when the block is empty.
     */
    private fun childIndent(lines: List<String>, from: Int, to: Int, parentIndent: Int): Int {
        for (i in from until minOf(to, lines.size)) {
            if (skippable(lines[i])) continue
            val at = indentOf(lines[i])
            if (at > parentIndent) return at
            break
        }
        return parentIndent + 2
    }

    private fun insert(
        lines: List<String>,
        end: Int,
        indent: Int,
        remaining: List<String>,
        value: String,
    ): List<String> {
        // Back up over trailing blanks so the new key joins the block rather than floating after it.
        var at = end
        while (at > 0 && at <= lines.size && lines[at - 1].isBlank()) at--

        val written = remaining.mapIndexed { depth, key ->
            val pad = " ".repeat(indent + depth * 2)
            if (depth == remaining.lastIndex) "$pad$key: $value" else "$pad$key:"
        }
        return lines.toMutableList().apply { addAll(at, written) }
    }

    /** Replace the value, keeping leading whitespace and any trailing comment where they were. */
    private fun rewrite(line: String, value: String): String {
        val keyEnd = line.indexOf(':') + 1
        val rest = line.substring(keyEnd)
        val comment = rest.indexOf('#')
        if (comment < 0) return line.substring(0, keyEnd) + " " + value

        // Keep the comment's column, so a file aligned by hand stays aligned.
        val gap = rest.substring(0, comment).length - (" $value").length
        return line.substring(0, keyEnd) + " " + value + " ".repeat(maxOf(1, gap)) + rest.substring(comment)
    }

    /** The line after the last one belonging to a block opened at [start] with [indent]. */
    private fun endOfBlock(lines: List<String>, start: Int, indent: Int): Int {
        for (i in start + 1 until lines.size) {
            if (skippable(lines[i])) continue
            if (indentOf(lines[i]) <= indent) return i
        }
        return lines.size
    }

    /** Columns of leading whitespace, or [Int.MAX_VALUE] for a blank so it never ends a block. */
    private fun indentOf(line: String): Int =
        line.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) Int.MAX_VALUE else it }

    private fun skippable(line: String) = line.isBlank() || line.trim().startsWith("#")
}
