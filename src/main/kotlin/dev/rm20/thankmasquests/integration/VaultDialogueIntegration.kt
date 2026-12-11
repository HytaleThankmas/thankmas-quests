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
import dev.rm20.thankmasvault.npc.shop.shopKepper.ShopOpener
import java.util.logging.Level

object VaultDialogueIntegration {

    private const val QUEST_CHOICE_TEXT_COLOR = "#FFE08A"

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
        PlayerHuntIntegration.onPlayerNpcInteracted(playerRef, npcRef, npcName)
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

                val claimNode = makeNode(
                    content = listOf(makeContent(subtitle = "$thanksText$rewardSummary")),
                    choices = listOf(
                        makeChoice(title = "Glad I could help!", action = "close", icon = "Doors")
                    )
                )

                return Dialogue(
                    startNode = "quest_claimed", nodes = mapOf("quest_claimed" to claimNode)
                )
            }
        }

        val spokenResult = handleNpcSpokenWithShop(playerRef, npcRef)
        if (spokenResult != null) {
            val (customTargetNpcLine, questShopId) = spokenResult
            val speakChoices = mutableListOf<Choice>()
            if (ShopOpener.hasAvailableItems(playerRef, npcRef, questShopId)) {
                val action = if (!questShopId.isNullOrBlank()) "openShop:$questShopId" else "openShop"
                speakChoices.add(makeChoice(title = "Open shop", action = action, icon = "Container"))
            }
            speakChoices.add(makeChoice(title = "Understood, thank you!", action = "close", icon = "Doors"))
            val speakNode = makeNode(
                content = listOf(makeContent(subtitle = customTargetNpcLine)), choices = speakChoices
            )
            return Dialogue(
                startNode = "quest_target_npc", nodes = mapOf("quest_target_npc" to speakNode)
            )
        }

        val nodes = HashMap(originalDialogue.nodes)
        val startNodeId = originalDialogue.startNode.ifBlank { "start" }
        val startNode = nodes[startNodeId] ?: makeNode(
            content = listOf(makeContent(subtitle = "Greetings, adventurer!")), choices = emptyList()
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

        for (quest in activeQuestsForNpc) {
            val progressNodeId = "quest_progress_${quest.id}"
            newChoices.add(
                0, makeChoice(
                    title = "[In Progress] ${quest.title}",
                    next = progressNodeId,
                    icon = "Quest",
                    textColor = QUEST_CHOICE_TEXT_COLOR
                )
            )

            val inProgressText = quest.inProgressDialogue?.ifBlank { null }
                ?: "How is '${quest.title}' coming along? Check your quest tracker on the top right for your remaining tasks!"

            nodes[progressNodeId] = makeNode(
                content = listOf(makeContent(subtitle = inProgressText)), choices = listOf(
                    makeChoice(title = "I'm still working on it.", next = startNodeId, icon = "Doors")
                )
            )
            modified = true
        }

        // Offer an eligible quest from this NPC if the player has no active quest with this NPC
        if (activeQuestsForNpc.isEmpty()) {
            val questToOffer = eligibleQuests.randomOrNull()
            if (questToOffer != null) {
                val offerNodeId = "quest_offer_${questToOffer.id}"
                val acceptedNodeId = "quest_accepted_${questToOffer.id}"
                val offerText = questToOffer.offerDialogue?.ifBlank { null }
                    ?: questToOffer.description.ifBlank { "I have a task for you: ${questToOffer.title}. Would you like to accept it?" }

                newChoices.add(
                    0, makeChoice(
                        title = "[Quest] ${questToOffer.title}",
                        next = offerNodeId,
                        icon = "Quest",
                        textColor = QUEST_CHOICE_TEXT_COLOR
                    )
                )

                val blockingKillQuest = if (questToOffer.objectives.any { it is QuestObjective.KillEntity }) {
                    QuestManager.getActiveKillQuest(comp)
                } else {
                    null
                }

                if (blockingKillQuest != null) {
                    nodes[offerNodeId] = makeNode(
                        content = listOf(makeContent(subtitle = "Finish ${blockingKillQuest.title} first!")),
                        choices = listOf(
                            makeChoice(title = "Understood", next = startNodeId, icon = "Doors")
                        )
                    )
                } else {
                    nodes[offerNodeId] = makeNode(
                        content = listOf(makeContent(subtitle = offerText)), choices = listOf(
                            makeChoice(
                                title = "Accept Quest",
                                action = "startQuest:${questToOffer.id}",
                                next = acceptedNodeId,
                                icon = "Speach"
                            ), makeChoice(
                                title = "Not right now", next = startNodeId, icon = "Doors"
                            )
                        )
                    )

                    nodes[acceptedNodeId] = makeNode(
                        content = listOf(
                            makeContent(
                                subtitle = "Splendid! Track your objectives in the top right HUD. Return to me when you're done!"
                            )
                        ), choices = listOf(
                            makeChoice(title = "On my way!", action = "close", icon = "Doors")
                        )
                    )
                }
                modified = true
            }
        }

        if (modified) {
            val updatedStartNode = makeNode(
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
        val q = questNpcName.trim().lowercase().replace("_", " ").replace("-", " ").replace(Regex("\\s+"), " ")
        val a = effectiveNpcName.trim().lowercase().replace("_", " ").replace("-", " ").replace(Regex("\\s+"), " ")
        if (q.isEmpty() || a.isEmpty()) return false
        if (a == q) return true

        val qCompact = q.replace(" ", "")
        val aCompact = a.replace(" ", "")
        if (qCompact.isNotEmpty() && aCompact == qCompact) return true

        return Regex("(^|\\s)${Regex.escape(q)}(\\s|$)").containsMatchIn(a)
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
        return handleNpcSpokenWithShop(playerRef, npcRef, specificQuestId)?.first
    }

    private fun handleNpcSpokenWithShop(
        playerRef: PlayerRef,
        npcRef: Ref<EntityStore>,
        specificQuestId: String? = null
    ): Pair<String, String?>? {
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
                            val shopId = obj.shopId?.takeIf { it.isNotBlank() } ?: quest.shopId?.takeIf { it.isNotBlank() }
                            return obj.npcDialogue to shopId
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

    // Pass all primary constructor arguments explicitly so Kotlin does not emit
    // DefaultConstructorMarker calls across plugin classloaders.
    private fun makeNode(
        content: List<Content>,
        next: String? = null,
        choices: List<Choice> = emptyList(),
    ): DialogueNode = DialogueNode(content, next, choices)

    private fun makeContent(
        soundEventId: String = "",
        subtitle: String = "",
    ): Content = Content(soundEventId, subtitle)

    private fun makeChoice(
        title: String = "",
        next: String? = null,
        action: String? = null,
        zoneIconImage: String? = null,
        icon: String? = null,
        textColor: String? = null,
    ): Choice = Choice(title, next, action, zoneIconImage, icon, textColor)
}
