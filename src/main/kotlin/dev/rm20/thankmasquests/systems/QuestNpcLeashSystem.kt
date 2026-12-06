package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.RemoveReason
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.EntityTickingSystem
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport
import com.hypixel.hytale.server.core.universe.Universe
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.quest.QuestKillSpawner
import dev.rm20.thankmasquests.quest.QuestSpawnedNpcComponent
import org.joml.Vector3d
import java.util.UUID

/**
 * Quest npc leash system
 * try to keep npc in radius, remove if player is gone
 *
 */
class QuestNpcLeashSystem : EntityTickingSystem<EntityStore>() {

    companion object {
        private const val CHECK_INTERVAL_TICKS = 15
        private const val PLAYER_KEEP_ALIVE_DISTANCE_SQ = 25.0 * 25.0
        private const val UNSPAWN_AREA_BUFFER = QuestLocationSystem.NEAR_AREA_BUFFER + 10.0
        private const val RADIUS_DISTANCE = 5.0
    }

    private val ownerType = QuestSpawnedNpcComponent.componentType
    private val transformType = TransformComponent.getComponentType()
    private val query: Query<EntityStore> = Query.and(ownerType, transformType)

    override fun getQuery(): Query<EntityStore> = query

    override fun tick(
        dt: Float,
        index: Int,
        archetypeChunk: ArchetypeChunk<EntityStore>,
        store: Store<EntityStore>,
        commandBuffer: CommandBuffer<EntityStore>
    ) {
        val comp = archetypeChunk.getComponent(index, ownerType) ?: return
        val entityRef = archetypeChunk.getReferenceTo(index)
        if (!entityRef.isValid) return

        val activeSession = QuestKillSpawner.getActiveSession(comp.ownerUuid)
        if (activeSession == null || comp.sessionId != activeSession) {
            QuestNpcVisibilitySystem.untrackNpc(entityRef)
            commandBuffer.removeEntity(entityRef, RemoveReason.REMOVE)
            return
        }

        if (++comp.leashTickCounter < CHECK_INTERVAL_TICKS) return
        comp.leashTickCounter = 0

        val transform = archetypeChunk.getComponent(index, transformType) ?: return
        val pos = transform.position

        val ownerUuid = try {
            UUID.fromString(comp.ownerUuid)
        } catch (_: IllegalArgumentException) {
            null
        }
        val ownerRef = ownerUuid?.let { Universe.get().getPlayer(it)?.reference }
        val ownerPos = if (ownerRef != null && ownerRef.isValid && ownerRef.store === store) {
            store.getComponent(ownerRef, transformType)?.position
        } else {
            null
        }

        if (ownerPos == null) {
            QuestKillSpawner.markObjectiveUnspawned(comp.sessionId, comp.questId, comp.objectiveId)
            QuestNpcVisibilitySystem.untrackNpc(entityRef)
            commandBuffer.removeEntity(entityRef, RemoveReason.REMOVE)
            return
        }

        val pdx = pos.x - ownerPos.x
        val pdy = pos.y - ownerPos.y
        val pdz = pos.z - ownerPos.z
        if (pdx * pdx + pdy * pdy + pdz * pdz <= PLAYER_KEEP_ALIVE_DISTANCE_SQ) {
            return
        }

        val unspawnRadius = comp.radius.coerceAtLeast(0.0) + UNSPAWN_AREA_BUFFER
        val odx = ownerPos.x - comp.centerX
        val ody = ownerPos.y - comp.centerY
        val odz = ownerPos.z - comp.centerZ
        if (odx * odx + ody * ody + odz * odz > unspawnRadius * unspawnRadius) {
            QuestKillSpawner.markObjectiveUnspawned(comp.sessionId, comp.questId, comp.objectiveId)
            QuestNpcVisibilitySystem.untrackNpc(entityRef)
            commandBuffer.removeEntity(entityRef, RemoveReason.REMOVE)
            return
        }

        val maxDist = comp.radius.coerceAtLeast(1.0) * RADIUS_DISTANCE
        val dx = pos.x - comp.centerX
        val dy = pos.y - comp.centerY
        val dz = pos.z - comp.centerZ
        val distSq = dx * dx + dy * dy + dz * dz

        if (distSq > maxDist * maxDist) {
            commandBuffer.putComponent(
                entityRef,
                Teleport.getComponentType(),
                Teleport(Vector3d(comp.spawnX, comp.spawnY, comp.spawnZ), Rotation3f.IDENTITY)
            )
        }
    }
}
