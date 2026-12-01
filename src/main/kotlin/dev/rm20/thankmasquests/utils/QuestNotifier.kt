package dev.rm20.thankmasquests.utils

import com.hypixel.hytale.protocol.packets.interface_.EventTitleStyle
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.util.EventTitleUtil
import dev.rm20.thankmasquests.hud.QuestHud
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestObjective

object QuestNotifier {

    fun notifyQuestStarted(playerRef: PlayerRef, quest: Quest) {
        val chatMsg = Message.raw("[Quest Started] ").color("#FFAA00").bold(true)
            .insert(Message.raw("${quest.title}\n").color("#FFCC00").bold(true))
            .insert(Message.raw(quest.description).color("#AAAAAA"))
        playerRef.sendMessage(chatMsg)


        try {
            EventTitleUtil.showEventTitleToPlayer(
                playerRef,
                Message.raw("Quest Started").color("#FFAA00").bold(true),
                Message.raw(quest.title).color("#FFFFFF"),
                EventTitleStyle.Default,
                null,
                2f,
                0.5f,
                0.5f
            )
        } catch (_: Exception) {
        }


        try {
            QuestHud.updateForPlayer(playerRef)
        } catch (_: Exception) {
        }
    }

    fun notifyObjectiveUpdated(
        playerRef: PlayerRef, quest: Quest, objective: QuestObjective, current: Int, total: Int
    ) {
        val chatMsg = Message.raw("[Quest Update] ").color("#FFAA00").bold(true)
            .insert(Message.raw("${objective.description} ").color("#FFFF55"))
            .insert(Message.raw("($current/$total)").color("#55FF55"))
        playerRef.sendMessage(chatMsg)

        try {
            EventTitleUtil.showEventTitleToPlayer(
                playerRef,
                Message.raw("Quest Update").color("#FFAA00"),
                Message.raw("${objective.description} ($current/$total)").color("#FFFFFF"),
                EventTitleStyle.Default,
                null,
                2f,
                0.5f,
                0.5f
            )
        } catch (_: Exception) {
        }

        try {
            QuestHud.updateForPlayer(playerRef)
        } catch (_: Exception) {
        }
    }

    fun notifyObjectiveCompleted(playerRef: PlayerRef, quest: Quest, objective: QuestObjective) {
        val chatMsg = Message.raw("[Objective Completed] ").color("#55FF55").bold(true)
            .insert(Message.raw(objective.description).color("#FFFF55"))
        playerRef.sendMessage(chatMsg)

        try {
            EventTitleUtil.showEventTitleToPlayer(
                playerRef,
                Message.raw("Objective Completed!").color("#55FF55").bold(true),
                Message.raw(objective.description).color("#FFFFFF"),
                EventTitleStyle.Default,
                null,
                2f,
                0.5f,
                0.5f
            )
        } catch (_: Exception) {
        }

        try {
            QuestHud.updateForPlayer(playerRef)
        } catch (_: Exception) {
        }
    }

    fun notifyQuestReadyToTurnIn(playerRef: PlayerRef, quest: Quest) {
        val target = quest.getEffectiveTurnInNpc()
        val chatMsg = Message.raw("[Quest Ready] ").color("#55FF55").bold(true)
            .insert(Message.raw("${quest.title}\n").color("#FFCC00").bold(true))
            .insert(Message.raw("All objectives complete! Return to $target to claim your reward.").color("#AAAAAA"))
        playerRef.sendMessage(chatMsg)

        try {
            EventTitleUtil.showEventTitleToPlayer(
                playerRef,
                Message.raw("Quest Ready to Turn In!").color("#55FF55").bold(true),
                Message.raw("Return to $target").color("#FFCC00"),
                EventTitleStyle.Major
            )
        } catch (_: Exception) {
        }

        try {
            QuestHud.updateForPlayer(playerRef)
        } catch (_: Exception) {
        }
    }

    fun notifyQuestCompleted(playerRef: PlayerRef, quest: Quest) {
        val rewardSummary = buildString {
            if (quest.rewards.coins > 0) append("+${quest.rewards.coins} Coins ")
            if (quest.rewards.items.isNotEmpty()) append("+${quest.rewards.items.size} Items")
        }

        val chatMsg = Message.raw("======================================\n").color("#FFAA00")
            .insert(Message.raw("QUEST COMPLETED: ").color("#55FF55").bold(true))
            .insert(Message.raw("${quest.title}\n").color("#FFFF55").bold(true))

        quest.rewards.completionMessage?.let {
            chatMsg.insert(Message.raw("$it\n").color("#AAAAAA"))
        }

        if (rewardSummary.isNotBlank()) {
            chatMsg.insert(Message.raw("Rewards: ").color("#FFAA00"))
                .insert(Message.raw("$rewardSummary\n").color("#55FFFF"))
        }

        chatMsg.insert(Message.raw("======================================").color("#FFAA00"))
        playerRef.sendMessage(chatMsg)

        try {
            EventTitleUtil.showEventTitleToPlayer(
                playerRef,
                Message.raw("Quest Completed!").color("#55FF55").bold(true),
                Message.raw(quest.title).color("#FFCC00"),
                EventTitleStyle.Major
            )
        } catch (_: Exception) {
        }

        try {
            QuestHud.updateForPlayer(playerRef)
        } catch (_: Exception) {
        }
    }
}
