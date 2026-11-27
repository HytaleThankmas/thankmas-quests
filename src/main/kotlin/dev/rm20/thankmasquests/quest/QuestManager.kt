package dev.rm20.thankmasquests.quest

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.inventory.InventoryComponent
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.hud.QuestHud
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.utils.QuestNotifier
import dev.rm20.thankmasvault.economy.EconomyAPI

/**
 * Quest manager
 * Singleton object — a single shared instance.
 *
 * @constructor Creates a new QuestManager
 */
object QuestManager {

    /**
     * Validates the quest component
     *
     * @param ref
     * @param store
     * @return the player quest component
     */
    fun ensureQuestComponent(ref: Ref<EntityStore>, store: Store<EntityStore>): PlayerQuestComponent {
        var comp = store.getComponent(ref, PlayerQuestComponent.componentType)
        if (comp == null) {
            comp = PlayerQuestComponent()
            store.putComponent(ref, PlayerQuestComponent.componentType, comp)
        }
        return comp
    }

    /**
     * Starts a quest for the player.
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return `true` if the quest can start `false` otherwise
     */
    fun startQuest(playerRef: PlayerRef, questId: String): Boolean {
        val ref = playerRef.reference ?: return false
        val store = ref.store
        val quest = QuestRegistry.getQuest(questId) ?: return false

        val comp = ensureQuestComponent(ref, store)

        if (comp.hasActiveQuest(quest.id)) {
            playerRef.sendMessage(
                Message.raw("You already have '${quest.title}' in progress!").color("#FFAA00")
            )
            return false
        }

        // quest active
        if (comp.activeQuests.isNotEmpty()) {
            val activeQuestId = comp.activeQuests.keys.firstOrNull()
            val activeTitle = activeQuestId?.let { QuestRegistry.getQuest(it)?.title } ?: "another quest"
            playerRef.sendMessage(
                Message.raw("You can only have 1 active quest at a time! You are currently working on '$activeTitle'. Complete or turn it in before starting another.")
                    .color("#FF5555")
            )
            return false
        }

        if (!quest.repeatable && comp.hasCompletedQuest(quest.id)) {
            playerRef.sendMessage(
                Message.raw("You have already completed '${quest.title}'!").color("#FF5555")
            )
            return false
        }

        for (prereq in quest.prerequisites) {
            if (!comp.hasCompletedQuest(prereq)) {
                val preQuest = QuestRegistry.getQuest(prereq)
                val preTitle = preQuest?.title ?: prereq
                playerRef.sendMessage(
                    Message.raw("Prerequisite missing: You must first complete '$preTitle'.").color("#FF5555")
                )
                return false
            }
        }

        val started = comp.startQuest(quest)
        if (started) {
            QuestNotifier.notifyQuestStarted(playerRef, quest)
        }
        return started
    }

    /**
     * Abandons an active quest.
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return `true` if quest is removed
     */
    fun abandonQuest(playerRef: PlayerRef, questId: String): Boolean {
        val ref = playerRef.reference ?: return false
        val store = ref.store
        val comp = ensureQuestComponent(ref, store)
        val quest = QuestRegistry.getQuest(questId)

        val removed = comp.abandonQuest(questId)
        if (removed) {
            val title = quest?.title ?: questId
            playerRef.sendMessage(
                Message.raw("You abandoned the quest '$title'.").color("#FFAA00")
            )
            QuestHud.updateForPlayer(ref)
        }
        return removed
    }

    /**
     * Abandons any currently quest and starts new quest.
     *
     * @param playerRef the player ref
     * @param newQuestId the new quest id
     * @return `true` switched
     */
    fun switchQuest(playerRef: PlayerRef, newQuestId: String): Boolean {
        val ref = playerRef.reference ?: return false
        val store = ref.store
        val comp = ensureQuestComponent(ref, store)

        val activeEntry = comp.getActiveQuestEntries().firstOrNull()
        if (activeEntry != null) {
            val oldQuest = QuestRegistry.getQuest(activeEntry.first)
            val oldTitle = oldQuest?.title ?: activeEntry.first
            comp.abandonQuest(activeEntry.first)
            playerRef.sendMessage(
                Message.raw("Abandoned previous quest '$oldTitle' to start a new quest.").color("#FFAA00")
            )
        }

        return startQuest(playerRef, newQuestId)
    }

    /**
     * Advances progress on an objective.
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @param objectiveId the objective id
     * @param amount
     * @return `true` if the condition holds, `false` otherwise
     */
    fun advanceObjective(
        playerRef: PlayerRef,
        questId: String,
        objectiveId: String,
        amount: Int = 1
    ): Boolean {
        val ref = playerRef.reference ?: return false
        val store = ref.store
        val quest = QuestRegistry.getQuest(questId) ?: return false
        val comp = ensureQuestComponent(ref, store)

        val active = comp.getActiveQuest(quest.id) ?: return false
        val objective = quest.objectives.firstOrNull { it.id.equals(objectiveId, ignoreCase = true) } ?: return false

        if (active.isObjectiveComplete(objective.id)) return false

        val current = active.getProgress(objective.id) + amount
        val completed = active.updateProgress(objective.id, current, objective.count)

        if (completed) {
            QuestNotifier.notifyObjectiveCompleted(playerRef, quest, objective)
            if (active.isAllObjectivesComplete(quest)) {
                if (quest.autoCompleteOnFinish) {
                    completeQuest(playerRef, quest.id)
                } else {
                    QuestNotifier.notifyQuestReadyToTurnIn(playerRef, quest)
                }
            }
        } else {
            QuestNotifier.notifyObjectiveUpdated(playerRef, quest, objective, current, objective.count)
        }

        return true
    }

    /**
     * Checks if a player can turn in or complete the quest.
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return `true` if the condition holds, `false` otherwise
     */
    fun canTurnInQuest(playerRef: PlayerRef, questId: String): Boolean {
        val ref = playerRef.reference ?: return false
        val store = ref.store
        val quest = QuestRegistry.getQuest(questId) ?: return false
        val comp = ensureQuestComponent(ref, store)
        val active = comp.getActiveQuest(quest.id) ?: return false
        if (!active.isAllObjectivesComplete(quest)) return false

        for (obj in quest.objectives) {
            if (obj is QuestObjective.GatherItem) {
                if (!QuestGatherHelper.hasRequiredItems(
                        ref, store, obj.itemId, obj.count
                    )
                ) {
                    return false
                }
            }
        }
        return true
    }

    /**
     * Completes the quest
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return `true` if the condition holds, `false` otherwise
     */
    fun completeQuest(playerRef: PlayerRef, questId: String): Boolean {
        val ref = playerRef.reference ?: return false
        val store = ref.store
        val quest = QuestRegistry.getQuest(questId) ?: return false
        val comp = ensureQuestComponent(ref, store)

        val active = comp.getActiveQuest(quest.id)
        if (active == null) {
            playerRef.sendMessage(
                Message.raw("You do not have '${quest.title}' active!").color("#FF5555")
            )
            return false
        }

        if (!active.isAllObjectivesComplete(quest)) {
            playerRef.sendMessage(
                Message.raw("You haven't completed all objectives for '${quest.title}' yet!").color("#FF5555")
            )
            return false
        }

        // Verify gather items are still present before completing
        for (obj in quest.objectives) {
            if (obj is QuestObjective.GatherItem) {
                val hasEnough = QuestGatherHelper.hasRequiredItems(
                    ref, store, obj.itemId, obj.count
                )
                if (!hasEnough) {
                    val count = QuestGatherHelper.countItems(
                        ref, store, obj.itemId
                    )
                    playerRef.sendMessage(
                        Message.raw("You do not have enough items for '${obj.description}'! Needed: ${obj.count}, Found: $count")
                            .color("#FF5555")
                    )
                    return false
                }
            }
        }

        // Deduct items for gather objectives if takeItems is enabled
        for (obj in quest.objectives) {
            if (obj is QuestObjective.GatherItem && obj.takeItems) {
                QuestGatherHelper.takeItems(
                    ref, store, obj.itemId, obj.count
                )
            }
        }

        // Give coins
        if (quest.rewards.coins > 0) {
            EconomyAPI.deposit(ref, store, quest.rewards.coins)
        }

        // Give Item
        if (quest.rewards.items.isNotEmpty()) {
            val itemStacks = mutableListOf<ItemStack>()
            for (itemReward in quest.rewards.items) {
                if (itemReward.itemId.isNotBlank()) {
                    itemStacks.add(ItemStack(itemReward.itemId, itemReward.quantity))
                }
            }

            if (itemStacks.isNotEmpty()) {
                val container = InventoryComponent.getCombined(store, ref, *InventoryComponent.HOTBAR_FIRST)
                SimpleItemContainer.addOrDropItemStacks(store, ref, container, itemStacks)
            }
        }

        // Mark Completed in component
        comp.completeQuest(quest)

        // Send Notification
        QuestNotifier.notifyQuestCompleted(playerRef, quest)

        return true
    }
}
