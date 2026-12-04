package dev.rm20.thankmasquests.hud

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.protocol.packets.interface_.CustomHud
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud
import com.hypixel.hytale.server.core.ui.Anchor
import com.hypixel.hytale.server.core.ui.Value
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.player.ActiveQuestProgress
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestRegistry

class QuestHud(
    playerRef: PlayerRef,
    private val quest: Quest,
    private val progress: ActiveQuestProgress
) : CustomUIHud(playerRef, KEY, 10) {

    companion object {
        const val KEY = "ThankmasQuestHud"

        fun updateForPlayer(pRef: PlayerRef) {
            val ref = pRef.reference

            if (ref != null) {
                updateForPlayer(ref)
            }
        }

        fun updateForPlayer(ref: Ref<EntityStore>) {
            val playerRef = ref.store.getComponent(ref, PlayerRef.getComponentType()) ?: return

            val store = ref.store
            val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
            val player = store.getComponent(ref, Player.getComponentType())
                ?: store.getComponent(ref, Player.getComponentType())

            val trackedProgress = comp?.getTrackedQuest()
            if (trackedProgress == null) {
                hideForPlayer(playerRef)
                return
            }

            val quest = QuestRegistry.getQuest(trackedProgress.questId)
            if (quest == null) {
                hideForPlayer(playerRef)
                return
            }

            val hud = QuestHud(playerRef, quest, trackedProgress)
            if (player != null) {
                player.hudManager.addCustomHud(playerRef, hud)
            } else {
                hud.show()
            }
        }


        fun hideForPlayer(playerRef: PlayerRef) {
            val ref = playerRef.reference ?: return
            val player = ref.store.getComponent(ref, Player.getComponentType())

            if (player != null) {
                player.hudManager.removeCustomHud(playerRef, KEY)
            } else {
                playerRef.packetHandler.writeNoCache(CustomHud(KEY, 0, true, null))
            }
        }
    }

    override fun build(commandBuilder: UICommandBuilder) {
        commandBuilder.append("Quests/QuestHud.ui")
        commandBuilder.set("#QuestTitle.Text", quest.title)

        for ((index, obj) in quest.objectives.withIndex()) {
            commandBuilder.append("#ObjectiveList", "Quests/QuestObjectiveSlot.ui")
            val selector = "#ObjectiveList[$index]"

            val isComplete = progress.isObjectiveComplete(obj.id)
            val current = progress.getProgress(obj.id)
            val statusText = if (isComplete) "[X]" else "[ ]"
            val color = if (isComplete) "#7FD08F" else "#E9EEF5"
            val countStr = if (obj.count > 1 || obj is dev.rm20.thankmasquests.quest.QuestObjective.GatherItem) " ($current/${obj.count})" else ""

            commandBuilder.set("$selector #ObjectiveStatus.Text", statusText)
            commandBuilder.set("$selector #ObjectiveStatus.Style.TextColor", color)
            commandBuilder.set("$selector #ObjectiveText.Text", "${obj.description}$countStr")
            commandBuilder.set("$selector #ObjectiveText.Style.TextColor", color)
            commandBuilder.set("$selector #CheckOn.Visible", isComplete)
            commandBuilder.set("$selector #CheckOff.Visible", !isComplete)
        }

        val allDone = progress.isAllObjectivesComplete(quest)
        val height = 32 + 16 + 30 + 8 + 8 + quest.objectives.size * 26 + (if (allDone) 30 else 0)
        commandBuilder.setObject("#QuestHudContainer.Anchor", Anchor().apply {
            setRight(Value.of(20))
            setTop(Value.of(70))
            setWidth(Value.of(340))
            setHeight(Value.of(height))
        })
        if (allDone) {
            val turnInTarget = quest.getEffectiveTurnInNpc()
            commandBuilder.set("#QuestStatus.Visible", true)
            commandBuilder.set("#QuestStatus.Text", "READY: Return to $turnInTarget")
        } else {
            commandBuilder.set("#QuestStatus.Visible", false)
        }
    }
}
