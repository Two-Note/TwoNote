package org.twonote.plugins.calendar

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class ICalFetcherTest {
    private val sampleIcs = """
        BEGIN:VCALENDAR
        BEGIN:VEVENT
        SUMMARY:Cached Meeting
        DTSTART:20261205T100000
        DTEND:20261205T110000
        END:VEVENT
        END:VCALENDAR
    """.trimIndent()

    @BeforeTest
    fun setup() {
        ICalFetcher.clearCache()
    }

    @Test
    fun returnsCachedEventsWithinTtlAndRefetchesAfterExpiry() = runTest {
        val timeSource = TestTimeSource()
        var downloadCount = 0
        val url = "https://example.com/cal.ics"

        val first = ICalFetcher.fetchEventsWith(url, ttl = 5.minutes, timeSource = timeSource) {
            downloadCount++
            sampleIcs
        }
        assertTrue(first.isSuccess)
        assertFalse(first.getOrThrow().isStale)
        assertEquals(1, downloadCount)

        timeSource += 2.minutes
        val second = ICalFetcher.fetchEventsWith(url, ttl = 5.minutes, timeSource = timeSource) {
            downloadCount++
            sampleIcs
        }
        assertTrue(second.isSuccess)
        assertFalse(second.getOrThrow().isStale)
        assertEquals(1, downloadCount)

        timeSource += 4.minutes
        val third = ICalFetcher.fetchEventsWith(url, ttl = 5.minutes, timeSource = timeSource) {
            downloadCount++
            sampleIcs
        }
        assertTrue(third.isSuccess)
        assertFalse(third.getOrThrow().isStale)
        assertEquals(2, downloadCount)
    }

    @Test
    fun forceRefreshBypassesCacheAndFailuresAreNotCached() = runTest {
        val timeSource = TestTimeSource()
        var downloadCount = 0
        val url = "https://example.com/fail.ics"

        val failed = ICalFetcher.fetchEventsWith(url, timeSource = timeSource) {
            downloadCount++
            error("network down")
        }
        assertTrue(failed.isFailure)
        assertEquals(1, downloadCount)

        val recovered = ICalFetcher.fetchEventsWith(url, timeSource = timeSource) {
            downloadCount++
            sampleIcs
        }
        assertTrue(recovered.isSuccess)
        assertFalse(recovered.getOrThrow().isStale)
        assertEquals(2, downloadCount)

        val forced = ICalFetcher.fetchEventsWith(url, forceRefresh = true, timeSource = timeSource) {
            downloadCount++
            sampleIcs
        }
        assertTrue(forced.isSuccess)
        assertEquals(3, downloadCount)
    }

    @Test
    fun fallsBackToStaleInMemoryCacheWhenOfflineAfterTtl() = runTest {
        val timeSource = TestTimeSource()
        val url = "https://example.com/offline-mem.ics"
        var shouldFail = false

        val initial = ICalFetcher.fetchEventsWith(url, ttl = 5.minutes, timeSource = timeSource) {
            if (shouldFail) error("offline")
            sampleIcs
        }
        assertTrue(initial.isSuccess)

        timeSource += 10.minutes
        shouldFail = true

        val offline = ICalFetcher.fetchEventsWith(url, ttl = 5.minutes, timeSource = timeSource) {
            if (shouldFail) error("offline")
            sampleIcs
        }
        assertTrue(offline.isSuccess)
        val result = offline.getOrThrow()
        assertTrue(result.isStale)
        assertEquals("Cached Meeting", result.events.single().title)
    }

    @Test
    fun fallsBackToPersistedDiskCacheOnColdStartWhenOffline() = runTest {
        val url = "https://example.com/offline-disk.ics"
        var persisted: String? = null

        val online = ICalFetcher.fetchEventsWith(
            url = url,
            writeDisk = { persisted = it },
        ) { sampleIcs }
        assertTrue(online.isSuccess)
        assertTrue(persisted != null)

        // Simulate app restart by clearing in-memory cache
        ICalFetcher.clearCache()

        val coldOffline = ICalFetcher.fetchEventsWith(
            url = url,
            readDisk = { persisted },
        ) {
            error("offline")
        }
        assertTrue(coldOffline.isSuccess)
        val result = coldOffline.getOrThrow()
        assertTrue(result.isStale)
        assertEquals("Cached Meeting", result.events.single().title)
    }

    @Test
    fun rethrowsCancellationExceptionWithoutFallingBackToCache() = runTest {
        val url = "https://example.com/cancel.ics"
        val persisted = "$url\n$sampleIcs"

        assertFailsWith<CancellationException> {
            ICalFetcher.fetchEventsWith(
                url = url,
                readDisk = { persisted },
            ) {
                throw CancellationException("job cancelled")
            }
        }
    }
}
