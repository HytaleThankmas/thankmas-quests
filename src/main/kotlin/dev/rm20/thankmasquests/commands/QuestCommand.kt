package dev.rm20.thankmasquests.commands

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.command.system.AbstractCommand
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.hud.QuestHud
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestRegistry
import java.util.concurrent.CompletableFuture
import javax.annotation.Nonnull

class QuestCommand : AbstractCommandCollection("quest", "Quest management and quest log") {

    init {
        addAliases("quests", "q")
        requireNoPermission()

        addSubCommand(ListSubCommand())
        addSubCommand(InfoSubCommand())
        addSubCommand(StartSubCommand())
        addSubCommand(AbandonSubCommand())
        addSubCommand(CompleteSubCommand())
        addSubCommand(ResetSubCommand())
    }

    private class AbandonSubCommand : AbstractPlayerCommand("abandon", "Abandon your currently active quest") {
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
            val activeEntry = comp?.getActiveQuestEntries()?.firstOrNull()
            if (activeEntry == null) {
                context.sendMessage(
                    Message.raw("You do not have any active quests to abandon.").color("#FF5555")
                )
                return
            }
            QuestManager.abandonQuest(playerRef, activeEntry.first)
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

            val msg = Message.raw("=== Active Quest ===\n").color("#FFAA00").bold(true)
            for ((questId, progress) in comp.getActiveQuestEntries()) {
                val q = QuestRegistry.getQuest(questId)
                val title = q?.title ?: questId
                val ready = q != null && progress.isAllObjectivesComplete(q)
                val statusMsg = if (ready) {
                    Message.raw(" [Ready to Turn In]\n").color("#55FF55")
                } else {
                    Message.raw(" [In Progress]\n").color("#FFCC00")
                }

                msg.insert(Message.raw("- $title ").color("#FFFF55"))
                    .insert(Message.raw("(ID: $questId)").color("#AAAAAA"))
                    .insert(statusMsg)
            }
            msg.insert(
                Message.raw("Tip: Check the top-right HUD or use /quest info <id> for details.").color("#AAAAAA")
            )
            context.sendMessage(msg)
        }
    }

    private class InfoSubCommand :
        AbstractPlayerCommand("info", "View detailed objective progress for your active quest") {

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
            val progress = comp?.activeQuests?.values?.firstOrNull()

            if (progress == null) {
                context.sendMessage(Message.raw("You do not have an active quest.").color("#FF5555"))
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

            val msg = Message.raw("=== ${quest.title} ===\n").color("#FFAA00").bold(true)
                .insert(Message.raw("${quest.description}\n\n").color("#AAAAAA"))
                .insert(Message.raw("Objectives:\n").color("#FFCC00").bold(true))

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
                    QuestHud.updateForPlayer(targetRef)
                    context.sendMessage(
                        Message.raw("Reset quest '$questId' for ${targetRef.username}.").color("#55FF55")
                    )
                }
            }

            return CompletableFuture.completedFuture(null)
        }
    }
}
