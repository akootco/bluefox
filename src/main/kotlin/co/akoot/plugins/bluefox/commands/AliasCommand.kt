package co.akoot.plugins.bluefox.commands

import co.akoot.plugins.bluefox.BlueFox
import co.akoot.plugins.bluefox.api.CatCommand
import co.akoot.plugins.bluefox.extensions.profile
import co.akoot.plugins.bluefox.util.primary
import co.akoot.plugins.bluefox.util.sendText
import co.akoot.plugins.bluefox.util.sendWarning
import co.akoot.plugins.bluefox.util.splitOnCapitalization

object AliasCommand : CatCommand(BlueFox.instance, "alias", "Set your alias!", onCommand = {
    val regex = Regex("[a-zA-Z0-9]{2,8}")
    then {
        string(
            "alias",
            contextSuggestions {
                it.sender.name.let { name -> name.split("_") + name.splitOnCapitalization() }.takeIf { s -> s.size > 2 }
                    ?: emptyList()
            }) {
            it.permissionCheck()
            val player = it.playerSender ?: return@string false
            val alias = it.string("alias")
            if (!regex.matches(alias)) {
                return@string player.sendWarning("Try something simpler?")
            }
            player.profile.alias = alias
            player.sendText("Excellent, you will be known as ", primary(alias), " as well!")
        }
    }
})