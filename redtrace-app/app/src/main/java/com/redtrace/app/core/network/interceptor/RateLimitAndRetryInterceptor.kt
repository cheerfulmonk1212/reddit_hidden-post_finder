package com.redtrace.app.core.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

class RateLimitAndRetryInterceptor(
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val baseBackoffMillis: Long = DEFAULT_BASE_BACKOFF_MILLIS,
    private val maxDelayMillis: Long = DEFAULT_MAX_DELAY_MILLIS,
    private val bucketCapacity: Int = DEFAULT_BUCKET_CAPACITY,
    private val refillIntervalMillis: Long = DEFAULT_REFILL_INTERVAL_MILLIS,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val sleepMillis: (Long) -> Unit = { Thread.sleep(it) },
) : Interceptor {

    private val buckets = ConcurrentHashMap<String, HostTokenBucket>()

    init {
        require(maxRetries >= 0) { "maxRetries must be >= 0" }
        require(baseBackoffMillis >= 0L) { "baseBackoffMillis must be >= 0" }
        require(maxDelayMillis >= 0L) { "maxDelayMillis must be >= 0" }
        require(bucketCapacity > 0) { "bucketCapacity must be > 0" }
        require(refillIntervalMillis > 0L) { "refillIntervalMillis must be > 0" }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val hostKey = request.url.host.lowercase(Locale.ROOT)

        var attempt = 0
        while (true) {
            acquireTokenForHost(chain, hostKey)

            if (chain.call().isCanceled()) {
                throw IOException("Canceled")
            }

            val response = chain.proceed(request)
            val isRetryableStatus = response.code == HTTP_TOO_MANY_REQUESTS ||
                response.code == HTTP_SERVICE_UNAVAILABLE

            if (!isRetryableStatus || attempt >= maxRetries) {
                return response
            }

            val retryAfterHeader = response.header(HEADER_RETRY_AFTER)
            val retryAfterMillis = parseRetryAfterMillis(
                headerValue = retryAfterHeader,
                nowMillis = clockMillis(),
            )
            val delayMillis = (retryAfterMillis ?: computeExponentialBackoffMillis(attempt))
                .coerceIn(0L, maxDelayMillis)

            response.close()
            attempt++

            if (delayMillis > 0L) {
                sleepInterruptibly(chain, delayMillis)
            }
        }
    }

    private fun acquireTokenForHost(chain: Interceptor.Chain, hostKey: String) {
        val bucket = buckets.computeIfAbsent(hostKey) {
            HostTokenBucket(
                capacity = bucketCapacity.toDouble(),
                refillIntervalMillis = refillIntervalMillis.toDouble(),
                initialNowMillis = clockMillis(),
            )
        }
        val waitMillis = bucket.reserveDelayMillis(
            nowMillis = clockMillis(),
            maxDelayMillis = maxDelayMillis,
        )
        if (waitMillis > 0L) {
            sleepInterruptibly(chain, waitMillis)
        }
    }

    private fun computeExponentialBackoffMillis(attempt: Int): Long {
        val shift = attempt.coerceAtMost(20)
        return (baseBackoffMillis * (1L shl shift)).coerceAtMost(maxDelayMillis)
    }

    private fun sleepInterruptibly(chain: Interceptor.Chain, delayMillis: Long) {
        if (chain.call().isCanceled()) {
            throw IOException("Canceled")
        }
        try {
            sleepMillis(delayMillis)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted during rate-limit backoff").apply {
                initCause(interrupted)
            }
        }
        if (chain.call().isCanceled()) {
            throw IOException("Canceled")
        }
    }

    private class HostTokenBucket(
        private val capacity: Double,
        private val refillIntervalMillis: Double,
        initialNowMillis: Long,
    ) {
        private var tokens: Double = capacity
        private var lastRefillMillis: Long = initialNowMillis

        @Synchronized
        fun reserveDelayMillis(nowMillis: Long, maxDelayMillis: Long): Long {
            val elapsed = (nowMillis - lastRefillMillis).coerceAtLeast(0L)
            if (elapsed > 0L) {
                tokens = minOf(capacity, tokens + (elapsed.toDouble() / refillIntervalMillis))
                lastRefillMillis = nowMillis
            }

            return if (tokens >= 1.0) {
                tokens -= 1.0
                0L
            } else {
                val deficit = 1.0 - tokens
                val wait = ceil(deficit * refillIntervalMillis).toLong().coerceIn(0L, maxDelayMillis)
                tokens -= 1.0
                wait
            }
        }
    }

    companion object {
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val HTTP_SERVICE_UNAVAILABLE = 503
        const val HEADER_RETRY_AFTER = "Retry-After"

        const val DEFAULT_MAX_RETRIES = 2
        const val DEFAULT_BASE_BACKOFF_MILLIS = 500L
        const val DEFAULT_MAX_DELAY_MILLIS = 5_000L
        const val DEFAULT_BUCKET_CAPACITY = 6
        const val DEFAULT_REFILL_INTERVAL_MILLIS = 500L

        fun parseRetryAfterMillis(headerValue: String?, nowMillis: Long): Long? {
            val trimmed = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null

            trimmed.toLongOrNull()?.let { seconds ->
                return (seconds.coerceAtLeast(0L)) * 1_000L
            }

            trimmed.toDoubleOrNull()?.let { seconds ->
                return if (seconds.isFinite() && seconds >= 0.0) {
                    (seconds * 1_000.0).toLong()
                } else {
                    0L
                }
            }

            return runCatching {
                val targetMillis = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
                (targetMillis - nowMillis).coerceAtLeast(0L)
            }.getOrNull()
        }
    }
}
