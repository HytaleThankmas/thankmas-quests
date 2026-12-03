package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityVisibilityFilter
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.quest.QuestSpawnedNpcComponent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Hides quest-spawned kill-objective NPCs from every player except the player who started the quest.
 */
class QuestNpcVisibilitySystem : EntityVisibilityFilter() {

    companion object {
        private val uuidStringCache = ConcurrentHashMap<UUID, String>()
        private val activeQuestNpcs = ConcurrentHashMap<Ref<EntityStore>, String>()

        fun getCachedUuid(uuid: UUID): String =
            uuidStringCache.computeIfAbsent(uuid) { it.toString() }

        fun evictCachedUuid(uuid: UUID) {
            uuidStringCache.remove(uuid)
        }

        fun trackNpc(npcRef: Ref<EntityStore>, ownerUuid: String) {
            activeQuestNpcs[npcRef] = ownerUuid
        }

        fun untrackNpc(npcRef: Ref<EntityStore>) {
            activeQuestNpcs.remove(npcRef)
        }
    }

    private val playerRefType = PlayerRef.getComponentType()
    private val questNpcType = QuestSpawnedNpcComponent.componentType

    override fun getQuery(): Query<EntityStore> = questNpcType

    override fun appliesTo(
        viewerChunk: ArchetypeChunk<EntityStore>,
        viewerIndex: Int,
        commandBuffer: CommandBuffer<EntityStore>
    ): Boolean = viewerChunk.getComponent(viewerIndex, playerRefType) != null

    override fun isHidden(
        viewerChunk: ArchetypeChunk<EntityStore>,
        viewerIndex: Int,
        targetRef: Ref<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>
    ): Boolean {
        val playerRef = viewerChunk.getComponent(viewerIndex, playerRefType) ?: return false
        val viewerUuid = getCachedUuid(playerRef.uuid)
        val ownerUuid = activeQuestNpcs[targetRef]
            ?: commandBuffer.getComponent(targetRef, questNpcType)?.ownerUuid
            ?: return false
        return ownerUuid != viewerUuid
    }
}
