package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.SystemGroup
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.server.core.modules.entity.damage.Damage
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.quest.QuestSpawnedNpcComponent

/**
 * Cancels damage between quest-spawned NPCs and any player other than the quest owner.
 */
class QuestNpcDamageFilterSystem : DamageEventSystem() {

    override fun getGroup(): SystemGroup<EntityStore> = DamageModule.get().filterDamageGroup

    override fun getQuery(): Query<EntityStore> = Query.any()

    override fun handle(
        index: Int,
        archetypeChunk: ArchetypeChunk<EntityStore>,
        store: Store<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>,
        event: Damage
    ) {
        val source = event.source
        if (source !is Damage.EntitySource) return
        val attackerRef = source.ref
        if (!attackerRef.isValid) return

        // quest NPC attacking a non-owner player
        val attackerOwner = store.getComponent(attackerRef, QuestSpawnedNpcComponent.componentType)
        if (attackerOwner != null) {
            val targetPlayer = archetypeChunk.getComponent(index, PlayerRef.getComponentType())
            if (targetPlayer != null && targetPlayer.uuid.toString() != attackerOwner.ownerUuid) {
                event.isCancelled = true
                return
            }
        }

        // non owner player attacking a Quest NPC
        val targetOwner = archetypeChunk.getComponent(index, QuestSpawnedNpcComponent.componentType)
        if (targetOwner != null) {
            val attackerPlayer = store.getComponent(attackerRef, PlayerRef.getComponentType())
            if (attackerPlayer != null && attackerPlayer.uuid.toString() != targetOwner.ownerUuid) {
                event.isCancelled = true
            }
        }
    }
}
