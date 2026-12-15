package com.redtrace.app.core.network

import com.redtrace.app.core.database.HistoryCacheStore
import com.redtrace.app.core.network.api.ArcticShiftApi
import com.redtrace.app.core.network.api.PullPushApi
import com.redtrace.app.core.network.api.RedditPublicApi
import com.redtrace.app.core.network.dto.DtoMappers
import com.redtrace.app.core.network.dto.DtoMappers.toDomain
import com.redtrace.app.core.network.interceptor.RateLimitAndRetryInterceptor
import com.redtrace.app.core.network.interceptor.ResponseSizeLimitExceededException
import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.CommentContext
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.LookupPageResult
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceHealth
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState
import com.redtrace.app.domain.parser.ActivityMerger
import com.redtrace.app.domain.parser.LiveProbeContext
import com.redtrace.app.domain.parser.UriSecurityPolicy
import com.redtrace.app.domain.parser.UsernameNormalizer
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.RedditHistoryRepository
import com.redtrace.app.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import retrofit2.Response
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RedditHistoryRepositoryImpl @Inject constructor(
    private val arcticShiftApi: ArcticShiftApi,
    private val redditPublicApi: RedditPublicApi,
    private val pullPushApi: PullPushApi,
    private val cacheStore: HistoryCacheStore,
    private val localVaultRepository: LocalVaultRepository,
    private val settingsRepository: SettingsRepository,
) : RedditHistoryRepository {

    override suspend fun lookupInitial(
        username: String,
        forceRefresh: Boolean,
    ): LookupPageResult = withContext(Dispatchers.IO) {
        val normalized = UsernameNormalizer.normalize(username)
            ?: throw IllegalArgumentException("Invalid Reddit username or profile URL")
        val usernameLower = normalized.lowercase(Locale.ROOT)
        val nowMillis = System.currentTimeMillis()
        val ttlHours = settingsRepository.settings.first().cacheTtlHours

        if (!forceRefresh && localVaultRepository.isCacheValid(normalized, ttlHours, nowMillis)) {
            val cachedProfile = cacheStore.getCachedProfile(usernameLower)
            if (cachedProfile != null) {
                val cachedItems = cacheStore.getCachedActivities(usernameLower)
                localVaultRepository.recordRecentSearch(
                    username = cachedProfile.summary.username,
                    status = cachedProfile.summary.status,
                )
                return@withContext LookupPageResult(
                    profileSummary = cachedProfile.summary,
                    items = cachedItems,
                    nextCursor = cachedProfile.nextCursor,
                    sourceHealth = cachedProfile.summary.sourceHealth,
                    fromCache = true,
                )
            }
        }

        val fanOut = supervisorScope {
            val aboutDeferred = async {
                safeApiCall(nowMillis) { redditPublicApi.getUserAbout(normalized) }
            }
            val submittedDeferred = async {
                safeApiCall(nowMillis) {
                    redditPublicApi.getUserSubmitted(normalized, limit = LIVE_PROBE_LIMIT)
                }
            }
            val commentsDeferred = async {
                safeApiCall(nowMillis) {
                    redditPublicApi.getUserComments(normalized, limit = LIVE_PROBE_LIMIT)
                }
            }
            val redditSearchDeferred = async {
                safeApiCall(nowMillis) {
                    redditPublicApi.searchPosts(
                        query = "author:$normalized",
                        sort = "new",
                        limit = PAGE_SIZE,
                    )
                }
            }
            val arcticPostsDeferred = async {
                safeApiCall(nowMillis) {
                    arcticShiftApi.searchPosts(
                        author = normalized,
                        sort = "desc",
                        limit = PAGE_SIZE,
                    )
                }
            }
            val arcticCommentsDeferred = async {
                safeApiCall(nowMillis) {
                    arcticShiftApi.searchComments(
                        author = normalized,
                        sort = "desc",
                        limit = PAGE_SIZE,
                    )
                }
            }
            val pullPushPostsDeferred = async {
                safeApiCall(nowMillis) {
                    pullPushApi.searchSubmissions(
                        author = normalized,
                        size = PAGE_SIZE,
                        sort = "desc",
                    )
                }
            }
            val pullPushCommentsDeferred = async {
                safeApiCall(nowMillis) {
                    pullPushApi.searchComments(
                        author = normalized,
                        size = PAGE_SIZE,
                        sort = "desc",
                    )
                }
            }

            InitialFanOutResult(
                about = aboutDeferred.await(),
                submitted = submittedDeferred.await(),
                comments = commentsDeferred.await(),
                redditSearch = redditSearchDeferred.await(),
                arcticPosts = arcticPostsDeferred.await(),
                arcticComments = arcticCommentsDeferred.await(),
                pullPushPosts = pullPushPostsDeferred.await(),
                pullPushComments = pullPushCommentsDeferred.await(),
            )
        }

        val aboutData = fanOut.about.data?.data
        val liveProfilePosts = fanOut.submitted.data?.data?.children
            ?.mapNotNull { it.toDomain(ActivityKind.POST, SourceKind.REDDIT_LIVE, normalized) }
            .orEmpty()
        val liveProfileComments = fanOut.comments.data?.data?.children
            ?.mapNotNull { it.toDomain(ActivityKind.COMMENT, SourceKind.REDDIT_LIVE, normalized) }
            .orEmpty()
        val liveSearchPosts = fanOut.redditSearch.data?.data?.children
            ?.mapNotNull { it.toDomain(ActivityKind.POST, SourceKind.REDDIT_SEARCH, normalized) }
            .orEmpty()
        val arcticPosts = fanOut.arcticPosts.data?.data
            ?.mapNotNull { it.toDomain(normalized) }
            .orEmpty()
        val arcticComments = fanOut.arcticComments.data?.data
            ?.mapNotNull { it.toDomain(normalized) }
            .orEmpty()
        val pullPushPosts = fanOut.pullPushPosts.data?.data
            ?.mapNotNull { it.toDomain(normalized) }
            .orEmpty()
        val pullPushComments = fanOut.pullPushComments.data?.data
            ?.mapNotNull { it.toDomain(normalized) }
            .orEmpty()

        val probe = LiveProbeContext(
            aboutHttpCode = fanOut.about.httpCode,
            isSuspended = aboutData?.isSuspended == true,
            submittedHttpCode = fanOut.submitted.httpCode,
            commentsHttpCode = fanOut.comments.httpCode,
            searchHttpCode = fanOut.redditSearch.httpCode,
        )

        val archiveItems = arcticPosts + arcticComments + pullPushPosts + pullPushComments
        val mergedWithoutBookmarks = ActivityMerger.mergeAndClassify(
            liveProfilePosts = liveProfilePosts,
            liveProfileComments = liveProfileComments,
            liveSearchPosts = liveSearchPosts,
            archiveItems = archiveItems,
            probe = probe,
        )

        val bookmarkedFullnames = cacheStore.getBookmarkedFullnames()
        val mergedItems = mergedWithoutBookmarks.map { item ->
            if (item.fullname in bookmarkedFullnames) item.copy(isBookmarked = true) else item
        }

        val sourceHealth = listOf(
            combineArchiveHealth(
                source = SourceKind.ARCTIC_SHIFT,
                postsOutcome = fanOut.arcticPosts,
                commentsOutcome = fanOut.arcticComments,
                itemCount = arcticPosts.size + arcticComments.size,
            ),
            buildRedditLiveHealth(
                aboutOutcome = fanOut.about,
                submittedOutcome = fanOut.submitted,
                commentsOutcome = fanOut.comments,
                itemCount = liveProfilePosts.size + liveProfileComments.size,
            ),
            buildSingleSourceHealth(
                source = SourceKind.REDDIT_SEARCH,
                outcome = fanOut.redditSearch,
                itemCount = liveSearchPosts.size,
            ),
            combineArchiveHealth(
                source = SourceKind.PULLPUSH,
                postsOutcome = fanOut.pullPushPosts,
                commentsOutcome = fanOut.pullPushComments,
                itemCount = pullPushPosts.size + pullPushComments.size,
            ),
        )

        val profileStatus = ActivityMerger.classifyProfileStatus(
            probe = probe,
            liveProfilePostsCount = liveProfilePosts.size,
            liveProfileCommentsCount = liveProfileComments.size,
            hasAnyRetrievedPublicItems = mergedItems.isNotEmpty(),
        )

        val arcticPostsCursor = computeNextBeforeUtc(arcticPosts, previousBeforeUtc = null)
        val arcticCommentsCursor = computeNextBeforeUtc(arcticComments, previousBeforeUtc = null)
        val redditSearchCursor = fanOut.redditSearch.data?.data?.after?.takeIf { it.isNotBlank() }
        val pullPushPostsCursor = computeNextBeforeUtc(pullPushPosts, previousBeforeUtc = null)
        val pullPushCommentsCursor = computeNextBeforeUtc(pullPushComments, previousBeforeUtc = null)

        val nextCursor = PaginationCursor(
            arcticShiftPostsBeforeUtc = arcticPostsCursor,
            arcticShiftCommentsBeforeUtc = arcticCommentsCursor,
            redditSearchAfterFullname = redditSearchCursor,
            pullPushPostsBeforeUtc = pullPushPostsCursor,
            pullPushCommentsBeforeUtc = pullPushCommentsCursor,
            hasMore = arcticPostsCursor != null ||
                arcticCommentsCursor != null ||
                redditSearchCursor != null ||
                pullPushPostsCursor != null ||
                pullPushCommentsCursor != null,
        )

        val resolvedUsername = aboutData?.name?.takeIf { it.isNotBlank() } ?: normalized
        val probeCodes = listOfNotNull(
            probe.aboutHttpCode,
            probe.submittedHttpCode,
            probe.commentsHttpCode,
        )
        val resolvedLiveProbeHttpCode = probeCodes.firstOrNull { it == 429 }
            ?: probeCodes.firstOrNull { it == 403 }
            ?: probe.aboutHttpCode
            ?: probe.submittedHttpCode
            ?: probe.commentsHttpCode
        val isVerifiedLive = probe.submittedHttpCode == 200 &&
            probe.commentsHttpCode == 200 &&
            probe.aboutHttpCode !in setOf(403, 429)

        val profileSummary = buildProfileSummary(
            username = resolvedUsername,
            status = profileStatus,
            createdUtcSeconds = DtoMappers.parseUtcSecondsOrNull(aboutData?.createdUtc),
            linkKarma = aboutData?.linkKarma,
            commentKarma = aboutData?.commentKarma,
            iconUrl = DtoMappers.resolveIconUrl(aboutData),
            isVerifiedLive = isVerifiedLive,
            liveProbeHttpCode = resolvedLiveProbeHttpCode,
            items = mergedItems,
            sourceHealth = sourceHealth,
            fetchedAtEpochMillis = nowMillis,
        )

        cacheStore.saveLookupResult(
            usernameLower = usernameLower,
            profile = profileSummary,
            items = mergedItems,
            nextCursor = nextCursor,
            replaceExisting = true,
        )
        localVaultRepository.clearExpiredCache(ttlHours = ttlHours, nowEpochMillis = nowMillis)
        localVaultRepository.recordRecentSearch(
            username = profileSummary.username,
            status = profileSummary.status,
        )

        LookupPageResult(
            profileSummary = profileSummary,
            items = mergedItems,
            nextCursor = nextCursor,
            sourceHealth = sourceHealth,
            fromCache = false,
        )
    }

    override suspend fun loadMore(
        username: String,
        cursor: PaginationCursor,
    ): LookupPageResult = withContext(Dispatchers.IO) {
        val normalized = UsernameNormalizer.normalize(username)
            ?: throw IllegalArgumentException("Invalid Reddit username or profile URL")
        val usernameLower = normalized.lowercase(Locale.ROOT)
        val nowMillis = System.currentTimeMillis()

        val existingProfile = cacheStore.getCachedProfile(usernameLower)?.summary
        val existingItems = cacheStore.getCachedActivities(usernameLower)

        if (!cursor.hasMore) {
            val summary = existingProfile ?: ProfileSummary(
                username = normalized,
                status = ProfileStatus.UNKNOWN,
                fetchedAtEpochMillis = nowMillis,
            )
            return@withContext LookupPageResult(
                profileSummary = summary,
                items = existingItems,
                nextCursor = cursor.copy(hasMore = false),
                sourceHealth = summary.sourceHealth,
                fromCache = true,
            )
        }

        val pageResult = supervisorScope {
            val arcticPostsDeferred = cursor.arcticShiftPostsBeforeUtc?.let { before ->
                async {
                    safeApiCall(nowMillis) {
                        arcticShiftApi.searchPosts(
                            author = normalized,
                            sort = "desc",
                            limit = PAGE_SIZE,
                            before = before,
                        )
                    }
                }
            }
            val arcticCommentsDeferred = cursor.arcticShiftCommentsBeforeUtc?.let { before ->
                async {
                    safeApiCall(nowMillis) {
                        arcticShiftApi.searchComments(
                            author = normalized,
                            sort = "desc",
                            limit = PAGE_SIZE,
                            before = before,
                        )
                    }
                }
            }
            val redditSearchDeferred = cursor.redditSearchAfterFullname?.let { after ->
                async {
                    safeApiCall(nowMillis) {
                        redditPublicApi.searchPosts(
                            query = "author:$normalized",
                            sort = "new",
                            limit = PAGE_SIZE,
                            after = after,
                        )
                    }
                }
            }
            val pullPushPostsDeferred = cursor.pullPushPostsBeforeUtc?.let { before ->
                async {
                    safeApiCall(nowMillis) {
                        pullPushApi.searchSubmissions(
                            author = normalized,
                            size = PAGE_SIZE,
                            sort = "desc",
                            before = before,
                        )
                    }
                }
            }
            val pullPushCommentsDeferred = cursor.pullPushCommentsBeforeUtc?.let { before ->
                async {
                    safeApiCall(nowMillis) {
                        pullPushApi.searchComments(
                            author = normalized,
                            size = PAGE_SIZE,
                            sort = "desc",
                            before = before,
                        )
                    }
                }
            }

            LoadMoreFanOutResult(
                arcticPosts = arcticPostsDeferred?.await(),
                arcticComments = arcticCommentsDeferred?.await(),
                redditSearch = redditSearchDeferred?.await(),
                pullPushPosts = pullPushPostsDeferred?.await(),
                pullPushComments = pullPushCommentsDeferred?.await(),
            )
        }

        val newArcticPosts = pageResult.arcticPosts?.data?.data
            ?.mapNotNull { it.toDomain(normalized) }
            .orEmpty()
        val newArcticComments = pageResult.arcticComments?.data?.data
            ?.mapNotNull { it.toDomain(normalized) }
            .orEmpty()
        val newSearchPosts = pageResult.redditSearch?.data?.data?.children
            ?.mapNotNull { it.toDomain(ActivityKind.POST, SourceKind.REDDIT_SEARCH, normalized) }
            .orEmpty()
        val newPullPushPosts = pageResult.pullPushPosts?.data?.data
            ?.mapNotNull { it.toDomain(normalized) }
            .orEmpty()
        val newPullPushComments = pageResult.pullPushComments?.data?.data
            ?.mapNotNull { it.toDomain(normalized) }
            .orEmpty()

        val existingLivePosts = existingItems.filter {
            it.kind == ActivityKind.POST && SourceKind.REDDIT_LIVE in it.sources
        }
        val existingLiveComments = existingItems.filter {
            it.kind == ActivityKind.COMMENT && SourceKind.REDDIT_LIVE in it.sources
        }
        val existingSearchPosts = existingItems.filter {
            it.kind == ActivityKind.POST && SourceKind.REDDIT_SEARCH in it.sources
        }
        val existingArchiveItems = existingItems.filter {
            SourceKind.ARCTIC_SHIFT in it.sources || SourceKind.PULLPUSH in it.sources || it.sources.isEmpty()
        }
        val existingConfirmedComments = existingItems
            .filter {
                it.kind == ActivityKind.COMMENT &&
                    it.visibilityStatus == ItemVisibilityStatus.HIDDEN_FROM_PROFILE
            }
            .mapTo(HashSet()) { it.fullname }

        val probe = reconstructProbeFromCachedProfile(existingProfile, pageResult.redditSearch?.httpCode)
        val mergedWithoutBookmarks = ActivityMerger.mergeAndClassify(
            liveProfilePosts = existingLivePosts,
            liveProfileComments = existingLiveComments,
            liveSearchPosts = existingSearchPosts + newSearchPosts,
            archiveItems = existingArchiveItems +
                newArcticPosts +
                newArcticComments +
                newPullPushPosts +
                newPullPushComments,
            probe = probe,
            confirmedLiveCommentFullnames = existingConfirmedComments,
        )

        val bookmarkedFullnames = cacheStore.getBookmarkedFullnames()
        val mergedItems = mergedWithoutBookmarks.map { item ->
            if (item.fullname in bookmarkedFullnames) item.copy(isBookmarked = true) else item
        }

        val arcticPostsCursor = if (pageResult.arcticPosts?.state == SourceState.OK) {
            computeNextBeforeUtc(newArcticPosts, cursor.arcticShiftPostsBeforeUtc)
        } else {
            null
        }
        val arcticCommentsCursor = if (pageResult.arcticComments?.state == SourceState.OK) {
            computeNextBeforeUtc(newArcticComments, cursor.arcticShiftCommentsBeforeUtc)
        } else {
            null
        }
        val redditSearchCursor = if (pageResult.redditSearch?.state == SourceState.OK) {
            pageResult.redditSearch.data?.data?.after?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val pullPushPostsCursor = if (pageResult.pullPushPosts?.state == SourceState.OK) {
            computeNextBeforeUtc(newPullPushPosts, cursor.pullPushPostsBeforeUtc)
        } else {
            null
        }
        val pullPushCommentsCursor = if (pageResult.pullPushComments?.state == SourceState.OK) {
            computeNextBeforeUtc(newPullPushComments, cursor.pullPushCommentsBeforeUtc)
        } else {
            null
        }

        val nextCursor = PaginationCursor(
            arcticShiftPostsBeforeUtc = arcticPostsCursor,
            arcticShiftCommentsBeforeUtc = arcticCommentsCursor,
            redditSearchAfterFullname = redditSearchCursor,
            pullPushPostsBeforeUtc = pullPushPostsCursor,
            pullPushCommentsBeforeUtc = pullPushCommentsCursor,
            hasMore = arcticPostsCursor != null ||
                arcticCommentsCursor != null ||
                redditSearchCursor != null ||
                pullPushPostsCursor != null ||
                pullPushCommentsCursor != null,
        )

        val previousHealthMap = existingProfile?.sourceHealth
            ?.associateBy { it.source }
            .orEmpty()

        val updatedSourceHealth = listOf(
            mergePageArchiveHealth(
                source = SourceKind.ARCTIC_SHIFT,
                previous = previousHealthMap[SourceKind.ARCTIC_SHIFT],
                postsOutcome = pageResult.arcticPosts,
                commentsOutcome = pageResult.arcticComments,
                newCount = newArcticPosts.size + newArcticComments.size,
            ),
            previousHealthMap[SourceKind.REDDIT_LIVE] ?: SourceHealth(
                source = SourceKind.REDDIT_LIVE,
                state = SourceState.IDLE,
            ),
            mergePageSingleHealth(
                source = SourceKind.REDDIT_SEARCH,
                previous = previousHealthMap[SourceKind.REDDIT_SEARCH],
                outcome = pageResult.redditSearch,
                newCount = newSearchPosts.size,
            ),
            mergePageArchiveHealth(
                source = SourceKind.PULLPUSH,
                previous = previousHealthMap[SourceKind.PULLPUSH],
                postsOutcome = pageResult.pullPushPosts,
                commentsOutcome = pageResult.pullPushComments,
                newCount = newPullPushPosts.size + newPullPushComments.size,
            ),
        )

        val updatedSummary = buildProfileSummary(
            username = existingProfile?.username ?: normalized,
            status = existingProfile?.status ?: ProfileStatus.UNKNOWN,
            createdUtcSeconds = existingProfile?.createdUtcSeconds,
            linkKarma = existingProfile?.linkKarma,
            commentKarma = existingProfile?.commentKarma,
            iconUrl = existingProfile?.iconUrl,
            isVerifiedLive = existingProfile?.isVerifiedLive ?: false,
            liveProbeHttpCode = existingProfile?.liveProbeHttpCode,
            items = mergedItems,
            sourceHealth = updatedSourceHealth,
            fetchedAtEpochMillis = nowMillis,
        )

        cacheStore.saveLookupResult(
            usernameLower = usernameLower,
            profile = updatedSummary,
            items = mergedItems,
            nextCursor = nextCursor,
            replaceExisting = false,
        )

        LookupPageResult(
            profileSummary = updatedSummary,
            items = mergedItems,
            nextCursor = nextCursor,
            sourceHealth = updatedSourceHealth,
            fromCache = false,
        )
    }

    override suspend fun fetchCommentContext(
        comment: RedditActivityItem,
    ): CommentContext = withContext(Dispatchers.IO) {
        val commentExternalUrl = UriSecurityPolicy.buildSafePermalinkUrl(comment.permalink)
        val postId = extractParentPostId(comment)
        if (postId == null) {
            return@withContext CommentContext(
                comment = comment,
                parentPost = null,
                externalUrl = commentExternalUrl,
                errorMessage = "Unable to determine parent post ID for this comment.",
            )
        }

        val nowMillis = System.currentTimeMillis()
        val arcticOutcome = safeApiCall(nowMillis) {
            arcticShiftApi.getPostsByIds(ids = postId)
        }
        val arcticParent = arcticOutcome.data?.data
            ?.firstOrNull()
            ?.toDomain(fallbackAuthor = comment.author)

        if (arcticParent != null) {
            return@withContext CommentContext(
                comment = comment,
                parentPost = arcticParent,
                externalUrl = commentExternalUrl
                    ?: UriSecurityPolicy.buildSafePermalinkUrl(arcticParent.permalink),
                errorMessage = null,
            )
        }

        val redditOutcome = safeApiCall(nowMillis) {
            redditPublicApi.getPostWithComments(postId = postId, limit = 1)
        }
        val redditParent = redditOutcome.data
            ?.firstOrNull()
            ?.data
            ?.children
            ?.firstOrNull()
            ?.toDomain(
                expectedKind = ActivityKind.POST,
                source = SourceKind.REDDIT_LIVE,
                fallbackAuthor = comment.author,
            )

        if (redditParent != null) {
            return@withContext CommentContext(
                comment = comment,
                parentPost = redditParent,
                externalUrl = commentExternalUrl
                    ?: UriSecurityPolicy.buildSafePermalinkUrl(redditParent.permalink),
                errorMessage = null,
            )
        }

        val detail = listOfNotNull(
            arcticOutcome.message?.let { "Arctic Shift: $it" },
            redditOutcome.message?.let { "Reddit: $it" },
        ).joinToString("; ").ifBlank { "Parent post could not be retrieved." }

        CommentContext(
            comment = comment,
            parentPost = null,
            externalUrl = commentExternalUrl,
            errorMessage = detail,
        )
    }

    override fun observeActivities(
        username: String,
        filter: ActivityFilter,
    ): Flow<List<RedditActivityItem>> {
        val normalized = UsernameNormalizer.normalize(username) ?: return flowOf(emptyList())
        return cacheStore.observeActivities(normalized.lowercase(Locale.ROOT)).map { items ->
            ActivityMerger.applyFilter(items, filter)
        }
    }

    override fun observeProfileSummary(username: String): Flow<ProfileSummary?> {
        val normalized = UsernameNormalizer.normalize(username) ?: return flowOf(null)
        return cacheStore.observeProfileSummary(normalized.lowercase(Locale.ROOT))
    }

    private suspend fun <T> safeApiCall(
        nowMillis: Long,
        block: suspend () -> Response<T>,
    ): ApiCallOutcome<T> {
        return try {
            val response = block()
            val code = response.code()
            val retryAfterSeconds = RateLimitAndRetryInterceptor
                .parseRetryAfterMillis(
                    headerValue = response.headers()[RateLimitAndRetryInterceptor.HEADER_RETRY_AFTER],
                    nowMillis = nowMillis,
                )
                ?.let { it / 1_000L }

            when {
                response.isSuccessful -> ApiCallOutcome(
                    state = SourceState.OK,
                    httpCode = code,
                    data = response.body(),
                )
                code == 429 -> ApiCallOutcome(
                    state = SourceState.RATE_LIMITED,
                    httpCode = code,
                    retryAfterSeconds = retryAfterSeconds,
                    message = "HTTP 429 Rate Limited",
                )
                code == 403 -> ApiCallOutcome(
                    state = SourceState.FORBIDDEN,
                    httpCode = code,
                    message = "HTTP 403 Forbidden",
                )
                else -> ApiCallOutcome(
                    state = SourceState.ERROR,
                    httpCode = code,
                    retryAfterSeconds = retryAfterSeconds,
                    message = "HTTP $code",
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SocketTimeoutException) {
            ApiCallOutcome(
                state = SourceState.TIMEOUT,
                message = "Request timed out",
            )
        } catch (_: UnknownHostException) {
            ApiCallOutcome(
                state = SourceState.OFFLINE,
                message = "Network unavailable",
            )
        } catch (_: ConnectException) {
            ApiCallOutcome(
                state = SourceState.OFFLINE,
                message = "Connection refused",
            )
        } catch (_: NoRouteToHostException) {
            ApiCallOutcome(
                state = SourceState.OFFLINE,
                message = "No route to host",
            )
        } catch (limitExceeded: ResponseSizeLimitExceededException) {
            ApiCallOutcome(
                state = SourceState.ERROR,
                message = limitExceeded.message ?: "Response exceeded 10 MB limit",
            )
        } catch (_: SerializationException) {
            ApiCallOutcome(
                state = SourceState.ERROR,
                message = "Malformed JSON response",
            )
        } catch (io: IOException) {
            ApiCallOutcome(
                state = SourceState.ERROR,
                message = io.message ?: "Network I/O error",
            )
        }
    }

    private fun buildProfileSummary(
        username: String,
        status: ProfileStatus,
        createdUtcSeconds: Long?,
        linkKarma: Int?,
        commentKarma: Int?,
        iconUrl: String?,
        isVerifiedLive: Boolean,
        liveProbeHttpCode: Int?,
        items: List<RedditActivityItem>,
        sourceHealth: List<SourceHealth>,
        fetchedAtEpochMillis: Long,
    ): ProfileSummary {
        var liveVisible = 0
        var hiddenFromProfile = 0
        var archivedDeleted = 0
        var liveUnverified = 0

        for (item in items) {
            when (item.visibilityStatus) {
                ItemVisibilityStatus.LIVE_VISIBLE -> liveVisible++
                ItemVisibilityStatus.HIDDEN_FROM_PROFILE -> hiddenFromProfile++
                ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED -> archivedDeleted++
                ItemVisibilityStatus.LIVE_UNVERIFIED -> liveUnverified++
            }
        }

        return ProfileSummary(
            username = username,
            status = status,
            createdUtcSeconds = createdUtcSeconds,
            linkKarma = linkKarma,
            commentKarma = commentKarma,
            iconUrl = iconUrl,
            isVerifiedLive = isVerifiedLive,
            liveProbeHttpCode = liveProbeHttpCode,
            totalRetrievedItems = items.size,
            liveVisibleCount = liveVisible,
            hiddenFromProfileCount = hiddenFromProfile,
            archivedDeletedCount = archivedDeleted,
            liveUnverifiedCount = liveUnverified,
            sourceHealth = sourceHealth,
            fetchedAtEpochMillis = fetchedAtEpochMillis,
        )
    }

    private fun buildSingleSourceHealth(
        source: SourceKind,
        outcome: ApiCallOutcome<*>,
        itemCount: Int,
    ): SourceHealth = SourceHealth(
        source = source,
        state = outcome.state,
        httpCode = outcome.httpCode,
        itemCount = itemCount,
        retryAfterSeconds = outcome.retryAfterSeconds,
        message = outcome.message,
    )

    private fun combineArchiveHealth(
        source: SourceKind,
        postsOutcome: ApiCallOutcome<*>,
        commentsOutcome: ApiCallOutcome<*>,
        itemCount: Int,
    ): SourceHealth {
        val anyOk = postsOutcome.state == SourceState.OK || commentsOutcome.state == SourceState.OK
        if (anyOk) {
            return SourceHealth(
                source = source,
                state = SourceState.OK,
                httpCode = postsOutcome.httpCode ?: commentsOutcome.httpCode,
                itemCount = itemCount,
            )
        }
        val dominant = selectDominantFailure(listOf(postsOutcome, commentsOutcome))
        return SourceHealth(
            source = source,
            state = dominant.state,
            httpCode = dominant.httpCode,
            itemCount = itemCount,
            retryAfterSeconds = dominant.retryAfterSeconds,
            message = dominant.message,
        )
    }

    private fun buildRedditLiveHealth(
        aboutOutcome: ApiCallOutcome<*>,
        submittedOutcome: ApiCallOutcome<*>,
        commentsOutcome: ApiCallOutcome<*>,
        itemCount: Int,
    ): SourceHealth {
        val outcomes = listOf(aboutOutcome, submittedOutcome, commentsOutcome)
        val rateLimited = outcomes.firstOrNull { it.state == SourceState.RATE_LIMITED }
        if (rateLimited != null) {
            return SourceHealth(
                source = SourceKind.REDDIT_LIVE,
                state = SourceState.RATE_LIMITED,
                httpCode = rateLimited.httpCode,
                itemCount = itemCount,
                retryAfterSeconds = rateLimited.retryAfterSeconds,
                message = rateLimited.message,
            )
        }

        val forbidden = outcomes.firstOrNull { it.state == SourceState.FORBIDDEN }
        if (forbidden != null) {
            return SourceHealth(
                source = SourceKind.REDDIT_LIVE,
                state = SourceState.FORBIDDEN,
                httpCode = forbidden.httpCode,
                itemCount = itemCount,
                message = forbidden.message,
            )
        }

        if (aboutOutcome.httpCode == 404) {
            return SourceHealth(
                source = SourceKind.REDDIT_LIVE,
                state = SourceState.OK,
                httpCode = 404,
                itemCount = itemCount,
                message = "Profile not found (404)",
            )
        }

        if (outcomes.any { it.state == SourceState.OK }) {
            return SourceHealth(
                source = SourceKind.REDDIT_LIVE,
                state = SourceState.OK,
                httpCode = aboutOutcome.httpCode ?: submittedOutcome.httpCode ?: commentsOutcome.httpCode,
                itemCount = itemCount,
            )
        }

        val dominant = selectDominantFailure(outcomes)
        return SourceHealth(
            source = SourceKind.REDDIT_LIVE,
            state = dominant.state,
            httpCode = dominant.httpCode,
            itemCount = itemCount,
            retryAfterSeconds = dominant.retryAfterSeconds,
            message = dominant.message,
        )
    }

    private fun mergePageArchiveHealth(
        source: SourceKind,
        previous: SourceHealth?,
        postsOutcome: ApiCallOutcome<*>?,
        commentsOutcome: ApiCallOutcome<*>?,
        newCount: Int,
    ): SourceHealth {
        val nonNullOutcomes = listOfNotNull(postsOutcome, commentsOutcome)
        if (nonNullOutcomes.isEmpty()) {
            return previous ?: SourceHealth(source = source, state = SourceState.IDLE)
        }
        val totalItems = (previous?.itemCount ?: 0) + newCount
        return if (nonNullOutcomes.any { it.state == SourceState.OK }) {
            SourceHealth(
                source = source,
                state = SourceState.OK,
                httpCode = nonNullOutcomes.firstOrNull { it.state == SourceState.OK }?.httpCode,
                itemCount = totalItems,
            )
        } else {
            val dominant = selectDominantFailure(nonNullOutcomes)
            SourceHealth(
                source = source,
                state = dominant.state,
                httpCode = dominant.httpCode,
                itemCount = totalItems,
                retryAfterSeconds = dominant.retryAfterSeconds,
                message = dominant.message,
            )
        }
    }

    private fun mergePageSingleHealth(
        source: SourceKind,
        previous: SourceHealth?,
        outcome: ApiCallOutcome<*>?,
        newCount: Int,
    ): SourceHealth {
        if (outcome == null) {
            return previous ?: SourceHealth(source = source, state = SourceState.IDLE)
        }
        return SourceHealth(
            source = source,
            state = outcome.state,
            httpCode = outcome.httpCode,
            itemCount = (previous?.itemCount ?: 0) + newCount,
            retryAfterSeconds = outcome.retryAfterSeconds,
            message = outcome.message,
        )
    }

    private fun selectDominantFailure(outcomes: List<ApiCallOutcome<*>>): ApiCallOutcome<*> {
        val priority = listOf(
            SourceState.RATE_LIMITED,
            SourceState.FORBIDDEN,
            SourceState.TIMEOUT,
            SourceState.OFFLINE,
            SourceState.ERROR,
        )
        for (state in priority) {
            outcomes.firstOrNull { it.state == state }?.let { return it }
        }
        return outcomes.first()
    }

    private fun computeNextBeforeUtc(
        items: List<RedditActivityItem>,
        previousBeforeUtc: Long?,
    ): Long? {
        if (items.size < PAGE_SIZE) return null
        val oldest = items.minOfOrNull { it.createdUtcSeconds }?.takeIf { it > 0L } ?: return null
        return if (previousBeforeUtc != null && oldest >= previousBeforeUtc) {
            (previousBeforeUtc - 1L).takeIf { it > 0L }
        } else {
            oldest
        }
    }

    private fun reconstructProbeFromCachedProfile(
        cachedProfile: ProfileSummary?,
        latestSearchHttpCode: Int?,
    ): LiveProbeContext {
        if (cachedProfile == null) {
            return LiveProbeContext(searchHttpCode = latestSearchHttpCode)
        }
        val liveListingHttpCode = if (cachedProfile.isVerifiedLive) {
            200
        } else {
            cachedProfile.liveProbeHttpCode?.takeIf { it != 200 }
        }
        return LiveProbeContext(
            aboutHttpCode = cachedProfile.liveProbeHttpCode,
            isSuspended = cachedProfile.status == ProfileStatus.SUSPENDED,
            submittedHttpCode = liveListingHttpCode,
            commentsHttpCode = liveListingHttpCode,
            searchHttpCode = latestSearchHttpCode,
        )
    }

    private fun extractParentPostId(comment: RedditActivityItem): String? {
        val fromLinkId = comment.linkId
            ?.takeIf { it.isNotBlank() }
            ?.let { ActivityMerger.extractBase36Id(it) }
            ?.takeIf { BASE36_ID_REGEX.matches(it) }
        if (fromLinkId != null) return fromLinkId

        val fromPermalink = PERMALINK_POST_ID_REGEX.find(comment.permalink)
            ?.groupValues
            ?.getOrNull(1)
            ?.lowercase(Locale.ROOT)
            ?.takeIf { BASE36_ID_REGEX.matches(it) }
        return fromPermalink
    }

    private data class ApiCallOutcome<T>(
        val state: SourceState,
        val httpCode: Int? = null,
        val data: T? = null,
        val retryAfterSeconds: Long? = null,
        val message: String? = null,
    )

    private data class InitialFanOutResult(
        val about: ApiCallOutcome<com.redtrace.app.core.network.dto.RedditAboutResponse>,
        val submitted: ApiCallOutcome<com.redtrace.app.core.network.dto.RedditListingResponse>,
        val comments: ApiCallOutcome<com.redtrace.app.core.network.dto.RedditListingResponse>,
        val redditSearch: ApiCallOutcome<com.redtrace.app.core.network.dto.RedditListingResponse>,
        val arcticPosts: ApiCallOutcome<com.redtrace.app.core.network.dto.ArcticShiftPostsResponse>,
        val arcticComments: ApiCallOutcome<com.redtrace.app.core.network.dto.ArcticShiftCommentsResponse>,
        val pullPushPosts: ApiCallOutcome<com.redtrace.app.core.network.dto.PullPushSubmissionsResponse>,
        val pullPushComments: ApiCallOutcome<com.redtrace.app.core.network.dto.PullPushCommentsResponse>,
    )

    private data class LoadMoreFanOutResult(
        val arcticPosts: ApiCallOutcome<com.redtrace.app.core.network.dto.ArcticShiftPostsResponse>?,
        val arcticComments: ApiCallOutcome<com.redtrace.app.core.network.dto.ArcticShiftCommentsResponse>?,
        val redditSearch: ApiCallOutcome<com.redtrace.app.core.network.dto.RedditListingResponse>?,
        val pullPushPosts: ApiCallOutcome<com.redtrace.app.core.network.dto.PullPushSubmissionsResponse>?,
        val pullPushComments: ApiCallOutcome<com.redtrace.app.core.network.dto.PullPushCommentsResponse>?,
    )

    companion object {
        const val PAGE_SIZE = 50
        const val LIVE_PROBE_LIMIT = 25

        private val BASE36_ID_REGEX = Regex("^[a-z0-9]{1,16}$")
        private val PERMALINK_POST_ID_REGEX = Regex("/comments/([A-Za-z0-9]{1,16})(?:/|$)")
    }
}
