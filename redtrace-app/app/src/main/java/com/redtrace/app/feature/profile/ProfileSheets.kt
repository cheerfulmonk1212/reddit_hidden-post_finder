package com.redtrace.app.feature.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityTypeFilter
import com.redtrace.app.domain.model.DateRange
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SortOrder
import com.redtrace.app.domain.parser.UriSecurityPolicy

private enum class ActiveDatePickerTarget {
    AFTER,
    BEFORE,
}

private const val SECONDS_IN_DAY_END_OFFSET = 86_399L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FilterAndSortBottomSheet(
    currentFilter: ActivityFilter,
    availableSubreddits: List<String>,
    onApply: (ActivityFilter) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var sortOrder by remember(currentFilter) { mutableStateOf(currentFilter.sortOrder) }
    var typeFilter by remember(currentFilter) { mutableStateOf(currentFilter.typeFilter) }
    var exactPhrase by remember(currentFilter) { mutableStateOf(currentFilter.exactPhrase) }
    var subredditInput by remember(currentFilter) { mutableStateOf(currentFilter.subreddit.orEmpty()) }
    var afterUtcSeconds by remember(currentFilter) { mutableStateOf(currentFilter.dateRange.afterUtcSeconds) }
    var beforeUtcSeconds by remember(currentFilter) { mutableStateOf(currentFilter.dateRange.beforeUtcSeconds) }
    var activeDatePicker by remember { mutableStateOf<ActiveDatePickerTarget?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Filter & Sort Activity",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(
                    onClick = {
                        onReset()
                        onDismiss()
                    },
                ) {
                    Text("Reset All")
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Sort Order",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SortOrder.entries.forEach { option ->
                        FilterChip(
                            selected = sortOrder == option,
                            onClick = { sortOrder = option },
                            label = { Text(ProfileUiFormatters.sortOrderLabel(option)) },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Activity Type",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ActivityTypeFilter.entries.forEach { option ->
                        FilterChip(
                            selected = typeFilter == option,
                            onClick = { typeFilter = option },
                            label = { Text(ProfileUiFormatters.typeFilterLabel(option)) },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exact Phrase Search",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Match the search box text verbatim instead of individual words.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = exactPhrase,
                    onCheckedChange = { exactPhrase = it },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Subreddit",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = subredditInput,
                    onValueChange = { subredditInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    prefix = { Text("r/") },
                    placeholder = { Text("e.g. androiddev") },
                    trailingIcon = {
                        if (subredditInput.isNotEmpty()) {
                            IconButton(onClick = { subredditInput = "" }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear subreddit",
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                )

                if (availableSubreddits.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        availableSubreddits.forEach { sub ->
                            val isSelected = subredditInput.trim().equals(sub, ignoreCase = true)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    subredditInput = if (isSelected) "" else sub
                                },
                                label = { Text("r/$sub") },
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Date Range (UTC)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DateSelectorButton(
                        label = "After",
                        selectedUtcSeconds = afterUtcSeconds,
                        onSelect = { activeDatePicker = ActiveDatePickerTarget.AFTER },
                        onClear = { afterUtcSeconds = null },
                        modifier = Modifier.weight(1f),
                    )
                    DateSelectorButton(
                        label = "Before",
                        selectedUtcSeconds = beforeUtcSeconds,
                        onSelect = { activeDatePicker = ActiveDatePickerTarget.BEFORE },
                        onClear = { beforeUtcSeconds = null },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val normalizedAfter = afterUtcSeconds
                        val normalizedBefore = beforeUtcSeconds
                        val finalRange = if (normalizedAfter != null &&
                            normalizedBefore != null &&
                            normalizedAfter > normalizedBefore
                        ) {
                            DateRange(
                                afterUtcSeconds = normalizedBefore - SECONDS_IN_DAY_END_OFFSET,
                                beforeUtcSeconds = normalizedAfter + SECONDS_IN_DAY_END_OFFSET,
                            )
                        } else {
                            DateRange(
                                afterUtcSeconds = normalizedAfter,
                                beforeUtcSeconds = normalizedBefore,
                            )
                        }
                        onApply(
                            currentFilter.copy(
                                sortOrder = sortOrder,
                                typeFilter = typeFilter,
                                exactPhrase = exactPhrase,
                                subreddit = subredditInput.trim().takeIf { it.isNotEmpty() },
                                dateRange = finalRange,
                            ),
                        )
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Apply Filters")
                }
            }
        }
    }

    activeDatePicker?.let { target ->
        val initialMillis = when (target) {
            ActiveDatePickerTarget.AFTER -> afterUtcSeconds?.times(1_000L)
            ActiveDatePickerTarget.BEFORE -> beforeUtcSeconds?.times(1_000L)
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { activeDatePicker = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedMillis = datePickerState.selectedDateMillis
                        if (pickedMillis != null) {
                            val epochSeconds = pickedMillis / 1_000L
                            when (target) {
                                ActiveDatePickerTarget.AFTER -> afterUtcSeconds = epochSeconds
                                ActiveDatePickerTarget.BEFORE -> {
                                    beforeUtcSeconds = epochSeconds + SECONDS_IN_DAY_END_OFFSET
                                }
                            }
                        }
                        activeDatePicker = null
                    },
                ) {
                    Text("Select")
                }
            },
            dismissButton = {
                TextButton(onClick = { activeDatePicker = null }) {
                    Text("Cancel")
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun DateSelectorButton(
    label: String,
    selectedUtcSeconds: Long?,
    onSelect: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        onClick = onSelect,
        modifier = modifier,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = selectedUtcSeconds?.let { ProfileUiFormatters.formatUtcDate(it) } ?: "Any date",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selectedUtcSeconds != null) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selectedUtcSeconds != null) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear $label date",
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Filled.CalendarToday,
                    contentDescription = "Choose $label date",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentContextBottomSheet(
    state: CommentContextSheetState,
    onOpenExternalUrl: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val comment = state.comment
    val fallbackCommentUrl = UriSecurityPolicy.buildSafePermalinkUrl(comment.permalink)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Comment Context",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            // Parent Post section
            when (state) {
                is CommentContextSheetState.Loading -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = "Reconstructing parent post from Arctic Shift & Reddit...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                is CommentContextSheetState.Loaded -> {
                    val parentPost = state.context.parentPost
                    if (parentPost != null) {
                        ParentPostSummaryCard(
                            parentPost = parentPost,
                            onOpenParentExternally = {
                                val parentUrl = UriSecurityPolicy.buildSafePermalinkUrl(parentPost.permalink)
                                    ?: parentPost.url
                                onOpenExternalUrl(parentUrl)
                            },
                        )
                    } else {
                        ContextWarningCard(
                            message = state.context.errorMessage
                                ?: "Parent post metadata was unavailable from public sources.",
                        )
                    }
                }

                is CommentContextSheetState.Error -> {
                    ContextWarningCard(message = state.message)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Selected comment details
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Comment by u/${comment.author} in r/${comment.subreddit}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Score ${comment.score}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VisibilityStatusChip(status = comment.visibilityStatus)
                    Text(
                        text = ProfileUiFormatters.formatFullDateTime(comment.createdUtcSeconds),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = comment.body.ifBlank { "(Empty comment body)" },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            val externalUrl = when (state) {
                is CommentContextSheetState.Loaded -> state.context.externalUrl ?: fallbackCommentUrl
                is CommentContextSheetState.Error -> state.externalUrl ?: fallbackCommentUrl
                is CommentContextSheetState.Loading -> fallbackCommentUrl
            }

            Button(
                onClick = { onOpenExternalUrl(externalUrl) },
                enabled = externalUrl != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(text = "Open Externally on Reddit")
            }
        }
    }
}

@Composable
private fun ParentPostSummaryCard(
    parentPost: RedditActivityItem,
    onOpenParentExternally: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Parent Post · r/${parentPost.subreddit}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = ProfileUiFormatters.formatRelativeOrDate(parentPost.createdUtcSeconds),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!parentPost.title.isNullOrBlank()) {
                Text(
                    text = parentPost.title.trim(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Text(
                text = buildString {
                    append("Posted by u/${parentPost.author}")
                    append(" · Score ${ProfileUiFormatters.formatCompactCount(parentPost.score)}")
                    parentPost.numComments?.let {
                        append(" · ${ProfileUiFormatters.formatCompactCount(it)} comments")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (parentPost.body.isNotBlank()) {
                Text(
                    text = parentPost.body.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onOpenParentExternally) {
                    Text("Open Parent Post")
                }
            }
        }
    }
}

@Composable
private fun ContextWarningCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
