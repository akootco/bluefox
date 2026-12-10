package co.akoot.plugins.bluefox.events

import co.akoot.plugins.bluefox.api.events.FoxEvent
import org.bukkit.OfflinePlayer

class ExamCompleteEvent(
    val player: OfflinePlayer,
    val exam: String,
    val startTime: Long?,
    val endTime: Long,
    val elapsed: Long? = startTime?.minus(endTime)
) : FoxEvent()

class ExamStartEvent(val player: OfflinePlayer, val exam: String, val startTime: Long) : FoxEvent()
class ExamQuestionOpenEvent(val player: OfflinePlayer, val exam: String, val question: String, val startTime: Long) :
    FoxEvent()

class ExamQuestionAnswerEvent(
    val player: OfflinePlayer,
    val exam: String,
    val question: String,
    val answer: String?,
    val startTime: Long?,
    val endTime: Long,
    val elapsed: Long? = startTime?.minus(endTime)
) : FoxEvent()
