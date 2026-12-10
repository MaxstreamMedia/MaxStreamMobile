package com.nuvio.app.features.omni

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.NuvioPosterShape
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.streams.FilterChip
import com.nuvio.app.features.streams.StreamBadgeSettingsRepository
import com.nuvio.app.features.streams.StreamCard
import com.nuvio.app.features.streams.StreamItem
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
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var activeItem by remember { mutableStateOf<OmniMediaItem?>(null) }
    var activeDetail by remember { mutableStateOf<OmniMediaDetail?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var streamLinks by remember { mutableStateOf<List<OmniStreamLink>>(emptyList()) }
    var loadingLinks by remember { mutableStateOf(false) }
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
                    errorMessage = err.message ?: "Failed to load ${provider.name}"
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
        detailError = null
        loadingDetail = true
        scope.launch {
            OmniBridge.loadDetail(item.scraperId, item.url)
                .onSuccess { detail ->
                    activeDetail = detail
                    val direct = detail.directDataUrl
                    if (detail.episodes.isEmpty() && !direct.isNullOrBlank()) {
                        loadingLinks = true
                        OmniBridge.loadLinks(item.scraperId, direct)
                            .onSuccess { links -> streamLinks = links }
                            .onFailure { detailError = it.message }
                        loadingLinks = false
                    }
                }
                .onFailure { detailError = it.message ?: "Failed to load details" }
            loadingDetail = false
        }
    }

    LaunchedEffect(Unit) {
        if (OmniBridge.isSupported) {
            val loaded = OmniBridge.listProviders()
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
    ) {
        // Top Header + Pill Search Bar (matching Nuvio Home/Search style)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Omni",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )

            Surface(
                modifier = Modifier.weight(1f),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch(selectedProvider, searchQuery) }),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = selectedProvider?.let { "Search ${it.name}..." } ?: "Search Cloudstream...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        },
                    )
                    if (searchQuery.isNotEmpty() || activeQuery.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                searchQuery = ""
                                activeQuery = ""
                                searchResults = emptyList()
                                loadProviderHome(selectedProvider)
                            },
                            modifier = Modifier.size(20.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = {
                    scope.launch {
                        val reloaded = OmniBridge.listProviders()
                        providers = reloaded
                        val current = selectedProvider?.let { sel ->
                            reloaded.firstOrNull { it.scraperId == sel.scraperId }
                        } ?: reloaded.firstOrNull()
                        selectedProvider = current
                        if (activeQuery.isNotBlank()) runSearch(current, activeQuery)
                        else loadProviderHome(current)
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh Omni",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        // Source Provider Filter Chips (matching ProviderFilterRow)
        if (providers.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                providers.forEach { provider ->
                    FilterChip(
                        label = provider.name,
                        isSelected = provider.scraperId == selectedProvider?.scraperId,
                        onClick = { selectedProvider = provider },
                    )
                }
            }
        }

        // Body
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                !OmniBridge.isSupported -> {
                    OmniEmptyState(
                        title = "Omni requires Full Android Build",
                        subtitle = "Cloudstream .cs3 extensions run on Android Full builds.",
                    )
                }
                providers.isEmpty() -> {
                    OmniEmptyState(
                        title = "No Cloudstream Extensions Active",
                        subtitle = "Push a Cloudstream repo from MaxStreamDashboard or enable plugins in Settings.",
                    )
                }
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorMessage != null -> {
                    OmniEmptyState(
                        title = "Unable to load ${selectedProvider?.name ?: "provider"}",
                        subtitle = errorMessage.orEmpty(),
                    )
                }
                activeQuery.isNotBlank() -> {
                    if (searchResults.isEmpty()) {
                        OmniEmptyState(
                            title = "No results for \"$activeQuery\"",
                            subtitle = "Try another Cloudstream source chip above or a different query.",
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 112.dp),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = nuvioSafeBottomPadding(88.dp),
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(searchResults, key = { it.url }) { item ->
                                OmniNuvioPoster(item = item, onClick = { openItem(item) })
                            }
                        }
                    }
                }
                homeRows.isEmpty() -> {
                    OmniEmptyState(
                        title = "No home catalog rows",
                        subtitle = "Try searching above or selecting another Cloudstream extension.",
                    )
                }
                else -> {
                    val heroItem = homeRows.firstOrNull()?.items?.firstOrNull()
                    LazyColumn(
                        contentPadding = PaddingValues(
                            top = 6.dp,
                            bottom = nuvioSafeBottomPadding(88.dp),
                        ),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        if (heroItem != null) {
                            item(key = "omni_hero") {
                                OmniHeroBanner(
                                    item = heroItem,
                                    providerName = selectedProvider?.name.orEmpty(),
                                    onClick = { openItem(heroItem) },
                                )
                            }
                        }

                        items(homeRows, key = { it.title }) { row ->
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = row.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${row.items.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(row.items, key = { it.url }) { item ->
                                        OmniNuvioPoster(
                                            item = item,
                                            modifier = Modifier.width(118.dp),
                                            onClick = { openItem(item) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Sources & Episodes Bottom Sheet (reusing Nuvio's StreamCard style)
    val currentItem = activeItem
    if (currentItem != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        NuvioModalBottomSheet(
            onDismissRequest = { activeItem = null },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AsyncImage(
                        model = activeDetail?.posterUrl ?: currentItem.posterUrl,
                        contentDescription = currentItem.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(84.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = activeDetail?.title ?: currentItem.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        (activeDetail?.year ?: currentItem.year)?.let { yr ->
                            Text(
                                text = yr.toString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        activeDetail?.plot?.takeIf { it.isNotBlank() }?.let { plot ->
                            Text(
                                text = plot,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                when {
                    loadingDetail -> {
                        Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    detailError != null -> {
                        Text(
                            text = detailError.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    else -> {
                        val detail = activeDetail
                        if (detail != null && detail.episodes.isNotEmpty() && streamLinks.isEmpty() && !loadingLinks) {
                            Text(
                                text = "Episodes (${detail.episodes.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            LazyColumn(
                                modifier = Modifier.height(260.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(detail.episodes, key = { it.dataUrl }) { ep ->
                                    Surface(
                                        onClick = {
                                            loadingLinks = true
                                            detailError = null
                                            scope.launch {
                                                OmniBridge.loadLinks(currentItem.scraperId, ep.dataUrl)
                                                    .onSuccess { links -> streamLinks = links }
                                                    .onFailure { detailError = it.message }
                                                loadingLinks = false
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = ep.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Load Links")
                                        }
                                    }
                                }
                            }
                        }

                        if (loadingLinks) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Finding sources...")
                            }
                        } else if (streamLinks.isNotEmpty()) {
                            Text(
                                text = "Sources (${streamLinks.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            LazyColumn(
                                modifier = Modifier.height(260.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(streamLinks, key = { "${it.url}_${it.name}" }) { link ->
                                    val streamItem = remember(link) {
                                        StreamItem(
                                            name = link.quality.ifBlank { link.source },
                                            title = link.name,
                                            description = link.source,
                                            url = link.url,
                                            addonName = link.source.ifBlank { selectedProvider?.name ?: "Omni" },
                                            addonId = currentItem.scraperId,
                                        )
                                    }
                                    StreamCard(
                                        stream = streamItem,
                                        enabled = true,
                                        appendInstantServiceToDefaultName = false,
                                        showFileSizeBadges = streamBadgeSettings.showFileSizeBadges,
                                        showAddonLogo = streamBadgeSettings.showAddonLogo,
                                        badgePlacement = streamBadgeSettings.badgePlacement,
                                        onClick = {
                                            val playTitle = detail?.title ?: currentItem.title
                                            val playPoster = detail?.posterUrl ?: currentItem.posterUrl
                                            activeItem = null
                                            onPlayLink(playTitle, link, playPoster)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun OmniHeroBanner(
    item: OmniMediaItem,
    providerName: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(210.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        AsyncImage(
            model = item.posterUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.2f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.9f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (providerName.isNotBlank()) {
                Text(
                    text = providerName.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Button(
                onClick = onClick,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Watch Now", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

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
