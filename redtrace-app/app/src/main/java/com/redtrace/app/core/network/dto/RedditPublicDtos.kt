package com.redtrace.app.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class RedditAboutResponse(
    @SerialName("kind")
    val kind: String? = null,
    @SerialName("data")
    val data: RedditAboutDataDto? = null,
)

@Serializable
data class RedditAboutDataDto(
    @SerialName("name")
    val name: String? = null,
    @SerialName("created_utc")
    val createdUtc: JsonPrimitive? = null,
    @SerialName("link_karma")
    val linkKarma: Int? = null,
    @SerialName("comment_karma")
    val commentKarma: Int? = null,
    @SerialName("icon_img")
    val iconImg: String? = null,
    @SerialName("snoovatar_img")
    val snoovatarImg: String? = null,
    @SerialName("is_suspended")
    val isSuspended: Boolean? = null,
)

@Serializable
data class RedditListingResponse(
    @SerialName("kind")
    val kind: String? = null,
    @SerialName("data")
    val data: RedditListingDataDto? = null,
)

@Serializable
data class RedditListingDataDto(
    @SerialName("after")
    val after: String? = null,
    @SerialName("before")
    val before: String? = null,
    @SerialName("children")
    val children: List<RedditListingChildDto> = emptyList(),
)

@Serializable
data class RedditListingChildDto(
    @SerialName("kind")
    val kind: String? = null,
    @SerialName("data")
    val data: RedditThingDataDto? = null,
)

@Serializable
data class RedditThingDataDto(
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
    @SerialName("body")
    val body: String? = null,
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
    @SerialName("link_id")
    val linkId: String? = null,
    @SerialName("parent_id")
    val parentId: String? = null,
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
