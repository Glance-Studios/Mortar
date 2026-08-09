package com.glance.mortar

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * YamlConfiguration is pure Bukkit with no server behind it, so these run without a running Paper.
 * That is the reason the reader takes a [ConfigNode] rather than reaching for anything on `Bukkit`.
 */
class ConfigReaderTest {

    private fun yaml(text: String) = YamlConfiguration.loadConfiguration(text.trimIndent().reader())

    @Test
    fun `reads scalars, defaults and durations`() {
        val problems = mutableListOf<String>()
        val section = yaml(
            """
            respawn: 3m
            weight: 5
            glint: true
            """
        )

        val result = section.read("kind 'coin'", problems) {
            Triple(duration("respawn"), int("weight"), bool("glint", or = false))
        }

        assertEquals(Triple(3.minutes, 5, true), result)
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `a bare number duration is seconds`() {
        val problems = mutableListOf<String>()
        val result = yaml("respawn: 90").read("kind 'coin'", problems) { duration("respawn") }

        assertEquals(90.seconds, result)
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `a missing required key fails the entry and explains why`() {
        val problems = mutableListOf<String>()
        val result = yaml("weight: 5").read("kind 'coin'", problems) { string("item") }

        assertNull(result)
        assertEquals(listOf("kind 'coin': missing 'item'"), problems)
    }

    @Test
    fun `a wrong type names both what was wanted and what was there`() {
        val problems = mutableListOf<String>()
        val result = yaml("weight: [1, 2]").read("kind 'coin'", problems) { int("weight") }

        assertNull(result)
        assertEquals(listOf("kind 'coin': 'weight' should be a whole number but was a list"), problems)
    }

    @Test
    fun `an unknown key is reported with the nearest real one`() {
        val problems = mutableListOf<String>()
        val result = yaml(
            """
            item: coin
            wieght: 5
            """
        ).read("kind 'coin'", problems) { string("item").also { int("weight", or = 1) } }

        assertEquals("coin", result)
        assertEquals(listOf("kind 'coin': unknown key 'wieght' - did you mean 'weight'?"), problems)
    }

    @Test
    fun `an unknown key with no near match is still reported`() {
        val problems = mutableListOf<String>()
        yaml(
            """
            item: coin
            colour: red
            """
        ).read("kind 'coin'", problems) { string("item") }

        assertEquals(listOf("kind 'coin': unknown key 'colour', ignored"), problems)
    }

    @Test
    fun `accept declares a key without reading it`() {
        val problems = mutableListOf<String>()
        yaml(
            """
            item: coin
            legacy: whatever
            """
        ).read("kind 'coin'", problems) {
            accept("legacy")
            string("item")
        }

        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `unknown keys are not reported once an entry has failed`() {
        val problems = mutableListOf<String>()
        yaml(
            """
            weight: 5
            glint: true
            """
        ).read("kind 'coin'", problems) { string("item") }

        // Only the real error. `weight` and `glint` were never reached, and reporting them as
        // unknown would bury it.
        assertEquals(listOf("kind 'coin': missing 'item'"), problems)
    }

    @Test
    fun `an unrecognised enum warns and falls back`() {
        val problems = mutableListOf<String>()
        val result = yaml("collect: WALKK").read("kind 'coin'", problems) {
            enum("collect", or = Collect.CLICK)
        }

        assertEquals(Collect.CLICK, result)
        assertEquals(
            listOf("kind 'coin': unknown collect 'WALKK', using click (expected one of walk, click)"),
            problems,
        )
    }

    @Test
    fun `nested children get their own scope in messages`() {
        val problems = mutableListOf<String>()
        val result = yaml(
            """
            item: coin
            display:
              scale: 0.5
              slace: 2.0
            """
        ).read("kind 'coin'", problems) {
            string("item") to requireChild("display") { double("scale") }
        }

        assertEquals("coin" to 0.5, result)
        assertEquals(
            listOf("kind 'coin' display: unknown key 'slace' - did you mean 'scale'?"),
            problems,
        )
    }

    @Test
    fun `a list of mappings reads through the same reader`() {
        val problems = mutableListOf<String>()
        val result = yaml(
            """
            layers:
              - sound: a
                length: 30.16
              - sound: b
                length: 12.04
                overlap: 1.5
            """
        ).read("motif 'meadow'", problems) {
            objects("layers", noun = "layer") { Layer(string("sound"), double("length"), double("overlap", or = 1.0)) }
        }

        assertEquals(
            listOf(Layer("a", 30.16, 1.0), Layer("b", 12.04, 1.5)),
            result,
        )
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `a key with nothing under it is an empty list, not an error`() {
        val problems = mutableListOf<String>()
        val result = yaml(
            """
            sound: a
            layers:
            """
        ).read("motif 'meadow'", problems) {
            string("sound") to objects("layers", noun = "layer") { string("sound") }
        }

        assertEquals("a" to emptyList<String>(), result)
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `a typo inside a list element names the element`() {
        val problems = mutableListOf<String>()
        yaml(
            """
            layers:
              - sound: a
                lenght: 30.16
            """
        ).read("motif 'meadow'", problems) {
            objects("layers", noun = "layer") { Layer(string("sound"), double("length", or = 1.0), 1.0) }
        }

        assertEquals(
            listOf("motif 'meadow' layer 0: unknown key 'lenght' - did you mean 'length'?"),
            problems,
        )
    }

    @Test
    fun `one bad entry does not take the others down`() {
        val problems = mutableListOf<String>()
        val kinds = yaml(
            """
            kinds:
              coin:
                item: coin
              broken:
                weight: 5
              gem:
                item: gem
            """
        ).getConfigurationSection("kinds")!!
            .readEach("kind", problems) { id -> id to string("item") }

        assertEquals(listOf("coin" to "coin", "gem" to "gem"), kinds)
        assertEquals(listOf("kind 'broken': missing 'item'"), problems)
    }

    @Test
    fun `problems render the subject ahead of the explanation`() {
        val rendered = Problems("mint", "pickup").line("kind 'coin': missing 'item'")
        val plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
            .plainText().serialize(rendered)

        assertEquals("  - kind 'coin'  missing 'item'", plain)
    }

    @Test
    fun `a suggested command survives into the rendered line`() {
        val raw = "kind 'coin': points at nothing - remove it with /mint remove coin"
        val rendered = Problems("mint", "pickup").line(raw)
        val plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
            .plainText().serialize(rendered)

        assertTrue(plain.endsWith("/mint remove coin"), plain)
    }

    private enum class Collect { WALK, CLICK }

    private data class Layer(val sound: String, val length: Double, val overlap: Double)
}
