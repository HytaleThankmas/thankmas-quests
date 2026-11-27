package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.TickingSystem
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry
import java.util.function.BiConsumer

class QuestLocationSystem : TickingSystem<EntityStore>() {

    companion object {
        private val PLAYER_QUEST_TYPE = PlayerQuestComponent.componentType
        private val TRANSFORM_TYPE = TransformComponent.getComponentType()
        private val PLAYER_REF_TYPE = PlayerRef.getComponentType()

        private val QUERY: Query<EntityStore> by lazy {
            Query.and(PLAYER_QUEST_TYPE, TRANSFORM_TYPE, PLAYER_REF_TYPE)
        }

        // Check every 0.5s
        private const val CHECK_INTERVAL = 0.5f
    }

    private var timeSinceLastCheck = 0f

    override fun tick(dt: Float, systemIndex: Int, store: Store<EntityStore>) {
        timeSinceLastCheck += dt
        if (timeSinceLastCheck < CHECK_INTERVAL) return
        timeSinceLastCheck = 0f

        store.forEachChunk(QUERY, BiConsumer { chunk, _ ->
            val size = chunk.size()
            for (i in 0 until size) {
                val ref = chunk.getReferenceTo(i)
                if (!ref.isValid) continue

                val questComp = chunk.getComponent(i, PLAYER_QUEST_TYPE) ?: continue
                val transform = chunk.getComponent(i, TRANSFORM_TYPE) ?: continue
                val playerRef = chunk.getComponent(i, PLAYER_REF_TYPE) ?: continue

                if (questComp.activeQuests.isEmpty()) continue

                val playerPos = transform.position

                for ((questId, progress) in questComp.getActiveQuestEntries()) {
                    val quest = QuestRegistry.getQuest(questId) ?: continue

                    for (obj in quest.objectives) {
                        if (obj is QuestObjective.GoToLocation && !progress.isObjectiveComplete(obj.id)) {
                            if (obj.area.contains(playerPos)) {
                                QuestManager.advanceObjective(playerRef, quest.id, obj.id, 1)
                            }
                        }
                    }
                }
            }
        })
    }
}
