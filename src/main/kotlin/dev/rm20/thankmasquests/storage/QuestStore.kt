package dev.rm20.thankmasquests.storage

import com.melodic.thankmasnet.Db
import java.sql.Connection
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

data class StoredObjective(
    val objectiveId: String,
    var currentCount: Int = 0,
    var completed: Boolean = false
)

data class StoredActiveQuest(
    val questId: String,
    val startedAt: Long,
    val objectives: MutableMap<String, StoredObjective> = ConcurrentHashMap()
)

data class QuestPlayerData(
    val activeQuests: MutableMap<String, StoredActiveQuest> = ConcurrentHashMap(),
    val completedQuests: List<String> = emptyList(),
    val trackedQuestId: String? = null
)

class QuestStore(private val db: Db) {
    companion object {
        const val MODULE = "thankmasquests"
        val MIGRATIONS = arrayOf("db/thankmasquests/V1__quest_tables.sql")
    }

    fun migrate() {
        db.migrate(MODULE, QuestStore::class.java.classLoader, *MIGRATIONS)
    }

    fun load(player: UUID): CompletableFuture<QuestPlayerData> {
        return db.queryAsync { conn ->
            var trackedQuestId: String? = null
            conn.prepareStatement("SELECT tracked_quest_id FROM quests_player_state WHERE player_uuid = ?").use { ps ->
                ps.setObject(1, player)
                ps.executeQuery().use { rs ->
                    if (rs.next()) {
                        trackedQuestId = rs.getString(1)
                    }
                }
            }

            val activeQuests = ConcurrentHashMap<String, StoredActiveQuest>()
            conn.prepareStatement("SELECT quest_id, started_at FROM quests_active WHERE player_uuid = ?").use { ps ->
                ps.setObject(1, player)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val questId = rs.getString(1)
                        val startedAt = rs.getLong(2)
                        activeQuests[questId.lowercase()] = StoredActiveQuest(questId, startedAt)
                    }
                }
            }

            conn.prepareStatement(
                "SELECT quest_id, objective_id, current_count, done FROM quests_objectives WHERE player_uuid = ?"
            ).use { ps ->
                ps.setObject(1, player)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val questKey = rs.getString(1).lowercase()
                        val progress = activeQuests[questKey] ?: continue
                        val objId = rs.getString(2)
                        progress.objectives[objId.lowercase()] = StoredObjective(
                            objectiveId = objId,
                            currentCount = rs.getInt(3),
                            completed = rs.getBoolean(4)
                        )
                    }
                }
            }

            val completedQuests = mutableListOf<String>()
            conn.prepareStatement(
                "SELECT quest_id FROM quests_completed WHERE player_uuid = ? ORDER BY completed_at, quest_id"
            ).use { ps ->
                ps.setObject(1, player)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        completedQuests.add(rs.getString(1))
                    }
                }
            }

            QuestPlayerData(
                activeQuests = activeQuests,
                completedQuests = completedQuests,
                trackedQuestId = trackedQuestId
            )
        }
    }

    private fun upsertPlayerState(conn: Connection, player: UUID, trackedQuestId: String?) {
        conn.prepareStatement(
            """
            INSERT INTO quests_player_state (player_uuid, tracked_quest_id, updated_at)
            VALUES (?, ?, now())
            ON CONFLICT (player_uuid) DO UPDATE
            SET tracked_quest_id = EXCLUDED.tracked_quest_id,
                updated_at = now()
            """.trimIndent()
        ).use { ps ->
            ps.setObject(1, player)
            ps.setString(2, trackedQuestId)
            ps.executeUpdate()
        }
    }

    fun startQuest(player: UUID, progress: StoredActiveQuest, trackedQuestId: String?): CompletableFuture<Void> {
        val questKey = progress.questId.lowercase()
        val objectives = progress.objectives.values.map { it.copy() }
        return db.transactionAsync { conn ->
            conn.prepareStatement(
                """
                INSERT INTO quests_active (player_uuid, quest_id, started_at)
                VALUES (?, ?, ?)
                ON CONFLICT (player_uuid, quest_id) DO UPDATE
                SET started_at = EXCLUDED.started_at
                """.trimIndent()
            ).use { ps ->
                ps.setObject(1, player)
                ps.setString(2, questKey)
                ps.setLong(3, progress.startedAt)
                ps.executeUpdate()
            }

            if (objectives.isNotEmpty()) {
                conn.prepareStatement(
                    """
                    INSERT INTO quests_objectives (player_uuid, quest_id, objective_id, current_count, done)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (player_uuid, quest_id, objective_id) DO UPDATE
                    SET current_count = EXCLUDED.current_count,
                        done = EXCLUDED.done
                    """.trimIndent()
                ).use { ps ->
                    for (obj in objectives) {
                        ps.setObject(1, player)
                        ps.setString(2, questKey)
                        ps.setString(3, obj.objectiveId.lowercase())
                        ps.setInt(4, obj.currentCount)
                        ps.setBoolean(5, obj.completed)
                        ps.addBatch()
                    }
                    ps.executeBatch()
                }
            }

            upsertPlayerState(conn, player, trackedQuestId)
            null
        }
    }

    fun updateObjective(
        player: UUID,
        questId: String,
        objectiveId: String,
        currentCount: Int,
        completed: Boolean
    ): CompletableFuture<Void> {
        val questKey = questId.lowercase()
        val objKey = objectiveId.lowercase()
        return db.queryAsync { conn ->
            conn.prepareStatement(
                """
                INSERT INTO quests_objectives (player_uuid, quest_id, objective_id, current_count, done)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (player_uuid, quest_id, objective_id) DO UPDATE
                SET current_count = EXCLUDED.current_count,
                    done = EXCLUDED.done
                """.trimIndent()
            ).use { ps ->
                ps.setObject(1, player)
                ps.setString(2, questKey)
                ps.setString(3, objKey)
                ps.setInt(4, currentCount)
                ps.setBoolean(5, completed)
                ps.executeUpdate()
            }
            null
        }
    }

    fun completeQuest(player: UUID, questId: String, trackedQuestId: String?): CompletableFuture<Void> {
        val questKey = questId.lowercase()
        return db.transactionAsync { conn ->
            conn.prepareStatement("DELETE FROM quests_active WHERE player_uuid = ? AND quest_id = ?").use { ps ->
                ps.setObject(1, player)
                ps.setString(2, questKey)
                ps.executeUpdate()
            }
            conn.prepareStatement(
                "INSERT INTO quests_completed (player_uuid, quest_id) VALUES (?, ?) ON CONFLICT DO NOTHING"
            ).use { ps ->
                ps.setObject(1, player)
                ps.setString(2, questKey)
                ps.executeUpdate()
            }
            upsertPlayerState(conn, player, trackedQuestId)
            null
        }
    }

    fun markCompleted(player: UUID, questIds: Collection<String>): CompletableFuture<Void> {
        val clean = questIds.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return CompletableFuture.completedFuture(null)
        return db.queryAsync { conn ->
            conn.prepareStatement(
                "INSERT INTO quests_completed (player_uuid, quest_id) VALUES (?, ?) ON CONFLICT DO NOTHING"
            ).use { ps ->
                for (questId in clean) {
                    ps.setObject(1, player)
                    ps.setString(2, questId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            null
        }
    }

    fun abandonQuest(player: UUID, questId: String, trackedQuestId: String?): CompletableFuture<Void> {
        val questKey = questId.lowercase()
        return db.transactionAsync { conn ->
            conn.prepareStatement("DELETE FROM quests_active WHERE player_uuid = ? AND quest_id = ?").use { ps ->
                ps.setObject(1, player)
                ps.setString(2, questKey)
                ps.executeUpdate()
            }
            upsertPlayerState(conn, player, trackedQuestId)
            null
        }
    }

    fun resetQuest(player: UUID, questId: String, trackedQuestId: String?): CompletableFuture<Void> {
        val questKey = questId.lowercase()
        return db.transactionAsync { conn ->
            conn.prepareStatement("DELETE FROM quests_active WHERE player_uuid = ? AND quest_id = ?").use { ps ->
                ps.setObject(1, player)
                ps.setString(2, questKey)
                ps.executeUpdate()
            }
            conn.prepareStatement("DELETE FROM quests_completed WHERE player_uuid = ? AND quest_id = ?").use { ps ->
                ps.setObject(1, player)
                ps.setString(2, questKey)
                ps.executeUpdate()
            }
            upsertPlayerState(conn, player, trackedQuestId)
            null
        }
    }

    fun setTrackedQuest(player: UUID, trackedQuestId: String?): CompletableFuture<Void> {
        return db.queryAsync { conn ->
            upsertPlayerState(conn, player, trackedQuestId)
            null
        }
    }
}
