package co.akoot.plugins.bluefox.util

import co.akoot.plugins.bluefox.BlueFox
import net.dv8tion.jda.api.entities.Member
import net.dv8tion.jda.api.entities.Role
import net.dv8tion.jda.api.entities.User
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextColor

val Member.primaryRole: Role? get() = roles.firstOrNull()

val Role.component: Component
    get() {
        val colors = textColors
        return color(name, colors.first, colors.second)
    }

val Role.textColors: Pair<TextColor?, TextColor?>
    get() {
        if (colors.isSolid) return TextColor.color(colors.primaryRaw) to TextColor.color(colors.primaryRaw)
        return TextColor.color(colors.primaryRaw) to TextColor.color(colors.secondaryRaw)
    }

fun Member.hasRole(name: String): Boolean = roles.find { it.name.equals(name, true) } != null

val User.hasGuildTag: Boolean get() = primaryGuild?.idLong == BlueFox.guild?.idLong
fun User.hasGuildTag(guildId: Long): Boolean = primaryGuild?.idLong == guildId