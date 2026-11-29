package org.daycompass.android.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.daycompass.android.missions.MissionChanges
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Client for the device routes of one Daycompass server: pairing, identity, event
 * ingest, screen time and missions sync. Calls block, so run them off the main thread.
 *
 * Redirects are never followed, so the bearer token only ever goes to [baseUrl].
 * TLS uses the system trust store; user-installed CAs are not trusted. One function per device
 * route, plus the shared request plumbing.
 */
@Suppress("TooManyFunctions")
class DeviceApiClient(
    private val baseUrl: HttpUrl,
    httpClient: OkHttpClient = defaultHttpClient(),
) {
    private val httpClient =
        httpClient
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    init {
        require(baseUrl.isHttps) { "the server URL must use https" }
        require(baseUrl.username.isEmpty() && baseUrl.password.isEmpty()) {
            "the server URL must not contain credentials"
        }
        require(baseUrl.query == null && baseUrl.fragment == null) {
            "the server URL must not contain a query or fragment"
        }
    }

    /** `POST /api/v1/pair`. [pairingCode] is sent exactly as typed; the server normalizes it. */
    fun pair(
        pairingCode: String,
        deviceName: String,
    ): ApiResult<Pairing> {
        val body = PairRequest(pairingCode = pairingCode, deviceName = deviceName, platform = PLATFORM)
        val request =
            Request
                .Builder()
                .url(endpoint("pair"))
                .post(encode(PairRequest.serializer(), body).toRequestBody(JSON_MEDIA_TYPE))
                .build()
        // 401 here is invalid_pairing_code, not a revoked device.
        return execute(request, PairResponse.serializer(), deviceAuth = false) { response ->
            val token = runCatching { DeviceToken(response.deviceToken) }.getOrNull() ?: return@execute null
            Pairing(
                token = token,
                device = response.device.toDevice(),
                serverTime = response.serverTime,
            )
        }
    }

    /** `GET /api/v1/device/me`. Call once at startup for the clock skew check, never poll it. */
    fun me(token: DeviceToken): ApiResult<DeviceIdentity> {
        val request =
            Request
                .Builder()
                .url(endpoint("device/me"))
                .header("Authorization", token.authorizationHeaderValue())
                .get()
                .build()
        return execute(request, DeviceMeResponse.serializer(), deviceAuth = true) { response ->
            DeviceIdentity(
                id = response.id,
                name = response.name,
                platform = response.platform,
                serverTime = response.serverTime,
            )
        }
    }

    /**
     * `POST /api/v1/events`. At most [MAX_BATCH_EVENTS] events and [MAX_BATCH_BYTES] of
     * encoded body; split larger batches before calling. Resending a batch is always safe.
     */
    fun sendEvents(
        token: DeviceToken,
        events: List<Event>,
    ): ApiResult<IngestResult> {
        require(events.isNotEmpty()) { "a batch needs at least one event" }
        require(events.size <= MAX_BATCH_EVENTS) { "a batch holds at most $MAX_BATCH_EVENTS events" }
        val body = encode(IngestRequest.serializer(), IngestRequest(events.map { it.toInput() }))
        require(body.size <= MAX_BATCH_BYTES) { "a batch body is at most $MAX_BATCH_BYTES bytes" }
        val request =
            Request
                .Builder()
                .url(endpoint("events"))
                .header("Authorization", token.authorizationHeaderValue())
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        return execute(request, IngestResponse.serializer(), deviceAuth = true) { response ->
            IngestResult(
                outcomes = positional(response.results, events.size) { it.toOutcome() } ?: return@execute null,
                serverTime = response.serverTime,
            )
        }
    }

    /**
     * `GET /api/v1/device/stats`: the account's screen time with `start_ts` in [startTs, endTs)
     * (at most 366 days), per day of the account's time zone and per category. Read it when a
     * screen shows it, never on a timer: it spends the same budget as [sendEvents].
     */
    fun stats(
        token: DeviceToken,
        startTs: Long,
        endTs: Long,
    ): ApiResult<List<DailyCategoryTotal>> {
        val url =
            endpoint("device/stats")
                .newBuilder()
                .addQueryParameter("start_ts", startTs.toString())
                .addQueryParameter("end_ts", endTs.toString())
                .addQueryParameter("day_boundary", "account")
                .build()
        val request =
            Request
                .Builder()
                .url(url)
                .header("Authorization", token.authorizationHeaderValue())
                .get()
                .build()
        return execute(request, StatsResponse.serializer(), deviceAuth = true) { it.days }
    }

    /**
     * `POST /api/v1/missions/sync`: pushes [push] (possibly nothing; at most [MAX_SYNC_RECORDS]
     * records and [MAX_BATCH_BYTES] of encoded body) and pulls one page of what changed after
     * [cursor]. Resending is always safe.
     */
    fun syncMissions(
        token: DeviceToken,
        cursor: Long,
        push: MissionChanges,
    ): ApiResult<MissionSyncResult> {
        require(push.size <= MAX_SYNC_RECORDS) { "a sync pushes at most $MAX_SYNC_RECORDS records" }
        val sync = MissionsSyncRequest(cursor, push.missions, push.tasks, push.timeEntries, push.reviews)
        val body = missionsJson.encodeToString(MissionsSyncRequest.serializer(), sync).encodeToByteArray()
        require(body.size <= MAX_BATCH_BYTES) { "a sync body is at most $MAX_BATCH_BYTES bytes" }
        val request =
            Request
                .Builder()
                .url(endpoint("missions/sync"))
                .header("Authorization", token.authorizationHeaderValue())
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        return execute(request, MissionsSyncResponse.serializer(), deviceAuth = true) { response ->
            val results = response.results
            val outcomes =
                listOf(
                    results.missions to push.missions.size,
                    results.tasks to push.tasks.size,
                    results.timeEntries to push.timeEntries.size,
                    results.reviews to push.reviews.size,
                ).flatMap { (views, count) -> positional(views, count) { it.toRecordOutcome() } ?: return@execute null }
            MissionSyncResult(outcomes, response.changes, response.cursor, response.hasMore)
        }
    }

    private fun endpoint(path: String): HttpUrl = baseUrl.newBuilder().addPathSegments("api/v1/$path").build()

    private fun <W, T> execute(
        request: Request,
        serializer: KSerializer<W>,
        deviceAuth: Boolean,
        map: (W) -> T?,
    ): ApiResult<T> =
        try {
            httpClient.newCall(request).execute().use { response -> handle(response, serializer, deviceAuth, map) }
        } catch (e: IOException) {
            ApiResult.NetworkError(e)
        }

    private fun <W, T> handle(
        response: Response,
        serializer: KSerializer<W>,
        deviceAuth: Boolean,
        map: (W) -> T?,
    ): ApiResult<T> {
        if (!response.isSuccessful) return failure(response, deviceAuth)
        return decode(serializer, response)?.let(map)?.let { ApiResult.Success(it) } ?: ApiResult.MalformedResponse
    }

    private fun failure(
        response: Response,
        deviceAuth: Boolean,
    ): ApiResult<Nothing> =
        when {
            response.code == HTTP_UNAUTHORIZED && deviceAuth -> {
                ApiResult.Unauthenticated
            }

            response.code == HTTP_TOO_MANY_REQUESTS -> {
                ApiResult.RateLimited(
                    response
                        .header("Retry-After")
                        ?.trim()
                        ?.toLongOrNull()
                        ?.takeIf { it >= 0 },
                )
            }

            else -> {
                ApiResult.ApiError(response.code, decode(ErrorBody.serializer(), response)?.error?.code)
            }
        }

    private fun <W> encode(
        serializer: KSerializer<W>,
        value: W,
    ): ByteArray = json.encodeToString(serializer, value).encodeToByteArray()

    private fun <W> decode(
        serializer: KSerializer<W>,
        response: Response,
    ): W? =
        try {
            json.decodeFromString(serializer, response.body.string())
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    companion object {
        const val MAX_BATCH_EVENTS = 500
        const val MAX_SYNC_RECORDS = 500

        /** The body limit of both ingest and missions sync. */
        const val MAX_BATCH_BYTES = 512 * 1024

        private const val PLATFORM = "android"
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val CALL_TIMEOUT_SECONDS = 30L
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        private val json =
            Json {
                // Optional fields are left out instead of sent as null; responses may grow fields.
                explicitNulls = false
                ignoreUnknownKeys = true
            }

        /** Missions sync records go out whole: every field, nulls and defaults included. */
        internal val missionsJson = Json { encodeDefaults = true }

        fun defaultHttpClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
    }
}

private fun DeviceView.toDevice() =
    Device(
        id = id,
        name = name,
        platform = platform,
        createdAt = createdAt,
        lastSeenAt = lastSeenAt,
        revokedAt = revokedAt,
    )

private fun Event.toInput() =
    EventInput(
        eventId = eventId,
        startTs = startTs,
        durationSecs = durationSecs,
        appId = appId,
        label = label,
        domain = domain,
    )

/** [results] in push order, or `null` unless there is exactly one per pushed record. */
private fun <T> positional(
    results: List<ResultView>,
    count: Int,
    outcome: (ResultView) -> T?,
): List<T>? =
    results
        .sortedBy { it.index }
        .takeIf { sorted -> sorted.map { it.index } == (0 until count).toList() }
        ?.mapNotNull(outcome)
        ?.takeIf { it.size == count }

private fun ResultView.toRecordOutcome(): RecordOutcome? =
    when (status) {
        "applied" -> RecordOutcome.Applied
        "stale" -> RecordOutcome.Stale
        "rejected" -> RecordOutcome.Rejected(reason)
        else -> null
    }

private fun ResultView.toOutcome(): EventOutcome? =
    when (status) {
        "accepted" -> EventOutcome.Accepted
        "duplicate" -> EventOutcome.Duplicate
        "rejected" -> EventOutcome.Rejected(reason)
        else -> null
    }
