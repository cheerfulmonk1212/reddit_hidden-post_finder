package com.redtrace.app.core.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response

class UserAgentInterceptor(
    private val userAgent: String = DEFAULT_USER_AGENT,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val updatedRequest = chain.request()
            .newBuilder()
            .header(HEADER_USER_AGENT, userAgent)
            .build()
        return chain.proceed(updatedRequest)
    }

    companion object {
        const val HEADER_USER_AGENT = "User-Agent"
        const val DEFAULT_USER_AGENT = "android:com.redtrace.app:v1.0.0"
    }
}
