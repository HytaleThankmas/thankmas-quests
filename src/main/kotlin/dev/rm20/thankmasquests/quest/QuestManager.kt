package dev.rm20.thankmasquests.quest

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.inventory.InventoryComponent
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.ThankmasQuests.Companion.recordObjectiveUpdated
import dev.rm20.thankmasquests.ThankmasQuests.Companion.recordQuestAbandoned
import dev.rm20.thankmasquests.ThankmasQuests.Companion.recordQuestCompleted
import dev.rm20.thankmasquests.ThankmasQuests.Companion.recordQuestStarted
import dev.rm20.thankmasquests.ThankmasQuests.Companion.recordTrackedQuest
import dev.rm20.thankmasquests.hud.QuestHud
import dev.rm20.thankmasquests.player.ActiveQuestProgress
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.utils.QuestNotifier
import dev.rm20.thankmasvault.economy.EconomyAPI
import dev.rm20.thankmasvault.weapon.WeaponLoadoutService

data class QuestPrerequisiteInfo(
    val questId: String, val title: String
)

data class AvailableQuestInfo(
    val quest: Quest,
    val questGiverNpcId: String?,
    val missingPrerequisites: List<QuestPrerequisiteInfo>,
    val prerequisitesMet: Boolean = missingPrerequisites.isEmpty()
)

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
     * Gets all active quests for a player.
     *
     * @param playerRef the player ref
     * @return the active quest progresses
     */
    fun getActiveQuests(playerRef: PlayerRef): List<ActiveQuestProgress> {
        val ref = playerRef.reference ?: return emptyList()
        return getActiveQuests(ref, ref.store)
    }

    /**
     * Gets all active quests for a player entity.
     *
     * @param ref
     * @param store
     * @return the active quest progresses
     */
    fun getActiveQuests(ref: Ref<EntityStore>, store: Store<EntityStore>): List<ActiveQuestProgress> {
        val comp = store.getComponent(ref, PlayerQuestComponent.componentType) ?: return emptyList()
        return comp.getActiveQuestsList()
    }

    /**
     * Gets all quests that the player has not yet started or completed, along with
     * quest-giver NPC and prerequisite details.
     *
     * @param playerRef the player ref
     * @return available quests
     */
    fun getAvailableQuests(playerRef: PlayerRef): List<AvailableQuestInfo> {
        val ref = playerRef.reference ?: return emptyList()
        return getAvailableQuests(ref, ref.store)
    }

    /**
     * Gets all quests that the player has not yet started or completed, along with
     * quest-giver NPC and prerequisite details.
     *
     * @param ref the player entity ref
     * @param store the entity store
     * @return available quests
     */
    fun getAvailableQuests(ref: Ref<EntityStore>, store: Store<EntityStore>): List<AvailableQuestInfo> {
        val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
        return QuestRegistry.getAllQuests().asSequence().filter { quest ->
                val isActive = comp?.hasActiveQuest(quest.id) == true
                val isCompleted = comp?.hasCompletedQuest(quest.id) == true
                !isActive && !isCompleted
            }.map { quest ->
                val missingPrereqs =
                    quest.prerequisites.filter { prereqId -> comp?.hasCompletedQuest(prereqId) != true }
                        .map { prereqId ->
                            val prereqTitle = QuestRegistry.getQuest(prereqId)?.title ?: prereqId
                            QuestPrerequisiteInfo(questId = prereqId, title = prereqTitle)
                        }

                val giverNpc = quest.questGiverNpcId?.trim()?.takeIf { it.isNotEmpty() }
                AvailableQuestInfo(
                    quest = quest,
                    questGiverNpcId = giverNpc,
                    missingPrerequisites = missingPrereqs,
                    prerequisitesMet = missingPrereqs.isEmpty()
                )
            }
            .sortedWith(compareByDescending<AvailableQuestInfo> { it.prerequisitesMet }.thenBy { it.quest.title.lowercase() })
            .toList()
    }

    /**
     * Gets a specific active quest for a player, or null if not active.
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return the active quest progress
     */
    fun getActiveQuest(playerRef: PlayerRef, questId: String): ActiveQuestProgress? {
        val ref = playerRef.reference ?: return null
        return getActiveQuest(ref, ref.store, questId)
    }

    /**
     * Gets a specific active quest for a player entity, or null if not active.
     *
     * @param ref
     * @param store
     * @param questId the quest id
     * @return the active quest progress
     */
    fun getActiveQuest(ref: Ref<EntityStore>, store: Store<EntityStore>, questId: String): ActiveQuestProgress? {
        val comp = store.getComponent(ref, PlayerQuestComponent.componentType) ?: return null
        return comp.getActiveQuest(questId)
    }

    /**
     * Checks whether a player has completed the given quest.
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return `true` if the condition holds, `false` otherwise
     */
    fun isQuestCompleted(playerRef: PlayerRef, questId: String): Boolean {
        val ref = playerRef.reference ?: return false
        val comp = ref.store.getComponent(ref, PlayerQuestComponent.componentType) ?: return false
        return comp.hasCompletedQuest(questId)
    }

    /**
     * Checks whether a player currently has the given quest active.
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return `true` if the condition holds, `false` otherwise
     */
    fun isQuestActive(playerRef: PlayerRef, questId: String): Boolean {
        return getActiveQuest(playerRef, questId) != null
    }

    /**
     * Gets the timestamp (epoch millis) when the player started the given active quest.
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return the long
     */
    fun getQuestStartTime(playerRef: PlayerRef, questId: String): Long? {
        return getActiveQuest(playerRef, questId)?.startedAt
    }

    /**
     * Gets the player's currently tracked quest (the one displayed on the HUD).
     *
     * @param playerRef the player ref
     * @return the active quest progress
     */
    fun getTrackedQuest(playerRef: PlayerRef): ActiveQuestProgress? {
        val ref = playerRef.reference ?: return null
        return getTrackedQuest(ref, ref.store)
    }

    /**
     * Gets the player entity's currently tracked quest (the one displayed on the HUD).
     *
     * @param ref
     * @param store
     * @return the active quest progress
     */
    fun getTrackedQuest(ref: Ref<EntityStore>, store: Store<EntityStore>): ActiveQuestProgress? {
        val comp = store.getComponent(ref, PlayerQuestComponent.componentType) ?: return null
        return comp.getTrackedQuest()
    }

    /**
     * Sets the player's tracked quest for the HUD (or pass null to untrack/hide).
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @return `true` if the condition holds, `false` otherwise
     */
    fun trackQuest(playerRef: PlayerRef, questId: String?): Boolean {
        val ref = playerRef.reference ?: return false
        val store = ref.store
        val comp = ensureQuestComponent(ref, store)
        val updated = comp.setTrackedQuest(questId)
        if (updated) {
            recordTrackedQuest(playerRef.uuid, comp.trackedQuestId)
            QuestHud.clearTemporaryOverride(playerRef.uuid)
            QuestHud.updateForPlayer(ref)
        }
        return updated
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

        val giverId = quest.questGiverNpcId?.trim()?.takeIf { it.isNotEmpty() }
        if (giverId != null) {
            val normalizedGiver = normalizeNpcId(giverId)
            val existingFromNpc = comp.getActiveQuestEntries().firstNotNullOfOrNull { (activeId, _) ->
                val activeQuest = QuestRegistry.getQuest(activeId) ?: return@firstNotNullOfOrNull null
                val activeGiver =
                    activeQuest.questGiverNpcId?.trim()?.takeIf { it.isNotEmpty() } ?: return@firstNotNullOfOrNull null
                if (normalizeNpcId(activeGiver) == normalizedGiver) activeQuest else null
            }
            if (existingFromNpc != null) {
                playerRef.sendMessage(
                    Message.raw("You already have an active quest from this NPC ('${existingFromNpc.title}'). Complete or abandon it before starting another!")
                        .color("#FF5555")
                )
                return false
            }
        }

        if (quest.objectives.any { it is QuestObjective.KillEntity }) {
            val existingKillQuest = getActiveKillQuest(comp)
            if (existingKillQuest != null) {
                playerRef.sendMessage(
                    Message.raw("Finish ${existingKillQuest.title} first!").color("#FF5555")
                )
                return false
            }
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
            QuestHud.clearTemporaryOverride(playerRef.uuid)
            comp.getActiveQuest(quest.id)?.let {
                recordQuestStarted(playerRef.uuid, it, comp.trackedQuestId)
            }
            QuestKillSpawner.spawnForQuest(playerRef, quest, comp.getActiveQuest(quest.id))
            QuestNotifier.notifyQuestStarted(playerRef, quest)
        }
        return started
    }

    fun getActiveKillQuest(comp: PlayerQuestComponent): Quest? {
        return comp.getActiveQuestEntries().firstNotNullOfOrNull { (activeId, _) ->
            val activeQuest = QuestRegistry.getQuest(activeId) ?: return@firstNotNullOfOrNull null
            if (activeQuest.objectives.any { it is QuestObjective.KillEntity }) activeQuest else null
        }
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
            recordQuestAbandoned(playerRef.uuid, questId, comp.trackedQuestId)
            QuestHud.clearTemporaryOverride(playerRef.uuid)
            QuestKillSpawner.despawnForPlayer(store, playerRef.uuid.toString(), questId)
            if (getActiveKillQuest(comp) == null) {
                WeaponLoadoutService.syncPlayerWeapon(ref, store, shouldHaveWeapon = false)
            }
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
            recordQuestAbandoned(
                playerRef.uuid,
                activeEntry.first,
                comp.trackedQuestId
            )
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
        playerRef: PlayerRef, questId: String, objectiveId: String, amount: Int = 1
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

        val autoCompleted = completed && active.isAllObjectivesComplete(quest) && quest.autoCompleteOnFinish
        if (!autoCompleted) {
            recordObjectiveUpdated(
                playerRef.uuid,
                quest.id,
                objective.id,
                active.getProgress(objective.id),
                completed
            )
        }

        if (completed) {
            QuestHud.onObjectiveUpdated(ref, quest.id, objective.id)
            if (active.isAllObjectivesComplete(quest)) {
                if (quest.autoCompleteOnFinish) {
                    completeQuest(playerRef, quest.id)
                } else {
                    QuestNotifier.notifyQuestReadyToTurnIn(playerRef, quest)
                }
            } else {
                QuestNotifier.notifyObjectiveCompleted(playerRef, quest, objective)
            }
        } else {
            QuestHud.onObjectiveUpdated(ref, quest.id, objective.id)
        }

        return true
    }

    /**
     * Sets progress on an objective to an exact value
     *
     * @param playerRef the player ref
     * @param questId the quest id
     * @param objectiveId the objective id
     * @param current
     * @param notify
     * @return `true` if the condition holds, `false` otherwise
     */
    fun setObjectiveProgress(
        playerRef: PlayerRef, questId: String, objectiveId: String, current: Int, notify: Boolean = true
    ): Boolean {
        val ref = playerRef.reference ?: return false
        val store = ref.store
        val quest = QuestRegistry.getQuest(questId) ?: return false
        val comp = ensureQuestComponent(ref, store)

        val active = comp.getActiveQuest(quest.id) ?: return false
        val objective = quest.objectives.firstOrNull { it.id.equals(objectiveId, ignoreCase = true) } ?: return false

        val previous = active.getProgress(objective.id)
        val wasComplete = active.isObjectiveComplete(objective.id)
        val clamped = current.coerceIn(0, objective.count)
        val completed = active.setObjectiveProgress(objective.id, clamped, objective.count)

        if (clamped == previous && completed == wasComplete) {
            return false
        }

        val autoCompleted = completed && !wasComplete && active.isAllObjectivesComplete(quest) && quest.autoCompleteOnFinish
        if (!autoCompleted) {
            recordObjectiveUpdated(
                playerRef.uuid,
                quest.id,
                objective.id,
                clamped,
                completed
            )
        }

        if (completed && !wasComplete) {
            QuestHud.onObjectiveUpdated(ref, quest.id, objective.id)
            if (notify) {
                QuestNotifier.notifyObjectiveCompleted(playerRef, quest, objective)
            }
            if (active.isAllObjectivesComplete(quest)) {
                if (quest.autoCompleteOnFinish) {
                    completeQuest(playerRef, quest.id)
                } else if (notify) {
                    QuestNotifier.notifyQuestReadyToTurnIn(playerRef, quest)
                }
            }
        } else if (clamped > previous) {
            QuestHud.onObjectiveUpdated(ref, quest.id, objective.id)
        } else {
            QuestHud.updateForPlayer(ref)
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
        recordQuestCompleted(
            playerRef.uuid,
            quest.id,
            comp.trackedQuestId
        )
        QuestKillSpawner.despawnForPlayer(store, playerRef.uuid.toString(), quest.id)

        // Send Notification
        QuestNotifier.notifyQuestCompleted(playerRef, quest)

        return true
    }

    private fun normalizeNpcId(npcId: String): String =
        npcId.trim().lowercase().replace("_", "").replace("-", "").replace(" ", "")
}
