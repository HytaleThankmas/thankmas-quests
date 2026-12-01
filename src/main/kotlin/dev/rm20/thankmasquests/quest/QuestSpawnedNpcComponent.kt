package dev.rm20.thankmasquests.quest

import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.Component
import com.hypixel.hytale.component.ComponentType
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import gg.ginco.jellyparty.codec.annotations.SerialName
import gg.ginco.jellyparty.codec.annotations.SerializableObject

@SerializableObject
class QuestSpawnedNpcComponent(
    @SerialName("OwnerUuid") var ownerUuid: String = "",
    @SerialName("QuestId") var questId: String = "",
    @SerialName("ObjectiveId") var objectiveId: String = "",
    @SerialName("SessionId") var sessionId: String = "",
    @SerialName("SpawnX") var spawnX: Double = 0.0,
    @SerialName("SpawnY") var spawnY: Double = 0.0,
    @SerialName("SpawnZ") var spawnZ: Double = 0.0,
    @SerialName("CenterX") var centerX: Double = 0.0,
    @SerialName("CenterY") var centerY: Double = 0.0,
    @SerialName("CenterZ") var centerZ: Double = 0.0,
    @SerialName("Radius") var radius: Double = 5.0
) : Component<EntityStore> {

    @Transient
    var leashTickCounter: Int = 0

    override fun clone(): Component<EntityStore> =
        QuestSpawnedNpcComponent(
            ownerUuid, questId, objectiveId, sessionId,
            spawnX, spawnY, spawnZ, centerX, centerY, centerZ, radius
        )

    companion object {
        @JvmStatic
        lateinit var componentType: ComponentType<EntityStore, QuestSpawnedNpcComponent>

        @JvmField
        val CODEC: BuilderCodec<QuestSpawnedNpcComponent> = QuestSpawnedNpcComponentCodec
    }
}
