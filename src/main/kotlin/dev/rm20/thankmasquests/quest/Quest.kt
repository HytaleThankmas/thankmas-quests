package dev.rm20.thankmasquests.quest

import dev.rm20.thankmasquests.assets.QuestAsset
import dev.rm20.thankmasquests.assets.QuestObjectiveAsset
import org.joml.Vector3d

enum class ObjectiveType(val keyword: String) {
    LOCATION("location"),
    SPEAK_NPC("speak_npc"),
    INTERACT("interact"),
    KILL("kill"),
    GATHER("gather"),
    CUSTOM("custom");

    companion object {
        @JvmField
        val VALUES: Array<ObjectiveType> = values()

        fun fromString(value: String): ObjectiveType {
            val trimmed = value.trim()
            val clean = trimmed.lowercase().replace("-", "_").replace(" ", "_")
            for (type in VALUES) {
                if (type.keyword.equals(clean, ignoreCase = true) ||
                    type.name.equals(clean, ignoreCase = true) ||
                    type.keyword.replace("_", "").equals(clean.replace("_", ""), ignoreCase = true) ||
                    type.name.replace("_", "").equals(clean.replace("_", ""), ignoreCase = true)
                ) {
                    return type
                }
            }
            return when (clean) {
                "goto", "reach_location" -> LOCATION
                "speak", "talk", "talk_npc" -> SPEAK_NPC
                "interact_thing", "use" -> INTERACT
                "kill_thing", "hunt", "slay" -> KILL
                "collect" -> GATHER
                else -> CUSTOM
            }
        }
    }
}

data class LocationArea(
    val x: Double,
    val y: Double,
    val z: Double,
    val radius: Double = 5.0,
    val name: String? = null
) {
    fun contains(px: Double, py: Double, pz: Double): Boolean {
        val dx = px - x
        val dy = py - y
        val dz = pz - z
        return (dx * dx + dy * dy + dz * dz) <= (radius * radius)
    }

    fun contains(pos: Vector3d): Boolean = contains(pos.x, pos.y, pos.z)
}

data class QuestItemReward(
    val itemId: String,
    val quantity: Int = 1
)

data class QuestReward(
    val coins: Int = 0,
    val items: List<QuestItemReward> = emptyList(),
    val completionMessage: String? = null
)

sealed class QuestObjective(
    open val id: String,
    open val description: String,
    open val type: ObjectiveType,
    open val count: Int = 1,
    open val location: LocationArea? = null,
    open val shopId: String? = null,
    open val shopItem: String? = null
) {
    data class GoToLocation(
        override val id: String,
        override val description: String,
        val area: LocationArea,
        override val shopId: String? = null,
        override val shopItem: String? = null
    ) : QuestObjective(id, description, ObjectiveType.LOCATION, count = 1, location = area, shopId = shopId, shopItem = shopItem)

    data class SpeakToNpc(
        override val id: String,
        override val description: String,
        val npcId: String,
        val targetLocation: LocationArea? = null,
        val npcDialogue: String? = null,
        override val shopId: String? = null,
        override val shopItem: String? = null
    ) : QuestObjective(id, description, ObjectiveType.SPEAK_NPC, count = 1, location = targetLocation, shopId = shopId, shopItem = shopItem)

    data class InteractWithThing(
        override val id: String,
        override val description: String,
        val targetId: String, // Block type or entity ID
        override val count: Int = 1,
        val targetLocation: LocationArea? = null,
        override val shopId: String? = null,
        override val shopItem: String? = null
    ) : QuestObjective(id, description, ObjectiveType.INTERACT, count = count, location = targetLocation, shopId = shopId, shopItem = shopItem)

    data class KillEntity(
        override val id: String,
        override val description: String,
        val targetEntity: String, // Model name, entity type or role
        val requiredKills: Int = 1,
        val targetLocation: LocationArea,
        override val shopId: String? = null,
        override val shopItem: String? = null
    ) : QuestObjective(id, description, ObjectiveType.KILL, count = requiredKills, location = targetLocation, shopId = shopId, shopItem = shopItem)

    data class GatherItem(
        override val id: String,
        override val description: String,
        val itemId: String,
        val requiredCount: Int = 1,
        val takeItems: Boolean = true,
        override val shopId: String? = null,
        override val shopItem: String? = null
    ) : QuestObjective(id, description, ObjectiveType.GATHER, count = requiredCount, shopId = shopId, shopItem = shopItem)

    data class Custom(
        override val id: String,
        override val description: String,
        override val count: Int = 1,
        override val location: LocationArea? = null,
        override val shopId: String? = null,
        override val shopItem: String? = null
    ) : QuestObjective(id, description, ObjectiveType.CUSTOM, count = count, location = location, shopId = shopId, shopItem = shopItem)
}

data class Quest(
    val id: String,
    val title: String,
    val description: String,
    val objectives: List<QuestObjective>,
    val rewards: QuestReward = QuestReward(),
    val questGiverNpcId: String? = null,
    val turnInNpcId: String? = null,
    val offerDialogue: String? = null,
    val inProgressDialogue: String? = null,
    val completionDialogue: String? = null,
    val autoCompleteOnFinish: Boolean = false,
    val repeatable: Boolean = false,
    val prerequisites: List<String> = emptyList(),
    val shopId: String? = null,
    val shopItems: List<String> = emptyList()
) {
    fun getEffectiveTurnInNpc(): String? = turnInNpcId ?: questGiverNpcId

    companion object {
        fun fromAsset(id: String, asset: QuestAsset): Quest {
            val objectives = asset.objectives.mapIndexed { index, objAsset ->
                parseObjective(index, objAsset, asset)
            }
            val rewards = asset.rewards?.let { r ->
                QuestReward(
                    coins = r.coins,
                    items = r.items.map { QuestItemReward(it.itemId, it.quantity) },
                    completionMessage = r.completionMessage
                )
            } ?: QuestReward()

            return Quest(
                id = id,
                title = asset.title.ifBlank { id.replace('_', ' ').replaceFirstChar { it.uppercase() } },
                description = asset.description,
                objectives = objectives,
                rewards = rewards,
                questGiverNpcId = asset.questGiverNpcId,
                turnInNpcId = asset.turnInNpcId ?: asset.questGiverNpcId,
                offerDialogue = asset.offerDialogue,
                inProgressDialogue = asset.inProgressDialogue,
                completionDialogue = asset.completionDialogue,
                autoCompleteOnFinish = asset.autoCompleteOnFinish,
                repeatable = asset.repeatable,
                prerequisites = asset.prerequisites.toList(),
                shopId = asset.shopId,
                shopItems = asset.shopItems.toList()
            )
        }

        private fun parseObjective(index: Int, asset: QuestObjectiveAsset, questAsset: QuestAsset? = null): QuestObjective {
            val objId = asset.id.ifBlank { "objective_$index" }
            val desc = asset.description.ifBlank { "Objective #$index" }
            val area = if (asset.x != null && asset.y != null && asset.z != null) {
                LocationArea(asset.x!!, asset.y!!, asset.z!!, asset.radius, asset.locationName)
            } else null

            val sId = asset.shopId
            val sItem = asset.shopItem

            val take = questAsset?.takeItems ?: asset.takeItems

            return when (asset.type) {
                ObjectiveType.LOCATION -> {
                    val loc = area ?: LocationArea(0.0, 0.0, 0.0, 10.0, asset.locationName)
                    QuestObjective.GoToLocation(objId, desc, loc, sId, sItem)
                }
                ObjectiveType.SPEAK_NPC -> {
                    QuestObjective.SpeakToNpc(objId, desc, asset.target ?: "", area, asset.npcDialogue, sId, sItem)
                }
                ObjectiveType.INTERACT -> {
                    QuestObjective.InteractWithThing(objId, desc, asset.target ?: "", asset.count, area, sId, sItem)
                }
                ObjectiveType.KILL -> {
                    val loc = area ?: throw IllegalArgumentException(
                        "Kill objective '$objId' requires X, Y, and Z coordinates."
                    )
                    QuestObjective.KillEntity(objId, desc, asset.target ?: "*", asset.count, loc, sId, sItem)
                }
                ObjectiveType.GATHER -> {
                    QuestObjective.GatherItem(
                        id = objId,
                        description = desc,
                        itemId = asset.target ?: "",
                        requiredCount = asset.count,
                        takeItems = take,
                        shopId = sId,
                        shopItem = sItem
                    )
                }
                ObjectiveType.CUSTOM -> {
                    QuestObjective.Custom(objId, desc, asset.count, area, sId, sItem)
                }
            }
        }
    }
}
