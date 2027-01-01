package com.nuvio.app.features.omni

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.ArtworkBackdrop
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.NuvioPosterShape
import com.nuvio.app.core.ui.backdropControlColor
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeCatalogRowSection
import com.nuvio.app.features.home.components.HomeHeroSection
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.LanguageFilterRow
import com.nuvio.app.features.streams.StreamBadgeSettingsRepository
import com.nuvio.app.features.streams.StreamCard
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamLanguageOption
import com.nuvio.app.features.streams.DEFAULT_MAX_TOTAL_CURATED_LINKS
import com.nuvio.app.features.streams.FOUR_K_DISCLAIMER_MESSAGE
import com.nuvio.app.features.streams.ONLY_FOUR_K_MOBILE_MESSAGE
import com.nuvio.app.features.streams.applyLanguageSortAndFilter
import com.nuvio.app.features.streams.curateStreamGroups
import com.nuvio.app.features.streams.collectAvailableLanguageCounts
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmniScreen(
    onPlayLink: (title: String, link: OmniStreamLink, posterUrl: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val streamBadgeSettings by remember {
        StreamBadgeSettingsRepository.ensureLoaded()
        StreamBadgeSettingsRepository.uiState
    }.collectAsStateWithLifecycle()

    var providers by remember { mutableStateOf<List<OmniProviderInfo>>(emptyList()) }
    var selectedProvider by remember { mutableStateOf<OmniProviderInfo?>(null) }
    var homeRows by remember { mutableStateOf<List<OmniCatalogRow>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<OmniMediaItem>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var activeQuery by remember { mutableStateOf("") }
    var isSearchOpen by remember { mutableStateOf(false) }
    var showServerSheet by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val searchFocusRequester = remember { FocusRequester() }

    val overrides by OmniSourceOverridesRepository.overrides.collectAsStateWithLifecycle()
    val isIconGridMode = remember(overrides) { OmniSourceOverridesRepository.isIconGridMode(overrides) }

    val selectedIndex = remember(providers, selectedProvider) {
        val idx = providers.indexOfFirst { it.scraperId == selectedProvider?.scraperId }
        if (idx >= 0) idx else 0
    }
    val selectedServerLabel = remember(providers, selectedIndex, overrides) {
        val current = providers.getOrNull(selectedIndex)
        if (current == null) {
            "Server 1"
        } else {
            OmniSourceOverridesRepository.findOverride(current.scraperId, current.name, overrides)
                ?.displayAlias
                ?.takeIf { it.isNotBlank() }
                ?: "Server ${selectedIndex + 1}"
        }
    }

    var activeItem by remember { mutableStateOf<OmniMediaItem?>(null) }
    var activeDetail by remember { mutableStateOf<OmniMediaDetail?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var streamLinks by remember { mutableStateOf<List<OmniStreamLink>>(emptyList()) }
    var loadingLinks by remember { mutableStateOf(false) }
    var linksAttempted by remember { mutableStateOf(false) }
    var lastDataUrl by remember { mutableStateOf<String?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }

    fun loadProviderHome(provider: OmniProviderInfo?) {
        if (provider == null) return
        scope.launch {
            isLoading = true
            errorMessage = null
            OmniBridge.loadHome(provider.scraperId)
                .onSuccess { rows -> homeRows = rows }
                .onFailure { err ->
                    homeRows = emptyList()
                    errorMessage = err.message ?: "Unable to load content"
                }
            isLoading = false
        }
    }

    fun runSearch(provider: OmniProviderInfo?, query: String) {
        val clean = query.trim()
        activeQuery = clean
        if (provider == null || clean.isBlank()) {
            searchResults = emptyList()
            return
        }
        scope.launch {
            isLoading = true
            errorMessage = null
            OmniBridge.search(provider.scraperId, clean)
                .onSuccess { items -> searchResults = items }
                .onFailure { err ->
                    searchResults = emptyList()
                    errorMessage = err.message ?: "Search failed"
                }
            isLoading = false
        }
    }

    fun openItem(item: OmniMediaItem) {
        activeItem = item
        activeDetail = null
        streamLinks = emptyList()
        linksAttempted = false
        lastDataUrl = null
        detailError = null
        loadingDetail = true
        scope.launch {
            OmniBridge.loadDetail(item.scraperId, item.url)
                .onSuccess { detail ->
                    activeDetail = detail
                    val direct = detail.directDataUrl
                    if (detail.episodes.isEmpty() && !direct.isNullOrBlank()) {
                        lastDataUrl = direct
                        loadingLinks = true
                        OmniBridge.loadLinks(item.scraperId, direct)
                            .onSuccess { links -> streamLinks = links }
                            .onFailure { detailError = it.message ?: "Failed to load sources" }
                        loadingLinks = false
                        linksAttempted = true
                    }
                }
                .onFailure { detailError = it.message ?: "Failed to load details" }
            loadingDetail = false
        }
    }

    LaunchedEffect(Unit) {
        if (OmniBridge.isSupported) {
            OmniSourceOverridesRepository.refresh()
            val loaded = OmniSourceOverridesRepository.filterProviders(OmniBridge.listProviders())
            providers = loaded
            if (loaded.isNotEmpty() && selectedProvider == null) {
                selectedProvider = loaded.first()
            }
        }
    }

    LaunchedEffect(selectedProvider?.scraperId) {
        val provider = selectedProvider ?: return@LaunchedEffect
        if (activeQuery.isNotBlank()) {
            runSearch(provider, activeQuery)
        } else {
            loadProviderHome(provider)
        }
    }

    LaunchedEffect(isSearchOpen) {
        if (isSearchOpen) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    val pullThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    var pullAccumulator by remember { mutableFloatStateOf(0f) }
    val listState = rememberLazyListState()
    val pullToSearchConnection = remember(listState, pullThresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f &&
                    source == NestedScrollSource.UserInput &&
                    listState.firstVisibleItemIndex == 0 &&
                    listState.firstVisibleItemScrollOffset == 0
                ) {
                    pullAccumulator = (pullAccumulator + available.y).coerceAtMost(pullThresholdPx * 1.5f)
                    if (pullAccumulator >= pullThresholdPx && !isSearchOpen) {
                        isSearchOpen = true
                        pullAccumulator = 0f
                    }
                } else if (available.y < 0f) {
                    pullAccumulator = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                pullAccumulator = 0f
                return Velocity.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Main Content (Full-bleed Home style)
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                !OmniBridge.isSupported -> {
                    OmniEmptyState(
                        title = "Omni requires Full Android Build",
                        subtitle = "Extensions run on Android Full builds.",
                    )
                }
                providers.isEmpty() -> {
                    OmniEmptyState(
                        title = "No Servers Active",
                        subtitle = "Contact your service provider to add sync profiles.",
                    )
                }
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorMessage != null -> {
                    OmniEmptyState(
                        title = "Unable to load $selectedServerLabel",
                        subtitle = "Source temporarily unavailable. Try switching servers.",
                    )
                }
                activeQuery.isNotBlank() -> {
                    val topGridPadding = if (isSearchOpen) 88.dp else 64.dp
                    if (searchResults.isEmpty()) {
                        OmniEmptyState(
                            title = "No results for \"$activeQuery\"",
                            subtitle = "Try another server or a different search query.",
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 112.dp),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = topGridPadding,
                                bottom = nuvioSafeBottomPadding(88.dp),
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
                        ) {
                            items(searchResults, key = { it.url }) { item ->
                                OmniNuvioPoster(item = item, onClick = { openItem(item) })
                            }
                        }
                    }
                }
                homeRows.isEmpty() -> {
                    OmniEmptyState(
                        title = "No catalog rows available",
                        subtitle = "Pull down to search or switch servers.",
                    )
                }
                else -> {
                    val itemsByUrl = remember(homeRows) {
                        homeRows.flatMap { it.items }.associateBy { it.url }
                    }
                    val providerName = selectedProvider?.name.orEmpty()
                    val homeSections = remember(homeRows, selectedProvider, selectedServerLabel) {
                        homeRows.mapIndexed { idx, row ->
                            val cleanTitle = sanitizeOmniTitle(row.title, providerName)
                            HomeCatalogSection(
                                key = "omni_${selectedProvider?.scraperId}_${cleanTitle}_$idx",
                                title = cleanTitle,
                                subtitle = "",
                                addonName = selectedServerLabel,
                                target = CatalogTarget.Addon(
                                    manifestUrl = selectedProvider?.scraperId ?: "omni",
                                    contentType = "movie",
                                    catalogId = cleanTitle,
                                ),
                                items = row.items.map { it.toMetaPreview() },
                            )
                        }
                    }
                    val heroPreviews = remember(homeSections) {
                        homeSections.firstOrNull()?.items?.take(6).orEmpty()
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(pullToSearchConnection),
                        contentPadding = PaddingValues(
                            top = 0.dp,
                            bottom = nuvioSafeBottomPadding(88.dp),
                        ),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        if (heroPreviews.isNotEmpty()) {
                            item(key = "omni_hero") {
                                HomeHeroSection(
                                    items = heroPreviews,
                                    listState = listState,
                                    showImdbRating = false,
                                    onItemClick = { meta ->
                                        itemsByUrl[meta.id]?.let(::openItem)
                                    },
                                )
                            }
                        }

                        items(homeSections, key = { it.key }) { section ->
                            HomeCatalogRowSection(
                                section = section,
                                onPosterClick = { meta ->
                                    itemsByUrl[meta.id]?.let(::openItem)
                                },
                            )
                        }
                    }
                }
            }
        }

        // Top-right Floating Controls (Search icon + Server Switcher Pill) or Expanded Pull-to-Search Bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            AnimatedVisibility(
                visible = isSearchOpen || activeQuery.isNotBlank(),
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.72f),
                        shadowElevation = 4.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.75f),
                                modifier = Modifier.size(18.dp),
                            )
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { runSearch(selectedProvider, searchQuery) }),
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(searchFocusRequester),
                                decorationBox = { inner ->
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Search $selectedServerLabel...",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White.copy(alpha = 0.6f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    inner()
                                },
                            )
                            IconButton(
                                onClick = {
                                    searchQuery = ""
                                    activeQuery = ""
                                    searchResults = emptyList()
                                    isSearchOpen = false
                                    loadProviderHome(selectedProvider)
                                },
                                modifier = Modifier.size(20.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close Search",
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    if (providers.isNotEmpty()) {
                        OmniServerPill(
                            label = selectedServerLabel,
                            onClick = { showServerSheet = true },
                        )
                    }
                }
            }

            if (!isSearchOpen && activeQuery.isBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = { isSearchOpen = true },
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.48f),
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (providers.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        OmniServerPill(
                            label = selectedServerLabel,
                            onClick = { showServerSheet = true },
                        )
                    }
                }
            }
        }
    }

    // Server Switcher Bottom Sheet (Neutral aliases, no provider branding)
    if (showServerSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        NuvioModalBottomSheet(
            onDismissRequest = { showServerSheet = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Select Server",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    IconButton(
                        onClick = {
                            scope.launch {
                                OmniSourceOverridesRepository.refresh(force = true)
                                val reloaded = OmniSourceOverridesRepository.filterProviders(OmniBridge.listProviders())
                                providers = reloaded
                                val current = selectedProvider?.let { sel ->
                                    reloaded.firstOrNull { it.scraperId == sel.scraperId }
                                } ?: reloaded.firstOrNull()
                                selectedProvider = current
                                showServerSheet = false
                                if (activeQuery.isNotBlank()) runSearch(current, activeQuery)
                                else loadProviderHome(current)
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Servers",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                if (isIconGridMode) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 84.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        gridItemsIndexed(providers, key = { _, p -> p.scraperId }) { idx, provider ->
                            val isSelected = provider.scraperId == selectedProvider?.scraperId
                            val override = OmniSourceOverridesRepository.findOverride(provider.scraperId, provider.name, overrides)
                            val resolvedIcon = override?.iconUrl?.takeIf { it.isNotBlank() } ?: provider.iconUrl
                            val fallbackLabel = override?.displayAlias?.takeIf { it.isNotBlank() } ?: "S${idx + 1}"
                            Surface(
                                onClick = {
                                    selectedProvider = provider
                                    showServerSheet = false
                                },
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                ),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .padding(14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!resolvedIcon.isNullOrBlank()) {
                                        AsyncImage(
                                            model = resolvedIcon,
                                            contentDescription = fallbackLabel,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(10.dp)),
                                        )
                                    } else {
                                        Text(
                                            text = fallbackLabel.take(3).uppercase(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(providers, key = { _, p -> p.scraperId }) { idx, provider ->
                            val isSelected = provider.scraperId == selectedProvider?.scraperId
                            val override = OmniSourceOverridesRepository.findOverride(provider.scraperId, provider.name, overrides)
                            val label = override?.displayAlias?.takeIf { it.isNotBlank() } ?: "Server ${idx + 1}"
                            val tags = override?.tags?.takeIf { it.isNotBlank() }
                            Surface(
                                onClick = {
                                    selectedProvider = provider
                                    showServerSheet = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        if (tags != null) {
                                            Text(
                                                text = tags,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // Full-screen Sources & Episodes View (matching Home's StreamsScreen)
    val currentItem = activeItem
    if (currentItem != null) {
        val playerSettings by remember {
            PlayerSettingsRepository.ensureLoaded()
            PlayerSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val backdropUrl = activeDetail?.posterUrl ?: currentItem.posterUrl
        val backdropState = rememberArtworkBackdrop(backdropUrl)
        var selectedLanguageFilter by remember(currentItem.url, streamLinks.size) {
            mutableStateOf<StreamLanguageOption?>(null)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            ArtworkBackdrop(
                image = backdropState,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.58f)),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NuvioBackButton(onClick = { activeItem = null })
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeDetail?.title ?: currentItem.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        (activeDetail?.year ?: currentItem.year)?.let { yr ->
                            Text(
                                text = yr.toString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                            )
                        }
                    }
                    if ((activeDetail?.episodes?.isNotEmpty() == true) && streamLinks.isNotEmpty() && !loadingLinks) {
                        Surface(
                            onClick = { streamLinks = emptyList() },
                            shape = CircleShape,
                            color = backdropControlColor(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)),
                        ) {
                            Text(
                                text = "Episodes",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                activeDetail?.plot?.takeIf { it.isNotBlank() }?.let { plot ->
                    Text(
                        text = plot,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when {
                    loadingDetail -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    detailError != null -> {
                        Column(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = detailError.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                androidx.compose.material3.Button(
                                    onClick = {
                                        val retryUrl = lastDataUrl
                                        if (!retryUrl.isNullOrBlank()) {
                                            loadingLinks = true
                                            detailError = null
                                            linksAttempted = false
                                            scope.launch {
                                                OmniBridge.loadLinks(currentItem.scraperId, retryUrl)
                                                    .onSuccess { links -> streamLinks = links }
                                                    .onFailure { detailError = it.message ?: "Failed to load sources" }
                                                loadingLinks = false
                                                linksAttempted = true
                                            }
                                        } else {
                                            openItem(currentItem)
                                        }
                                    },
                                ) {
                                    Text("Retry")
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        activeItem = null
                                        showServerSheet = true
                                    },
                                ) {
                                    Text("Switch Server", color = Color.White)
                                }
                            }
                        }
                    }
                    loadingLinks -> {
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Finding sources...", color = Color.White)
                        }
                    }
                    streamLinks.isNotEmpty() -> {
                        val streamPairs = remember(streamLinks, selectedServerLabel, currentItem.scraperId) {
                            streamLinks.map { link ->
                                val item = StreamItem(
                                    name = link.quality.ifBlank { selectedServerLabel },
                                    title = link.name,
                                    description = "",
                                    url = link.url,
                                    addonName = selectedServerLabel,
                                    addonId = currentItem.scraperId,
                                )
                                item to link
                            }
                        }
                        val linkByUrl = remember(streamPairs) {
                            streamPairs.associate { (item, link) -> (item.url ?: item.title.orEmpty()) to link }
                        }
                        val rawGroups = remember(streamPairs, selectedServerLabel, currentItem.scraperId) {
                            listOf(
                                AddonStreamGroup(
                                    addonId = currentItem.scraperId,
                                    addonName = selectedServerLabel,
                                    streams = streamPairs.map { it.first },
                                    isLoading = false,
                                )
                            )
                        }
                        var showAllOmniLinks by remember(streamLinks, selectedLanguageFilter) { mutableStateOf(false) }
                        val languageCounts = remember(rawGroups) {
                            collectAvailableLanguageCounts(rawGroups)
                        }

                        androidx.compose.foundation.layout.BoxWithConstraints(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) {
                            val allowFourK = maxWidth >= 768.dp
                            val curation = remember(
                                rawGroups,
                                selectedLanguageFilter,
                                playerSettings.preferredAudioLanguage,
                                playerSettings.secondaryPreferredAudioLanguage,
                                allowFourK,
                                showAllOmniLinks,
                            ) {
                                curateStreamGroups(
                                    groups = rawGroups,
                                    selectedLanguage = selectedLanguageFilter,
                                    preferredAudioCode = playerSettings.preferredAudioLanguage,
                                    secondaryAudioCode = playerSettings.secondaryPreferredAudioLanguage,
                                    allowFourK = allowFourK,
                                    expanded = showAllOmniLinks,
                                )
                            }
                            val visibleStreams = remember(curation) {
                                curation.groups.flatMap { it.streams }
                            }

                            Column(modifier = Modifier.fillMaxSize()) {
                                LanguageFilterRow(
                                    languageCounts = languageCounts,
                                    selectedLanguage = selectedLanguageFilter,
                                    onLanguageSelected = { selectedLanguageFilter = it },
                                    contentPadding = PaddingValues(vertical = 2.dp),
                                )
                                if (curation.onlyFourKFallback) {
                                    Text(
                                        text = ONLY_FOUR_K_MOBILE_MESSAGE,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.padding(vertical = 4.dp),
                                    )
                                } else if (allowFourK && curation.hasFourKVisible) {
                                    Text(
                                        text = FOUR_K_DISCLAIMER_MESSAGE,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.padding(vertical = 4.dp),
                                    )
                                }

                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(88.dp)),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(visibleStreams, key = { "${it.url}_${it.title}" }) { streamItem ->
                                        val link = linkByUrl[streamItem.url ?: streamItem.title.orEmpty()] ?: return@items
                                        StreamCard(
                                            stream = streamItem,
                                            enabled = true,
                                            appendInstantServiceToDefaultName = false,
                                            showFileSizeBadges = streamBadgeSettings.showFileSizeBadges,
                                            showAddonLogo = streamBadgeSettings.showAddonLogo,
                                            badgePlacement = streamBadgeSettings.badgePlacement,
                                            onClick = {
                                                val playTitle = activeDetail?.title ?: currentItem.title
                                                val playPoster = activeDetail?.posterUrl ?: currentItem.posterUrl
                                                val enrichedLink = link.copy(
                                                    scraperId = currentItem.scraperId,
                                                    itemUrl = currentItem.url,
                                                )
                                                activeItem = null
                                                onPlayLink(playTitle, enrichedLink, playPoster)
                                            },
                                        )
                                    }
                                    if (curation.hiddenCount > 0 || (showAllOmniLinks && curation.totalAvailableCount > DEFAULT_MAX_TOTAL_CURATED_LINKS)) {
                                        item(key = "omni_toggle_all_links") {
                                            androidx.compose.material3.TextButton(
                                                onClick = { showAllOmniLinks = !showAllOmniLinks },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text(
                                                    text = if (showAllOmniLinks) {
                                                        "Show fewer links"
                                                    } else {
                                                        "Show all links (${curation.totalAvailableCount})"
                                                    },
                                                    color = Color.White,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    activeDetail?.episodes?.isNotEmpty() == true -> {
                        val episodes = activeDetail?.episodes.orEmpty()
                        if (linksAttempted && streamLinks.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "No playable sources found from $selectedServerLabel.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.88f),
                                        modifier = Modifier.weight(1f),
                                    )
                                    androidx.compose.material3.TextButton(
                                        onClick = {
                                            activeItem = null
                                            showServerSheet = true
                                        },
                                    ) {
                                        Text("Switch", color = Color.White)
                                    }
                                }
                            }
                        }
                        Text(
                            text = "Episodes (${episodes.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(88.dp)),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(episodes, key = { it.dataUrl }) { ep ->
                                Surface(
                                    onClick = {
                                        lastDataUrl = ep.dataUrl
                                        loadingLinks = true
                                        linksAttempted = false
                                        detailError = null
                                        scope.launch {
                                            OmniBridge.loadLinks(currentItem.scraperId, ep.dataUrl)
                                                .onSuccess { links -> streamLinks = links }
                                                .onFailure { detailError = it.message ?: "Failed to load sources" }
                                            loadingLinks = false
                                            linksAttempted = true
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = backdropControlColor(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = ep.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "Load Links",
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    linksAttempted -> {
                        Column(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "No playable sources found from $selectedServerLabel",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "This source may be blocked, offline, or missing an extractor. Try retrying or switching servers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                androidx.compose.material3.Button(
                                    onClick = {
                                        val retryUrl = lastDataUrl
                                        if (!retryUrl.isNullOrBlank()) {
                                            loadingLinks = true
                                            detailError = null
                                            linksAttempted = false
                                            scope.launch {
                                                OmniBridge.loadLinks(currentItem.scraperId, retryUrl)
                                                    .onSuccess { links -> streamLinks = links }
                                                    .onFailure { detailError = it.message ?: "Failed to load sources" }
                                                loadingLinks = false
                                                linksAttempted = true
                                            }
                                        } else {
                                            openItem(currentItem)
                                        }
                                    },
                                ) {
                                    Text("Retry")
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        activeItem = null
                                        showServerSheet = true
                                    },
                                ) {
                                    Text("Switch Server", color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OmniServerPill(
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.48f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Switch Server",
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun sanitizeOmniTitle(rawTitle: String, providerName: String): String {
    if (providerName.isBlank()) return rawTitle
    val prefixes = listOf(
        "$providerName - ",
        "$providerName — ",
        "$providerName: ",
        "$providerName | ",
    )
    for (p in prefixes) {
        if (rawTitle.startsWith(p, ignoreCase = true)) {
            return rawTitle.drop(p.length).trim().ifBlank { rawTitle }
        }
    }
    return rawTitle
}

private fun OmniMediaItem.toMetaPreview(): MetaPreview =
    MetaPreview(
        id = url,
        type = type,
        name = title,
        poster = posterUrl,
        banner = posterUrl,
        releaseInfo = year?.toString(),
    )

@Composable
private fun OmniNuvioPoster(
    item: OmniMediaItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    NuvioPosterCard(
        title = item.title,
        imageUrl = item.posterUrl,
        modifier = modifier,
        shape = NuvioPosterShape.Poster,
        detailLine = item.year?.toString(),
        onClick = onClick,
    )
}

@Composable
private fun OmniEmptyState(
    title: String,
    subtitle: String,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Explore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(44.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
