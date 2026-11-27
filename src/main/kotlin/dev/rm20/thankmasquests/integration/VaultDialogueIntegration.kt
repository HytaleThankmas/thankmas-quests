package dev.rm20.thankmasquests.integration

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.ThankmasQuests
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry
import dev.rm20.thankmasvault.npc.VaultNpcComponent
import dev.rm20.thankmasvault.npc.dialogue.*
import java.util.logging.Level

object VaultDialogueIntegration {

    fun registerActions() {
        // start quest
        DialogueActionRegistry.register("startQuest", keepCamera = true) { playerRef, npcRef, choice ->
            val questId = extractQuestId(choice.action, "startQuest")
            if (questId.isNotBlank()) {
                QuestManager.startQuest(playerRef, questId)
            } else {
                playerRef.sendMessage(Message.raw("No quest specified to start!").color("#FF5555"))
            }
        }

        // abandons previous quest and starts new one
        DialogueActionRegistry.register("switchQuest", keepCamera = true) { playerRef, npcRef, choice ->
            val questId = extractQuestId(choice.action, "switchQuest")
            if (questId.isNotBlank()) {
                QuestManager.switchQuest(playerRef, questId)
            } else {
                playerRef.sendMessage(Message.raw("No quest specified to switch to!").color("#FF5555"))
            }
        }

        // turn in quest
        DialogueActionRegistry.register("turnInQuest", keepCamera = true) { playerRef, npcRef, choice ->
            handleTurnIn(playerRef, npcRef, choice, "turnInQuest")
        }

        DialogueActionRegistry.register("completeQuest", keepCamera = true) { playerRef, npcRef, choice ->
            handleTurnIn(playerRef, npcRef, choice, "completeQuest")
        }

        // quest talk
        DialogueActionRegistry.register("questTalk", keepCamera = true) { playerRef, npcRef, choice ->
            val questId = extractQuestId(choice.action, "questTalk")
            handleNpcSpoken(playerRef, npcRef, questId.ifBlank { null })
        }


        registerQuestActions()

        // Hook into NPC dialogue
        ActionOpenDialogue.dialogueInterceptor = DialogueInterceptor { playerRef, npcRef, npcName, originalDialogue ->
            processNpcDialogue(playerRef, npcRef, npcName, originalDialogue)
        }

        ThankmasQuests.LOGGER.at(Level.INFO)
            .log("Registered Vault dialogue quest actions and dynamic dialogue interceptor.")
    }

    fun registerQuestActions() {
        for (quest in QuestRegistry.getAllQuests()) {
            val qId = quest.id.lowercase()

            DialogueActionRegistry.register("startquest:$qId", keepCamera = true) { playerRef, _, _ ->
                QuestManager.startQuest(playerRef, quest.id)
            }

            DialogueActionRegistry.register("switchquest:$qId", keepCamera = true) { playerRef, _, _ ->
                QuestManager.switchQuest(playerRef, quest.id)
            }

            DialogueActionRegistry.register("turninquest:$qId", keepCamera = true) { playerRef, _, _ ->
                QuestManager.completeQuest(playerRef, quest.id)
            }

            DialogueActionRegistry.register("completequest:$qId", keepCamera = true) { playerRef, _, _ ->
                QuestManager.completeQuest(playerRef, quest.id)
            }
        }
    }


    private fun processNpcDialogue(
        playerRef: PlayerRef, npcRef: Ref<EntityStore>, npcName: String, originalDialogue: Dialogue
    ): Dialogue {
        val ref = playerRef.reference ?: return originalDialogue
        val store = ref.store
        val comp = QuestManager.ensureQuestComponent(ref, store)

        for ((questId, progress) in comp.getActiveQuestEntries()) {
            val quest = QuestRegistry.getQuest(questId) ?: continue
            val targetNpc = quest.getEffectiveTurnInNpc()

            if (progress.isAllObjectivesComplete(quest) && matchesNpcRef(targetNpc, npcName, npcRef, store)) {
                if (!QuestManager.canTurnInQuest(playerRef, quest.id)) {
                    continue
                }
                val completed = QuestManager.completeQuest(playerRef, quest.id)
                if (!completed) {
                    continue
                }

                val thanksText = quest.completionDialogue?.ifBlank { null }
                    ?: "Thank you so much! You completed '${quest.title}'. Here is your reward!"

                val rewardSummary = buildString {
                    if (quest.rewards.coins > 0) append(" (+${quest.rewards.coins} Coins)")
                    if (quest.rewards.items.isNotEmpty()) append(" (+${quest.rewards.items.size} Items)")
                }

                val claimNode = DialogueNode(
                    content = listOf(Content(subtitle = "$thanksText$rewardSummary")), choices = listOf(
                        Choice(title = "Glad I could help!", action = "close", icon = "Doors")
                    )
                )

                return Dialogue(
                    startNode = "quest_claimed", nodes = mapOf("quest_claimed" to claimNode)
                )
            }
        }

        val customTargetNpcLine = handleNpcSpoken(playerRef, npcRef)
        if (!customTargetNpcLine.isNullOrBlank()) {
            val speakNode = DialogueNode(
                content = listOf(Content(subtitle = customTargetNpcLine)), choices = listOf(
                    Choice(title = "Understood, thank you!", action = "close", icon = "Doors")
                )
            )
            return Dialogue(
                startNode = "quest_target_npc", nodes = mapOf("quest_target_npc" to speakNode)
            )
        }

        val nodes = HashMap(originalDialogue.nodes)
        val startNodeId = originalDialogue.startNode.ifBlank { "start" }
        val startNode = nodes[startNodeId] ?: DialogueNode(
            content = listOf(Content(subtitle = "Greetings, adventurer!")), choices = emptyList()
        )

        val newChoices = ArrayList(startNode.choices)
        var modified = false

        val eligibleQuests = mutableListOf<Quest>()
        val activeQuestsForNpc = mutableListOf<Quest>()

        for (quest in QuestRegistry.getAllQuests()) {
            val giver = quest.questGiverNpcId
            if (!matchesNpcRef(giver, npcName, npcRef, store)) continue

            val isCompleted = comp.hasCompletedQuest(quest.id)
            val isActive = comp.hasActiveQuest(quest.id)

            if (isActive) {
                activeQuestsForNpc.add(quest)
            } else if (!isCompleted || quest.repeatable) {
                val prereqsMet = quest.prerequisites.all { comp.hasCompletedQuest(it) }
                if (prereqsMet) {
                    eligibleQuests.add(quest)
                }
            }
        }

        val activeEntry = comp.getActiveQuestEntries().firstOrNull()
        val activeQuestId = activeEntry?.first
        val activeQuest = activeQuestId?.let { QuestRegistry.getQuest(it) }
        val activeQuestTitle = activeQuest?.title ?: activeQuestId

        for (quest in activeQuestsForNpc) {
            val progressNodeId = "quest_progress_${quest.id}"
            newChoices.add(
                0, Choice(
                    title = "[In Progress] ${quest.title}", next = progressNodeId, icon = "Question"
                )
            )

            val inProgressText = quest.inProgressDialogue?.ifBlank { null }
                ?: "How is '${quest.title}' coming along? Check your quest tracker on the top right for your remaining tasks!"

            nodes[progressNodeId] = DialogueNode(
                content = listOf(Content(subtitle = inProgressText)), choices = listOf(
                    Choice(title = "I'm still working on it.", next = startNodeId, icon = "Doors")
                )
            )
            modified = true
        }

        // quest logic:
        // Active quest with this NPC -> Hide new quest offers.
        // Active quest with another NPC -> Show offer and confirmation second dialogue
        if (activeQuestsForNpc.isEmpty()) {
            val questToOffer = eligibleQuests.randomOrNull()
            if (questToOffer != null) {
                val offerNodeId = "quest_offer_${questToOffer.id}"
                val acceptedNodeId = "quest_accepted_${questToOffer.id}"
                val offerText = questToOffer.offerDialogue?.ifBlank { null }
                    ?: questToOffer.description.ifBlank { "I have a task for you: ${questToOffer.title}. Would you like to accept it?" }

                newChoices.add(
                    0, Choice(
                        title = "[Quest] ${questToOffer.title}", next = offerNodeId, icon = "Question"
                    )
                )

                if (activeQuestTitle != null) {

                    // Active quest with another NPC -> Show offer and confirmation second dialogue
                    val confirmSwitchNodeId = "quest_confirm_switch_${questToOffer.id}"

                    nodes[offerNodeId] = DialogueNode(
                        content = listOf(Content(subtitle = offerText)), choices = listOf(
                            Choice(
                                title = "Accept Quest", next = confirmSwitchNodeId, icon = "Speach"
                            ), Choice(
                                title = "Not right now", next = startNodeId, icon = "Doors"
                            )
                        )
                    )

                    nodes[confirmSwitchNodeId] = DialogueNode(
                        content = listOf(
                            Content(
                                subtitle = "You currently have a quest in progress: '$activeQuestTitle'. Accepting this will abandon '$activeQuestTitle' and forfeit its progress. Are you sure you want to end '$activeQuestTitle' and start '${questToOffer.title}'?"
                            )
                        ), choices = listOf(
                            Choice(
                                title = "Abandon current quest & Accept",
                                action = "switchQuest:${questToOffer.id}",
                                next = acceptedNodeId,
                                icon = "Speach"
                            ), Choice(
                                title = "Keep my current quest", next = startNodeId, icon = "Doors"
                            )
                        )
                    )
                } else {

                    // No active quests
                    nodes[offerNodeId] = DialogueNode(
                        content = listOf(Content(subtitle = offerText)), choices = listOf(
                            Choice(
                                title = "Accept Quest",
                                action = "startQuest:${questToOffer.id}",
                                next = acceptedNodeId,
                                icon = "Speach"
                            ), Choice(
                                title = "Not right now", next = startNodeId, icon = "Doors"
                            )
                        )
                    )
                }

                nodes[acceptedNodeId] = DialogueNode(
                    content = listOf(
                        Content(
                            subtitle = "Splendid! Track your objectives in the top right HUD. Return to me when you're done!"
                        )
                    ), choices = listOf(
                        Choice(title = "On my way!", action = "close", icon = "Doors")
                    )
                )
                modified = true
            }
        }

        if (modified) {
            val updatedStartNode = DialogueNode(
                content = startNode.content, next = startNode.next, choices = newChoices
            )
            nodes[startNodeId] = updatedStartNode
            return Dialogue(startNode = startNodeId, nodes = nodes)
        }

        return originalDialogue
    }

    private fun matchesNpcRef(
        questNpcName: String?, effectiveNpcName: String, npcRef: Ref<EntityStore>, store: Store<EntityStore>
    ): Boolean {
        if (questNpcName.isNullOrBlank()) return false
        if (matchesNpc(questNpcName, effectiveNpcName)) return true

        val vaultComp = store.getComponent(npcRef, VaultNpcComponent.componentType)
        if (vaultComp != null) {
            if (vaultComp.displayName.isNotBlank() && matchesNpc(questNpcName, vaultComp.displayName)) return true
            if (vaultComp.dialogueId.isNotBlank() && matchesNpc(questNpcName, vaultComp.dialogueId)) return true
        }

        val displayNameComp = store.getComponent(npcRef, DisplayNameComponent.getComponentType())
        val rawText = displayNameComp?.displayName?.rawText
        if (!rawText.isNullOrBlank() && matchesNpc(questNpcName, rawText)) return true

        val modelComp = store.getComponent(npcRef, ModelComponent.getComponentType())
        val modelAssetId = modelComp?.model?.modelAssetId
        if (!modelAssetId.isNullOrBlank() && matchesNpc(questNpcName, modelAssetId)) return true

        return false
    }

    private fun matchesNpc(questNpcName: String?, effectiveNpcName: String): Boolean {
        if (questNpcName.isNullOrBlank()) return false
        val q = questNpcName.trim().lowercase().replace("_", " ").replace("-", " ")
        val a = effectiveNpcName.trim().lowercase().replace("_", " ").replace("-", " ")
        val qCompact = q.replace(" ", "")
        val aCompact = a.replace(" ", "")
        return a == q || a.contains(q) || q.contains(a) || (qCompact.isNotEmpty() && aCompact.isNotEmpty() && (aCompact == qCompact || aCompact.contains(
            qCompact
        ) || qCompact.contains(
            aCompact
        )))
    }

    private fun handleTurnIn(
        playerRef: PlayerRef, npcRef: Ref<EntityStore>, choice: Choice, prefix: String
    ) {
        val questId = extractQuestId(choice.action, prefix)
        if (questId.isNotBlank()) {
            QuestManager.completeQuest(playerRef, questId)
        } else {
            val ref = playerRef.reference ?: return
            val comp = ref.store.getComponent(ref, PlayerQuestComponent.componentType) ?: return
            val npcName = getNpcIdentifier(npcRef, ref.store)

            val turnInTarget =
                comp.getActiveQuestEntries().mapNotNull { QuestRegistry.getQuest(it.first) }.firstOrNull { q ->
                    comp.getActiveQuest(q.id)
                        ?.isAllObjectivesComplete(q) == true && matchesNpc(q.getEffectiveTurnInNpc(), npcName)
                }

            if (turnInTarget != null) {
                QuestManager.completeQuest(playerRef, turnInTarget.id)
            } else {
                playerRef.sendMessage(
                    Message.raw("You don't have any completed quests to turn in to this NPC.").color("#FF5555")
                )
            }
        }
    }

    /**
     * Checks active quests for speak with x NPC.
     * Returns custom NPC dialogue.
     */
    fun handleNpcSpoken(playerRef: PlayerRef, npcRef: Ref<EntityStore>, specificQuestId: String? = null): String? {
        val ref = playerRef.reference ?: return null
        val store = ref.store
        val comp = store.getComponent(ref, PlayerQuestComponent.componentType) ?: return null

        val npcName = getNpcIdentifier(npcRef, store)
        val npcPos = store.getComponent(npcRef, TransformComponent.getComponentType())?.position

        for ((activeQuestId, progress) in comp.getActiveQuestEntries()) {
            if (specificQuestId != null && !activeQuestId.equals(specificQuestId, ignoreCase = true)) {
                continue
            }

            val quest = QuestRegistry.getQuest(activeQuestId) ?: continue
            for (obj in quest.objectives) {
                if (obj is QuestObjective.SpeakToNpc && !progress.isObjectiveComplete(obj.id)) {
                    val npcMatches = matchesNpcRef(obj.npcId, npcName, npcRef, store)

                    val locationMatches = obj.targetLocation == null || (npcPos != null && obj.targetLocation.contains(
                        npcPos.x, npcPos.y, npcPos.z
                    )) || (store.getComponent(ref, TransformComponent.getComponentType())?.position?.let {
                        obj.targetLocation.contains(it.x, it.y, it.z)
                    } ?: false)

                    if (npcMatches && locationMatches) {
                        QuestManager.advanceObjective(playerRef, quest.id, obj.id, 1)
                        if (!obj.npcDialogue.isNullOrBlank()) {
                            return obj.npcDialogue
                        }
                    }
                }
            }
        }
        return null
    }

    private fun extractQuestId(action: String?, prefix: String): String {
        if (action.isNullOrBlank()) return ""
        if (action.contains(":")) {
            return action.substringAfter(":").trim()
        }
        return ""
    }

    fun getNpcIdentifier(npcRef: Ref<EntityStore>, store: Store<EntityStore>): String {
        val vaultComp = store.getComponent(npcRef, VaultNpcComponent.componentType)
        if (vaultComp != null && vaultComp.displayName.isNotBlank()) {
            return vaultComp.displayName
        }

        val displayNameComp = store.getComponent(npcRef, DisplayNameComponent.getComponentType())
        val rawText = displayNameComp?.displayName?.rawText
        if (!rawText.isNullOrBlank()) {
            return rawText
        }

        val modelComp = store.getComponent(npcRef, ModelComponent.getComponentType())
        val modelAssetId = modelComp?.model?.modelAssetId
        if (!modelAssetId.isNullOrBlank()) {
            return modelAssetId
        }

        return "NPC"
    }
}
