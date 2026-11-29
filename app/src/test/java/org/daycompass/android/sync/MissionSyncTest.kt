package org.daycompass.android.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.daycompass.android.api.DeviceApiClient
import org.daycompass.android.api.TestValues
import org.daycompass.android.missions.FakeMissionDao
import org.daycompass.android.missions.Mission
import org.daycompass.android.missions.MissionChanges
import org.daycompass.android.missions.MissionStore
import org.daycompass.android.missions.Task
import org.daycompass.android.missions.TimeEntry
import org.daycompass.android.pairing.DeviceSetup
import org.daycompass.android.pairing.SetupState
import org.daycompass.android.token.DeviceTokenStore
import org.daycompass.android.token.SoftwareTokenCipher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress

class MissionSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val client =
        HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build().let {
            OkHttpClient.Builder().sslSocketFactory(it.sslSocketFactory(), it.trustManager).build()
        }
    private val dao = FakeMissionDao()
    private val loggedRejections = mutableListOf<Map<String, Int>>()
    private val setup by lazy {
        DeviceSetup(
            DeviceTokenStore(File(folder.root, "device_token.bin"), SoftwareTokenCipher()),
            File(folder.root, "server_url.txt"),
        ) { DeviceApiClient(it, client) }
    }
    private val sync by lazy { MissionSync(dao, setup, { DeviceApiClient(it, client) }, { loggedRejections += it }) }

    init {
        server.useHttps(
            HandshakeCertificates
                .Builder()
                .heldCertificate(certificate)
                .build()
                .sslSocketFactory(),
        )
        server.start(InetAddress.getByName("localhost"), 0)
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun pushSendsEditedRecordsWholeAndAppliedOnesAreCleanAgain() {
        pair()
        val mission = mission(dirty = true)
        val task = task(missionId = mission.id, dirty = true)
        dao.saveMission(mission)
        dao.saveMission(mission(dirty = false))
        dao.saveTask(task)
        server.enqueue(
            response(
                results(missions = listOf("applied"), tasks = listOf("applied")),
                MissionChanges(
                    missions = listOf(mission.copy(dirty = false)),
                    tasks = listOf(task.copy(dirty = false)),
                ),
                cursor = 7,
            ),
        )

        assertEquals(SyncResult.Done, sync.sync())

        val request = server.takeRequest()
        assertTrue(request.url.encodedPath.endsWith("/api/v1/missions/sync"))
        assertTrue(request.headers["Authorization"]!!.startsWith("Bearer dcd_"))
        val body = body(request)
        assertEquals(0L, body["cursor"]!!.jsonPrimitive.long)
        val sent = body["missions"]!!.jsonArray.single().jsonObject
        assertEquals(mission.id, sent["id"]!!.jsonPrimitive.content)
        // Every field goes out, nulls included; the local dirty flag never does.
        assertEquals(JsonNull, sent["description"])
        assertFalse("dirty" in sent)
        assertEquals(1, body["tasks"]!!.jsonArray.size)
        assertTrue(dao.missions.values.none { it.dirty } && dao.tasks.values.none { it.dirty })
        assertEquals(7L, dao.syncCursor)
    }

    @Test
    fun pullAppliesTheServersVersionsOverTheLocalCopy() {
        pair()
        dao.syncCursor = 5
        val task = task(dirty = false).also(dao::saveTask)
        val entry =
            TimeEntry(
                TestValues.hex(),
                task.id,
                1_799_990_000,
                1_799_990_600,
                updatedAt = 100,
            ).also(dao::saveTimeEntry)
        val newer = task.copy(title = "Beta", updatedAt = 200)
        val added = mission(dirty = false)
        val tombstone = entry.copy(deleted = true, updatedAt = 300)
        server.enqueue(
            response(
                changes =
                    MissionChanges(
                        missions = listOf(added),
                        tasks = listOf(newer),
                        timeEntries = listOf(tombstone),
                    ),
                cursor = 9,
            ),
        )

        assertEquals(SyncResult.Done, sync.sync())

        assertEquals(5L, body(server.takeRequest())["cursor"]!!.jsonPrimitive.long)
        assertEquals(newer, dao.tasks[task.id])
        assertEquals(added, dao.missions[added.id])
        assertTrue(dao.timeEntries.getValue(entry.id).deleted)
        assertEquals(9L, dao.syncCursor)
    }

    @Test
    fun pullGoesOnWhileTheServerHasMore() {
        pair()
        val first = mission(dirty = false)
        val second = mission(dirty = false)
        server.enqueue(response(changes = MissionChanges(missions = listOf(first)), cursor = 3, hasMore = true))
        server.enqueue(response(changes = MissionChanges(missions = listOf(second)), cursor = 6))

        assertEquals(SyncResult.Done, sync.sync())

        assertEquals(0L, body(server.takeRequest())["cursor"]!!.jsonPrimitive.long)
        assertEquals(3L, body(server.takeRequest())["cursor"]!!.jsonPrimitive.long)
        assertEquals(setOf(first.id, second.id), dao.missions.keys)
        assertEquals(6L, dao.syncCursor)
    }

    @Test
    fun staleTakesTheServersWinner() {
        pair()
        val mine = task(dirty = true).copy(title = "Alpha", updatedAt = 100)
        dao.saveTask(mine)
        val winner = mine.copy(title = "Beta", updatedAt = 150, dirty = false)
        server.enqueue(response(results(tasks = listOf("stale")), MissionChanges(tasks = listOf(winner))))

        assertEquals(SyncResult.Done, sync.sync())

        assertEquals(winner, dao.tasks[mine.id])
    }

    @Test
    fun rejectedIsLoggedByReasonAndNotSentAgain() {
        pair()
        val entry = TimeEntry(TestValues.hex(), TestValues.hex(), 1_799_990_000, updatedAt = 100, dirty = true)
        dao.saveTimeEntry(entry)
        server.enqueue(response(results(timeEntries = listOf("rejected:task_unknown")), cursor = 2))
        server.enqueue(response(cursor = 2))

        assertEquals(SyncResult.Done, sync.sync())
        assertEquals(SyncResult.Done, sync.sync())

        assertEquals(listOf(mapOf("task_unknown" to 1)), loggedRejections)
        assertEquals(1, body(server.takeRequest())["time_entries"]!!.jsonArray.size)
        assertEquals(0, body(server.takeRequest())["time_entries"]!!.jsonArray.size)
        assertFalse(dao.timeEntries.getValue(entry.id).dirty)
    }

    @Test
    fun invalidCursorStartsOverFromZeroAndPushesEverythingAgain() {
        pair()
        dao.syncCursor = 40
        val known = mission(dirty = false).also(dao::saveMission)
        server.enqueue(json(400, """{"error":{"code":"invalid_sync_cursor","message":"x"}}"""))
        server.enqueue(response(results(missions = listOf("applied")), cursor = 12))

        assertEquals(SyncResult.Done, sync.sync())

        assertEquals(40L, body(server.takeRequest())["cursor"]!!.jsonPrimitive.long)
        val again = body(server.takeRequest())
        assertEquals(0L, again["cursor"]!!.jsonPrimitive.long)
        assertEquals(
            known.id,
            again["missions"]!!
                .jsonArray
                .single()
                .jsonObject["id"]!!
                .jsonPrimitive.content,
        )
        assertFalse(dao.missions.getValue(known.id).dirty)
        assertEquals(12L, dao.syncCursor)
    }

    @Test
    fun unauthorizedStopsKeepsLocalEditsAndAsksToPairAgain() {
        pair()
        val mission = mission(dirty = true).also(dao::saveMission)
        server.enqueue(json(401, """{"error":{"code":"unauthenticated","message":"x"}}"""))

        assertEquals(SyncResult.NeedsRepairing, sync.sync())

        assertTrue(dao.missions.getValue(mission.id).dirty)
        assertEquals(SetupState.NeedsRepairing, setup.load())
        // No further device request until the user pairs again.
        assertEquals(SyncResult.NeedsRepairing, sync.sync())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun rateLimitKeepsLocalEditsAndTheCursor() {
        pair()
        dao.syncCursor = 4
        val mission = mission(dirty = true).also(dao::saveMission)
        server.enqueue(
            json(429, """{"error":{"code":"rate_limited","message":"x"}}""")
                .newBuilder()
                .addHeader("Retry-After", "120")
                .build(),
        )

        assertEquals(SyncResult.RateLimited(120), sync.sync())

        assertTrue(dao.missions.getValue(mission.id).dirty)
        assertEquals(4L, dao.syncCursor)
    }

    @Test
    fun anEditMadeWhileTheSyncIsUnderwayIsKeptForTheNextPush() {
        pair()
        val store = MissionStore(dao, clock = { 1_800_000_000 }, onChange = {})
        val sent = task(dirty = true).also(dao::saveTask)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    store.save(sent.copy(title = "Edited meanwhile"))
                    return response(
                        results(tasks = listOf("applied")),
                        MissionChanges(tasks = listOf(sent.copy(dirty = false))),
                    )
                }
            }

        assertEquals(SyncResult.Done, sync.sync())

        val kept = dao.tasks.getValue(sent.id)
        assertEquals("Edited meanwhile", kept.title)
        assertTrue(kept.dirty)
    }

    @Test
    fun bigBacklogsGoOutWithinTheRecordLimitMissionsFirst() {
        pair()
        val mission = mission(dirty = true).also(dao::saveMission)
        repeat(500) { dao.saveTask(task(missionId = mission.id, dirty = true)) }
        val pushes = applyEverything()

        assertEquals(SyncResult.Done, sync.sync())

        assertEquals(
            listOf(1 to 499, 0 to 1),
            pushes.map {
                it["missions"]!!.jsonArray.size to
                    it["tasks"]!!.jsonArray.size
            },
        )
        assertTrue(dao.tasks.values.none { it.dirty } && dao.missions.values.none { it.dirty })
    }

    @Test
    fun bigRecordsGoOutWithinTheBodyLimit() {
        pair()
        val text = "x".repeat(2000)
        repeat(200) { dao.saveMission(mission(dirty = true).copy(description = text, why = text)) }
        val sizes = mutableListOf<Long>()
        val pushes = applyEverything(sizes)

        assertEquals(SyncResult.Done, sync.sync())

        assertTrue(pushes.size > 1)
        assertTrue(sizes.all { it <= DeviceApiClient.MAX_BATCH_BYTES })
        assertEquals(200, pushes.sumOf { it["missions"]!!.jsonArray.size })
        assertTrue(dao.missions.values.none { it.dirty })
    }

    /** A server that applies whatever it is sent; returns the pushes as they arrive. */
    private fun applyEverything(sizes: MutableList<Long> = mutableListOf()): List<JsonObject> {
        val pushes = mutableListOf<JsonObject>()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    sizes += request.bodySize
                    val push = body(request).also(pushes::add)
                    val applied = { kind: String -> List(push[kind]!!.jsonArray.size) { "applied" } }
                    return response(
                        results(applied("missions"), applied("tasks"), applied("time_entries"), applied("reviews")),
                        cursor = pushes.size.toLong(),
                    )
                }
            }
        return pushes
    }

    private fun pair() {
        server.enqueue(
            json(
                201,
                """{"device_token":"${TestValues.tokenValue()}","device":{"id":"$DEVICE_ID",
                   "name":"Pixel 8","platform":"android","created_at":1,"last_seen_at":1,"revoked_at":null},
                   "server_time":1}""",
            ),
        )
        setup.pair(server.url("/"), TestValues.pairingCode(), "Pixel 8")
        server.takeRequest()
    }

    private fun mission(dirty: Boolean) =
        Mission(
            id = TestValues.hex(),
            title = "Alpha",
            colour = 2,
            weeklyGoalSecs = 3600,
            updatedAt = 100,
            dirty = dirty,
        )

    private fun task(
        missionId: String? = null,
        dirty: Boolean,
    ) = Task(
        id = TestValues.hex(),
        missionId = missionId,
        title = "Alpha",
        position = "a0",
        updatedAt = 100,
        dirty = dirty,
    )

    private fun body(request: RecordedRequest) = Json.parseToJsonElement(request.body!!.utf8()).jsonObject

    /** Statuses per kind, in push order; `rejected:<reason>` for a rejection. */
    private fun results(
        missions: List<String> = emptyList(),
        tasks: List<String> = emptyList(),
        timeEntries: List<String> = emptyList(),
        reviews: List<String> = emptyList(),
    ): String {
        fun views(statuses: List<String>) =
            statuses
                .mapIndexed { index, status ->
                    val reason = status.substringAfter("rejected:", "")
                    if (reason.isEmpty()) {
                        """{"index":$index,"status":"$status"}"""
                    } else {
                        """{"index":$index,"status":"rejected","reason":"$reason"}"""
                    }
                }.joinToString(",", "[", "]")
        return """{"missions":${views(missions)},"tasks":${views(tasks)},""" +
            """"time_entries":${views(timeEntries)},"reviews":${views(reviews)}}"""
    }

    private fun response(
        results: String = results(),
        changes: MissionChanges = MissionChanges(),
        cursor: Long = 1,
        hasMore: Boolean = false,
    ): MockResponse {
        val encoded = DeviceApiClient.missionsJson.encodeToString(MissionChanges.serializer(), changes)
        return json(
            200,
            """{"results":$results,"changes":$encoded,"cursor":$cursor,"has_more":$hasMore,"server_time":1800000000}""",
        )
    }

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse
        .Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

    private companion object {
        const val DEVICE_ID = "0199aaaa-0000-7000-8000-000000000001"
    }
}
