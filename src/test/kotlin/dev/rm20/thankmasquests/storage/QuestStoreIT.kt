package dev.rm20.thankmasquests.storage

import com.melodic.thankmasnet.NetConfig
import com.melodic.thankmasnet.NetCore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.Socket
import java.sql.DriverManager
import java.util.UUID

class QuestStoreIT {

    companion object {
        private val DOT_ENV: Map<String, String> by lazy {
            val map = mutableMapOf<String, String>()
            var dir: java.nio.file.Path? = java.nio.file.Path.of("").toAbsolutePath()
            while (dir != null) {
                val envFile = dir.resolve(".env")
                if (java.nio.file.Files.isRegularFile(envFile)) {
                    java.nio.file.Files.readAllLines(envFile).forEach { line ->
                        val trimmed = line.trim()
                        if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                            val eq = trimmed.indexOf('=')
                            if (eq > 0) map[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim()
                        }
                    }
                    break
                }
                dir = dir.parent
            }
            map
        }

        private fun envOrDefault(key: String, fallback: String): String =
            System.getenv(key)?.takeIf { it.isNotBlank() }
                ?: DOT_ENV[key]?.takeIf { it.isNotBlank() }
                ?: fallback

        private val PG_URL = envOrDefault("THANKMAS_TEST_POSTGRES_URL", "jdbc:postgresql://127.0.0.1:5432/hytale")
        private val PG_USER = envOrDefault("THANKMAS_TEST_POSTGRES_USER", "hytale")
        private val PG_PASS = envOrDefault("THANKMAS_TEST_POSTGRES_PASSWORD", "")
        private val REDIS_URL = envOrDefault("THANKMAS_TEST_REDIS_URL", "redis://127.0.0.1:6379")

        private fun reachable(port: Int): Boolean = try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 500)
                true
            }
        } catch (_: Exception) {
            false
        }

        private fun server(id: String, environment: String): NetCore = NetCore(
            NetConfig(id, environment, PG_URL, PG_USER, PG_PASS, 2, REDIS_URL, null, 0)
        )
    }

    @BeforeEach
    fun requireServices() {
        assumeTrue(reachable(5432) && reachable(6379), "Postgres and Redis must be running")
        try {
            DriverManager.getConnection(PG_URL, PG_USER, PG_PASS).use { conn ->
                assumeTrue(conn.isValid(1), "Postgres test database must be accessible")
            }
        } catch (e: Exception) {
            assumeTrue(false, "Postgres test database is not accessible: ${e.message}")
        }
    }

    @Test
    fun questProgressAndCompletionSyncAcrossServers() {
        val environment = "test-${UUID.randomUUID()}"
        server("a", environment).use { serverA ->
            server("b", environment).use { serverB ->
                val storeA = QuestStore(serverA.db()).apply { migrate() }
                val storeB = QuestStore(serverB.db()).apply { migrate() }

                val player = UUID.randomUUID()

                val progress = StoredActiveQuest("winter_fishing", 123456789L).apply {
                    objectives["catch_trout"] = StoredObjective("catch_trout", 0, false)
                }
                storeA.startQuest(player, progress, "winter_fishing").join()

                val afterStart = storeB.load(player).join()
                assertEquals("winter_fishing", afterStart.trackedQuestId)
                assertTrue(afterStart.activeQuests.containsKey("winter_fishing"))
                assertEquals(0, afterStart.activeQuests["winter_fishing"]!!.objectives["catch_trout"]!!.currentCount)

                storeA.updateObjective(player, "winter_fishing", "catch_trout", 3, true).join()
                val afterUpdate = storeB.load(player).join()
                val updatedObj = afterUpdate.activeQuests["winter_fishing"]!!.objectives["catch_trout"]!!
                assertEquals(3, updatedObj.currentCount)
                assertTrue(updatedObj.completed)

                storeA.completeQuest(player, "winter_fishing", null).join()
                val afterComplete = storeB.load(player).join()
                assertFalse(afterComplete.activeQuests.containsKey("winter_fishing"))
                assertEquals(listOf("winter_fishing"), afterComplete.completedQuests)
                assertNull(afterComplete.trackedQuestId)

                storeA.resetQuest(player, "winter_fishing", null).join()
                val afterReset = storeB.load(player).join()
                assertTrue(afterReset.activeQuests.isEmpty())
                assertTrue(afterReset.completedQuests.isEmpty())
            }
        }
    }
}
