package org.daycompass.android.sync

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.daycompass.android.api.ApiResult
import org.daycompass.android.api.DailyCategoryTotal
import org.daycompass.android.api.DeviceApiClient
import org.daycompass.android.buffer.BufferDatabase
import org.daycompass.android.buffer.BufferedEvent
import org.daycompass.android.pairing.DeviceSetup
import org.daycompass.android.pairing.SetupState
import org.daycompass.android.screentime.ScreenTimeRead
import org.daycompass.android.usage.UsageCollection
import org.daycompass.android.usage.hasUsageAccess
import org.daycompass.android.usage.packageManagerLabelResolver
import java.util.concurrent.TimeUnit

/**
 * Sync scheduling. There is no Wi-Fi detection: any connected network is worth a try, which
 * covers the home network, a VPN such as Tailscale and public servers alike. An unreachable
 * server just leaves the buffer for the next attempt. The one place that schedules and gates
 * every sync, so the rate limit buckets and their preferences stay together.
 */
@Suppress("TooManyFunctions")
object Sync {
    private const val PERIODIC_WORK = "sync"
    private const val DELAYED_WORK = "sync-after-rate-limit"
    private const val MISSIONS_SOON_WORK = "missions-sync-soon"
    private const val MISSIONS_DELAYED_WORK = "missions-sync-after-rate-limit"

    /** Edits within this long of each other go out in one missions sync (30 a minute at most). */
    private const val MISSIONS_DEBOUNCE_SECONDS = 5L
    private const val INTERVAL_HOURS = 1L
    private const val BACKOFF_MINUTES = 10L
    private const val DEFAULT_RETRY_AFTER_SECONDS = 15 * 60L
    private const val LOG_TAG = "DaycompassSync"
    private const val PREFS = "sync_status"
    private const val LAST_SYNC = "last_sync_millis"
    private const val NOT_BEFORE = "not_before_millis"
    private const val MISSIONS_NOT_BEFORE = "missions_not_before_millis"
    private const val CLOCK_SKEW = "clock_skew_seconds"
    private const val MILLIS_PER_SECOND = 1_000L

    /** Caps the status screen's list; the buffer itself has no such limit. */
    private const val BUFFER_DISPLAY_LIMIT = 200

    /** A server-side rate limit: when the next request may go out, and what retries after a `429`. */
    private class Bucket(
        val notBeforeKey: String,
        val delayedWork: String,
        val worker: Class<out ListenableWorker>,
    )

    private val eventsBucket = Bucket(NOT_BEFORE, DELAYED_WORK, SyncWorker::class.java)
    private val missionsBucket = Bucket(MISSIONS_NOT_BEFORE, MISSIONS_DELAYED_WORK, MissionSyncWorker::class.java)

    @Volatile private var engine: EventSync? = null

    @Volatile private var missions: MissionSync? = null

    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun engine(context: Context): EventSync =
        engine ?: synchronized(this) {
            engine ?: context.applicationContext.let { app ->
                EventSync(
                    dao = BufferDatabase.get(app).bufferDao(),
                    setup = DeviceSetup.get(app),
                    // Reason codes only: they say what was wrong, never what the event was.
                    logRejections = { Log.w(LOG_TAG, "server rejected events: $it") },
                    labelFor = packageManagerLabelResolver(app.packageManager)::labelFor,
                ).also { engine = it }
            }
        }

    private fun missions(context: Context): MissionSync =
        missions ?: synchronized(this) {
            missions ?: context.applicationContext.let { app ->
                MissionSync(
                    dao = BufferDatabase.get(app).missionDao(),
                    setup = DeviceSetup.get(app),
                    // Reason codes only, never what the record held.
                    logRejections = { Log.w(LOG_TAG, "server rejected mission records: $it") },
                ).also { missions = it }
            }
        }

    /** Collects what is new, then uploads. Blocks; call it off the main thread. */
    fun runOnce(context: Context): SyncResult {
        if (hasUsageAccess(context)) UsageCollection.collector(context).collect()
        val result = rateLimited(context, eventsBucket) { engine(context).upload() }
        if (result == SyncResult.Done) prefs(context).edit { putLong(LAST_SYNC, System.currentTimeMillis()) }
        return result
    }

    /** Syncs the local missions copy both ways. Blocks; call it off the main thread. */
    fun runMissions(context: Context): SyncResult = rateLimited(context, missionsBucket) { missions(context).sync() }

    /**
     * The account's screen time with `start_ts` in [startTs, endTs), for a screen that shows it.
     * The server counts it against the same budget as an upload, so it shares the events bucket.
     * Blocks; call it off the main thread.
     */
    fun screenTime(
        context: Context,
        startTs: Long,
        endTs: Long,
    ): ScreenTimeRead {
        var totals: List<DailyCategoryTotal>? = null
        val result =
            rateLimited(context, eventsBucket) {
                val setup = DeviceSetup.get(context)
                when (val paired = setup.load()) {
                    is SetupState.Paired -> {
                        when (val read = DeviceApiClient(paired.serverUrl).stats(paired.token, startTs, endTs)) {
                            is ApiResult.Success -> SyncResult.Done.also { totals = read.value }
                            else -> read.toFailure(setup)
                        }
                    }

                    else -> {
                        paired.toSyncResult()
                    }
                }
            }
        return totals?.let { ScreenTimeRead.Loaded(it) } ?: ScreenTimeRead.Failed(result)
    }

    /**
     * Runs [sync] unless a `Retry-After` of its [bucket] is still running: then no
     * request is made at all, whichever way the sync was started. After a `429`, one more
     * attempt is scheduled once the delay has passed. Events and missions have a bucket each.
     */
    private fun rateLimited(
        context: Context,
        bucket: Bucket,
        sync: () -> SyncResult,
    ): SyncResult {
        val now = System.currentTimeMillis()
        val waitMillis = prefs(context).getLong(bucket.notBeforeKey, 0) - now
        if (waitMillis > 0) return SyncResult.RateLimited(waitMillis / MILLIS_PER_SECOND)
        val result = sync()
        if (result is SyncResult.RateLimited) {
            val delaySeconds = result.retryAfterSeconds ?: DEFAULT_RETRY_AFTER_SECONDS
            prefs(context).edit { putLong(bucket.notBeforeKey, now + delaySeconds * MILLIS_PER_SECOND) }
            scheduleAfter(context, bucket, delaySeconds)
        }
        return result
    }

    /**
     * `GET /api/v1/device/me`, once per app start, never on a timer. Keeps the clock skew for
     * the `updated_at` of mission edits.
     */
    fun checkDevice(context: Context): DeviceCheck =
        engine(context).checkDevice().also { check ->
            if (check is DeviceCheck.Ok) prefs(context).edit { putLong(CLOCK_SKEW, check.clockSkewSeconds) }
        }

    /** Server clock minus device clock, from the last successful device check; 0 before one. */
    fun clockSkewSeconds(context: Context): Long = prefs(context).getLong(CLOCK_SKEW, 0)

    /** After a local mission edit: syncs once edits have paused for a moment, when connected. */
    fun syncMissionsSoon(context: Context) {
        val request =
            OneTimeWorkRequestBuilder<MissionSyncWorker>()
                .setConstraints(connected)
                .setInitialDelay(MISSIONS_DEBOUNCE_SECONDS, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(MISSIONS_SOON_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    /** Idempotent. Events and missions, hourly while any network is connected; failed attempts back off. */
    fun schedule(context: Context) {
        val request =
            PeriodicWorkRequestBuilder<SyncWorker>(INTERVAL_HOURS, TimeUnit.HOURS)
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build()
        WorkManager
            .getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** After a `429`: one more attempt once `Retry-After` has passed, never earlier. */
    private fun scheduleAfter(
        context: Context,
        bucket: Bucket,
        delaySeconds: Long,
    ) {
        val request =
            OneTimeWorkRequest
                .Builder(bucket.worker)
                .setConstraints(connected)
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(bucket.delayedWork, ExistingWorkPolicy.REPLACE, request)
    }

    fun lastSyncMillis(context: Context): Long? = prefs(context).getLong(LAST_SYNC, 0).takeIf { it > 0 }

    fun pendingEvents(context: Context): Int = BufferDatabase.get(context).bufferDao().eventCount()

    /** The most recently collected entries still waiting to be sent, newest first. */
    fun bufferedEvents(context: Context): List<BufferedEvent> =
        BufferDatabase.get(context).bufferDao().recentEvents(BUFFER_DISPLAY_LIMIT)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Events, then missions. */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : Worker(context, params) {
    override fun doWork(): Result {
        val events = Sync.runOnce(applicationContext)
        val missions = Sync.runMissions(applicationContext)
        return if (events.worthRetrying() || missions.worthRetrying()) Result.retry() else Result.success()
    }
}

/** Missions only, after a local edit or a missions `429`. */
class MissionSyncWorker(
    context: Context,
    params: WorkerParameters,
) : Worker(context, params) {
    override fun doWork(): Result =
        if (Sync.runMissions(applicationContext).worthRetrying()) Result.retry() else Result.success()
}

// A 401 must never be retried on a timer; a 429 has its own delayed attempt.
private fun SyncResult.worthRetrying() =
    when (this) {
        SyncResult.Unreachable, SyncResult.ServerError -> true
        SyncResult.Done, SyncResult.NotPaired, SyncResult.NeedsRepairing, is SyncResult.RateLimited -> false
    }
