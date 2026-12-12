package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.TickingSystem
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.ThankmasQuests.Companion.recordObjectiveUpdated
import dev.rm20.thankmasquests.hud.QuestHud
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.QuestGatherHelper
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry
import dev.rm20.thankmasquests.utils.QuestNotifier
import java.util.function.BiConsumer

class QuestGatherSystem : TickingSystem<EntityStore>() {

    companion object {
        private val PLAYER_QUEST_TYPE = PlayerQuestComponent.componentType
        private val PLAYER_REF_TYPE = PlayerRef.getComponentType()

        private val QUERY: Query<EntityStore> by lazy {
            Query.and(PLAYER_QUEST_TYPE, PLAYER_REF_TYPE)
        }

        private const val CHECK_INTERVAL = 0.5f
    }

    private var timeSinceLastCheck = 0f

    override fun tick(dt: Float, systemIndex: Int, store: Store<EntityStore>) {
        timeSinceLastCheck += dt
        if (timeSinceLastCheck < CHECK_INTERVAL) return
        timeSinceLastCheck = 0f

        val deferredActions = mutableListOf<() -> Unit>()

        store.forEachChunk(QUERY, BiConsumer { chunk, _ ->
            val size = chunk.size()
            for (i in 0 until size) {
                val ref = chunk.getReferenceTo(i)
                if (!ref.isValid) continue

                val questComp = chunk.getComponent(i, PLAYER_QUEST_TYPE) ?: continue
                val playerRef = chunk.getComponent(i, PLAYER_REF_TYPE) ?: continue

                if (questComp.activeQuests.isEmpty()) continue

                for ((questId, progress) in questComp.getActiveQuestEntries()) {
                    val quest = QuestRegistry.getQuest(questId) ?: continue
                    val updatedObjectiveIds = mutableListOf<String>()

                    for (obj in quest.objectives) {
                        if (obj is QuestObjective.GatherItem) {
                            val currentCount = QuestGatherHelper.countItems(
                                ref, store, obj.itemId
                            )
                            val displayedCount = minOf(currentCount, obj.count)
                            val oldCount = progress.getProgress(obj.id)
                            val wasCompleted = progress.isObjectiveComplete(obj.id)
                            val isCompleted = currentCount >= obj.count

                            if (displayedCount != oldCount || wasCompleted != isCompleted) {
                                progress.setObjectiveProgress(obj.id, displayedCount, obj.count)
                                updatedObjectiveIds.add(obj.id)

                                val autoCompleted = !wasCompleted && isCompleted &&
                                    progress.isAllObjectivesComplete(quest) && quest.autoCompleteOnFinish

                                if (!autoCompleted) {
                                    recordObjectiveUpdated(
                                        playerRef.uuid,
                                        quest.id,
                                        obj.id,
                                        displayedCount,
                                        isCompleted
                                    )
                                }

                                if (!wasCompleted && isCompleted) {
                                    QuestNotifier.notifyObjectiveCompleted(playerRef, quest, obj)
                                    if (progress.isAllObjectivesComplete(quest)) {
                                        if (quest.autoCompleteOnFinish) {
                                            deferredActions.add {
                                                QuestManager.completeQuest(playerRef, quest.id)
                                            }
                                        } else {
                                            QuestNotifier.notifyQuestReadyToTurnIn(playerRef, quest)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    for (objId in updatedObjectiveIds) {
                        deferredActions.add {
                            if (ref.isValid) {
                                QuestHud.onObjectiveUpdated(ref, quest.id, objId)
                            }
                        }
                    }
                }
            }
        })

        for (action in deferredActions) {
            action()
        }
    }
}
