package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.EntityEventSystem
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry
import org.joml.Vector3d

private object QuestInteractionHelper {

    fun matchesTarget(targetId: String, actualId: String): Boolean {
        return targetId.isBlank() ||
            targetId == "*" ||
            targetId.equals(actualId, ignoreCase = true) ||
            actualId.contains(targetId, ignoreCase = true)
    }

    fun advanceMatchingObjectives(
        playerRef: PlayerRef,
        comp: PlayerQuestComponent,
        targetId: String,
        pos: Vector3d?
    ) {
        if (comp.activeQuests.isEmpty()) return

        for ((questId, progress) in comp.getActiveQuestEntries()) {
            val quest = QuestRegistry.getQuest(questId) ?: continue

            for (obj in quest.objectives) {
                if (obj !is QuestObjective.InteractWithThing || progress.isObjectiveComplete(obj.id)) continue

                val idMatches = matchesTarget(obj.targetId, targetId)
                val inLocation = obj.targetLocation == null ||
                    (pos != null && obj.targetLocation.contains(pos.x, pos.y, pos.z))

                if (idMatches && inLocation) {
                    QuestManager.advanceObjective(playerRef, quest.id, obj.id, 1)
                }
            }
        }
    }
}

class QuestUseBlockSystem : EntityEventSystem<EntityStore, UseBlockEvent.Post>(UseBlockEvent.Post::class.java) {

    override fun getQuery(): Query<EntityStore> =
        Query.and(PlayerQuestComponent.componentType, PlayerRef.getComponentType())

    override fun handle(
        index: Int,
        archetypeChunk: ArchetypeChunk<EntityStore>,
        store: Store<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>,
        event: UseBlockEvent.Post
    ) {
        if (!event.chunkGrid.isMainChunkGrid) return

        val playerRef = archetypeChunk.getComponent(index, PlayerRef.getComponentType()) ?: return
        val comp = archetypeChunk.getComponent(index, PlayerQuestComponent.componentType) ?: return

        val targetBlock = event.targetBlock
        val blockPos = Vector3d(targetBlock.x + 0.5, targetBlock.y + 0.5, targetBlock.z + 0.5)
        QuestInteractionHelper.advanceMatchingObjectives(playerRef, comp, event.blockType.id, blockPos)
    }
}

class QuestUseEntitySystem : EntityEventSystem<EntityStore, UseEntityEvent.Post>(UseEntityEvent.Post::class.java) {

    override fun getQuery(): Query<EntityStore> =
        Query.and(PlayerQuestComponent.componentType, PlayerRef.getComponentType())

    override fun handle(
        index: Int,
        archetypeChunk: ArchetypeChunk<EntityStore>,
        store: Store<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>,
        event: UseEntityEvent.Post
    ) {
        val playerRef = archetypeChunk.getComponent(index, PlayerRef.getComponentType()) ?: return
        val comp = archetypeChunk.getComponent(index, PlayerQuestComponent.componentType) ?: return

        val targetRef = event.targetEntity
        if (!targetRef.isValid) return

        val modelComp = targetRef.store.getComponent(targetRef, ModelComponent.getComponentType())
        val entityPos = targetRef.store.getComponent(targetRef, TransformComponent.getComponentType())?.position
        val modelName = modelComp?.model?.modelAssetId ?: ""

        QuestInteractionHelper.advanceMatchingObjectives(playerRef, comp, modelName, entityPos)
    }
}
