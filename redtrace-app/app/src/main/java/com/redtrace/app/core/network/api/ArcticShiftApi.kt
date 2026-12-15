package com.redtrace.app.core.network.api

import com.redtrace.app.core.network.dto.ArcticShiftCommentsResponse
import com.redtrace.app.core.network.dto.ArcticShiftPostsResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

interface ArcticShiftApi {
    @GET("api/posts/search")
    suspend fun searchPosts(
        @Query("author") author: String,
        @Query("sort") sort: String = "desc",
        @Query("limit") limit: Int = 50,
        @Query("before") before: Long? = null,
    ): Response<ArcticShiftPostsResponse>

    @GET("api/comments/search")
    suspend fun searchComments(
        @Query("author") author: String,
        @Query("sort") sort: String = "desc",
        @Query("limit") limit: Int = 50,
        @Query("before") before: Long? = null,
    ): Response<ArcticShiftCommentsResponse>

    @GET("api/posts/ids")
    suspend fun getPostsByIds(
        @Query("ids") ids: String,
    ): Response<ArcticShiftPostsResponse>
}
