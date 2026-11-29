package org.daycompass.android.sync

import kotlinx.serialization.KSerializer
import okhttp3.HttpUrl
import org.daycompass.android.api.ApiResult
import org.daycompass.android.api.DeviceApiClient
import org.daycompass.android.api.DeviceToken
import org.daycompass.android.api.RecordOutcome
import org.daycompass.android.missions.Mission
import org.daycompass.android.missions.MissionChanges
import org.daycompass.android.missions.MissionDao
import org.daycompass.android.missions.Review
import org.daycompass.android.missions.Task
import org.daycompass.android.missions.TimeEntry
import org.daycompass.android.pairing.DeviceSetup
import org.daycompass.android.pairing.SetupState

/**
 * Syncs the local missions copy with `POST /api/v1/missions/sync`: pushes what was edited
 * here, applies what the server sends back over the local copy, and goes on while the server
 * has more or not everything fit into one request. Records rejected by the server are not sent
 * again until they are edited; only the reason codes are logged, never what the record held.
 */
class MissionSync(
    private val dao: MissionDao,
    private val setup: DeviceSetup,
    private val clientFor: (HttpUrl) -> DeviceApiClient = { DeviceApiClient(it) },
    private val logRejections: (Map<String, Int>) -> Unit = {},
) {
    @Synchronized
    fun sync(): SyncResult {
        val paired = setup.load()
        if (paired !is SetupState.Paired) return paired.toSyncResult()
        val client = clientFor(paired.serverUrl)
        // shortcut: at most MAX_ROUNDS requests per run, well inside the route's 30 a minute;
        // a bigger backlog continues on the next run. Schedule a follow-up if that ever matters.
        var result: SyncResult? = null
        var rounds = 0
        while (result == null && rounds++ < MAX_ROUNDS) result = round(client, paired.token)
        return result ?: SyncResult.Done
    }

    /** One request. Returns `null` while there is more to push or pull. */
    private fun round(
        client: DeviceApiClient,
        token: DeviceToken,
    ): SyncResult? {
        val (push, full) = nextPush()
        val cursor = dao.cursor() ?: 0
        val result = client.syncMissions(token, cursor, push)
        return when {
            result is ApiResult.Success -> {
                val sync = result.value
                dao.applySync(push, sync.changes, sync.cursor)
                val rejected = sync.outcomes.filterIsInstance<RecordOutcome.Rejected>()
                if (rejected.isNotEmpty()) logRejections(rejected.groupingBy { it.reason ?: "unknown" }.eachCount())
                if (sync.hasMore || full) null else SyncResult.Done
            }

            // The server lost state, for example restored from a backup: start over.
            result is ApiResult.ApiError && result.code == INVALID_SYNC_CURSOR && cursor != 0L -> {
                dao.restartSync()
                null
            }

            else -> {
                result.toFailure(setup)
            }
        }
    }

    /**
     * Dirty records within the request limits, missions first, then tasks, time entries and
     * reviews: a record is never sent before one it names. `full` when some had to wait.
     */
    private fun nextPush(): Pair<MissionChanges, Boolean> {
        val budget = Budget()
        val missions = budget.take(dao.dirtyMissions(budget.records), Mission.serializer())
        val tasks = budget.take(dao.dirtyTasks(budget.records), Task.serializer())
        val entries = budget.take(dao.dirtyTimeEntries(budget.records), TimeEntry.serializer())
        val reviews = budget.take(dao.dirtyReviews(budget.records), Review.serializer())
        return MissionChanges(missions, tasks, entries, reviews) to budget.full
    }

    private class Budget {
        var records = DeviceApiClient.MAX_SYNC_RECORDS
        var bytes = DeviceApiClient.MAX_BATCH_BYTES - ENVELOPE_BYTES
        var full = false

        /** The leading [candidates] that still fit; once one does not, nothing else is taken. */
        fun <T> take(
            candidates: List<T>,
            serializer: KSerializer<T>,
        ): List<T> {
            val taken =
                candidates.takeWhile { record ->
                    // +1 for the comma between records.
                    val size =
                        DeviceApiClient.missionsJson
                            .encodeToString(serializer, record)
                            .encodeToByteArray()
                            .size + 1
                    val fits = !full && size <= bytes
                    if (fits) bytes -= size else full = true
                    fits
                }
            records -= taken.size
            if (records == 0) full = true
            return taken
        }
    }

    private companion object {
        const val MAX_ROUNDS = 20
        const val INVALID_SYNC_CURSOR = "invalid_sync_cursor"

        /** `{"cursor":…,"missions":[],"tasks":[],"time_entries":[],"reviews":[]}` with room to spare. */
        const val ENVELOPE_BYTES = 128
    }
}
