package dev.rm20.thankmasquests.integration

import com.hypixel.hytale.server.core.universe.PlayerRef
import dev.rm20.anglersalmanac.IEvents.LootCaughtEvent
import dev.rm20.anglersalmanac.Models.FishLootManager
import dev.rm20.anglersalmanac.Utils.FishStateManager
import dev.rm20.anglersalmanac.api.AnglersAlmanacAPI
import dev.rm20.thankmasquests.ThankmasQuests
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestObjective
import dev.rm20.thankmasquests.quest.QuestRegistry
import dev.rm20.thankmasquests.quest.QuestReward
import java.util.logging.Level

object AnglersAlmanacIntegration {
    const val QUEST_ID = "fish_hunt"
    private const val DEFAULT_VOLUME = "River"
    private val EXCLUDED_VOLUMES = setOf("fishing_fountain")

    private data class VolumeFishEntry(
        val fishId: String,
        val baseItemId: String,
        val displayName: String
    )

    data class VolumeFishStatus(
        val objectiveId: String,
        val volumeName: String,
        val displayName: String,
        val caught: Int,
        val total: Int,
        val missingFishNames: List<String>
    )

    internal fun normalizeBaseItemId(rawId: String?): String {
        if (rawId.isNullOrBlank()) return ""
        val trimmed = rawId.trim()
        val fromStateManager = runCatching { FishStateManager.getBaseItemId(trimmed) }.getOrNull()
        val candidate = if (!fromStateManager.isNullOrBlank()) fromStateManager else trimmed.removePrefix("*")
        val stateIdx = candidate.indexOf("_State_")
        return if (stateIdx != -1) candidate.substring(0, stateIdx) else candidate
    }

    private fun isFishItemId(baseItemId: String): Boolean =
        baseItemId.startsWith("Fish_", ignoreCase = true)

    private fun formatFallbackFishName(baseItemId: String): String {
        return baseItemId
            .removePrefix("Fish_")
            .removePrefix("fish_")
            .removeSuffix("_Item")
            .replace('_', ' ')
            .trim()
            .ifBlank { baseItemId }
    }

    private fun collectVolumeFish(): Map<String, List<VolumeFishEntry>> {
        val allLoot = try {
            FishLootManager.getInternalAllLoot()
        } catch (t: Throwable) {
            ThankmasQuests.LOGGER.at(Level.WARNING).log("Could not load AnglersAlmanac loot: ${t.message}")
            return emptyMap()
        }

        val byVolume = sortedMapOf<String, LinkedHashMap<String, VolumeFishEntry>>(String.CASE_INSENSITIVE_ORDER)
        for (loot in allLoot) {
            val baseItemId = normalizeBaseItemId(loot.itemID)
            if (!isFishItemId(baseItemId)) continue

            val fishId = loot.id?.takeIf { it.isNotBlank() } ?: baseItemId
            val displayName = loot.name?.takeIf { it.isNotBlank() } ?: formatFallbackFishName(baseItemId)
            val entry = VolumeFishEntry(fishId, baseItemId, displayName)

            val rawVolumes = loot.habitats?.triggerVolumes
                ?.mapNotNull { it?.trim()?.takeIf { v -> v.isNotEmpty() } }
                ?: emptyList()
            val targetVolumes = if (rawVolumes.isEmpty()) listOf(DEFAULT_VOLUME) else rawVolumes

            for (volume in targetVolumes) {
                if (EXCLUDED_VOLUMES.contains(volume.lowercase())) continue
                val fishMap = byVolume.getOrPut(volume) { linkedMapOf() }
                fishMap[baseItemId.lowercase()] = entry
            }
        }
        return byVolume.mapValues { it.value.values.toList() }
    }

    fun objectiveIdForVolume(volume: String): String =
        "fish_volume_${volume.trim().lowercase().replace(Regex("[^a-z0-9_]+"), "_")}"

    fun formatVolumeName(volume: String): String {
        if (volume.equals("Fishing_IceFishing", ignoreCase = true)) {
            return "Ice Ring"
        }
        if (volume.equals("Fishing_CrystalPond", ignoreCase = true)) {
            return "Gaia's Pond"
        }
        if (volume.equals("Fishing_Goblin", ignoreCase = true)) {
            return "Sewers"
        }
        if (volume.equals("Fishing_Village", ignoreCase = true)) {
            return "Canal"
        }
        val stripped = volume.removePrefix("Fishing_").removePrefix("fishing_")
        return stripped
            .replace('_', ' ')
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .trim()
            .ifBlank { volume }
    }

    fun registerQuest() {
        registerQuestInternal()
    }

    private fun registerQuestInternal(): Map<String, List<VolumeFishEntry>> {
        val byVolume = collectVolumeFish()
        if (byVolume.isEmpty()) return emptyMap()

        val objectives = byVolume.map { (volume, fishList) ->
            QuestObjective.Custom(
                id = objectiveIdForVolume(volume),
                description = "Catch all ${formatVolumeName(volume)} fish",
                count = fishList.size
            )
        }

        val existing = QuestRegistry.getQuest(QUEST_ID)
        val sameObjectives = existing != null &&
            existing.objectives.size == objectives.size &&
            existing.objectives.zip(objectives).all { (a, b) ->
                a.id == b.id && a.count == b.count && a.description == b.description
            }

        if (!sameObjectives) {
            val quest = Quest(
                id = QUEST_ID,
                title = "Angler's Hunt",
                description = "Catch every fish across all fishing habitats.",
                objectives = objectives,
                rewards = QuestReward(
                    completionMessage = "You caught all fish in every habitat!"
                ),
                autoCompleteOnFinish = true,
                repeatable = false
            )
            QuestRegistry.register(quest)
        }

        return byVolume
    }

    fun onLootCaught(event: LootCaughtEvent) {
        val player = event.player ?: return
        val world = player.world
        val rawItemId = event.loot?.itemID
        val baseItemId = normalizeBaseItemId(rawItemId)
        if (!isFishItemId(baseItemId)) return

        val caughtFishId = rawItemId?.let {
            runCatching { FishLootManager.getIdFromItemID(baseItemId) ?: FishLootManager.getIdFromItemID(it) }.getOrNull()
        }

        val task = Runnable {
            val ref = player.reference ?: return@Runnable
            if (!ref.isValid) return@Runnable
            val store = ref.store
            val playerRef = store.getComponent(ref, PlayerRef.getComponentType()) ?: return@Runnable

            val byVolume = registerQuestInternal()
            if (byVolume.isEmpty()) return@Runnable
            if (QuestManager.isQuestCompleted(playerRef, QUEST_ID)) return@Runnable

            if (!QuestManager.isQuestActive(playerRef, QUEST_ID)) {
                if (QuestManager.startQuest(playerRef, QUEST_ID)) {
                    QuestManager.trackQuest(playerRef, QUEST_ID)
                }
            }

            syncProgress(playerRef, byVolume, extraCaughtIds = listOfNotNull(caughtFishId, baseItemId, rawItemId), notify = true)
        }

        if (world != null) {
            world.execute(task)
        } else {
            task.run()
        }
    }

    fun syncForPlayer(playerRef: PlayerRef, notify: Boolean = false) {
        if (!QuestManager.isQuestActive(playerRef, QUEST_ID)) return
        val byVolume = registerQuestInternal()
        if (byVolume.isEmpty()) return
        syncProgress(playerRef, byVolume, emptyList(), notify)
    }

    fun getFishStatusByVolume(playerRef: PlayerRef): List<VolumeFishStatus> {
        val byVolume = registerQuestInternal()
        if (byVolume.isEmpty()) return emptyList()
        val caughtKeys = getNormalizedCaughtKeys(playerRef, emptyList()) ?: return emptyList()

        return byVolume.map { (volume, fishList) ->
            val missing = fishList
                .filterNot { isEntryCaught(it, caughtKeys) }
                .map { it.displayName }
                .sorted()
            VolumeFishStatus(
                objectiveId = objectiveIdForVolume(volume),
                volumeName = volume,
                displayName = formatVolumeName(volume),
                caught = fishList.size - missing.size,
                total = fishList.size,
                missingFishNames = missing
            )
        }
    }

    fun getMissingFishByObjective(playerRef: PlayerRef): Map<String, List<String>> =
        getFishStatusByVolume(playerRef).associate { it.objectiveId to it.missingFishNames }

    private fun isEntryCaught(entry: VolumeFishEntry, normalizedCaughtKeys: Set<String>): Boolean =
        normalizedCaughtKeys.contains(entry.fishId.lowercase()) ||
            normalizedCaughtKeys.contains(entry.baseItemId.lowercase())

    private fun getNormalizedCaughtKeys(playerRef: PlayerRef, extraCaughtIds: List<String>): Set<String>? {
        val almanac = AnglersAlmanacAPI.getAlmanac() ?: return null
        val rawCaughtKeys = almanac.getAllFishCounts(playerRef.uuid.toString()).keys + extraCaughtIds
        val normalizedCaughtKeys = HashSet<String>(rawCaughtKeys.size * 2)

        for (rawKey in rawCaughtKeys) {
            if (rawKey.isBlank()) continue
            normalizedCaughtKeys.add(rawKey.lowercase())
            val baseKey = normalizeBaseItemId(rawKey)
            if (baseKey.isNotBlank()) {
                normalizedCaughtKeys.add(baseKey.lowercase())
            }
            val lootData = runCatching { FishLootManager.getInternalFishData(rawKey) }.getOrNull()
            if (lootData != null) {
                lootData.id?.takeIf { it.isNotBlank() }?.let { normalizedCaughtKeys.add(it.lowercase()) }
                val lootBaseItem = normalizeBaseItemId(lootData.itemID)
                if (lootBaseItem.isNotBlank()) {
                    normalizedCaughtKeys.add(lootBaseItem.lowercase())
                }
            }
        }
        return normalizedCaughtKeys
    }

    private fun syncProgress(
        playerRef: PlayerRef,
        byVolume: Map<String, List<VolumeFishEntry>>,
        extraCaughtIds: List<String>,
        notify: Boolean
    ) {
        val normalizedCaughtKeys = getNormalizedCaughtKeys(playerRef, extraCaughtIds) ?: return

        for ((volume, fishList) in byVolume) {
            if (QuestManager.isQuestCompleted(playerRef, QUEST_ID)) break
            val caughtInVolume = fishList.count { isEntryCaught(it, normalizedCaughtKeys) }
            QuestManager.setObjectiveProgress(
                playerRef = playerRef,
                questId = QUEST_ID,
                objectiveId = objectiveIdForVolume(volume),
                current = caughtInVolume,
                notify = notify
            )
        }
    }
}
