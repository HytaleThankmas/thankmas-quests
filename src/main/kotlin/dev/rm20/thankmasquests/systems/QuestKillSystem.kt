package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.damage.Damage
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry

class QuestKillSystem : DeathSystems.OnDeathSystem() {

    override fun getQuery(): Query<EntityStore> = DeathComponent.getComponentType()

    override fun onComponentAdded(
        ref: Ref<EntityStore>,
        component: DeathComponent,
        store: Store<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>
    ) {
        val deathInfo = component.deathInfo ?: return
        val source = deathInfo.source
        if (source !is Damage.EntitySource) return

        val attackerRef = source.ref
        if (!attackerRef.isValid) return

        val playerRef = store.getComponent(attackerRef, PlayerRef.getComponentType()) ?: return
        val questComp = store.getComponent(attackerRef, PlayerQuestComponent.componentType) ?: return
        if (questComp.activeQuests.isEmpty()) return

        // Extract killed entity properties
        val modelComp = store.getComponent(ref, ModelComponent.getComponentType())
        val nameplate = store.getComponent(ref, Nameplate.getComponentType())
        val transform = store.getComponent(ref, TransformComponent.getComponentType())

        val modelName = modelComp?.model?.modelAssetId ?: ""
        val entityName = nameplate?.text ?: ""
        val entityPos = transform?.position

        for ((questId, progress) in questComp.getActiveQuestEntries()) {
            val quest = QuestRegistry.getQuest(questId) ?: continue

            for (obj in quest.objectives) {
                if (obj is QuestObjective.KillEntity && !progress.isObjectiveComplete(obj.id)) {
                    val targetMatches = obj.targetEntity == "*" || obj.targetEntity.equals(
                        modelName,
                        ignoreCase = true
                    ) || obj.targetEntity.equals(entityName, ignoreCase = true) || modelName.contains(
                        obj.targetEntity,
                        ignoreCase = true
                    ) || entityName.contains(obj.targetEntity, ignoreCase = true)

                    val locationMatches =
                        obj.targetLocation == null || (entityPos != null && obj.targetLocation.contains(
                            entityPos.x,
                            entityPos.y,
                            entityPos.z
                        ))

                    if (targetMatches && locationMatches) {
                        QuestManager.advanceObjective(playerRef, quest.id, obj.id, 1)
                    }
                }
            }
        }
    }
}
