package dev.rm20.thankmasquests.assets

import com.hypixel.hytale.assetstore.AssetRegistry
import com.hypixel.hytale.assetstore.AssetStore
import com.hypixel.hytale.assetstore.map.DefaultAssetMap
import dev.rm20.thankmasquests.quest.ObjectiveType
import gg.ginco.jellyparty.codec.AssetBase
import gg.ginco.jellyparty.codec.annotations.SerialName
import gg.ginco.jellyparty.codec.annotations.SerialWithCodec
import gg.ginco.jellyparty.codec.annotations.SerializableAsset
import gg.ginco.jellyparty.codec.annotations.SerializableObject

@SerializableAsset(
    path = "Thankmas/Quests",
    extraImports = [
        "com.hypixel.hytale.codec.codecs.array.ArrayCodec",
        "java.util.function.IntFunction",
        "dev.rm20.thankmasquests.assets.QuestObjectiveAsset",
        "dev.rm20.thankmasquests.assets.QuestObjectiveAssetCodec",
        "dev.rm20.thankmasquests.assets.QuestRewardAsset",
        "dev.rm20.thankmasquests.assets.QuestRewardAssetCodec"
    ]
)
class QuestAsset : AssetBase<QuestAsset>() {

    @SerialName("Title")
    var title: String = ""

    @SerialName("Description")
    var description: String = ""

    @SerialName("Objectives")
    @SerialWithCodec("ArrayCodec(QuestObjectiveAssetCodec, IntFunction { size -> java.lang.reflect.Array.newInstance(QuestObjectiveAsset::class.java, size) as Array<QuestObjectiveAsset> })")
    var objectives: Array<QuestObjectiveAsset> = emptyArray()

    @SerialName("Rewards")
    @SerialWithCodec("QuestRewardAssetCodec")
    var rewards: QuestRewardAsset? = null

    @SerialName("Prerequisites")
    @SerialWithCodec("com.hypixel.hytale.codec.Codec.STRING_ARRAY")
    var prerequisites: Array<String> = emptyArray()

    @SerialName("QuestGiverNpcId")
    var questGiverNpcId: String? = null

    @SerialName("TurnInNpcId")
    var turnInNpcId: String? = null

    @SerialName("OfferDialogue")
    var offerDialogue: String? = null

    @SerialName("InProgressDialogue")
    var inProgressDialogue: String? = null

    @SerialName("CompletionDialogue")
    var completionDialogue: String? = null

    @SerialName("AutoCompleteOnFinish")
    var autoCompleteOnFinish: Boolean = false

    @SerialName("Repeatable")
    var repeatable: Boolean = false

    @SerialName("TakeItems")
    var takeItems: Boolean? = null

    @SerialName("ShopId")
    var shopId: String? = null

    @SerialName("ShopItems")
    @SerialWithCodec("com.hypixel.hytale.codec.Codec.STRING_ARRAY")
    var shopItems: Array<String> = emptyArray()

    companion object {
        private var ASSET_STORE: AssetStore<String, QuestAsset, DefaultAssetMap<String, QuestAsset>>? = null

        @JvmStatic
        fun getAssetStore(): AssetStore<String, QuestAsset, DefaultAssetMap<String, QuestAsset>> {
            if (ASSET_STORE == null) {
                ASSET_STORE = AssetRegistry.getAssetStore(QuestAsset::class.java)
            }
            return ASSET_STORE!!
        }

        @JvmStatic
        fun getAssetMap(): DefaultAssetMap<String, QuestAsset> = getAssetStore().assetMap

        @JvmStatic
        fun getById(id: String): QuestAsset? = getAssetMap().getAsset(id)

        @JvmStatic
        fun getAll(): Collection<QuestAsset> = getAssetMap().assetMap.values
    }
}

@SerializableObject(
    extraImports = [
        "dev.rm20.thankmasquests.quest.ObjectiveType",
        "dev.rm20.thankmasquests.quest.ObjectiveTypeCodec"
    ]
)
class QuestObjectiveAsset(
    @SerialName("Id")
    var id: String = "",

    @SerialName("Type")
    @SerialWithCodec("ObjectiveTypeCodec")
    var type: ObjectiveType = ObjectiveType.LOCATION,

    @SerialName("Description")
    var description: String = "",

    @SerialName("Target")
    var target: String? = null,

    @SerialName("Count")
    var count: Int = 1,

    @SerialName("TakeItems")
    var takeItems: Boolean = true,

    @SerialName("X")
    var x: Double? = null,

    @SerialName("Y")
    var y: Double? = null,

    @SerialName("Z")
    var z: Double? = null,

    @SerialName("Radius")
    var radius: Double = 5.0,

    @SerialName("LocationName")
    var locationName: String? = null,

    @SerialName("NpcDialogue")
    var npcDialogue: String? = null,

    @SerialName("ShopId")
    var shopId: String? = null,

    @SerialName("ShopItem")
    var shopItem: String? = null
)

@SerializableObject(
    extraImports = [
        "com.hypixel.hytale.codec.codecs.array.ArrayCodec",
        "java.util.function.IntFunction",
        "dev.rm20.thankmasquests.assets.QuestItemRewardAsset",
        "dev.rm20.thankmasquests.assets.QuestItemRewardAssetCodec"
    ]
)
class QuestRewardAsset(
    @SerialName("Coins")
    var coins: Int = 0,

    @SerialName("Items")
    @SerialWithCodec("ArrayCodec(QuestItemRewardAssetCodec, IntFunction { size -> java.lang.reflect.Array.newInstance(QuestItemRewardAsset::class.java, size) as Array<QuestItemRewardAsset> })")
    var items: Array<QuestItemRewardAsset> = emptyArray(),

    @SerialName("CompletionMessage")
    var completionMessage: String? = null
)

@SerializableObject
class QuestItemRewardAsset(
    @SerialName("ItemId")
    var itemId: String = "",

    @SerialName("Quantity")
    var quantity: Int = 1
)
