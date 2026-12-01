package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.SystemGroup
import com.hypixel.hytale.component.dependency.Dependency
import com.hypixel.hytale.component.dependency.Order
import com.hypixel.hytale.component.dependency.SystemDependency
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.EntityTickingSystem
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.quest.QuestSpawnedNpcComponent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Hides quest-spawned kill-objective NPCs from every player except the player who started the quest.
 */
class QuestNpcVisibilitySystem : EntityTickingSystem<EntityStore>() {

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

    private val entityViewerType = EntityTrackerSystems.EntityViewer.getComponentType()
    private val playerRefType = PlayerRef.getComponentType()
    private val query: Query<EntityStore> = Query.and(entityViewerType, playerRefType)
    private val dependencies: Set<Dependency<EntityStore>> =
        setOf(SystemDependency(Order.AFTER, EntityTrackerSystems.CollectVisible::class.java))

    override fun getGroup(): SystemGroup<EntityStore> = EntityTrackerSystems.FIND_VISIBLE_ENTITIES_GROUP

    override fun getDependencies(): Set<Dependency<EntityStore>> = dependencies

    override fun getQuery(): Query<EntityStore> = query

    override fun isParallel(archetypeChunkSize: Int, taskCount: Int): Boolean =
        EntityTickingSystem.maybeUseParallel(archetypeChunkSize, taskCount)

    override fun tick(
        dt: Float,
        index: Int,
        archetypeChunk: ArchetypeChunk<EntityStore>,
        store: Store<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>
    ) {
        if (activeQuestNpcs.isEmpty()) return

        val viewer = archetypeChunk.getComponent(index, entityViewerType) ?: return
        if (viewer.visible.isEmpty()) return

        val playerRef = archetypeChunk.getComponent(index, playerRefType) ?: return
        val viewerUuid = getCachedUuid(playerRef.uuid)

        if (activeQuestNpcs.size < viewer.visible.size) {
            for ((npcRef, ownerUuid) in activeQuestNpcs) {
                if (!npcRef.isValid) {
                    activeQuestNpcs.remove(npcRef)
                    viewer.visible.remove(npcRef)
                } else if (ownerUuid != viewerUuid) {
                    viewer.visible.remove(npcRef)
                }
            }
            return
        }

        val iterator: MutableIterator<Ref<EntityStore>> = viewer.visible.iterator()
        while (iterator.hasNext()) {
            val targetRef = iterator.next()
            if (!targetRef.isValid) {
                iterator.remove()
                continue
            }
            val ownerUuid = activeQuestNpcs[targetRef]
                ?: store.getComponent(targetRef, QuestSpawnedNpcComponent.componentType)?.ownerUuid
            if (ownerUuid != null && ownerUuid != viewerUuid) {
                iterator.remove()
            }
        }
    }
}
