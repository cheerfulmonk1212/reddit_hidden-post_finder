package com.redtrace.app.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class ArcticShiftPostsResponse(
    @SerialName("data")
    val data: List<ArcticShiftPostDto> = emptyList(),
)

@Serializable
data class ArcticShiftCommentsResponse(
    @SerialName("data")
    val data: List<ArcticShiftCommentDto> = emptyList(),
)

@Serializable
data class ArcticShiftPostDto(
    @SerialName("id")
    val id: String? = null,
    @SerialName("name")
    val name: String? = null,
    @SerialName("author")
    val author: String? = null,
    @SerialName("subreddit")
    val subreddit: String? = null,
    @SerialName("title")
    val title: String? = null,
    @SerialName("selftext")
    val selftext: String? = null,
    @SerialName("url")
    val url: String? = null,
    @SerialName("permalink")
    val permalink: String? = null,
    @SerialName("score")
    val score: Int? = null,
    @SerialName("num_comments")
    val numComments: Int? = null,
    @SerialName("created_utc")
    val createdUtc: JsonPrimitive? = null,
    @SerialName("over_18")
    val over18: Boolean? = null,
    @SerialName("is_video")
    val isVideo: Boolean? = null,
    @SerialName("is_gallery")
    val isGallery: Boolean? = null,
    @SerialName("post_hint")
    val postHint: String? = null,
    @SerialName("thumbnail")
    val thumbnail: String? = null,
    @SerialName("domain")
    val domain: String? = null,
)

@Serializable
data class ArcticShiftCommentDto(
    @SerialName("id")
    val id: String? = null,
    @SerialName("name")
    val name: String? = null,
    @SerialName("author")
    val author: String? = null,
    @SerialName("subreddit")
    val subreddit: String? = null,
    @SerialName("body")
    val body: String? = null,
    @SerialName("permalink")
    val permalink: String? = null,
    @SerialName("score")
    val score: Int? = null,
    @SerialName("created_utc")
    val createdUtc: JsonPrimitive? = null,
    @SerialName("link_id")
    val linkId: String? = null,
    @SerialName("parent_id")
    val parentId: String? = null,
    @SerialName("over_18")
    val over18: Boolean? = null,
)
