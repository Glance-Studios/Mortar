package com.glance.mortar

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration

/**
 * Renders one config warning for chat.
 *
 * Any suggested command must come last: everything from it to the end becomes the clickable region.
 * Built with [Component.text] rather than MiniMessage, since warnings quote user-authored ids.
 *
 * @param commandRoots the plugin's command words, so a suggested command is made clickable
 */
class Problems(vararg commandRoots: String) {

    /** A command at a word boundary, running to the end of the message. */
    private val command = Regex(
        "(?:^|(?<= ))/(?:${commandRoots.joinToString("|") { Regex.escape(it) }}) \\S.*$"
    )

    /**
     * One warning, with its subject pulled out and its command made clickable. Warnings are shaped
     * `motif 'x': what is wrong`, and the name is the part you need to go and fix.
     */
    fun line(raw: String): Component {
        val match = command.find(raw)
        val head = if (match == null) raw else raw.substring(0, match.range.first)

        var out = Component.text("  - ", NamedTextColor.DARK_GRAY)
        val split = head.indexOf(": ")
        out = if (split < 0) {
            out.append(Component.text(head, NamedTextColor.GRAY))
        } else {
            out.append(Component.text(head.substring(0, split), NamedTextColor.WHITE))
                .append(Component.text("  " + head.substring(split + 2), NamedTextColor.GRAY))
        }

        // Suggested, not run. These commands remove a builder's work, so they belong in the chat box
        // where they can be read before being sent.
        return match?.let {
            out.append(
                Component.text(it.value, NamedTextColor.AQUA)
                    .decorate(TextDecoration.UNDERLINED)
                    .clickEvent(ClickEvent.suggestCommand(it.value))
                    .hoverEvent(
                        HoverEvent.showText(
                            Component.text("Click to put this in your chat", NamedTextColor.GRAY)
                        )
                    )
            )
        } ?: out
    }
}
