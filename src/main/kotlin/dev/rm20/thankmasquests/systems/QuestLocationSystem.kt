package dev.rm20.thankmasquests.systems

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.tick.TickingSystem
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.LocationArea
import dev.rm20.thankmasquests.quest.QuestKillSpawner
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry
import dev.rm20.thankmasquests.quest.QuestSpawnedNpcComponent
import dev.rm20.thankmasvault.weapon.WeaponLoadoutService
import org.joml.Vector3d
import java.util.concurrent.ConcurrentHashMap
import java.util.function.BiConsumer

class QuestLocationSystem : TickingSystem<EntityStore>() {

    companion object {
        private val PLAYER_QUEST_TYPE = PlayerQuestComponent.componentType
        private val TRANSFORM_TYPE = TransformComponent.getComponentType()
        private val PLAYER_REF_TYPE = PlayerRef.getComponentType()

        private val QUERY: Query<EntityStore> by lazy {
            Query.and(PLAYER_QUEST_TYPE, TRANSFORM_TYPE, PLAYER_REF_TYPE)
        }

        // Check every 1s
        private const val CHECK_INTERVAL = 1f
        const val NEAR_AREA_BUFFER = 85.0
        private const val NEAR_NPC_DISTANCE_SQ = 50.0 * 50.0
        private const val WEAPON_REMOVAL_DELAY_MS = 5_000L

        private val pendingWeaponRemoval = ConcurrentHashMap<String, Long>()
    }

    private fun handleWeaponSync(
        ref: Ref<EntityStore>,
        store: Store<EntityStore>,
        playerRef: PlayerRef,
        shouldHaveWeapon: Boolean
    ) {
        val uuid = playerRef.uuid.toString()
        if (shouldHaveWeapon) {
            pendingWeaponRemoval.remove(uuid)
            WeaponLoadoutService.syncPlayerWeapon(ref, store, shouldHaveWeapon = true)
            return
        }

        if (!WeaponLoadoutService.hasAnyLoadoutWeapon(ref, store)) {
            pendingWeaponRemoval.remove(uuid)
            return
        }

        val now = System.currentTimeMillis()
        val removeAt = pendingWeaponRemoval[uuid]
        if (removeAt == null) {
            pendingWeaponRemoval[uuid] = now + WEAPON_REMOVAL_DELAY_MS
            playerRef.sendMessage(
                Message.raw("You left the quest area. Your quest weapon will be removed in 5 seconds.").color("#FFAA00")
            )
        } else if (now >= removeAt) {
            pendingWeaponRemoval.remove(uuid)
            WeaponLoadoutService.syncPlayerWeapon(ref, store, shouldHaveWeapon = false)
        }
    }

    private var timeSinceLastCheck = 0f

    override fun tick(dt: Float, systemIndex: Int, store: Store<EntityStore>) {
        QuestKillSpawner.processSpawnQueue(store)

        timeSinceLastCheck += dt
        if (timeSinceLastCheck < CHECK_INTERVAL) return
        timeSinceLastCheck = 0f

        val npcPositionsByOwner = HashMap<String, MutableList<Vector3d>>()
        store.forEachChunk(
            Query.and(QuestSpawnedNpcComponent.componentType, TRANSFORM_TYPE),
            BiConsumer { chunk, _ ->
                for (i in 0 until chunk.size()) {
                    if (chunk.getComponent(i, DeathComponent.getComponentType()) != null) continue
                    val npcComp = chunk.getComponent(i, QuestSpawnedNpcComponent.componentType) ?: continue
                    val npcTransform = chunk.getComponent(i, TRANSFORM_TYPE) ?: continue
                    npcPositionsByOwner.getOrPut(npcComp.ownerUuid) { mutableListOf() }
                        .add(npcTransform.position)
                }
            }
        )

        val deferredActions = mutableListOf<() -> Unit>()

        store.forEachChunk(QUERY, BiConsumer { chunk, _ ->
            val size = chunk.size()
            for (i in 0 until size) {
                val ref = chunk.getReferenceTo(i)
                if (!ref.isValid) continue

                val questComp = chunk.getComponent(i, PLAYER_QUEST_TYPE) ?: continue
                val transform = chunk.getComponent(i, TRANSFORM_TYPE) ?: continue
                val playerRef = chunk.getComponent(i, PLAYER_REF_TYPE) ?: continue

                if (questComp.activeQuests.isEmpty()) {
                    deferredActions.add {
                        if (ref.isValid) {
                            handleWeaponSync(ref, store, playerRef, shouldHaveWeapon = false)
                        }
                    }
                    continue
                }

                val playerPos = transform.position
                val playerUuid = playerRef.uuid.toString()
                var nearKillQuestOrNpc = false

                for ((questId, progress) in questComp.getActiveQuestEntries()) {
                    val quest = QuestRegistry.getQuest(questId) ?: continue

                    for (obj in quest.objectives) {
                        if (obj is QuestObjective.GoToLocation && !progress.isObjectiveComplete(obj.id)) {
                            if (obj.area.contains(playerPos)) {
                                deferredActions.add {
                                    QuestManager.advanceObjective(playerRef, quest.id, obj.id, 1)
                                }
                            }
                        } else if (obj is QuestObjective.KillEntity && !progress.isObjectiveComplete(obj.id)) {
                            val area = obj.targetLocation
                            val nearArea = LocationArea(
                                area.x,
                                area.y,
                                area.z,
                                area.radius.coerceAtLeast(0.0) + NEAR_AREA_BUFFER
                            )
                            if (nearArea.contains(playerPos)) {
                                nearKillQuestOrNpc = true
                                if (QuestKillSpawner.isObjectiveSpawned(playerUuid, quest.id, obj.id)) {
                                    deferredActions.add {
                                        QuestKillSpawner.reconcileSpawnedForObjective(store, playerRef, quest, obj, progress)
                                    }
                                } else {
                                    deferredActions.add {
                                        QuestKillSpawner.spawnForObjective(playerRef, quest, obj, progress)
                                    }
                                }
                            }
                        }
                    }
                }

                if (!nearKillQuestOrNpc && QuestManager.getActiveKillQuest(questComp) != null) {
                    val npcs = npcPositionsByOwner[playerUuid]
                    if (npcs != null) {
                        nearKillQuestOrNpc = npcs.any { npcPos ->
                            val dx = npcPos.x - playerPos.x
                            val dy = npcPos.y - playerPos.y
                            val dz = npcPos.z - playerPos.z
                            dx * dx + dy * dy + dz * dz <= NEAR_NPC_DISTANCE_SQ
                        }
                    }
                }

                val shouldHaveWeapon = nearKillQuestOrNpc
                deferredActions.add {
                    if (ref.isValid) {
                        handleWeaponSync(ref, store, playerRef, shouldHaveWeapon = shouldHaveWeapon)
                    }
                }
            }
        })

        for (action in deferredActions) {
            action()
        }
    }
}
