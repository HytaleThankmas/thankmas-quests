package dev.rm20.thankmasquests.hud

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.protocol.packets.interface_.CustomHud
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud
import com.hypixel.hytale.server.core.ui.Anchor
import com.hypixel.hytale.server.core.ui.Value
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.player.ActiveQuestProgress
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestRegistry
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class QuestHud(
    playerRef: PlayerRef,
    private val quest: Quest,
    private val progress: ActiveQuestProgress,
    private val filterObjectiveIds: Set<String>? = null
) : CustomUIHud(playerRef, KEY, 10) {

    private data class TemporaryHudOverride(
        val questId: String,
        val objectiveIds: MutableSet<String>,
        var revertFuture: ScheduledFuture<*>? = null
    )

    companion object {
        const val KEY = "ThankmasQuestHud"
        private const val AUTO_HIDE_DELAY_MS = 5 * 60 * 1000L
        private const val TEMP_OVERRIDE_DELAY_MS = 10_000L

        private val hideScheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "ThankmasQuestHud-AutoHide").apply { isDaemon = true }
        }
        private val pendingHides = ConcurrentHashMap<UUID, ScheduledFuture<*>>()
        private val temporaryOverrides = ConcurrentHashMap<UUID, TemporaryHudOverride>()

        fun clearTimer(playerUuid: UUID) {
            pendingHides.remove(playerUuid)?.cancel(false)
            temporaryOverrides.remove(playerUuid)?.revertFuture?.cancel(false)
        }

        fun clearTemporaryOverride(playerUuid: UUID) {
            temporaryOverrides.remove(playerUuid)?.revertFuture?.cancel(false)
        }

        fun onObjectiveUpdated(ref: Ref<EntityStore>, questId: String, objectiveId: String) {
            if (!ref.isValid) return
            val store = ref.store
            val playerRef = store.getComponent(ref, PlayerRef.getComponentType()) ?: return
            val comp = store.getComponent(ref, PlayerQuestComponent.componentType) ?: return
            val trackedProgress = comp.getTrackedQuest()

            if (trackedProgress != null && trackedProgress.questId.equals(questId, ignoreCase = true)) {
                updateForPlayer(ref)
                return
            }

            val uuid = playerRef.uuid
            val existing = temporaryOverrides[uuid]
            if (existing != null && !existing.questId.equals(questId, ignoreCase = true)) {
                // If 2 untracked quests update, only show the first one.
                return
            }

            val override = existing ?: TemporaryHudOverride(
                questId = questId,
                objectiveIds = ConcurrentHashMap.newKeySet()
            ).also { temporaryOverrides[uuid] = it }

            override.objectiveIds.add(objectiveId.lowercase())
            override.revertFuture?.cancel(false)
            lateinit var future: ScheduledFuture<*>
            future = hideScheduler.schedule({
                val current = temporaryOverrides[uuid]
                if (current !== override || current.revertFuture !== future) return@schedule
                temporaryOverrides.remove(uuid, override)
                if (!ref.isValid) return@schedule
                ref.store.externalData.world.execute {
                    if (ref.isValid) {
                        updateForPlayer(ref)
                    }
                }
            }, TEMP_OVERRIDE_DELAY_MS, TimeUnit.MILLISECONDS)
            override.revertFuture = future

            updateForPlayer(ref)
        }

        private fun resetAutoHideTimer(playerRef: PlayerRef, ref: Ref<EntityStore>) {
            val uuid = playerRef.uuid
            pendingHides.remove(uuid)?.cancel(false)
            lateinit var future: ScheduledFuture<*>
            future = hideScheduler.schedule({
                pendingHides.remove(uuid, future)
                if (!ref.isValid) return@schedule
                val world = ref.store.externalData.world
                world.execute {
                    if (ref.isValid) {
                        hideForPlayer(playerRef)
                    }
                }
            }, AUTO_HIDE_DELAY_MS, TimeUnit.MILLISECONDS)
            pendingHides[uuid] = future
        }

        fun updateForPlayer(pRef: PlayerRef) {
            val ref = pRef.reference

            if (ref != null) {
                updateForPlayer(ref)
            }
        }

        fun updateForPlayer(ref: Ref<EntityStore>) {
            val playerRef = ref.store.getComponent(ref, PlayerRef.getComponentType()) ?: return

            val store = ref.store
            val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
            val player = store.getComponent(ref, Player.getComponentType())
                ?: store.getComponent(ref, Player.getComponentType())

            val override = temporaryOverrides[playerRef.uuid]
            val overrideProgress = override?.let { comp?.getActiveQuest(it.questId) }
            if (override != null && overrideProgress == null) {
                clearTemporaryOverride(playerRef.uuid)
            }

            val displayedProgress = overrideProgress ?: comp?.getTrackedQuest()
            if (displayedProgress == null) {
                hideForPlayer(playerRef)
                return
            }

            val quest = QuestRegistry.getQuest(displayedProgress.questId)
            if (quest == null) {
                hideForPlayer(playerRef)
                return
            }

            val filterIds = if (overrideProgress != null) override.objectiveIds else null
            val hud = QuestHud(playerRef, quest, displayedProgress, filterIds)
            if (player != null) {
                player.hudManager.addCustomHud(playerRef, hud)
            } else {
                hud.show()
            }
            resetAutoHideTimer(playerRef, ref)
        }


        fun hideForPlayer(playerRef: PlayerRef) {
            clearTimer(playerRef.uuid)
            val ref = playerRef.reference ?: return
            val player = ref.store.getComponent(ref, Player.getComponentType())

            if (player != null) {
                player.hudManager.removeCustomHud(playerRef, KEY)
            } else {
                playerRef.packetHandler.writeNoCache(CustomHud(KEY, 0, true, null))
            }
        }
    }

    override fun build(commandBuilder: UICommandBuilder) {
        commandBuilder.append("Quests/QuestHud.ui")
        commandBuilder.set("#QuestTitle.Text", quest.title)

        var totalObjectivesHeight = 0
        val displayedObjectives = if (filterObjectiveIds.isNullOrEmpty()) {
            quest.objectives
        } else {
            quest.objectives.filter { filterObjectiveIds.contains(it.id.lowercase()) }
                .ifEmpty { quest.objectives }
        }

        for ((index, obj) in displayedObjectives.withIndex()) {
            commandBuilder.append("#ObjectiveList", "Quests/QuestObjectiveSlot.ui")
            val selector = "#ObjectiveList[$index]"

            val isComplete = progress.isObjectiveComplete(obj.id)
            val current = progress.getProgress(obj.id)
            val statusText = if (isComplete) "[X]" else "[ ]"
            val color = if (isComplete) "#7FD08F" else "#E9EEF5"
            val countStr = if (obj.count > 1 || obj is dev.rm20.thankmasquests.quest.QuestObjective.GatherItem) " ($current/${obj.count})" else ""
            val objectiveText = "${obj.description}$countStr"
            val estimatedLines = ((objectiveText.length + 31) / 32).coerceAtLeast(1)
            val rowHeight = maxOf(26, estimatedLines * 18 + 8)
            totalObjectivesHeight += rowHeight

            commandBuilder.set("$selector #ObjectiveStatus.Text", statusText)
            commandBuilder.set("$selector #ObjectiveStatus.Style.TextColor", color)
            commandBuilder.set("$selector #ObjectiveText.Text", objectiveText)
            commandBuilder.set("$selector #ObjectiveText.Style.TextColor", color)
            if (rowHeight > 26) {
                commandBuilder.setObject("$selector.Anchor", Anchor().apply {
                    setHeight(Value.of(rowHeight))
                })
                commandBuilder.setObject("$selector #ObjectiveText.Anchor", Anchor().apply {
                    setLeft(Value.of(10))
                    setWidth(Value.of(272))
                    setHeight(Value.of(rowHeight))
                })
            }
            commandBuilder.set("$selector #CheckOn.Visible", isComplete)
            commandBuilder.set("$selector #CheckOff.Visible", !isComplete)
        }

        val allDone = progress.isAllObjectivesComplete(quest)
        val height = 32 + 16 + 30 + 8 + 8 + totalObjectivesHeight + (if (allDone) 30 else 0)
        commandBuilder.setObject("#QuestHudContainer.Anchor", Anchor().apply {
            setRight(Value.of(20))
            setTop(Value.of(70))
            setWidth(Value.of(340))
            setHeight(Value.of(height))
        })
        if (allDone) {
            val turnInTarget = quest.getEffectiveTurnInNpc()
            commandBuilder.set("#QuestStatus.Visible", true)
            commandBuilder.set("#QuestStatus.Text", "READY: Return to $turnInTarget")
        } else {
            commandBuilder.set("#QuestStatus.Visible", false)
        }
    }
}
