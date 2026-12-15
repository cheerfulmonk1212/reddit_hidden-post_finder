package com.redtrace.app.core.network

import com.redtrace.app.BuildConfig
import com.redtrace.app.core.network.api.ArcticShiftApi
import com.redtrace.app.core.network.api.PullPushApi
import com.redtrace.app.core.network.api.RedditPublicApi
import com.redtrace.app.core.network.interceptor.RateLimitAndRetryInterceptor
import com.redtrace.app.core.network.interceptor.ResponseSizeLimitInterceptor
import com.redtrace.app.core.network.interceptor.UserAgentInterceptor
import com.redtrace.app.domain.repository.RedditHistoryRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    const val ARCTIC_SHIFT_BASE_URL = "https://arctic-shift.photon-reddit.com/"
    const val REDDIT_PUBLIC_BASE_URL = "https://www.reddit.com/"
    const val PULLPUSH_BASE_URL = "https://api.pullpush.io/"

    private const val CONNECT_TIMEOUT_SECONDS = 15L
    private const val READ_TIMEOUT_SECONDS = 15L
    private const val WRITE_TIMEOUT_SECONDS = 15L
    private const val MAX_IDLE_CONNECTIONS = 5
    private const val KEEP_ALIVE_DURATION_MINUTES = 5L

    private const val QUALIFIER_ARCTIC_SHIFT = "arctic_shift_retrofit"
    private const val QUALIFIER_REDDIT_PUBLIC = "reddit_public_retrofit"
    private const val QUALIFIER_PULLPUSH = "pullpush_retrofit"

    fun createNetworkJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideNetworkJson(): Json = createNetworkJson()

    @Provides
    @Singleton
    fun provideUserAgentInterceptor(): UserAgentInterceptor = UserAgentInterceptor()

    @Provides
    @Singleton
    fun provideRateLimitAndRetryInterceptor(): RateLimitAndRetryInterceptor =
        RateLimitAndRetryInterceptor()

    @Provides
    @Singleton
    fun provideResponseSizeLimitInterceptor(): ResponseSizeLimitInterceptor =
        ResponseSizeLimitInterceptor()

    @Provides
    @Singleton
    fun provideOkHttpClient(
        userAgentInterceptor: UserAgentInterceptor,
        rateLimitAndRetryInterceptor: RateLimitAndRetryInterceptor,
        responseSizeLimitInterceptor: ResponseSizeLimitInterceptor,
    ): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        return OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .connectionPool(
                ConnectionPool(
                    MAX_IDLE_CONNECTIONS,
                    KEEP_ALIVE_DURATION_MINUTES,
                    TimeUnit.MINUTES,
                ),
            )
            .addInterceptor(userAgentInterceptor)
            .addInterceptor(rateLimitAndRetryInterceptor)
            .addInterceptor(responseSizeLimitInterceptor)
            .addInterceptor(loggingInterceptor)
            .build()
    }

    @Provides
    @Singleton
    @Named(QUALIFIER_ARCTIC_SHIFT)
    fun provideArcticShiftRetrofit(
        okHttpClient: OkHttpClient,
        json: Json,
    ): Retrofit = buildRetrofit(ARCTIC_SHIFT_BASE_URL, okHttpClient, json)

    @Provides
    @Singleton
    @Named(QUALIFIER_REDDIT_PUBLIC)
    fun provideRedditPublicRetrofit(
        okHttpClient: OkHttpClient,
        json: Json,
    ): Retrofit = buildRetrofit(REDDIT_PUBLIC_BASE_URL, okHttpClient, json)

    @Provides
    @Singleton
    @Named(QUALIFIER_PULLPUSH)
    fun providePullPushRetrofit(
        okHttpClient: OkHttpClient,
        json: Json,
    ): Retrofit = buildRetrofit(PULLPUSH_BASE_URL, okHttpClient, json)

    @Provides
    @Singleton
    fun provideArcticShiftApi(
        @Named(QUALIFIER_ARCTIC_SHIFT) retrofit: Retrofit,
    ): ArcticShiftApi = retrofit.create(ArcticShiftApi::class.java)

    @Provides
    @Singleton
    fun provideRedditPublicApi(
        @Named(QUALIFIER_REDDIT_PUBLIC) retrofit: Retrofit,
    ): RedditPublicApi = retrofit.create(RedditPublicApi::class.java)

    @Provides
    @Singleton
    fun providePullPushApi(
        @Named(QUALIFIER_PULLPUSH) retrofit: Retrofit,
    ): PullPushApi = retrofit.create(PullPushApi::class.java)

    @Provides
    @Singleton
    fun provideRedditHistoryRepository(
        impl: RedditHistoryRepositoryImpl,
    ): RedditHistoryRepository = impl

    private fun buildRetrofit(
        baseUrl: String,
        okHttpClient: OkHttpClient,
        json: Json,
    ): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
}
