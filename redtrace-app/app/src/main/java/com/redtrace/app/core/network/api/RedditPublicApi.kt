package com.redtrace.app.core.network.api

import com.redtrace.app.core.network.dto.RedditAboutResponse
import com.redtrace.app.core.network.dto.RedditListingResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface RedditPublicApi {
    @GET("user/{username}/about.json")
    suspend fun getUserAbout(
        @Path("username") username: String,
        @Query("raw_json") rawJson: Int = 1,
    ): Response<RedditAboutResponse>

    @GET("user/{username}/submitted.json")
    suspend fun getUserSubmitted(
        @Path("username") username: String,
        @Query("limit") limit: Int = 25,
        @Query("after") after: String? = null,
        @Query("raw_json") rawJson: Int = 1,
    ): Response<RedditListingResponse>

    @GET("user/{username}/comments.json")
    suspend fun getUserComments(
        @Path("username") username: String,
        @Query("limit") limit: Int = 25,
        @Query("after") after: String? = null,
        @Query("raw_json") rawJson: Int = 1,
    ): Response<RedditListingResponse>

    @GET("search.json")
    suspend fun searchPosts(
        @Query("q") query: String,
        @Query("sort") sort: String = "new",
        @Query("limit") limit: Int = 50,
        @Query("after") after: String? = null,
        @Query("raw_json") rawJson: Int = 1,
    ): Response<RedditListingResponse>

    @GET("comments/{postId}.json")
    suspend fun getPostWithComments(
        @Path("postId") postId: String,
        @Query("limit") limit: Int = 1,
        @Query("raw_json") rawJson: Int = 1,
    ): Response<List<RedditListingResponse>>
}
