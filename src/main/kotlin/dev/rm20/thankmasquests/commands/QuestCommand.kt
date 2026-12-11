package dev.rm20.thankmasquests.commands

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.command.system.AbstractCommand
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.ThankmasQuests.Companion.recordQuestReset
import dev.rm20.thankmasquests.hud.QuestHud
import dev.rm20.thankmasquests.integration.AnglersAlmanacIntegration
import dev.rm20.thankmasquests.page.QuestLogPage
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.QuestKillSpawner
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestRegistry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CompletableFuture
import javax.annotation.Nonnull

class QuestCommand : AbstractCommandCollection("quest", "Quest management and quest log") {

    init {
        addAliases("quests", "q")
        requireNoPermission()

        addSubCommand(LogSubCommand())
        addSubCommand(ListSubCommand())
        addSubCommand(InfoSubCommand())
        addSubCommand(TrackSubCommand())
        addSubCommand(StartSubCommand())
        addSubCommand(AbandonSubCommand())
        addSubCommand(CompleteSubCommand())
        addSubCommand(ResetSubCommand())
        addSubCommand(FishSubCommand())
    }

    private class LogSubCommand : AbstractPlayerCommand("log", "Open the quest log") {
        init {
            requireNoPermission()
        }

        override fun execute(
            @Nonnull context: CommandContext,
            @Nonnull store: Store<EntityStore>,
            @Nonnull ref: Ref<EntityStore>,
            @Nonnull playerRef: PlayerRef,
            @Nonnull world: World
        ) {
            val player = store.getComponent(ref, Player.getComponentType()) ?: return
            player.pageManager.openCustomPage(ref, store, QuestLogPage(playerRef))
        }
    }

    private class AbandonSubCommand : AbstractPlayerCommand("abandon", "Abandon an active quest") {
        private val questIdArg = withOptionalArg("questId", "ID of the quest to abandon", ArgTypes.STRING)

        init {
            requireNoPermission()
        }

        override fun execute(
            @Nonnull context: CommandContext,
            @Nonnull store: Store<EntityStore>,
            @Nonnull ref: Ref<EntityStore>,
            @Nonnull playerRef: PlayerRef,
            @Nonnull world: World
        ) {
            val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
            if (comp == null || comp.activeQuests.isEmpty()) {
                context.sendMessage(
                    Message.raw("You do not have any active quests to abandon.").color("#FF5555")
                )
                return
            }

            val requestedId = questIdArg.get(context)?.trim()
            val targetId = if (!requestedId.isNullOrEmpty()) {
                if (!comp.hasActiveQuest(requestedId)) {
                    context.sendMessage(
                        Message.raw("You do not have active quest '$requestedId'.").color("#FF5555")
                    )
                    return
                }
                requestedId
            } else {
                comp.getTrackedQuest()?.questId ?: comp.getActiveQuestEntries().firstOrNull()?.first
            }

            if (targetId == null) {
                context.sendMessage(
                    Message.raw("Specify a quest ID to abandon: /quest abandon <questId>").color("#FFAA00")
                )
                return
            }
            QuestManager.abandonQuest(playerRef, targetId)
        }
    }

    private class TrackSubCommand : AbstractPlayerCommand("track", "Track an active quest on your HUD") {
        private val questIdArg = withOptionalArg("questId", "ID of the quest to track (or 'none' to hide)", ArgTypes.STRING)

        init {
            requireNoPermission()
        }

        override fun execute(
            @Nonnull context: CommandContext,
            @Nonnull store: Store<EntityStore>,
            @Nonnull ref: Ref<EntityStore>,
            @Nonnull playerRef: PlayerRef,
            @Nonnull world: World
        ) {
            val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
            val requestedId = questIdArg.get(context)?.trim()

            if (requestedId.isNullOrEmpty()) {
                val tracked = comp?.getTrackedQuest()
                if (tracked == null) {
                    context.sendMessage(
                        Message.raw("You are not currently tracking any quest. Use /quest track <id>.").color("#FFAA00")
                    )
                } else {
                    val title = QuestRegistry.getQuest(tracked.questId)?.title ?: tracked.questId
                    context.sendMessage(
                        Message.raw("Currently tracking: $title (${tracked.questId})").color("#55FF55")
                    )
                }
                return
            }

            if (requestedId.equals("none", ignoreCase = true) || requestedId.equals("clear", ignoreCase = true)) {
                QuestManager.trackQuest(playerRef, null)
                context.sendMessage(Message.raw("Quest HUD hidden.").color("#FFAA00"))
                return
            }

            if (QuestManager.trackQuest(playerRef, requestedId)) {
                val title = QuestRegistry.getQuest(requestedId)?.title ?: requestedId
                context.sendMessage(Message.raw("Now tracking '$title' on your HUD.").color("#55FF55"))
            } else {
                context.sendMessage(
                    Message.raw("You do not have active quest '$requestedId'.").color("#FF5555")
                )
            }
        }
    }

    private class ListSubCommand : AbstractPlayerCommand("list", "View your active and completed quests") {
        init {
            requireNoPermission()
        }

        override fun execute(
            @Nonnull context: CommandContext,
            @Nonnull store: Store<EntityStore>,
            @Nonnull ref: Ref<EntityStore>,
            @Nonnull playerRef: PlayerRef,
            @Nonnull world: World
        ) {
            val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
            if (comp == null || comp.activeQuests.isEmpty()) {
                context.sendMessage(
                    Message.raw("[Quests] You have no active quests! Speak with NPCs in the world to find quests.")
                        .color("#FFCC00")
                )
                if (comp != null && comp.completedQuests.isNotEmpty()) {
                    context.sendMessage(
                        Message.raw("Completed quests: ").color("#AAAAAA")
                            .insert(Message.raw("${comp.completedQuests.size}").color("#55FF55"))
                    )
                }
                return
            }

            val trackedId = comp.getTrackedQuest()?.questId
            val msg = Message.raw("=== Active Quests ===\n").color("#FFAA00").bold(true)
            for ((questId, progress) in comp.getActiveQuestEntries()) {
                val q = QuestRegistry.getQuest(questId)
                val title = q?.title ?: questId
                val ready = q != null && progress.isAllObjectivesComplete(q)
                val isTracked = trackedId != null && trackedId.equals(questId, ignoreCase = true)
                val trackedTag = if (isTracked) " [Tracked]" else ""
                val statusMsg = if (ready) {
                    Message.raw(" [Ready to Turn In]").color("#55FF55")
                } else {
                    Message.raw(" [In Progress]").color("#FFCC00")
                }

                msg.insert(Message.raw("- $title ").color("#FFFF55"))
                    .insert(Message.raw("(ID: $questId)").color("#AAAAAA"))
                    .insert(statusMsg)
                if (trackedTag.isNotEmpty()) {
                    msg.insert(Message.raw(trackedTag).color("#55FFFF"))
                }
                msg.insert(Message.raw("\n"))
            }
            msg.insert(
                Message.raw("Tip: Use /quest track <id> to change your HUD quest, or /quest info <id> for details.")
                    .color("#AAAAAA")
            )
            context.sendMessage(msg)
        }
    }

    private class InfoSubCommand :
        AbstractPlayerCommand("info", "View detailed objective progress for an active quest") {

        private val questIdArg = withOptionalArg("questId", "ID of the quest", ArgTypes.STRING)

        init {
            requireNoPermission()
        }

        override fun execute(
            @Nonnull context: CommandContext,
            @Nonnull store: Store<EntityStore>,
            @Nonnull ref: Ref<EntityStore>,
            @Nonnull playerRef: PlayerRef,
            @Nonnull world: World
        ) {
            val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
            val requestedId = questIdArg.get(context)?.trim()
            val progress = if (!requestedId.isNullOrEmpty()) {
                comp?.getActiveQuest(requestedId)
            } else {
                comp?.getTrackedQuest() ?: comp?.activeQuests?.values?.firstOrNull()
            }

            if (progress == null) {
                val msg = if (!requestedId.isNullOrEmpty()) {
                    "You do not have active quest '$requestedId'."
                } else {
                    "You do not have an active quest."
                }
                context.sendMessage(Message.raw(msg).color("#FF5555"))
                return
            }

            val quest = QuestRegistry.getQuest(progress.questId)
            if (quest == null) {
                context.sendMessage(
                    Message.raw("Your active quest ('${progress.questId}') no longer exists in the registry.")
                        .color("#FF5555")
                )
                return
            }

            val startedStr = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(progress.startedAt))

            val msg = Message.raw("=== ${quest.title} ===\n").color("#FFAA00").bold(true)
                .insert(Message.raw("${quest.description}\n").color("#AAAAAA"))
                .insert(Message.raw("Started: $startedStr\n\n").color("#888888"))
                .insert(Message.raw("Objectives:\n").color("#FFCC00").bold(true))

            val missingFishByObjective = if (quest.id.equals(AnglersAlmanacIntegration.QUEST_ID, ignoreCase = true)) {
                runCatching { AnglersAlmanacIntegration.getMissingFishByObjective(playerRef) }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }

            for (obj in quest.objectives) {
                val done = progress.isObjectiveComplete(obj.id)
                val check = if (done) Message.raw("[X] ").color("#55FF55") else Message.raw("[ ] ").color("#888888")
                val countText = if (obj.count > 1) {
                    val current = progress.getProgress(obj.id)
                    " ($current/${obj.count})"
                } else ""

                val locText = if (obj.location != null) {
                    val area = obj.location!!
                    val name = area.name ?: "(${area.x.toInt()}, ${area.y.toInt()}, ${area.z.toInt()})"
                    " [@ $name]"
                } else ""

                msg.insert(check)
                    .insert(Message.raw("${obj.description}$countText").color("#FFFFFF"))

                if (locText.isNotEmpty()) {
                    msg.insert(Message.raw(locText).color("#55FFFF"))
                }
                msg.insert(Message.raw("\n"))

                val missing = missingFishByObjective[obj.id]
                if (!done && !missing.isNullOrEmpty()) {
                    msg.insert(Message.raw("    Missing: ").color("#AAAAAA"))
                        .insert(Message.raw("${missing.joinToString(", ")}\n").color("#FFCC88"))
                }
            }

            val rewardParts = mutableListOf<Message>()
            if (quest.rewards.coins > 0) {
                rewardParts.add(Message.raw("${quest.rewards.coins} Coins").color("#FFCC00"))
            }
            if (quest.rewards.items.isNotEmpty()) {
                rewardParts.add(Message.raw("${quest.rewards.items.size} Items").color("#55FFFF"))
            }

            if (rewardParts.isNotEmpty()) {
                msg.insert(Message.raw("\nRewards: ").color("#FFAA00").bold(true))
                for ((idx, part) in rewardParts.withIndex()) {
                    if (idx > 0) msg.insert(Message.raw(", ").color("#AAAAAA"))
                    msg.insert(part)
                }
            }

            context.sendMessage(msg)
        }
    }

    private class StartSubCommand : AbstractPlayerCommand("start", "Start a quest manually") {
        private val questIdArg = withRequiredArg("questId", "ID of the quest", ArgTypes.STRING)

        init {
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)
        }

        override fun execute(
            @Nonnull context: CommandContext,
            @Nonnull store: Store<EntityStore>,
            @Nonnull ref: Ref<EntityStore>,
            @Nonnull playerRef: PlayerRef,
            @Nonnull world: World
        ) {
            val questId = questIdArg.get(context).lowercase()
            val quest = QuestRegistry.getQuest(questId)
            if (quest == null) {
                context.sendMessage(Message.raw("Unknown quest ID '$questId'.").color("#FF5555"))
                return
            }

            QuestManager.startQuest(playerRef, quest.id)
        }
    }

    private class CompleteSubCommand : AbstractCommand("complete", "Admin command to complete a quest") {
        private val playerArg = withRequiredArg("player", "Target player", ArgTypes.PLAYER_REF)
        private val questIdArg = withRequiredArg("questId", "ID of the quest", ArgTypes.STRING)

        init {
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)
        }

        override fun execute(@Nonnull context: CommandContext): CompletableFuture<Void>? {
            val targetRef: PlayerRef = playerArg.get(context)
            val questId = questIdArg.get(context).lowercase()

            val ref = targetRef.reference
            if (ref == null || !ref.isValid) {
                context.sendMessage(Message.raw("Player is not in a valid world.").color("#FF5555"))
                return CompletableFuture.completedFuture(null)
            }

            val quest = QuestRegistry.getQuest(questId)
            if (quest == null) {
                context.sendMessage(Message.raw("Unknown quest ID '$questId'.").color("#FF5555"))
                return CompletableFuture.completedFuture(null)
            }

            val store = ref.store
            val world = store.externalData.world

            world.execute {
                val comp = QuestManager.ensureQuestComponent(ref, store)
                // Force all objectives completed
                val active = comp.getActiveQuest(quest.id)
                if (active != null) {
                    for (obj in quest.objectives) {
                        active.completeObjective(obj.id)
                    }
                } else {
                    comp.startQuest(quest)
                    val newActive = comp.getActiveQuest(quest.id)
                    for (obj in quest.objectives) {
                        newActive?.completeObjective(obj.id)
                    }
                }

                QuestManager.completeQuest(targetRef, quest.id)
                context.sendMessage(
                    Message.raw("Completed quest '${quest.title}' for ${targetRef.username}.").color("#55FF55")
                )
            }

            return CompletableFuture.completedFuture(null)
        }
    }

    private class ResetSubCommand : AbstractCommand("reset", "Admin command to reset quest progress for a player") {
        private val playerArg = withRequiredArg("player", "Target player", ArgTypes.PLAYER_REF)
        private val questIdArg = withRequiredArg("questId", "ID of the quest", ArgTypes.STRING)

        init {
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)
        }

        override fun execute(@Nonnull context: CommandContext): CompletableFuture<Void>? {
            val targetRef: PlayerRef = playerArg.get(context)
            val questId = questIdArg.get(context).lowercase()

            val ref = targetRef.reference ?: return CompletableFuture.completedFuture(null)
            val store = ref.store
            val world = store.externalData.world

            world.execute {
                val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
                if (comp != null) {
                    comp.resetQuest(questId)
                    recordQuestReset(
                        targetRef.uuid,
                        questId,
                        comp.trackedQuestId
                    )
                    QuestKillSpawner.despawnForPlayer(store, targetRef.uuid.toString(), questId)
                    QuestHud.updateForPlayer(targetRef)
                    context.sendMessage(
                        Message.raw("Reset quest '$questId' for ${targetRef.username}.").color("#55FF55")
                    )
                }
            }

            return CompletableFuture.completedFuture(null)
        }
    }

    private class FishSubCommand : AbstractPlayerCommand("fish", "View caught and missing fish per habitat") {
        private val habitatArg = withOptionalArg("habitat", "Filter by habitat name", ArgTypes.STRING)

        init {
            addAliases("missing", "missingfish")
            requireNoPermission()
        }

        override fun execute(
            @Nonnull context: CommandContext,
            @Nonnull store: Store<EntityStore>,
            @Nonnull ref: Ref<EntityStore>,
            @Nonnull playerRef: PlayerRef,
            @Nonnull world: World
        ) {
            val statuses = runCatching { AnglersAlmanacIntegration.getFishStatusByVolume(playerRef) }
                .getOrElse {
                    context.sendMessage(Message.raw("Angler's Almanac is not available.").color("#FF5555"))
                    return
                }

            if (statuses.isEmpty()) {
                context.sendMessage(Message.raw("No fishing habitat data is loaded yet.").color("#FFAA00"))
                return
            }

            val filter = habitatArg.get(context)?.trim()?.takeIf { it.isNotEmpty() }
            val filtered = if (filter != null) {
                statuses.filter {
                    it.displayName.contains(filter, ignoreCase = true) ||
                        it.volumeName.contains(filter, ignoreCase = true)
                }
            } else {
                statuses
            }

            if (filtered.isEmpty()) {
                context.sendMessage(Message.raw("No fishing habitat matching '$filter'.").color("#FF5555"))
                return
            }

            val msg = Message.raw("=== Angler's Hunt Progress ===\n").color("#FFAA00").bold(true)
            for (status in filtered) {
                val complete = status.missingFishNames.isEmpty()
                val check = if (complete) Message.raw("[X] ").color("#55FF55") else Message.raw("[ ] ").color("#888888")
                msg.insert(check)
                    .insert(Message.raw("${status.displayName} (${status.caught}/${status.total})\n").color(if (complete) "#55FF55" else "#FFFFFF"))
                if (!complete) {
                    msg.insert(Message.raw("    Missing: ").color("#AAAAAA"))
                        .insert(Message.raw("${status.missingFishNames.joinToString(", ")}\n").color("#FFCC88"))
                }
            }
            context.sendMessage(msg)
        }
    }
}
