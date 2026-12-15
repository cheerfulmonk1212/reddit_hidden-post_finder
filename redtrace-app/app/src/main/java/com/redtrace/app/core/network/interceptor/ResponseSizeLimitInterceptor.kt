package com.redtrace.app.core.network.interceptor

import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.buffer
import java.io.IOException

class ResponseSizeLimitExceededException(message: String) : IOException(message)

class ResponseSizeLimitInterceptor(
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) : Interceptor {

    init {
        require(maxBytes > 0L) { "maxBytes must be positive, was $maxBytes" }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())

        val headerContentLength = response.header(HEADER_CONTENT_LENGTH)
            ?.trim()
            ?.toLongOrNull()
        if (headerContentLength != null && headerContentLength > maxBytes) {
            response.close()
            throw ResponseSizeLimitExceededException(
                "Response Content-Length ($headerContentLength bytes) exceeds maximum allowed $maxBytes bytes",
            )
        }

        val body = response.body ?: return response
        val declaredBodyLength = body.contentLength()
        if (declaredBodyLength > maxBytes) {
            response.close()
            throw ResponseSizeLimitExceededException(
                "Response body length ($declaredBodyLength bytes) exceeds maximum allowed $maxBytes bytes",
            )
        }

        val limitedBufferedSource = LimitedForwardingSource(
            delegate = body.source(),
            maxBytes = maxBytes,
        ).buffer()

        val wrappedBody = object : ResponseBody() {
            override fun contentType(): MediaType? = body.contentType()

            override fun contentLength(): Long = declaredBodyLength

            override fun source(): BufferedSource = limitedBufferedSource
        }

        return response.newBuilder()
            .body(wrappedBody)
            .build()
    }

    private class LimitedForwardingSource(
        delegate: Source,
        private val maxBytes: Long,
    ) : ForwardingSource(delegate) {
        private var totalBytesRead: Long = 0L

        override fun read(sink: Buffer, byteCount: Long): Long {
            require(byteCount >= 0L) { "byteCount < 0: $byteCount" }
            if (byteCount == 0L) return 0L

            val remaining = maxBytes - totalBytesRead
            if (remaining < 0L) {
                throw ResponseSizeLimitExceededException(
                    "Streamed response body exceeded maximum allowed $maxBytes bytes",
                )
            }

            // Read at most remaining + 1 bytes so overflow is detected immediately without OOM.
            val cappedByteCount = if (remaining == Long.MAX_VALUE) {
                byteCount
            } else {
                minOf(byteCount, remaining + 1L)
            }

            val bytesRead = super.read(sink, cappedByteCount)
            if (bytesRead > 0L) {
                totalBytesRead += bytesRead
                if (totalBytesRead > maxBytes) {
                    throw ResponseSizeLimitExceededException(
                        "Streamed response body ($totalBytesRead bytes) exceeded maximum allowed $maxBytes bytes",
                    )
                }
            }
            return bytesRead
        }
    }

    companion object {
        const val HEADER_CONTENT_LENGTH = "Content-Length"
        const val DEFAULT_MAX_BYTES = 10L * 1024L * 1024L
    }
}
