package dev.rm20.thankmasquests.integration

import com.hypixel.hytale.server.core.universe.PlayerRef
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.QuestRegistry
import dev.rm20.thankmasvault.npc.shop.ShopItemRegistry

object VaultShopIntegration {

    fun registerShopHooks() {
        ShopItemRegistry.registerQuestChecker(object : ShopItemRegistry.QuestChecker {
            override fun isQuestCompleted(playerRef: PlayerRef, questId: String): Boolean {
                val ref = playerRef.reference ?: return false
                val comp = ref.store.getComponent(ref, PlayerQuestComponent.componentType) ?: return false
                return comp.hasCompletedQuest(questId)
            }

            override fun getCompletedQuestIds(playerRef: PlayerRef): Set<String> {
                val ref = playerRef.reference ?: return emptySet()
                val comp = ref.store.getComponent(ref, PlayerQuestComponent.componentType) ?: return emptySet()
                return comp.completedQuests.toSet()
            }

            override fun getQuestShopItems(playerRef: PlayerRef, shopId: String): List<String> {
                val ref = playerRef.reference ?: return emptyList()
                val comp = ref.store.getComponent(ref, PlayerQuestComponent.componentType) ?: return emptyList()
                val items = mutableListOf<String>()

                for ((questId, _) in comp.activeQuests) {
                    val quest = QuestRegistry.getQuest(questId) ?: continue
                    // Add items if quest specifies this shop
                    if (!quest.shopId.isNullOrBlank() && quest.shopId.equals(shopId, ignoreCase = true)) {
                        items.addAll(quest.shopItems)
                    }
                    // Add items from objectives that target this shop
                    for (obj in quest.objectives) {
                        if (!obj.shopId.isNullOrBlank() && obj.shopId.equals(shopId, ignoreCase = true)) {
                            obj.shopItem?.let { items.add(it) }
                        }
                    }
                }
                return items
            }
        })
    }
}
