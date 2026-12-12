package dev.rm20.thankmasquests.page

import com.hypixel.hytale.codec.Codec
import com.hypixel.hytale.codec.KeyedCodec
import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage
import com.hypixel.hytale.server.core.ui.builder.EventData
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasquests.player.ActiveQuestProgress
import dev.rm20.thankmasquests.player.PlayerQuestComponent
import dev.rm20.thankmasquests.quest.Quest
import dev.rm20.thankmasquests.quest.QuestManager
import dev.rm20.thankmasquests.quest.QuestRegistry
import javax.annotation.Nonnull

class QuestLogPage(playerRef: PlayerRef) : InteractiveCustomUIPage<QuestLogPage.EventDataIn>(
    playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, EventDataIn.CODEC
) {
    private enum class Tab { ACTIVE, AVAILABLE, COMPLETED }

    private class Entry(
        val quest: Quest,
        val progress: ActiveQuestProgress? = null,
        val missingPrereqs: List<String> = emptyList(),
    )

    private var tab = Tab.ACTIVE
    private var selectedId: String? = null
    private var builtIds: List<String> = emptyList()

    override fun build(
        @Nonnull ref: Ref<EntityStore>,
        @Nonnull ui: UICommandBuilder,
        @Nonnull events: UIEventBuilder,
        @Nonnull store: Store<EntityStore>
    ) {
        ui.append("Quests/QuestLog.ui")
        val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
        val trackedId = comp?.getTrackedQuest()?.questId
        val entries = entries(ref, store, comp)
        val selected = entries.firstOrNull { it.quest.id.equals(selectedId, ignoreCase = true) } ?: entries.firstOrNull()
        selectedId = selected?.quest?.id

        for (t in Tab.entries) {
            ui.set("#Tab${t.ordinal}On.Visible", t == tab)
            events.addEventBinding(
                CustomUIEventBindingType.Activating, "#Tab${t.ordinal}",
                EventData(mapOf(EventDataIn.ACTION to "tab", EventDataIn.VALUE to t.name)), false
            )
        }
        events.addEventBinding(
            CustomUIEventBindingType.Activating, "#Close", EventData.of(EventDataIn.ACTION, "close"), false
        )

        ui.set("#QuestListContainer.Visible", selected != null)
        ui.set("#Detail.Visible", selected != null)
        ui.set("#Empty.Visible", selected == null)
        if (selected == null) {
            builtIds = emptyList()
            ui.set("#Empty.Text", when (tab) {
                Tab.ACTIVE -> "You have no active quests! Speak with NPCs in the world to find quests."
                Tab.AVAILABLE -> "No quests are available right now."
                Tab.COMPLETED -> "You haven't completed any quests yet."
            })
            return
        }

        builtIds = entries.map { it.quest.id }
        ui.clear("#QuestList")
        for ((i, entry) in entries.withIndex()) {
            ui.append("#QuestList", "Quests/QuestLogRow.ui")
            row(ui, "#QuestList[$i]", i, entry, entry === selected)
            events.addEventBinding(
                CustomUIEventBindingType.Activating, "#QuestList[$i] #RowButton",
                EventData(mapOf(EventDataIn.ACTION to "select", EventDataIn.VALUE to entry.quest.id)), false
            )
        }
        detail(ui, selected, trackedId)

        if (tab == Tab.ACTIVE) {
            events.addEventBinding(
                CustomUIEventBindingType.Activating, "#Detail #Track", EventData.of(EventDataIn.ACTION, "track"), false
            )
            events.addEventBinding(
                CustomUIEventBindingType.Activating, "#Detail #Abandon", EventData.of(EventDataIn.ACTION, "abandon"), false
            )
        }
    }

    private fun entries(ref: Ref<EntityStore>, store: Store<EntityStore>, comp: PlayerQuestComponent?): List<Entry> =
        when (tab) {
            Tab.ACTIVE -> comp?.getActiveQuestEntries().orEmpty().mapNotNull { (id, progress) ->
                QuestRegistry.getQuest(id)?.let { Entry(it, progress) }
            }
            Tab.AVAILABLE -> QuestManager.getAvailableQuests(ref, store).map { info ->
                Entry(info.quest, missingPrereqs = info.missingPrerequisites.map { it.title })
            }
            Tab.COMPLETED -> comp?.completedQuests.orEmpty().mapNotNull { QuestRegistry.getQuest(it) }.map { Entry(it) }
        }

    private fun row(ui: UICommandBuilder, sel: String, index: Int, entry: Entry, selected: Boolean) {
        val quest = entry.quest
        ui.set("$sel #Selected.Visible", selected)
        // Quests carry no icon of their own, so the design's four festive icons rotate.
        ROW_ICONS.forEachIndexed { i, id -> ui.set("$sel #$id.Visible", i == index % ROW_ICONS.size) }
        ui.set("$sel #Name.Text", quest.title)

        val done = doneCount(entry)
        val ready = entry.progress != null && done == quest.objectives.size
        ui.set("$sel #Sub.Text", when (tab) {
            Tab.ACTIVE -> if (ready) returnTo(quest) else "$done/${quest.objectives.size} objectives"
            Tab.AVAILABLE -> if (entry.missingPrereqs.isNotEmpty()) requires(entry) else from(quest).orEmpty()
            Tab.COMPLETED -> from(quest).orEmpty()
        })
        ui.set("$sel #BarTrack.Visible", tab != Tab.AVAILABLE)
        val fraction = if (quest.objectives.isEmpty()) 1f else done.toFloat() / quest.objectives.size
        ui.set("$sel #Bar.Value", if (tab == Tab.COMPLETED) 1f else fraction)
        ui.set("$sel #ReadyBadge.Visible", ready)
        ui.set("$sel #LockedBadge.Visible", entry.missingPrereqs.isNotEmpty())
    }

    private fun detail(ui: UICommandBuilder, entry: Entry, trackedId: String?) {
        val quest = entry.quest
        val tracked = quest.id.equals(trackedId, ignoreCase = true)
        val done = doneCount(entry)
        val status = when (tab) {
            Tab.ACTIVE -> when {
                done == quest.objectives.size -> returnTo(quest)
                tracked -> "Tracked"
                else -> "In progress"
            }
            Tab.AVAILABLE -> if (entry.missingPrereqs.isNotEmpty()) requires(entry) else "Available"
            Tab.COMPLETED -> "Completed"
        }
        ui.set("#DetailTitle.Text", quest.title)
        ui.set("#DetailFrom.Text", listOfNotNull(from(quest), status).joinToString("  ·  "))
        ui.set("#DetailDesc.Text", quest.description)

        ui.set("#ObjTitle.Visible", quest.objectives.isNotEmpty())
        ui.clear("#Objectives")
        for ((i, obj) in quest.objectives.withIndex()) {
            val sel = "#Objectives[$i]"
            val complete = tab == Tab.COMPLETED || entry.progress?.isObjectiveComplete(obj.id) == true
            val current = when {
                complete -> obj.count
                else -> entry.progress?.getProgress(obj.id) ?: 0
            }
            ui.append("#Objectives", "Quests/QuestLogObjective.ui")
            ui.set("$sel #CheckOn.Visible", complete)
            ui.set("$sel #CheckOff.Visible", !complete)
            ui.set("$sel #TextDone.Visible", complete)
            ui.set("$sel #Text.Visible", !complete)
            ui.set("$sel #CountDone.Visible", complete)
            ui.set("$sel #Count.Visible", !complete)
            ui.set("$sel ${if (complete) "#TextDone" else "#Text"}.Text", obj.description)
            ui.set("$sel ${if (complete) "#CountDone" else "#Count"}.Text", "${current.coerceAtMost(obj.count)}/${obj.count}")
        }

        val rewards = quest.rewards
        ui.set("#RewardTitle.Visible", rewards.coins > 0 || rewards.items.isNotEmpty())
        ui.clear("#Rewards")
        var slot = 0
        if (rewards.coins > 0) {
            ui.append("#Rewards", "Quests/QuestLogReward.ui")
            ui.set("#Rewards[$slot] #CoinIcon.Visible", true)
            ui.set("#Rewards[$slot] #Amount.Text", rewards.coins.toString())
            slot++
        }
        for (item in rewards.items) {
            ui.append("#Rewards", "Quests/QuestLogReward.ui")
            ui.set("#Rewards[$slot] #ItemIcon.Visible", true)
            ui.set("#Rewards[$slot] #ItemIcon.ItemId", item.itemId)
            ui.set("#Rewards[$slot] #Amount.Text", "x${item.quantity}")
            slot++
        }

        ui.set("#Track.Visible", tab == Tab.ACTIVE)
        ui.set("#Abandon.Visible", tab == Tab.ACTIVE)
        ui.set("#Track.Text", if (tracked) "UNTRACK" else "TRACK")
    }

    private fun doneCount(entry: Entry): Int = when {
        tab == Tab.COMPLETED -> entry.quest.objectives.size
        entry.progress == null -> 0
        else -> entry.quest.objectives.count { entry.progress.isObjectiveComplete(it.id) }
    }

    private fun from(quest: Quest): String? = quest.questGiverNpcId?.trim()?.takeIf { it.isNotEmpty() }?.let { "From $it" }

    private fun returnTo(quest: Quest): String =
        quest.getEffectiveTurnInNpc()?.takeIf { it.isNotBlank() && !quest.autoCompleteOnFinish }
            ?.let { "Ready: return to $it" } ?: "Ready to turn in"

    private fun requires(entry: Entry): String = "Requires ${entry.missingPrereqs.joinToString(", ")}"

    override fun handleDataEvent(
        @Nonnull ref: Ref<EntityStore>,
        @Nonnull store: Store<EntityStore>,
        @Nonnull data: EventDataIn
    ) {
        when (data.action) {
            "close" -> return close()
            "tab" -> {
                tab = Tab.entries.firstOrNull { it.name == data.value } ?: return
                selectedId = null
            }
            "select" -> {
                selectedId = data.value
                return updateSelectionAndDetail(ref, store, updateRows = true)
            }
            "track" -> {
                val id = selectedId ?: return
                val tracked = store.getComponent(ref, PlayerQuestComponent.componentType)
                    ?.getTrackedQuest()?.questId.equals(id, ignoreCase = true)
                QuestManager.trackQuest(playerRef, if (tracked) null else id)
                return updateSelectionAndDetail(ref, store, updateRows = false)
            }
            "abandon" -> {
                QuestManager.abandonQuest(playerRef, selectedId ?: return)
                selectedId = null
            }
            else -> return
        }
        rebuild()
    }

    private fun updateSelectionAndDetail(ref: Ref<EntityStore>, store: Store<EntityStore>, updateRows: Boolean) {
        val comp = store.getComponent(ref, PlayerQuestComponent.componentType)
        val trackedId = comp?.getTrackedQuest()?.questId
        val entries = entries(ref, store, comp)
        if (entries.map { it.quest.id } != builtIds) return rebuild()

        val selected = entries.firstOrNull { it.quest.id.equals(selectedId, ignoreCase = true) } ?: return rebuild()
        selectedId = selected.quest.id

        val ui = UICommandBuilder()
        if (updateRows) {
            for ((i, entry) in entries.withIndex()) {
                ui.set("#QuestList[$i] #Selected.Visible", entry === selected)
            }
        }
        detail(ui, selected, trackedId)
        sendUpdate(ui)
    }

    class EventDataIn {
        var action: String = ""
        var value: String = ""

        companion object {
            const val ACTION = "Action"
            const val VALUE = "Value"

            @JvmField
            val CODEC: BuilderCodec<EventDataIn> = BuilderCodec.builder(EventDataIn::class.java, ::EventDataIn)
                .append(KeyedCodec(ACTION, Codec.STRING), { d, s -> d.action = s ?: "" }, { d -> d.action }).add()
                .append(KeyedCodec(VALUE, Codec.STRING), { d, s -> d.value = s ?: "" }, { d -> d.value }).add()
                .build()
        }
    }

    private companion object {
        val ROW_ICONS = listOf("IconStar", "IconTree", "IconGift", "IconSparkle")
    }
}
