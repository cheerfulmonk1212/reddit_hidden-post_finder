package com.redtrace.app.core.network

import com.redtrace.app.core.network.interceptor.RateLimitAndRetryInterceptor
import com.redtrace.app.core.network.interceptor.ResponseSizeLimitExceededException
import com.redtrace.app.core.network.interceptor.ResponseSizeLimitInterceptor
import com.redtrace.app.core.network.interceptor.UserAgentInterceptor
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Instant

class NetworkInterceptorsTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---------------- UserAgentInterceptor ----------------

    @Test
    fun userAgentDefaultIsSpecValue() {
        server.enqueue(MockResponse().setBody("ok"))
        OkHttpClient.Builder().addInterceptor(UserAgentInterceptor()).build()
            .newCall(Request.Builder().url(server.url("/")).build()).execute().close()
        assertEquals("android:com.redtrace.app:v1.0.0", server.takeRequest().getHeader("User-Agent"))
    }

    @Test
    fun userAgentOverridesCallerValueAndSupportsCustom() {
        server.enqueue(MockResponse().setBody("ok"))
        OkHttpClient.Builder().addInterceptor(UserAgentInterceptor("custom/1.0")).build()
            .newCall(Request.Builder().url(server.url("/")).header("User-Agent", "evil").build())
            .execute().close()
        assertEquals("custom/1.0", server.takeRequest().getHeader("User-Agent"))
    }

    // ---------------- ResponseSizeLimitInterceptor ----------------

    private fun sizeClient(max: Long) =
        OkHttpClient.Builder().addInterceptor(ResponseSizeLimitInterceptor(max)).build()

    private fun get() = Request.Builder().url(server.url("/")).build()

    @Test
    fun bodyUnderLimitIsReadable() {
        server.enqueue(MockResponse().setBody("x".repeat(1000)))
        sizeClient(1024).newCall(get()).execute().use {
            assertEquals(1000, it.body!!.string().length)
        }
    }

    @Test
    fun bodyExactlyAtLimitIsAllowedBothFixedAndChunked() {
        server.enqueue(MockResponse().setBody("x".repeat(1024)))
        sizeClient(1024).newCall(get()).execute().use { assertEquals(1024, it.body!!.string().length) }

        server.enqueue(MockResponse().setChunkedBody("x".repeat(1024), 100))
        sizeClient(1024).newCall(get()).execute().use { assertEquals(1024, it.body!!.string().length) }
    }

    @Test
    fun contentLengthOverLimitRejectedBeforeReading() {
        server.enqueue(MockResponse().setBody("x".repeat(1025)))
        val ex = assertThrows(IOException::class.java) { sizeClient(1024).newCall(get()).execute() }
        assertTrue(ex is ResponseSizeLimitExceededException)
    }

    @Test
    fun chunkedBodyOverLimitFailsWhileStreaming() {
        server.enqueue(MockResponse().setChunkedBody("x".repeat(5000), 256))
        val response = sizeClient(1024).newCall(get()).execute()
        assertEquals(-1L, response.body!!.contentLength()) // no Content-Length: must be enforced by counting
        val ex = assertThrows(IOException::class.java) { response.use { it.body!!.string() } }
        assertTrue(ex is ResponseSizeLimitExceededException)
    }

    @Test
    fun defaultLimitIsTenMegabytesForContentLength() {
        val tenMb = 10L * 1024 * 1024
        val ok = Buffer().write(ByteArray(tenMb.toInt()))
        server.enqueue(MockResponse().setBody(ok))
        sizeClient(10L * 1024 * 1024).newCall(get()).execute().use {
            assertEquals(tenMb, it.body!!.bytes().size.toLong())
        }

        val tooBig = Buffer().write(ByteArray(tenMb.toInt() + 1))
        server.enqueue(MockResponse().setBody(tooBig))
        val client = OkHttpClient.Builder().addInterceptor(ResponseSizeLimitInterceptor()).build()
        val ex = assertThrows(IOException::class.java) { client.newCall(get()).execute() }
        assertTrue(ex is ResponseSizeLimitExceededException)
    }

    @Test
    fun defaultLimitIsTenMegabytesForChunkedStream() {
        val tooBig = Buffer().write(ByteArray(10 * 1024 * 1024 + 1))
        server.enqueue(MockResponse().setChunkedBody(tooBig, 64 * 1024))
        val client = OkHttpClient.Builder().addInterceptor(ResponseSizeLimitInterceptor()).build()
        val response = client.newCall(get()).execute()
        val ex = assertThrows(IOException::class.java) { response.use { it.body!!.bytes() } }
        assertTrue(ex is ResponseSizeLimitExceededException)
    }

    @Test
    fun nonPositiveLimitRejected() {
        assertThrows(IllegalArgumentException::class.java) { ResponseSizeLimitInterceptor(0) }
    }

    // ---------------- RateLimitAndRetryInterceptor ----------------

    /** Terminal interceptor that never touches the network and replays scripted status codes. */
    private class Script(private val codes: MutableList<Int>, private val headers: Map<String, String> = emptyMap()) : Interceptor {
        var calls = 0
        val hosts = mutableListOf<String>()
        override fun intercept(chain: Interceptor.Chain): Response {
            calls++
            hosts += chain.request().url.host
            val code = if (codes.size > 1) codes.removeAt(0) else codes[0]
            val b = Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("scripted")
                .body("".toResponseBody(null))
            headers.forEach { (k, v) -> b.header(k, v) }
            return b.build()
        }
    }

    private class Harness(
        codes: List<Int>,
        headers: Map<String, String> = emptyMap(),
        maxRetries: Int = 2,
        bucketCapacity: Int = 100,
        refill: Long = 1000L,
    ) {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val script = Script(codes.toMutableList(), headers)
        val client: OkHttpClient = OkHttpClient.Builder()
            .addInterceptor(
                RateLimitAndRetryInterceptor(
                    maxRetries = maxRetries, baseBackoffMillis = 500L, maxDelayMillis = 5_000L,
                    bucketCapacity = bucketCapacity, refillIntervalMillis = refill,
                    clockMillis = { now }, sleepMillis = { sleeps += it },
                ),
            )
            .addInterceptor(script)
            .build()

        fun call(url: String = "http://a.test/"): Int =
            client.newCall(Request.Builder().url(url).build()).execute().use { it.code }
    }

    @Test
    fun retries429OverMockWebServerWithRetryAfterHeader() {
        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "3").setBody("slow down"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val sleeps = mutableListOf<Long>()
        val client = OkHttpClient.Builder()
            .addInterceptor(
                RateLimitAndRetryInterceptor(
                    maxRetries = 2,
                    baseBackoffMillis = 500L,
                    maxDelayMillis = 5_000L,
                    clockMillis = { 10_000L },
                    sleepMillis = { sleeps += it },
                ),
            )
            .build()
        client.newCall(get()).execute().use { resp ->
            assertEquals(200, resp.code)
            assertEquals("ok", resp.body!!.string())
        }
        assertEquals(2, server.requestCount)
        assertEquals(listOf(3_000L), sleeps)
    }

    @Test
    fun retries429WithExponentialBackoffThenSucceeds() {
        val h = Harness(listOf(429, 429, 200))
        assertEquals(200, h.call())
        assertEquals(3, h.script.calls)
        assertEquals(listOf(500L, 1000L), h.sleeps)
    }

    @Test
    fun retries503() {
        val h = Harness(listOf(503, 200))
        assertEquals(200, h.call())
        assertEquals(2, h.script.calls)
    }

    @Test
    fun honoursRetryAfterSeconds() {
        val h = Harness(listOf(429, 200), headers = mapOf("Retry-After" to "2"))
        assertEquals(200, h.call())
        assertEquals(listOf(2000L), h.sleeps)
    }

    @Test
    fun retryAfterDelayIsCapped() {
        val h = Harness(listOf(429, 200), headers = mapOf("Retry-After" to "3600"))
        h.call()
        assertEquals(listOf(5_000L), h.sleeps)
    }

    @Test
    fun givesUpAfterMaxRetriesAndReturnsThe429() {
        val h = Harness(listOf(429))
        assertEquals(429, h.call())
        assertEquals(3, h.script.calls) // 1 + 2 retries, never unbounded
    }

    @Test
    fun zeroRetriesMeansSingleAttempt() {
        val h = Harness(listOf(429), maxRetries = 0)
        assertEquals(429, h.call())
        assertEquals(1, h.script.calls)
        assertTrue(h.sleeps.isEmpty())
    }

    @Test
    fun nonRetryableStatusesAreNotRetried() {
        for (code in listOf(200, 403, 404, 500)) {
            val h = Harness(listOf(code))
            assertEquals(code, h.call())
            assertEquals("code $code", 1, h.script.calls)
        }
    }

    @Test
    fun tokenBucketThrottlesPerHostAndRefills() {
        val h = Harness(listOf(200), maxRetries = 0, bucketCapacity = 1, refill = 1000L)
        h.call("http://a.test/")
        assertTrue(h.sleeps.isEmpty())
        h.call("http://a.test/") // bucket empty, same instant
        assertEquals(listOf(1000L), h.sleeps)

        h.call("http://b.test/") // independent host bucket
        assertEquals(listOf(1000L), h.sleeps)

        val h2 = Harness(listOf(200), maxRetries = 0, bucketCapacity = 1, refill = 1000L)
        h2.call()
        h2.now += 1000L
        h2.call() // refilled one token
        assertTrue(h2.sleeps.isEmpty())
    }

    @Test
    fun invalidConfigRejected() {
        assertThrows(IllegalArgumentException::class.java) { RateLimitAndRetryInterceptor(maxRetries = -1) }
        assertThrows(IllegalArgumentException::class.java) { RateLimitAndRetryInterceptor(bucketCapacity = 0) }
        assertThrows(IllegalArgumentException::class.java) { RateLimitAndRetryInterceptor(refillIntervalMillis = 0) }
    }

    @Test
    fun parseRetryAfter() {
        val p = RateLimitAndRetryInterceptor.Companion::parseRetryAfterMillis
        assertEquals(5_000L, p("5", 0L))
        assertEquals(5_000L, p(" 5 ", 0L))
        assertEquals(0L, p("0", 0L))
        assertEquals(0L, p("-3", 0L))
        assertEquals(1_500L, p("1.5", 0L))
        assertNull(p(null, 0L))
        assertNull(p("", 0L))
        assertNull(p("   ", 0L))
        assertNull(p("soon", 0L))

        val target = Instant.parse("2015-10-21T07:28:00Z").toEpochMilli()
        assertEquals(10_000L, p("Wed, 21 Oct 2015 07:28:00 GMT", target - 10_000L))
        assertEquals(0L, p("Wed, 21 Oct 2015 07:28:00 GMT", target + 10_000L))
    }
}
