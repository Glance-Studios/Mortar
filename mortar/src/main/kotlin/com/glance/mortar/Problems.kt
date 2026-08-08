package com.glance.mortar

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration

/**
 * Renders one config warning for chat.
 *
 * Warnings are plain strings, because they come from the config parser, the placement store and the
 * runtime checks alike and none of those should have to know about Adventure. That leaves the
 * clickable part to be recovered here rather than carried through - hence the convention below.
 *
 * ⚠️ **Put any suggested command last.** Everything from the command to the end of the message
 * becomes the clickable region, so a message that continues after it would swallow the rest into
 * the link.
 *
 * Built with [Component.text] rather than MiniMessage on purpose: warnings quote user-authored ids
 * and file content, and a stray `<` in one of those would otherwise be parsed as a tag.
 *
 * @param commandRoots the plugin's command words, so a suggested command is recognised and made
 *   clickable - `Problems("ambience", "sfx", "motif")`
 */
class Problems(vararg commandRoots: String) {

    /** A command at a word boundary, running to the end of the message. */
    private val command = Regex(
        "(?:^|(?<= ))/(?:${commandRoots.joinToString("|") { Regex.escape(it) }}) \\S.*$"
    )

    /**
     * One warning, with its subject pulled out and its command made clickable.
     *
     * Every warning from the reader is shaped `motif 'x': what is wrong`, and run together in one
     * grey line the name is the hardest part to find - which is the part you need to go and fix.
     * Splitting on the colon puts it in white, ahead of the explanation.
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
