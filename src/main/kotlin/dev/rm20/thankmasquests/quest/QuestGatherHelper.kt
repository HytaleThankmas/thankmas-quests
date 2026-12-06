package dev.rm20.thankmasquests.quest

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.inventory.InventoryComponent
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.anglersalmanac.Inventory.FishBagComponent

/**
 * Quest gather helper
 * Singleton object — a single shared instance.
 * Utility holder — stateless helper functions; not meant to be instantiated.
 *
 * @constructor Creates a new QuestGatherHelper
 */
object QuestGatherHelper {

    /**
     * Counts items
     *
     * @param ref
     * @param store
     * @param itemId the item id
     * @return the int
     */
    fun countItems(
        ref: Ref<EntityStore>,
        store: Store<EntityStore>,
        itemId: String
    ): Int {
        if (itemId.isBlank()) return 0
        var total = 0

        // Count from fishing bag
        try {
            val bagType = FishBagComponent.getComponentType()
            if (bagType != null) {
                val fishBag = store.getComponent(ref, bagType)
                if (fishBag != null) {
                    val container = fishBag.inventory
                    val capacity = container.capacity.toInt()
                    for (i in 0 until capacity) {
                        val stack = container.getItemStack(i.toShort())
                        if (stack != null && !stack.isEmpty && matchesItemId(stack.itemId, itemId)) {
                            total += stack.quantity
                        }
                    }
                }
            }
        } catch (_: NoClassDefFoundError) {
        } catch (_: Exception) {
        }

        // Count from main inventory
        try {
            val container = InventoryComponent.getCombined(store, ref, *InventoryComponent.HOTBAR_FIRST)
            val capacity = container.capacity.toInt()
            for (i in 0 until capacity) {
                val stack = container.getItemStack(i.toShort())
                if (stack != null && !stack.isEmpty && matchesItemId(stack.itemId, itemId)) {
                    total += stack.quantity
                }
            }
        } catch (_: Exception) {
        }

        return total
    }

    /**
     * check if player has item
     *
     * @param ref
     * @param store
     * @param itemId the item id
     * @param requiredCount the required count
     * @return `true` if player has items
     */
    fun hasRequiredItems(
        ref: Ref<EntityStore>,
        store: Store<EntityStore>,
        itemId: String,
        requiredCount: Int
    ): Boolean {
        return countItems(ref, store, itemId) >= requiredCount
    }

    /**
     * removes item
     *
     * @param ref
     * @param store
     * @param itemId the item id
     * @param amountToTake the amount to take
     * @return `true` if items were successfully removed
     */
    fun takeItems(
        ref: Ref<EntityStore>,
        store: Store<EntityStore>,
        itemId: String,
        amountToTake: Int
    ): Boolean {
        if (amountToTake <= 0) return true
        if (itemId.isBlank()) return false

        val available = countItems(ref, store, itemId)
        if (available < amountToTake) return false

        var remaining = amountToTake

        // remove from fishing bag
        try {
            val bagType = FishBagComponent.getComponentType()
            if (bagType != null) {
                val fishBag = store.getComponent(ref, bagType)
                if (fishBag != null) {
                    val container = fishBag.inventory
                    val capacity = container.capacity.toInt()
                    for (i in 0 until capacity) {
                        if (remaining <= 0) break
                        val slot = i.toShort()
                        val stack = container.getItemStack(slot)
                        if (stack != null && !stack.isEmpty && matchesItemId(stack.itemId, itemId)) {
                            val toTake = minOf(remaining, stack.quantity)
                            val newQty = stack.quantity - toTake
                            remaining -= toTake
                            if (newQty <= 0) {
                                container.setItemStackForSlot(slot, ItemStack.EMPTY, false)
                            } else {
                                container.setItemStackForSlot(slot, stack.withQuantity(newQty), false)
                            }
                        }
                    }
                }
            }
        } catch (_: NoClassDefFoundError) {
        } catch (_: Exception) {
        }

        // remove from inv
        if (remaining > 0) {
            try {
                val container = InventoryComponent.getCombined(store, ref, *InventoryComponent.HOTBAR_FIRST)
                val capacity = container.capacity.toInt()
                for (i in 0 until capacity) {
                    if (remaining <= 0) break
                    val slot = i.toShort()
                    val stack = container.getItemStack(slot)
                    if (stack != null && !stack.isEmpty && matchesItemId(stack.itemId, itemId)) {
                        val toTake = minOf(remaining, stack.quantity)
                        val newQty = stack.quantity - toTake
                        remaining -= toTake
                        if (newQty <= 0) {
                            container.setItemStackForSlot(slot, ItemStack.EMPTY, false)
                        } else {
                            container.setItemStackForSlot(slot, stack.withQuantity(newQty), false)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        return remaining == 0
    }

    private const val FISH_PREFIX = "Fish_"
    private const val STATE_MARKER = "_State_"

    internal fun matchesItemId(stackItemId: String, targetItemId: String): Boolean {
        if (stackItemId.equals(targetItemId, ignoreCase = true)) return true

        val normalizedTarget = targetItemId.trim().removePrefix("*")
        val normalizedStack = stackItemId.trim().removePrefix("*")
        if (!normalizedTarget.startsWith(FISH_PREFIX, ignoreCase = true)) {
            return false
        }
        if (normalizedStack.equals(normalizedTarget, ignoreCase = true)) return true

        if (normalizedTarget.indexOf(STATE_MARKER, ignoreCase = true) == -1) {
            val stackBase = stripStateSuffix(normalizedStack)
            if (stackBase.equals(normalizedTarget, ignoreCase = true)) return true
        }

        return false
    }

    private fun stripStateSuffix(itemId: String): String {
        val stateIdx = itemId.indexOf(STATE_MARKER, ignoreCase = true)
        return if (stateIdx != -1) itemId.substring(0, stateIdx) else itemId
    }
}
