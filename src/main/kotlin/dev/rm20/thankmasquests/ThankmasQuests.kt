package dev.rm20.thankmasquests

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent
import com.hypixel.hytale.assetstore.event.RemovedAssetsEvent
import com.hypixel.hytale.logger.HytaleLogger
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent
import com.hypixel.hytale.server.core.event.events.player.PlayerInteractEvent
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent
import com.hypixel.hytale.server.core.plugin.JavaPlugin
import com.hypixel.hytale.server.core.plugin.JavaPluginInit
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.Universe
import dev.rm20.anglersalmanac.IEvents.LootCaughtEvent
import dev.rm20.thankmasquests.assets.QuestAsset
import dev.rm20.thankmasquests.assets.registerAssets
import dev.rm20.thankmasquests.commands.QuestCommand
import dev.rm20.thankmasquests.hud.QuestHud
import dev.rm20.thankmasquests.integration.AnglersAlmanacIntegration
import dev.rm20.thankmasquests.integration.PlayerHuntIntegration
import dev.rm20.thankmasquests.integration.VaultDialogueIntegration
import dev.rm20.thankmasquests.integration.VaultShopIntegration
import dev.rm20.thankmasquests.page.QuestLogPage
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestKillSpawner
import dev.rm20.thankmasquests.quest.QuestRegistry
import dev.rm20.thankmasquests.quest.QuestSpawnedNpcComponent
import dev.rm20.thankmasquests.systems.QuestGatherSystem
import dev.rm20.thankmasquests.systems.QuestInteractionListener
import dev.rm20.thankmasquests.systems.QuestKillSystem
import dev.rm20.thankmasquests.systems.QuestLocationSystem
import dev.rm20.thankmasquests.systems.QuestNpcDamageFilterSystem
import dev.rm20.thankmasquests.systems.QuestNpcLeashSystem
import dev.rm20.thankmasquests.systems.QuestNpcVisibilitySystem
import java.util.logging.Level

class ThankmasQuests(init: JavaPluginInit) : JavaPlugin(init) {

    companion object {
        val LOGGER: HytaleLogger = HytaleLogger.forEnclosingClass()
    }

    override fun setup() {
        LOGGER.at(Level.INFO).log("Setting up Thankmas Quests...")
        registerAssets()

        PlayerQuestComponent.componentType = entityStoreRegistry.registerComponent(
            PlayerQuestComponent::class.java, "thankmasquests:player_quests", PlayerQuestComponent.CODEC
        )
        QuestSpawnedNpcComponent.componentType = entityStoreRegistry.registerComponent(
            QuestSpawnedNpcComponent::class.java, "thankmasquests:quest_spawned_npc", QuestSpawnedNpcComponent.CODEC
        )

        entityStoreRegistry.registerSystem(QuestLocationSystem())
        entityStoreRegistry.registerSystem(QuestKillSystem())
        entityStoreRegistry.registerSystem(QuestGatherSystem())
        entityStoreRegistry.registerSystem(QuestNpcVisibilitySystem())
        entityStoreRegistry.registerSystem(QuestNpcDamageFilterSystem())
        entityStoreRegistry.registerSystem(QuestNpcLeashSystem())

        commandRegistry.registerCommand(QuestCommand())

        registerInputAction(PlayerInputActionEvent.Started::class.java, "ThankmasQuests_QuestLog") { event ->
            val ref = event.playerRef
            if (!ref.isValid) return@registerInputAction
            event.player.pageManager.openCustomPage(ref, ref.store, QuestLogPage(event.playerRefComponent))
        }


        eventRegistry.registerGlobal(PlayerInteractEvent::class.java) { event ->
            QuestInteractionListener.onPlayerInteract(event)
        }

        try {
            eventRegistry.registerGlobal(LootCaughtEvent::class.java) { event ->
                AnglersAlmanacIntegration.onLootCaught(event)
            }
        } catch (_: Throwable) {
        }

        eventRegistry.registerGlobal(PlayerReadyEvent::class.java) { event ->
            try {
                val ref = event.player.reference
                if (ref != null) {
                    val store = ref.store
                    val pRef = store.getComponent(ref, PlayerRef.getComponentType())
                    if (pRef != null) {
                        try {
                            AnglersAlmanacIntegration.syncForPlayer(pRef, notify = false)
                        } catch (_: Throwable) {
                        }
                    }
                    QuestHud.updateForPlayer(ref)
                    val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
                    if (pRef != null) {
                        QuestKillSpawner.startSession(pRef.uuid.toString())
                        if (comp != null) {
                            for ((questId, progress) in comp.getActiveQuestEntries()) {
                                val quest = QuestRegistry.getQuest(questId) ?: continue
                                QuestKillSpawner.spawnForQuest(pRef, quest, progress)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        eventRegistry.registerGlobal(PlayerDisconnectEvent::class.java) { event ->
            try {
                val pRef = event.playerRef
                val uuid = pRef.uuid.toString()
                QuestKillSpawner.endSession(uuid)
                QuestNpcVisibilitySystem.evictCachedUuid(pRef.uuid)
                QuestHud.clearTimer(pRef.uuid)

                val ref = pRef.reference
                if (ref != null && ref.isValid) {
                    QuestKillSpawner.despawnForPlayer(ref.store, uuid)
                } else {
                    for (world in Universe.get().worlds.values) {
                        QuestKillSpawner.despawnForPlayer(world.entityStore.store, uuid)
                    }
                }
            } catch (_: Exception) {
            }
        }

        // When an quest item is edited reload the quest
        eventRegistry.register(LoadedAssetsEvent::class.java, QuestAsset::class.java) { event ->
            LOGGER.at(Level.INFO).log("Reloading quests from LoadedAssetsEvent (${event.loadedAssets.size} loaded)...")
            for ((id, asset) in event.loadedAssets) {
                try {
                    val quest = Quest.fromAsset(id as String, asset as QuestAsset)
                    QuestRegistry.register(quest)
                } catch (e: Exception) {
                    LOGGER.at(Level.SEVERE).log("Failed to load quest asset '$id': ${e.message}")
                }
            }
            VaultDialogueIntegration.registerQuestActions()
        }

        eventRegistry.register(RemovedAssetsEvent::class.java, QuestAsset::class.java) { event ->
            for (id in event.removedAssets) {
                QuestRegistry.unregister(id as String)
            }
        }

        LOGGER.at(Level.INFO).log("Thankmas Quests setup complete.")
    }

    override fun start() {
        LOGGER.at(Level.INFO).log("Starting Thankmas Quests...")
        QuestRegistry.loadFromAssets()
        try {
            PlayerHuntIntegration.registerQuest()
            AnglersAlmanacIntegration.registerQuest()
        } catch (_: Throwable) {
        }
        VaultDialogueIntegration.registerActions()
        VaultShopIntegration.registerShopHooks()
        LOGGER.at(Level.INFO)
            .log("Thankmas Quests started successfully with ${QuestRegistry.getAllQuests().size} quests.")
    }

    override fun shutdown() {
        LOGGER.at(Level.INFO).log("Shutting down Thankmas Quests...")
        QuestRegistry.clear()
    }


}
