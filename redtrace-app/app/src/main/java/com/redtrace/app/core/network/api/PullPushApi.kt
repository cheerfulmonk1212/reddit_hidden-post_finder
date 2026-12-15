package com.redtrace.app.core.network.api

import com.redtrace.app.core.network.dto.PullPushCommentsResponse
import com.redtrace.app.core.network.dto.PullPushSubmissionsResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

interface PullPushApi {
    @GET("reddit/search/submission/")
    suspend fun searchSubmissions(
        @Query("author") author: String,
        @Query("size") size: Int = 50,
        @Query("sort") sort: String = "desc",
        @Query("before") before: Long? = null,
    ): Response<PullPushSubmissionsResponse>

    @GET("reddit/search/comment/")
    suspend fun searchComments(
        @Query("author") author: String,
        @Query("size") size: Int = 50,
        @Query("sort") sort: String = "desc",
        @Query("before") before: Long? = null,
    ): Response<PullPushCommentsResponse>
}
