package com.redtrace.app.feature.profile

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redtrace.app.core.security.IncomingIntentSanitizer
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.DateRange
import com.redtrace.app.domain.model.ExportFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    username: String,
    initialSubredditFilter: String? = null,
    onNavigateBack: () -> Unit,
    onOpenAnalytics: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: ProfileViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showExportMenu by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }

    LaunchedEffect(username, initialSubredditFilter) {
        viewModel.initialize(
            username = username,
            initialSubredditFilter = initialSubredditFilter,
        )
    }

    LaunchedEffect(viewModel, context) {
        viewModel.events.collect { event ->
            when (event) {
                is ProfileUiEvent.ShareExport -> {
                    val shareIntent = event.shareIntent
                    if (shareIntent == null) {
                        snackbarHostState.showSnackbar("Export created: ${event.fileName}")
                    } else {
                        val launched = runCatching {
                            context.startActivity(shareIntent)
                        }
                        if (launched.isFailure) {
                            snackbarHostState.showSnackbar(
                                "No app found to share ${event.fileName}.",
                            )
                        }
                    }
                }

                is ProfileUiEvent.OpenExternalUrl -> {
                    val viewIntent = event.viewIntent
                        ?: IncomingIntentSanitizer(context).buildSafeExternalViewIntent(event.url)
                    if (viewIntent == null) {
                        snackbarHostState.showSnackbar("Blocked unsafe external URL.")
                    } else {
                        try {
                            context.startActivity(viewIntent)
                        } catch (_: ActivityNotFoundException) {
                            snackbarHostState.showSnackbar("No browser app found to open Reddit link.")
                        } catch (_: SecurityException) {
                            snackbarHostState.showSnackbar("Unable to launch external Reddit link.")
                        }
                    }
                }

                is ProfileUiEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    val displayUsername = uiState.username.ifBlank { username }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "u/$displayUsername",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Navigate back",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleProfileBookmark) {
                        Icon(
                            imageVector = if (uiState.isProfileBookmarked) {
                                Icons.Filled.Bookmark
                            } else {
                                Icons.Filled.BookmarkBorder
                            },
                            contentDescription = if (uiState.isProfileBookmarked) {
                                "Remove profile bookmark"
                            } else {
                                "Bookmark profile"
                            },
                            tint = if (uiState.isProfileBookmarked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    IconButton(onClick = { onOpenAnalytics(displayUsername) }) {
                        Icon(
                            imageVector = Icons.Filled.Analytics,
                            contentDescription = "Open analytics for u/$displayUsername",
                        )
                    }

                    IconButton(
                        onClick = viewModel::refresh,
                        enabled = !uiState.isRefreshing && !uiState.isInitialLoading,
                    ) {
                        if (uiState.isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Refresh history",
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showExportMenu = true },
                            enabled = !uiState.isExporting && uiState.totalLoadedItemCount > 0,
                        ) {
                            if (uiState.isExporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.FileDownload,
                                    contentDescription = "Export history",
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Export as JSON") },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportHistory(
                                        format = ExportFormat.JSON,
                                        exportFilteredOnly = uiState.hasActiveFilters,
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Export as CSV") },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportHistory(
                                        format = ExportFormat.CSV,
                                        exportFilteredOnly = uiState.hasActiveFilters,
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Export as Markdown") },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportHistory(
                                        format = ExportFormat.MARKDOWN,
                                        exportFilteredOnly = uiState.hasActiveFilters,
                                    )
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.isRefreshing || uiState.isExporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (uiState.isInitialLoading && uiState.items.isEmpty() && uiState.profileSummary == null) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Looking up u/$displayUsername...",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Querying Arctic Shift, Reddit Live, and PullPush in parallel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "profile_visibility_banner") {
                        ProfileVisibilityBanner(
                            profileSummary = uiState.profileSummary,
                            sourceHealth = uiState.sourceHealth,
                            fromCache = uiState.fromCache,
                            cacheTtlHours = uiState.cacheTtlHours,
                        )
                    }

                    uiState.errorMessage?.let { errorMsg ->
                        item(key = "profile_error_banner") {
                            ProfileErrorBanner(
                                message = errorMsg,
                                onRetry = viewModel::refresh,
                                onDismiss = viewModel::clearError,
                            )
                        }
                    }

                    item(key = "profile_search_and_filters") {
                        SearchAndFilterBar(
                            filter = uiState.filter,
                            hasActiveFilters = uiState.hasActiveFilters,
                            visibleCount = uiState.items.size,
                            totalCount = uiState.totalLoadedItemCount,
                            onQueryChange = viewModel::updateSearchQuery,
                            onTypeFilterSelect = viewModel::updateTypeFilter,
                            onClearSubreddit = { viewModel.updateSubredditFilter(null) },
                            onClearDateRange = { viewModel.updateDateRange(DateRange()) },
                            onOpenFilterSheet = { showFilterSheet = true },
                            onClearAllFilters = viewModel::clearFilters,
                        )
                    }

                    if (uiState.items.isEmpty()) {
                        item(key = "profile_empty_state") {
                            ProfileEmptyState(
                                hasActiveFilters = uiState.hasActiveFilters,
                                onClearFilters = viewModel::clearFilters,
                                onRefresh = viewModel::refresh,
                            )
                        }
                    } else {
                        items(
                            items = uiState.items,
                            key = { it.fullname },
                        ) { activityItem ->
                            ActivityItemCard(
                                item = activityItem,
                                onSubredditClick = { sub -> viewModel.updateSubredditFilter(sub) },
                                onBookmarkToggle = { viewModel.toggleItemBookmark(activityItem.fullname) },
                                onOpenExternally = { viewModel.openItemExternally(activityItem) },
                                onOpenCommentContext = if (activityItem.kind == ActivityKind.COMMENT) {
                                    { viewModel.openCommentContext(activityItem) }
                                } else {
                                    null
                                },
                            )
                        }
                    }

                    if (uiState.cursor.hasMore || uiState.isLoadingMore || uiState.items.isNotEmpty()) {
                        item(key = "profile_load_more_footer") {
                            LoadMoreFooter(
                                hasMore = uiState.cursor.hasMore,
                                isLoadingMore = uiState.isLoadingMore,
                                itemCount = uiState.items.size,
                                onLoadMore = viewModel::loadMore,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        FilterAndSortBottomSheet(
            currentFilter = uiState.filter,
            availableSubreddits = uiState.availableSubreddits,
            onApply = viewModel::applyFilter,
            onReset = viewModel::clearFilters,
            onDismiss = { showFilterSheet = false },
        )
    }

    uiState.commentContextSheet?.let { sheetState ->
        CommentContextBottomSheet(
            state = sheetState,
            onOpenExternalUrl = viewModel::openExternalUrl,
            onDismiss = viewModel::dismissCommentContext,
        )
    }
}

@Composable
private fun ProfileErrorBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "Dismiss",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                TextButton(onClick = onRetry) {
                    Text(
                        text = "Retry",
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileEmptyState(
    hasActiveFilters: Boolean,
    onClearFilters: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (hasActiveFilters) {
                "No items match your active filters"
            } else {
                "No public history items found"
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = if (hasActiveFilters) {
                "Try adjusting or clearing your keyword, subreddit, type, or date range filters."
            } else {
                "No public submissions or comments were returned by Reddit Live, Arctic Shift, or PullPush."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        if (hasActiveFilters) {
            Button(onClick = onClearFilters) {
                Text("Clear Filters")
            }
        } else {
            OutlinedButton(onClick = onRefresh) {
                Text("Refresh Sources")
            }
        }
    }
}
