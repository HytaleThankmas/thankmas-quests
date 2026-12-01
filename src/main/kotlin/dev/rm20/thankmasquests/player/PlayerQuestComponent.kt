package dev.rm20.thankmasquests.player

import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.Component
import com.hypixel.hytale.component.ComponentType
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.quest.Quest
import gg.ginco.jellyparty.codec.annotations.SerialName
import gg.ginco.jellyparty.codec.annotations.SerialWithCodec
import gg.ginco.jellyparty.codec.annotations.SerializableObject
import java.util.concurrent.ConcurrentHashMap

@SerializableObject
class ObjectiveProgress(
    @SerialName("Id") var objectiveId: String = "",

    @SerialName("Current") var currentCount: Int = 0,

    @SerialName("Done") var completed: Boolean = false
) {
    fun copy(): ObjectiveProgress = ObjectiveProgress(objectiveId, currentCount, completed)

    companion object {
        @JvmField
        val CODEC: BuilderCodec<ObjectiveProgress> = ObjectiveProgressCodec
    }
}

@SerializableObject(
    extraImports = ["com.hypixel.hytale.codec.codecs.map.MapCodec", "java.util.concurrent.ConcurrentHashMap", "java.util.function.Supplier"]
)
class ActiveQuestProgress(
    @SerialName("QuestId") var questId: String = "",

    @SerialName("StartedAt") @SerialWithCodec("Codec.LONG") var startedAt: Long = System.currentTimeMillis(),

    @SerialName("Objectives") @SerialWithCodec("MapCodec(ObjectiveProgressCodec, Supplier { ConcurrentHashMap() }, false)") var objectives: MutableMap<String, ObjectiveProgress> = ConcurrentHashMap()
) {
    fun isObjectiveComplete(objectiveId: String): Boolean = objectives[objectiveId.lowercase()]?.completed == true

    fun getProgress(objectiveId: String): Int = objectives[objectiveId.lowercase()]?.currentCount ?: 0

    fun updateProgress(objectiveId: String, current: Int, required: Int): Boolean {
        val prog = objectives.getOrPut(objectiveId.lowercase()) {
            ObjectiveProgress(objectiveId, 0, false)
        }
        prog.currentCount = current
        if (prog.currentCount >= required) {
            prog.completed = true
        }
        return prog.completed
    }

    fun setObjectiveProgress(objectiveId: String, current: Int, required: Int): Boolean {
        val prog = objectives.getOrPut(objectiveId.lowercase()) {
            ObjectiveProgress(objectiveId, 0, false)
        }
        prog.currentCount = current
        prog.completed = current >= required
        return prog.completed
    }

    fun completeObjective(objectiveId: String): Boolean {
        val prog = objectives.getOrPut(objectiveId.lowercase()) {
            ObjectiveProgress(objectiveId, 0, false)
        }
        prog.completed = true
        return true
    }

    fun isAllObjectivesComplete(quest: Quest): Boolean {
        return quest.objectives.all { obj ->
            isObjectiveComplete(obj.id)
        }
    }

    fun copy(): ActiveQuestProgress {
        val copy = ActiveQuestProgress(questId, startedAt)
        copy.objectives = ConcurrentHashMap(objectives.mapValues { it.value.copy() })
        return copy
    }

    companion object {
        @JvmField
        val CODEC: BuilderCodec<ActiveQuestProgress> = ActiveQuestProgressCodec
    }
}

@SerializableObject(
    extraImports = ["com.hypixel.hytale.codec.codecs.map.MapCodec", "java.util.concurrent.ConcurrentHashMap", "java.util.function.Supplier"]
)
class PlayerQuestComponent : Component<EntityStore> {

    @SerialName("ActiveQuests")
    @SerialWithCodec("MapCodec(ActiveQuestProgressCodec, Supplier { ConcurrentHashMap() }, false)")
    var activeQuests: MutableMap<String, ActiveQuestProgress> = ConcurrentHashMap()

    @SerialName("CompletedQuests")
    var completedQuests: List<String> = emptyList()

    @SerialName("TrackedQuestId")
    var trackedQuestId: String? = null

    fun hasActiveQuest(questId: String): Boolean = activeQuests.containsKey(questId.lowercase())

    fun getActiveQuest(questId: String): ActiveQuestProgress? = activeQuests[questId.lowercase()]

    fun getTrackedQuest(): ActiveQuestProgress? {
        val tracked = trackedQuestId ?: return activeQuests.values.firstOrNull()
        if (tracked.isEmpty()) return null
        return activeQuests[tracked.lowercase()] ?: activeQuests.values.firstOrNull()
    }

    fun setTrackedQuest(questId: String?): Boolean {
        if (questId == null) {
            trackedQuestId = ""
            return true
        }
        val key = questId.lowercase()
        if (!hasActiveQuest(key)) return false
        trackedQuestId = key
        return true
    }

    fun hasCompletedQuest(questId: String): Boolean = completedQuests.any { it.equals(questId, ignoreCase = true) }

    fun startQuest(quest: Quest): Boolean {
        val key = quest.id.lowercase()
        if (hasActiveQuest(key)) return false
        if (!quest.repeatable && hasCompletedQuest(key)) return false

        val progress = ActiveQuestProgress(quest.id, System.currentTimeMillis())
        for (obj in quest.objectives) {
            progress.objectives[obj.id.lowercase()] = ObjectiveProgress(obj.id, 0, false)
        }
        activeQuests[key] = progress
        if (trackedQuestId.isNullOrEmpty() || !hasActiveQuest(trackedQuestId!!)) {
            trackedQuestId = key
        }
        return true
    }

    fun completeQuest(quest: Quest): Boolean {
        val key = quest.id.lowercase()
        activeQuests.remove(key)
        if (!hasCompletedQuest(key)) {
            completedQuests = completedQuests + key
        }
        if (trackedQuestId.equals(key, ignoreCase = true)) {
            trackedQuestId = activeQuests.keys.firstOrNull()
        }
        return true
    }

    fun abandonQuest(questId: String): Boolean {
        val key = questId.lowercase()
        val removed = activeQuests.remove(key) != null
        if (removed && trackedQuestId.equals(key, ignoreCase = true)) {
            trackedQuestId = activeQuests.keys.firstOrNull()
        }
        return removed
    }

    fun resetQuest(questId: String) {
        val key = questId.lowercase()
        activeQuests.remove(key)
        completedQuests = completedQuests.filterNot { it.equals(key, ignoreCase = true) }
        if (trackedQuestId.equals(key, ignoreCase = true)) {
            trackedQuestId = activeQuests.keys.firstOrNull()
        }
    }

    fun getActiveQuestEntries(): List<Pair<String, ActiveQuestProgress>> =
        activeQuests.entries.map { it.key to it.value }

    fun getActiveQuestsList(): List<ActiveQuestProgress> = activeQuests.values.toList()

    override fun clone(): Component<EntityStore> {
        val copy = PlayerQuestComponent()
        copy.activeQuests = ConcurrentHashMap(activeQuests.mapValues { it.value.copy() })
        copy.completedQuests = ArrayList(completedQuests)
        copy.trackedQuestId = trackedQuestId
        return copy
    }

    companion object {
        @JvmStatic
        lateinit var componentType: ComponentType<EntityStore, PlayerQuestComponent>

        @JvmField
        val CODEC: BuilderCodec<PlayerQuestComponent> = PlayerQuestComponentCodec
    }
}
