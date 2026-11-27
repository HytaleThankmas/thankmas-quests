package dev.rm20.thankmasquests

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent
import com.hypixel.hytale.assetstore.event.RemovedAssetsEvent
import com.hypixel.hytale.logger.HytaleLogger
import com.hypixel.hytale.server.core.event.events.player.PlayerInteractEvent
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent
import com.hypixel.hytale.server.core.plugin.JavaPlugin
import com.hypixel.hytale.server.core.plugin.JavaPluginInit
import dev.rm20.thankmasquests.assets.QuestAsset
import dev.rm20.thankmasquests.assets.registerAssets
import dev.rm20.thankmasquests.commands.QuestCommand
import dev.rm20.thankmasquests.hud.QuestHud
import dev.rm20.thankmasquests.integration.VaultDialogueIntegration
import dev.rm20.thankmasquests.integration.VaultShopIntegration
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestRegistry
import dev.rm20.thankmasquests.systems.QuestGatherSystem
import dev.rm20.thankmasquests.systems.QuestInteractionListener
import dev.rm20.thankmasquests.systems.QuestKillSystem
import dev.rm20.thankmasquests.systems.QuestLocationSystem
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

        entityStoreRegistry.registerSystem(QuestLocationSystem())
        entityStoreRegistry.registerSystem(QuestKillSystem())
        entityStoreRegistry.registerSystem(QuestGatherSystem())

        commandRegistry.registerCommand(QuestCommand())


        eventRegistry.registerGlobal(PlayerInteractEvent::class.java) { event ->
            QuestInteractionListener.onPlayerInteract(event)
        }

        eventRegistry.registerGlobal(PlayerReadyEvent::class.java) { event ->
            try {
                val ref = event.player.reference
                if (ref != null) {
                    QuestHud.updateForPlayer(ref)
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
