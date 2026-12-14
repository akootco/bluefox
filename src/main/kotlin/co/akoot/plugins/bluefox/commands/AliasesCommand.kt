package co.akoot.plugins.bluefox.commands

import co.akoot.plugins.bluefox.BlueFox
import co.akoot.plugins.bluefox.api.CatCommand
import co.akoot.plugins.bluefox.extensions.profile
import co.akoot.plugins.bluefox.util.primary
import co.akoot.plugins.bluefox.util.sendText
import co.akoot.plugins.bluefox.util.sendWarning

object AliasesCommand : CatCommand(BlueFox.instance, "aliases", "Set your aliases!", onCommand = {
    val regex = Regex("[a-zA-Z0-9]{2,8}]")
    then {
        subcommand("add") {
            it.sender.sendWarning("Try typing something in!")
        } then {
            string("alias") {
                it.permissionCheck("add")
                val player = it.playerSender ?: return@string false
                val alias = it.string("alias")
                if (!regex.matches(alias)) {
                    return@string player.sendWarning("Try something simpler?")
                }
                player.profile.alias = alias
                player.sendText("Excellent, you are now ", primary(alias), " as well!")
            }
        }
    }
    then {
        subcommand("remove") {
            it.sender.sendWarning("Which one did you want to remove?")
        } then {
            string("alias") {
                it.permissionCheck("remove")
                val player = it.playerSender ?: return@string false
                val alias = it.string("alias")
                if (!player.profile.aliases.contains(alias)) {
                    return@string player.sendWarning("You never had that alias to begin with!")
                }
                player.profile.removeAlias(alias)
                player.sendText("Very well, you won't be know as ", primary(alias), " anymore.")
            }
        }
    }
})