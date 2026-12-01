package dev.rm20.thankmasquests.integration

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry
import dev.rm20.thankmasquests.quest.QuestReward
import dev.rm20.thankmasvault.npc.player.PlayerNpcAPI
import dev.rm20.thankmasvault.npc.player.PlayerNpcComponent


object PlayerHuntIntegration {
    const val QUEST_ID = "player_hunt"
    const val OBJECTIVE_ID = "find_players"

    fun registerQuest() {
        val total = PlayerNpcAPI.getAllPlayerNpcNames().size.coerceAtLeast(1)
        val existing = QuestRegistry.getQuest(QUEST_ID)
        if (existing != null && existing.objectives.firstOrNull()?.count == total) {
            return
        }

        val quest = Quest(
            id = QUEST_ID,
            title = "Player Hunt",
            description = "Find and talk to all the Player NPCs around the lobby",
            objectives = listOf(
                QuestObjective.Custom(
                    id = OBJECTIVE_ID,
                    description = "Find Player NPCs",
                    count = total
                )
            ),
            rewards = QuestReward(
                completionMessage = "You found all the Player NPCs!"
            ),
            autoCompleteOnFinish = true,
            repeatable = false
        )
        QuestRegistry.register(quest)
    }

    fun onPlayerNpcInteracted(playerRef: PlayerRef, npcRef: Ref<EntityStore>, npcName: String) {
        val ref = playerRef.reference ?: return
        val store = ref.store
        val npcStore = npcRef.store

        val isPlayerNpc = npcStore.getComponent(npcRef, PlayerNpcComponent.componentType) != null ||
            PlayerNpcAPI.isAssetPlayerNpc(npcName)
        if (!isPlayerNpc) return

        registerQuest()

        if (QuestManager.isQuestCompleted(playerRef, QUEST_ID)) {
            return
        }

        if (!QuestManager.isQuestActive(playerRef, QUEST_ID)) {
            if (QuestManager.startQuest(playerRef, QUEST_ID)) {
                QuestManager.trackQuest(playerRef, QUEST_ID)
            }
        }

        val foundCount = PlayerNpcAPI.getFoundCount(playerRef, store)
        QuestManager.setObjectiveProgress(playerRef, QUEST_ID, OBJECTIVE_ID, foundCount, notify = true)
    }
}
