package dev.rm20.thankmasquests.quest

import dev.rm20.thankmasquests.ThankmasQuests
import dev.rm20.thankmasquests.assets.QuestAsset
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

object QuestRegistry {
    private val quests = ConcurrentHashMap<String, Quest>()

    fun register(quest: Quest) {
        quests[quest.id.lowercase()] = quest
        ThankmasQuests.LOGGER.at(Level.INFO).log("Registered quest: ${quest.id} ('${quest.title}')")
    }

    fun unregister(id: String) {
        quests.remove(id.lowercase())
    }

    fun getQuest(id: String): Quest? = quests[id.lowercase()]

    fun getAllQuests(): Collection<Quest> = quests.values

    fun hasQuest(id: String): Boolean = quests.containsKey(id.lowercase())

    /**
     * Loads all quests from the Thankmas/Quests asset store.
     */
    fun loadFromAssets() {
        val map = QuestAsset.getAssetMap()
        for (entry in map.assetMap.entries) {
            val id = entry.key
            val asset = entry.value
            try {
                val quest = Quest.fromAsset(id, asset)
                register(quest)
            } catch (e: Exception) {
                ThankmasQuests.LOGGER.at(Level.SEVERE).log("Failed to load quest asset '$id': ${e.message}")
            }
        }
        ThankmasQuests.LOGGER.at(Level.INFO).log("Loaded ${quests.size} quests from assets and code.")
    }

    fun clear() {
        quests.clear()
    }
}

/**
 * builds a quest using DSL
 */
class QuestBuilder(val id: String) {
    var title: String = id
    var description: String = ""
    var questGiverNpcId: String? = null
    var turnInNpcId: String? = null
    var offerDialogue: String? = null
    var inProgressDialogue: String? = null
    var completionDialogue: String? = null
    var autoCompleteOnFinish: Boolean = false
    var repeatable: Boolean = false
    val prerequisites = mutableListOf<String>()
    val objectives = mutableListOf<QuestObjective>()
    var rewards: QuestReward = QuestReward()

    fun goToLocation(
        id: String,
        description: String,
        x: Double,
        y: Double,
        z: Double,
        radius: Double = 5.0,
        name: String? = null
    ) {
        objectives.add(QuestObjective.GoToLocation(id, description, LocationArea(x, y, z, radius, name)))
    }

    fun speakToNpc(
        id: String,
        description: String,
        npcId: String,
        location: LocationArea? = null,
        npcDialogue: String? = null
    ) {
        objectives.add(QuestObjective.SpeakToNpc(id, description, npcId, location, npcDialogue))
    }

    fun interactWith(
        id: String,
        description: String,
        targetId: String,
        count: Int = 1,
        location: LocationArea? = null
    ) {
        objectives.add(QuestObjective.InteractWithThing(id, description, targetId, count, location))
    }

    fun kill(id: String, description: String, targetEntity: String, count: Int = 1, location: LocationArea? = null) {
        objectives.add(QuestObjective.KillEntity(id, description, targetEntity, count, location))
    }

    fun gather(id: String, description: String, itemId: String, count: Int = 1) {
        objectives.add(QuestObjective.GatherItem(id, description, itemId, count))
    }

    fun rewards(coins: Int = 0, items: List<QuestItemReward> = emptyList(), completionMessage: String? = null) {
        this.rewards = QuestReward(coins, items, completionMessage)
    }

    fun build(): Quest = Quest(
        id = id,
        title = title,
        description = description,
        objectives = objectives.toList(),
        rewards = rewards,
        questGiverNpcId = questGiverNpcId,
        turnInNpcId = turnInNpcId ?: questGiverNpcId,
        offerDialogue = offerDialogue,
        inProgressDialogue = inProgressDialogue,
        completionDialogue = completionDialogue,
        autoCompleteOnFinish = autoCompleteOnFinish,
        repeatable = repeatable,
        prerequisites = prerequisites.toList()
    )
}

fun quest(id: String, block: QuestBuilder.() -> Unit): Quest {
    val builder = QuestBuilder(id)
    builder.block()
    val q = builder.build()
    QuestRegistry.register(q)
    return q
}
