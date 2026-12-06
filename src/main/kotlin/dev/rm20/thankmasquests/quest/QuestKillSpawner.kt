package dev.rm20.thankmasquests.quest

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.RemoveReason
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.asset.type.attitude.Attitude
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import com.hypixel.hytale.server.npc.NPCPlugin
import com.hypixel.hytale.server.npc.blackboard.Blackboard
import com.hypixel.hytale.server.npc.blackboard.view.attitude.AttitudeView
import com.hypixel.hytale.server.npc.blackboard.view.attitude.IAttitudeProvider
import dev.rm20.thankmasquests.ThankmasQuests
import dev.rm20.thankmasquests.player.ActiveQuestProgress
import dev.rm20.thankmasquests.systems.QuestLocationSystem
import dev.rm20.thankmasquests.systems.QuestNpcVisibilitySystem
import org.joml.Vector3d
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.function.BiConsumer
import java.util.logging.Level
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Spawns and cleans up player-private NPCs for Kill objectives.
 * Spawned NPCs have [QuestSpawnedNpcComponent] so only the owning player can see them.
 */
object QuestKillSpawner {

    private const val SPAWNS_PER_TICK = 1

    private data class PendingSpawn(
        val playerRef: PlayerRef,
        val ownerUuid: String,
        val questId: String,
        val objectiveId: String,
        val sessionId: String,
        val roleIndex: Int,
        val spawnPos: Vector3d,
        val area: LocationArea,
        val targetWorld: World
    )

    private val registeredWorlds: MutableSet<World> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    private val playerSessions = ConcurrentHashMap<String, String>()
    private val spawnedObjectives = ConcurrentHashMap.newKeySet<String>()
    private val pendingSpawns = ConcurrentLinkedQueue<PendingSpawn>()

    private fun objectiveKey(sessionId: String, questId: String, objectiveId: String): String {
        return "$sessionId:${questId.lowercase()}:${objectiveId.lowercase()}"
    }

    fun startSession(ownerUuid: String): String {
        playerSessions[ownerUuid]?.let { oldSession ->
            spawnedObjectives.removeIf { it.startsWith("$oldSession:") }
            pendingSpawns.removeIf { it.ownerUuid == ownerUuid && it.sessionId == oldSession }
        }
        val sessionId = UUID.randomUUID().toString()
        playerSessions[ownerUuid] = sessionId
        return sessionId
    }

    fun endSession(ownerUuid: String) {
        val oldSession = playerSessions.remove(ownerUuid) ?: return
        spawnedObjectives.removeIf { it.startsWith("$oldSession:") }
        pendingSpawns.removeIf { it.ownerUuid == ownerUuid && it.sessionId == oldSession }
    }

    fun getActiveSession(ownerUuid: String): String? = playerSessions[ownerUuid]

    fun isObjectiveSpawned(ownerUuid: String, questId: String, objectiveId: String): Boolean {
        val sessionId = playerSessions[ownerUuid] ?: return false
        return spawnedObjectives.contains(objectiveKey(sessionId, questId, objectiveId))
    }

    fun markObjectiveUnspawned(sessionId: String, questId: String, objectiveId: String) {
        spawnedObjectives.remove(objectiveKey(sessionId, questId, objectiveId))
        pendingSpawns.removeIf {
            it.sessionId == sessionId &&
                it.questId.equals(questId, ignoreCase = true) &&
                it.objectiveId.equals(objectiveId, ignoreCase = true)
        }
    }

    private fun isPlayerNearObjective(
        store: Store<EntityStore>,
        ref: Ref<EntityStore>,
        obj: QuestObjective.KillEntity
    ): Boolean {
        val playerPos = store.getComponent(ref, TransformComponent.getComponentType())?.position ?: return false
        val area = obj.targetLocation
        val nearArea = LocationArea(
            area.x,
            area.y,
            area.z,
            area.radius.coerceAtLeast(0.0) + QuestLocationSystem.NEAR_AREA_BUFFER
        )
        return nearArea.contains(playerPos)
    }

    private fun ensureAttitudeProvider(store: Store<EntityStore>, ref: Ref<EntityStore>) {
        val world = store.externalData.world
        if (!registeredWorlds.add(world)) return

        val blackboard = store.getResource(Blackboard.getResourceType())
        val attitudeView = blackboard.getView(AttitudeView::class.java, ref, store)
        attitudeView.registerProvider(IAttitudeProvider.OVERRIDE_PRIORITY - 10) { npcRef, _, target, accessor ->
            val ownerComp = accessor.getComponent(npcRef, QuestSpawnedNpcComponent.componentType)
                ?: return@registerProvider null
            val targetPlayer = accessor.getComponent(target, PlayerRef.getComponentType())
                ?: return@registerProvider null
            if (targetPlayer.uuid.toString() != ownerComp.ownerUuid) Attitude.IGNORE else null
        }
    }

    fun spawnForQuest(playerRef: PlayerRef, quest: Quest, progress: ActiveQuestProgress? = null) {
        val objectives = quest.objectives.filterIsInstance<QuestObjective.KillEntity>()
        if (objectives.isEmpty()) return
        spawnObjectives(playerRef, quest, objectives, progress)
    }

    fun spawnForObjective(
        playerRef: PlayerRef,
        quest: Quest,
        obj: QuestObjective.KillEntity,
        progress: ActiveQuestProgress? = null
    ) {
        spawnObjectives(playerRef, quest, listOf(obj), progress)
    }

    private fun spawnObjectives(
        playerRef: PlayerRef,
        quest: Quest,
        objectives: List<QuestObjective.KillEntity>,
        progress: ActiveQuestProgress?
    ) {
        val ref = playerRef.reference ?: return
        if (!ref.isValid) return
        val store = ref.store
        val world = store.externalData.world
        val ownerUuid = playerRef.uuid.toString()
        val sessionId = playerSessions.computeIfAbsent(ownerUuid) { UUID.randomUUID().toString() }

        val task = Runnable {
            if (!ref.isValid) return@Runnable
            ensureAttitudeProvider(store, ref)
            val npcPlugin = NPCPlugin.get()

            for (obj in objectives) {
                val done = progress?.isObjectiveComplete(obj.id) == true
                if (done) continue
                if (!isPlayerNearObjective(store, ref, obj)) continue

                val remaining = obj.count - (progress?.getProgress(obj.id) ?: 0)
                if (remaining <= 0) continue

                val existing = countSpawnedForObjective(store, ownerUuid, quest.id, obj.id, sessionId) +
                    countPendingForObjective(ownerUuid, quest.id, obj.id, sessionId)
                val toSpawn = remaining - existing
                if (toSpawn <= 0) {
                    spawnedObjectives.add(objectiveKey(sessionId, quest.id, obj.id))
                    continue
                }

                val roleIndex = npcPlugin.getIndex(obj.targetEntity)
                if (roleIndex == AssetMapWithIndexes.NOT_FOUND) {
                    ThankmasQuests.LOGGER.at(Level.WARNING).log(
                        "Cannot spawn kill quest NPC '${obj.targetEntity}' for quest '${quest.id}': NPC role not found."
                    )
                    continue
                }

                val area = obj.targetLocation
                val radius = area.radius.coerceAtLeast(0.0)

                repeat(toSpawn) {
                    val spawnPos = if (radius > 0.0) {
                        val dist = radius * sqrt(Random.nextDouble())
                        val angle = Random.nextDouble() * 2.0 * Math.PI
                        Vector3d(
                            area.x + dist * cos(angle),
                            area.y,
                            area.z + dist * sin(angle)
                        )
                    } else {
                        Vector3d(area.x, area.y, area.z)
                    }

                    pendingSpawns.add(
                        PendingSpawn(
                            playerRef = playerRef,
                            ownerUuid = ownerUuid,
                            questId = quest.id,
                            objectiveId = obj.id,
                            sessionId = sessionId,
                            roleIndex = roleIndex,
                            spawnPos = spawnPos,
                            area = area,
                            targetWorld = world
                        )
                    )
                }
                spawnedObjectives.add(objectiveKey(sessionId, quest.id, obj.id))
            }
        }

        if (world.isInThread && !store.isProcessing) {
            task.run()
        } else {
            world.execute(task)
        }
    }

    fun processSpawnQueue(store: Store<EntityStore>) {
        if (pendingSpawns.isEmpty()) return
        val world = store.externalData.world
        val npcPlugin = NPCPlugin.get()
        var spawnedThisTick = 0

        val iterator = pendingSpawns.iterator()
        while (iterator.hasNext() && spawnedThisTick < SPAWNS_PER_TICK) {
            val item = iterator.next()
            if (item.targetWorld !== world) continue
            iterator.remove()

            if (playerSessions[item.ownerUuid] != item.sessionId) continue
            if (!spawnedObjectives.contains(objectiveKey(item.sessionId, item.questId, item.objectiveId))) continue

            val ref = item.playerRef.reference
            if (ref == null || !ref.isValid || ref.store !== store) continue

            ensureAttitudeProvider(store, ref)
            val radius = item.area.radius.coerceAtLeast(0.0)
            npcPlugin.spawnEntity(
                store,
                item.roleIndex,
                item.spawnPos,
                Rotation3f.IDENTITY,
                null,
                { _, holder, _ ->
                    holder.putComponent(
                        QuestSpawnedNpcComponent.componentType,
                        QuestSpawnedNpcComponent(
                            ownerUuid = item.ownerUuid,
                            questId = item.questId,
                            objectiveId = item.objectiveId,
                            sessionId = item.sessionId,
                            spawnX = item.spawnPos.x,
                            spawnY = item.spawnPos.y,
                            spawnZ = item.spawnPos.z,
                            centerX = item.area.x,
                            centerY = item.area.y,
                            centerZ = item.area.z,
                            radius = radius
                        )
                    )
                },
                { _, npcEntityRef, _ ->
                    QuestNpcVisibilitySystem.trackNpc(npcEntityRef, item.ownerUuid)
                }
            )
            spawnedThisTick++
        }
    }

    fun despawnForPlayer(store: Store<EntityStore>, ownerUuid: String, questId: String? = null) {
        pendingSpawns.removeIf {
            it.ownerUuid == ownerUuid && (questId == null || it.questId.equals(questId, ignoreCase = true))
        }
        val activeSession = playerSessions[ownerUuid]
        if (activeSession != null) {
            if (questId == null) {
                spawnedObjectives.removeIf { it.startsWith("$activeSession:") }
            } else {
                val prefix = "$activeSession:${questId.lowercase()}:"
                spawnedObjectives.removeIf { it.startsWith(prefix) }
            }
        }
        val world = store.externalData.world
        val task = Runnable {
            val toRemove = mutableListOf<Ref<EntityStore>>()
            store.forEachChunk(Query.and(QuestSpawnedNpcComponent.componentType), BiConsumer { chunk, _ ->
                for (i in 0 until chunk.size()) {
                    val comp = chunk.getComponent(i, QuestSpawnedNpcComponent.componentType) ?: continue
                    if (comp.ownerUuid == ownerUuid &&
                        (questId == null || comp.questId.equals(questId, ignoreCase = true))
                    ) {
                        val entityRef = chunk.getReferenceTo(i)
                        if (entityRef.isValid) {
                            toRemove.add(entityRef)
                        }
                    }
                }
            })
            for (entityRef in toRemove) {
                QuestNpcVisibilitySystem.untrackNpc(entityRef)
                if (entityRef.isValid) {
                    store.removeEntity(entityRef, RemoveReason.REMOVE)
                }
            }
        }

        if (world.isInThread && !store.isProcessing) {
            task.run()
        } else {
            world.execute(task)
        }
    }

    fun reconcileSpawnedForObjective(
        store: Store<EntityStore>,
        playerRef: PlayerRef,
        quest: Quest,
        obj: QuestObjective.KillEntity,
        progress: ActiveQuestProgress
    ) {
        val ownerUuid = playerRef.uuid.toString()
        val sessionId = playerSessions[ownerUuid] ?: return
        if (!spawnedObjectives.contains(objectiveKey(sessionId, quest.id, obj.id))) return

        val remaining = obj.count - progress.getProgress(obj.id)
        if (remaining <= 0) return

        val alive = countSpawnedForObjective(store, ownerUuid, quest.id, obj.id, sessionId) +
            countPendingForObjective(ownerUuid, quest.id, obj.id, sessionId)
        val missing = remaining - alive
        if (missing > 0) {
            QuestManager.advanceObjective(playerRef, quest.id, obj.id, missing)
        }
    }

    private fun countPendingForObjective(
        ownerUuid: String,
        questId: String,
        objectiveId: String,
        sessionId: String
    ): Int {
        var count = 0
        for (item in pendingSpawns) {
            if (item.ownerUuid == ownerUuid &&
                item.sessionId == sessionId &&
                item.questId.equals(questId, ignoreCase = true) &&
                item.objectiveId.equals(objectiveId, ignoreCase = true)
            ) {
                count++
            }
        }
        return count
    }

    private fun countSpawnedForObjective(
        store: Store<EntityStore>,
        ownerUuid: String,
        questId: String,
        objectiveId: String,
        sessionId: String
    ): Int {
        var count = 0
        store.forEachChunk(Query.and(QuestSpawnedNpcComponent.componentType), BiConsumer { chunk, _ ->
            for (i in 0 until chunk.size()) {
                if (chunk.getComponent(i, DeathComponent.getComponentType()) != null) continue
                val comp = chunk.getComponent(i, QuestSpawnedNpcComponent.componentType) ?: continue
                if (comp.ownerUuid == ownerUuid &&
                    comp.sessionId == sessionId &&
                    comp.questId.equals(questId, ignoreCase = true) &&
                    comp.objectiveId.equals(objectiveId, ignoreCase = true)
                ) {
                    count++
                }
            }
        })
        return count
    }
}
