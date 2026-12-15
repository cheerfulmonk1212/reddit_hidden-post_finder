package com.redtrace.app.feature.home

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.parser.UriSecurityPolicy
import com.redtrace.app.ui.navigation.PendingShareIntent
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    pendingShare: PendingShareIntent?,
    onPendingShareConsumed: (Long) -> Unit,
    onNavigateToProfile: (String) -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val pickMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.onImagePicked(uri.toString())
        } else {
            viewModel.onPhotoPickerDismissed()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val permissionState = evaluateMediaPermissionResult(grants)
        viewModel.onScreenshotPermissionResult(permissionState)
    }

    LaunchedEffect(pendingShare?.id) {
        if (pendingShare != null) {
            viewModel.onIncomingShareResult(pendingShare.result)
            onPendingShareConsumed(pendingShare.id)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is HomeEffect.NavigateToProfile -> onNavigateToProfile(effect.username)
                HomeEffect.LaunchPhotoPicker -> {
                    pickMediaLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                }
            }
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.onSnackbarDismissed()
    }

    val onScanScreenshotClick: () -> Unit = {
        if (hasFullMediaReadPermission(context)) {
            viewModel.onScreenshotPermissionResult(ScreenshotPermissionState.FULL_ACCESS)
        } else {
            permissionLauncher.launch(requiredMediaReadPermissions())
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "RedTrace",
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Public Reddit history & on-device screenshot OCR",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "lookup_card") {
                LookupHeroCard(
                    usernameInput = uiState.usernameInput,
                    inputError = uiState.inputError,
                    isScanningScreenshot = uiState.isScanningScreenshot,
                    onUsernameInputChanged = viewModel::onUsernameInputChanged,
                    onClearInput = viewModel::onClearInput,
                    onSubmitLookup = viewModel::onSubmitLookup,
                    onScanScreenshot = onScanScreenshotClick,
                    onPickImageManually = {
                        pickMediaLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                )
            }

            if (!uiState.permissionHint.isNullOrBlank()) {
                item(key = "permission_hint") {
                    PermissionHintCard(
                        hint = uiState.permissionHint.orEmpty(),
                        onDismiss = viewModel::onDismissPermissionHint,
                    )
                }
            }

            if (uiState.bookmarkedProfiles.isNotEmpty()) {
                item(key = "bookmarked_profiles_header") {
                    SectionHeader(
                        icon = Icons.Rounded.Bookmark,
                        title = "Bookmarked Profiles",
                        count = uiState.bookmarkedProfiles.size,
                    )
                }
                items(
                    items = uiState.bookmarkedProfiles,
                    key = { "bookmark_profile_${it.username.lowercase()}" },
                ) { profile ->
                    BookmarkedProfileRow(
                        profile = profile,
                        onOpen = { viewModel.onOpenProfile(profile.username) },
                        onRemove = { viewModel.onRemoveBookmarkedProfile(profile) },
                    )
                }
            }

            if (uiState.recentSearches.isNotEmpty()) {
                item(key = "recent_searches_header") {
                    SectionHeader(
                        icon = Icons.Rounded.History,
                        title = "Recent Searches",
                        count = uiState.recentSearches.size,
                    )
                }
                items(
                    items = uiState.recentSearches,
                    key = { "recent_${it.username.lowercase()}" },
                ) { search ->
                    RecentSearchRow(
                        search = search,
                        onOpen = { viewModel.onOpenProfile(search.username) },
                    )
                }
            }

            if (uiState.bookmarkedItems.isNotEmpty()) {
                item(key = "bookmarked_items_header") {
                    SectionHeader(
                        icon = Icons.Rounded.Bookmark,
                        title = "Saved Posts & Comments",
                        count = uiState.bookmarkedItems.size,
                    )
                }
                items(
                    items = uiState.bookmarkedItems,
                    key = { "saved_item_${it.fullname}" },
                ) { item ->
                    SavedActivityItemCard(
                        item = item,
                        onOpenAuthor = { viewModel.onOpenProfile(item.author) },
                        onOpenExternally = {
                            openSafeRedditPermalink(context, item.permalink)
                        },
                        onRemove = { viewModel.onRemoveBookmarkedItem(item) },
                    )
                }
            }

            if (uiState.recentSearches.isEmpty() &&
                uiState.bookmarkedProfiles.isEmpty() &&
                uiState.bookmarkedItems.isEmpty()
            ) {
                item(key = "empty_vault_card") {
                    EmptyVaultOverviewCard()
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    val confirmation = uiState.screenshotConfirmation
    if (confirmation != null) {
        ScreenshotConfirmationSheet(
            state = confirmation,
            onSelectCandidate = viewModel::onSelectOcrCandidate,
            onEditableUsernameChanged = viewModel::onEditableOcrUsernameChanged,
            onConfirmLookup = viewModel::onConfirmScreenshotLookup,
            onChooseAnotherImage = viewModel::onChooseAnotherImage,
            onDismiss = viewModel::onDismissScreenshotConfirmation,
        )
    }
}

@Composable
private fun LookupHeroCard(
    usernameInput: String,
    inputError: String?,
    isScanningScreenshot: Boolean,
    onUsernameInputChanged: (String) -> Unit,
    onClearInput: () -> Unit,
    onSubmitLookup: () -> Unit,
    onScanScreenshot: () -> Unit,
    onPickImageManually: () -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Inspect Public History",
                style = MaterialTheme.typography.titleMedium,
            )

            OutlinedTextField(
                value = usernameInput,
                onValueChange = onUsernameInputChanged,
                label = { Text("Reddit username or profile URL") },
                placeholder = { Text("u/username or reddit.com/user/...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.PersonSearch,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    if (usernameInput.isNotEmpty()) {
                        IconButton(onClick = onClearInput) {
                            Icon(
                                imageVector = Icons.Rounded.Clear,
                                contentDescription = "Clear input",
                            )
                        }
                    }
                },
                singleLine = true,
                isError = inputError != null,
                supportingText = {
                    val helper = inputError
                        ?: "Accepts username, u/name, or reddit.com/user/name links."
                    Text(helper)
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmitLookup() }),
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = onSubmitLookup,
                enabled = usernameInput.isNotBlank() && !isScanningScreenshot,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Lookup History")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onScanScreenshot,
                    enabled = !isScanningScreenshot,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isScanningScreenshot) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scanning…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.DocumentScanner,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan Screenshot")
                    }
                }

                OutlinedButton(
                    onClick = onPickImageManually,
                    enabled = !isScanningScreenshot,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = "Choose image from photo picker",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionHintCard(
    hint: String,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss hint",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    count: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun BookmarkedProfileRow(
    profile: BookmarkedProfile,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "u/${profile.username}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ProfileStatusBadge(status = profile.status)
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.BookmarkRemove,
                    contentDescription = "Remove bookmarked profile",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RecentSearchRow(
    search: RecentSearch,
    onOpen: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "u/${search.username}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ProfileStatusBadge(status = search.status)
            }
            Text(
                text = formatRelativeTime(search.searchedAtEpochMillis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SavedActivityItemCard(
    item: RedditActivityItem,
    onOpenAuthor: () -> Unit,
    onOpenExternally: () -> Unit,
    onRemove: () -> Unit,
) {
    val previewTitle = item.title?.takeIf { it.isNotBlank() }
        ?: item.body.takeIf { it.isNotBlank() }
        ?: "(No text preview)"
    val kindLabel = if (item.kind == ActivityKind.POST) "Post" else "Comment"

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenAuthor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "r/${item.subreddit} · u/${item.author} · $kindLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row {
                    IconButton(
                        onClick = onOpenExternally,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Open on Reddit",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkRemove,
                            contentDescription = "Remove saved item",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Text(
                text = previewTitle,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyVaultOverviewCard() {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Privacy-First Public Explorer",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                text = "Tap Scan Screenshot to auto-detect your most recent Reddit screenshot using 100% on-device OCR, or enter any username/URL above. You can also share Reddit profiles or screenshots directly into RedTrace from the Android Share sheet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProfileStatusBadge(status: ProfileStatus) {
    val (label, containerColor, contentColor) = when (status) {
        ProfileStatus.ACTIVE_PUBLIC -> Triple(
            "Active (Public)",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        ProfileStatus.CURATED_HIDDEN -> Triple(
            "Curated / Hidden Profile",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        ProfileStatus.SUSPENDED -> Triple(
            "Suspended",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        ProfileStatus.DELETED_OR_SHADOWBANNED -> Triple(
            "Deleted / Shadowbanned",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED -> Triple(
            "Live Unverified (Rate-Limited)",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProfileStatus.UNKNOWN -> Triple(
            "Public Archive Lookup",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Box {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = containerColor,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

private fun hasFullMediaReadPermission(context: Context): Boolean = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES,
        ) == PackageManager.PERMISSION_GRANTED
    }

    else -> {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }
}

private fun requiredMediaReadPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )

    Build.VERSION.SDK_INT == Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
    )

    else -> arrayOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
    )
}

private fun evaluateMediaPermissionResult(
    grants: Map<String, Boolean>,
): ScreenshotPermissionState = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
        when {
            grants[Manifest.permission.READ_MEDIA_IMAGES] == true ->
                ScreenshotPermissionState.FULL_ACCESS
            grants[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true ->
                ScreenshotPermissionState.PARTIAL_ACCESS
            else -> ScreenshotPermissionState.DENIED
        }
    }

    Build.VERSION.SDK_INT == Build.VERSION_CODES.TIRAMISU -> {
        if (grants[Manifest.permission.READ_MEDIA_IMAGES] == true) {
            ScreenshotPermissionState.FULL_ACCESS
        } else {
            ScreenshotPermissionState.DENIED
        }
    }

    else -> {
        if (grants[Manifest.permission.READ_EXTERNAL_STORAGE] == true) {
            ScreenshotPermissionState.FULL_ACCESS
        } else {
            ScreenshotPermissionState.DENIED
        }
    }
}

private fun openSafeRedditPermalink(
    context: Context,
    permalink: String,
) {
    val safeUrl = UriSecurityPolicy.buildSafePermalinkUrl(permalink) ?: return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }
    runCatching { context.startActivity(intent) }
}

private fun formatRelativeTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    val diffMillis = (System.currentTimeMillis() - epochMillis).coerceAtLeast(0L)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(diffMillis)
    val hours = TimeUnit.MILLISECONDS.toHours(diffMillis)
    val days = TimeUnit.MILLISECONDS.toDays(diffMillis)
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        days < 30 -> "${days}d ago"
        else -> "${days / 30}mo ago"
    }
}
