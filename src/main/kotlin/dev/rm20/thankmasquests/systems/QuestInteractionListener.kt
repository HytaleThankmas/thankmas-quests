package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.server.core.event.events.player.PlayerInteractEvent
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry
import org.joml.Vector3d

object QuestInteractionListener {

    fun onPlayerInteract(event: PlayerInteractEvent) {
        val playerEntityRef = event.playerRef
        if (playerEntityRef == null || !playerEntityRef.isValid) return
        val store = playerEntityRef.store

        val playerRef = store.getComponent(playerEntityRef, PlayerRef.getComponentType()) ?: return
        val comp = store.getComponent(playerEntityRef, PlayerQuestComponent.componentType) ?: return
        if (comp.activeQuests.isEmpty()) return

        val targetBlock = event.targetBlock
        val targetRef = event.targetRef

        for ((questId, progress) in comp.getActiveQuestEntries()) {
            val quest = QuestRegistry.getQuest(questId) ?: continue

            for (obj in quest.objectives) {
                if (obj is QuestObjective.InteractWithThing && !progress.isObjectiveComplete(obj.id)) {
                    var matched = false

                    // Check Block Interaction
                    if (targetBlock != null) {
                        val bx = targetBlock.x.toDouble()
                        val by = targetBlock.y.toDouble()
                        val bz = targetBlock.z.toDouble()

                        val inLocation = obj.targetLocation == null || obj.targetLocation.contains(bx, by, bz)
                        if (inLocation) {
                            matched = true
                        }
                    }

                    // Check Entity Interaction
                    if (!matched && targetRef != null && targetRef.isValid) {
                        val modelComp = targetRef.store.getComponent(targetRef, ModelComponent.getComponentType())
                        val entityPos: Vector3d? =
                            targetRef.store.getComponent(targetRef, TransformComponent.getComponentType())?.position

                        val modelName = modelComp?.model?.modelAssetId ?: ""
                        val entityMatches = obj.targetId == "*" || obj.targetId.equals(
                            modelName,
                            ignoreCase = true
                        ) || modelName.contains(obj.targetId, ignoreCase = true)

                        val inLocation =
                            obj.targetLocation == null || (entityPos != null && obj.targetLocation.contains(
                                entityPos.x, entityPos.y, entityPos.z
                            ))

                        if (entityMatches && inLocation) {
                            matched = true
                        }
                    }

                    if (matched) {
                        QuestManager.advanceObjective(playerRef, quest.id, obj.id, 1)
                    }
                }
            }
        }
    }
}
