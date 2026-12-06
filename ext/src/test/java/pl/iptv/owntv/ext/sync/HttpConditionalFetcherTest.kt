package pl.iptv.owntv.ext.sync

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator

class HttpConditionalFetcherTest {
    @Test
    fun attachesIfNoneMatchAndCounts304NotModified() {
        val mem = PhysicalMemoryRegulator(context = null)
        val fetcher = HttpConditionalFetcher(mem, dbProvider = { null })
        val url = "http://192.168.31.104:8765/epgovh/plar.gz"
        fetcher.onResponse(url, 200, etag = "\"abc123\"", lastModified = "Wed, 01 Jan 2026 00:00:00 GMT")

        val reqBuilder = Request.Builder().url(url)
        fetcher.beforeRequest(url, reqBuilder)
        val built = reqBuilder.build()
        assertEquals("\"abc123\"", built.header("If-None-Match"))
        assertEquals("Wed, 01 Jan 2026 00:00:00 GMT", built.header("If-Modified-Since"))

        fetcher.onResponse(url, 304, null, null)
        assertEquals(1, fetcher.notModifiedCount.get())
        assertTrue(fetcher.shouldAbortRefreshOnStatus(502))
        assertTrue(fetcher.shouldAbortRefreshOnStatus(404))
    }
}
