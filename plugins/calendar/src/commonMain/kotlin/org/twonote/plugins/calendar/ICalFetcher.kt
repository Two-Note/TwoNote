package org.twonote.plugins.calendar

import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlinx.coroutines.CancellationException
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteRequest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Result of fetching calendar events, including whether stale offline data was used. */
data class ICalFetchResult(
    val events: List<CalendarEvent>,
    val isStale: Boolean = false,
)

/** Fetches iCal (ICS) content from a URL and parses it into [CalendarEvent] objects. */
object ICalFetcher {
    private const val CACHE_FILE = "calendar_cache.ics"
    private val client = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = 15_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 15_000
        }
    }
    private val defaultTtl: Duration = 5.minutes
    private val cache = mutableMapOf<String, CacheEntry>()

    private data class CacheEntry(
        val events: List<CalendarEvent>,
        val fetchedAt: TimeMark,
    )

    /**
     * Downloads iCalendar data from [url] and parses it, returning cached events when
     * available and within the cache TTL unless [forceRefresh] is `true`.
     *
     * When [kernel] is provided, successful responses are persisted to global storage and
     * used as an offline fallback (alongside any stale in-memory entry) if the network
     * request fails.
     */
    suspend fun fetchEvents(
        url: String,
        kernel: TwoNoteKernel? = null,
        forceRefresh: Boolean = false,
    ): Result<ICalFetchResult> = fetchEventsWith(
        url = url,
        forceRefresh = forceRefresh,
        readDisk = {
            kernel?.sendRequest<String>(
                targetNamespace = "org.twonote.io",
                action = "global.read",
                payload = FileOperation(CACHE_FILE),
            )?.getOrNull()
        },
        writeDisk = { content ->
            kernel?.sendRequest<Unit>(
                targetNamespace = "org.twonote.io",
                action = "global.write",
                payload = FileWriteRequest(CACHE_FILE, content),
            )
        },
        download = { targetUrl ->
            val response: HttpResponse = client.get(targetUrl)
            response.bodyAsText()
        },
    )

    internal suspend fun fetchEventsWith(
        url: String,
        forceRefresh: Boolean = false,
        ttl: Duration = defaultTtl,
        timeSource: TimeSource = TimeSource.Monotonic,
        readDisk: suspend () -> String? = { null },
        writeDisk: suspend (String) -> Unit = {},
        download: suspend (String) -> String,
    ): Result<ICalFetchResult> {
        val inMemory = cache[url]
        if (!forceRefresh && inMemory != null && inMemory.fetchedAt.elapsedNow() < ttl) {
            return Result.success(ICalFetchResult(events = inMemory.events, isStale = false))
        }

        val networkError = try {
            val icalContent = download(url)
            val parsed = ICalParser.parse(icalContent)
            cache[url] = CacheEntry(events = parsed, fetchedAt = timeSource.markNow())
            try {
                writeDisk("$url\n$icalContent")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Disk cache persistence is best-effort.
            }
            return Result.success(ICalFetchResult(events = parsed, isStale = false))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            e
        }

        // Offline fallback 1: stale in-memory cache
        if (inMemory != null) {
            return Result.success(ICalFetchResult(events = inMemory.events, isStale = true))
        }

        // Offline fallback 2: persisted disk cache matching this URL
        val diskRaw = try {
            readDisk()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        val diskEvents = diskRaw?.let { raw ->
            val newlineIdx = raw.indexOf('\n')
            if (newlineIdx > 0 && raw.substring(0, newlineIdx) == url) {
                ICalParser.parse(raw.substring(newlineIdx + 1))
            } else {
                null
            }
        }
        if (diskEvents != null) {
            return Result.success(ICalFetchResult(events = diskEvents, isStale = true))
        }

        return Result.failure(networkError)
    }

    /** Clears cached events for [url], or all cached URLs when [url] is `null`. */
    fun clearCache(url: String? = null) {
        if (url == null) {
            cache.clear()
        } else {
            cache.remove(url)
        }
    }
}
