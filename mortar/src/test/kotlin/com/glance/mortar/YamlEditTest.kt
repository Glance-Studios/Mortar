package com.glance.mortar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * The failure mode of getting this wrong is a corrupted config file, so it is tested rather than
 * trusted. Every case here is one an in-game edit command will actually hit.
 */
class YamlEditTest {

    private fun lines(text: String) = text.trimIndent().lines()

    @Test
    fun `rewrites an existing value and leaves everything else alone`() {
        val before = lines(
            """
            # Mint config
            kinds:
              coin:
                collect: WALK
                respawn:
                  min: 3m
                  max: 10m
            """
        )
        val after = YamlEdit.set(before, listOf("kinds", "coin", "respawn", "min"), "30s")!!

        assertEquals("      min: 30s", after[5])
        // Nothing else moved, including the comment.
        assertEquals(before.size, after.size)
        assertEquals("# Mint config", after[0])
        assertEquals("      max: 10m", after[6])
    }

    @Test
    fun `keeps a trailing comment on the line it edits`() {
        val before = lines(
            """
            kinds:
              coin:
                scale: 0.5      # tuned by eye
            """
        )
        val after = YamlEdit.set(before, listOf("kinds", "coin", "scale"), "0.75")!!

        // Five spaces, not four: that is what keeps the # in the column the author put it in.
        assertEquals("    scale: 0.75     # tuned by eye", after[2])
    }

    @Test
    fun `adds a key that is not there yet, at the right indent`() {
        val before = lines(
            """
            kinds:
              coin:
                collect: WALK
            """
        )
        val after = YamlEdit.set(before, listOf("kinds", "coin", "give"), "rendered")!!

        assertEquals(listOf("kinds:", "  coin:", "    collect: WALK", "    give: rendered"), after)
    }

    @Test
    fun `creates missing intermediate blocks`() {
        val before = lines(
            """
            kinds:
              coin:
                collect: WALK
            """
        )
        val after = YamlEdit.set(before, listOf("kinds", "coin", "sound", "sound"), "minecraft:click")!!

        assertEquals(
            listOf("kinds:", "  coin:", "    collect: WALK", "    sound:", "      sound: minecraft:click"),
            after,
        )
    }

    @Test
    fun `follows the file's own indent width rather than assuming two`() {
        val before = lines(
            """
            kinds:
                coin:
                    collect: WALK
            """
        )
        val after = YamlEdit.set(before, listOf("kinds", "coin", "collect"), "CLICK")!!

        assertEquals("        collect: CLICK", after[2])
    }

    @Test
    fun `does not confuse a nested key with a sibling of the same name`() {
        val before = lines(
            """
            kinds:
              coin:
                sound:
                  sound: a
                collect: WALK
              gem:
                collect: CLICK
            """
        )
        val after = YamlEdit.set(before, listOf("kinds", "gem", "collect"), "WALK")!!

        // The gem's line changed, the coin's did not.
        assertEquals("    collect: WALK", after[4])
        assertEquals("    collect: WALK", after[6])
    }

    @Test
    fun `adding to one kind does not leak into the next`() {
        val before = lines(
            """
            kinds:
              coin:
                collect: WALK

              gem:
                collect: CLICK
            """
        )
        val after = YamlEdit.set(before, listOf("kinds", "coin", "give"), "rendered")!!

        // Joins coin's block, above the blank line that separates gem.
        assertEquals("    give: rendered", after[3])
        assertEquals("", after[4])
        assertEquals("  gem:", after[5])
    }

    @Test
    fun `refuses a path that does not exist rather than guessing`() {
        val before = lines(
            """
            kinds:
              coin:
                collect: WALK
            """
        )
        assertNull(YamlEdit.remove(before, listOf("kinds", "nope", "collect")))
    }

    @Test
    fun `removes a key and everything under it`() {
        val before = lines(
            """
            kinds:
              coin:
                sound:
                  sound: a
                  pitch: 1.2
                collect: WALK
            """
        )
        val after = YamlEdit.remove(before, listOf("kinds", "coin", "sound"))!!

        assertEquals(listOf("kinds:", "  coin:", "    collect: WALK"), after)
    }

    @Test
    fun `removing a key takes the comment written above it`() {
        val before = lines(
            """
            kinds:
              coin:
                # what it sounds like
                sound:
                  sound: a
                collect: WALK
            """
        )
        val after = YamlEdit.remove(before, listOf("kinds", "coin", "sound"))!!

        assertEquals(listOf("kinds:", "  coin:", "    collect: WALK"), after)
    }
}
