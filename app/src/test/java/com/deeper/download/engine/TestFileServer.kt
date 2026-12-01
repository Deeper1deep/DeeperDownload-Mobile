package com.deeper.download.engine

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** A small file server for tests that understands range requests like a real one. */
class TestFileServer(
    @Volatile var data: ByteArray,
    @Volatile var supportsRange: Boolean = true,
    @Volatile var etag: String? = "\"v1\"",
) : Dispatcher() {
    val ranges = CopyOnWriteArrayList<String>()
    val ifRanges = CopyOnWriteArrayList<String>()
    val bodyBytesServed = AtomicLong()

    /** Slows each response body down; 0 disables. */
    @Volatile var throttleBytesPerSecond: Long = 0

    /** Cuts the next ranged body that starts after byte 0 in half. */
    val dropNextRangedBody = AtomicBoolean(false)

    override fun dispatch(request: RecordedRequest): MockResponse {
        if (request.path == "/missing") return MockResponse().setResponseCode(404)
        val size = data.size
        val rangeHeader = request.getHeader("Range")
        rangeHeader?.let { ranges.add(it) }
        request.getHeader("If-Range")?.let { ifRanges.add(it) }

        val match = rangeHeader?.let { Regex("""bytes=(\d+)-(\d*)""").find(it) }
        val ifRange = request.getHeader("If-Range")
        val rangeUsable = supportsRange && match != null && (ifRange == null || ifRange == etag)

        if (!rangeUsable) {
            bodyBytesServed.addAndGet(size.toLong())
            return withCommon(MockResponse().setResponseCode(200)).body(data)
        }
        if (size == 0) {
            return MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */0")
        }
        val start = match!!.groupValues[1].toInt()
        val end = match.groupValues[2].toIntOrNull()?.coerceAtMost(size - 1) ?: (size - 1)
        if (start >= size) {
            return MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */$size")
        }
        val slice = data.copyOfRange(start, end + 1)
        bodyBytesServed.addAndGet(slice.size.toLong())
        val response = withCommon(MockResponse().setResponseCode(206))
            .setHeader("Content-Range", "bytes $start-$end/$size")
        if (start > 0 && dropNextRangedBody.compareAndSet(true, false)) {
            response.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        }
        return response.body(slice)
    }

    private fun withCommon(r: MockResponse): MockResponse {
        r.setHeader("Accept-Ranges", if (supportsRange) "bytes" else "none")
        etag?.let { r.setHeader("ETag", it) }
        return r
    }

    private fun MockResponse.body(bytes: ByteArray): MockResponse {
        setBody(Buffer().write(bytes))
        val rate = throttleBytesPerSecond
        if (rate > 0) throttleBody(rate / 10, 100, TimeUnit.MILLISECONDS)
        return this
    }
}
