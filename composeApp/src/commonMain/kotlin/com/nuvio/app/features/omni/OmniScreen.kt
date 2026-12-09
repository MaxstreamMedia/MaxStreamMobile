package com.nuvio.app.features.omni

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.streams.FilterChip
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmniScreen(
    onPlayLink: (title: String, link: OmniStreamLink, posterUrl: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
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
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "Omni",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Cloudstream Direct Home & Search",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    text = selectedProvider?.let { "Search ${it.name}..." } ?: "Search Cloudstream...",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null)
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty() || activeQuery.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            searchQuery = ""
                            activeQuery = ""
                            searchResults = emptyList()
                            loadProviderHome(selectedProvider)
                        },
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { runSearch(selectedProvider, searchQuery) }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        // Provider Selector Chips
        if (providers.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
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
                        subtitle = "Push a Cloudstream repo from MaxStreamDashboard or enable plugins in Settings to browse here.",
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
                            subtitle = "Try another Cloudstream provider chip above or a different query.",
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
                                OmniPosterCard(item = item, onClick = { openItem(item) })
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
                    LazyColumn(
                        contentPadding = PaddingValues(
                            top = 4.dp,
                            bottom = nuvioSafeBottomPadding(88.dp),
                        ),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(homeRows, key = { it.title }) { row ->
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = row.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(row.items, key = { it.url }) { item ->
                                        OmniPosterCard(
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

    // Detail + Episodes + Stream Links Bottom Sheet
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
                                Text("Extracting stream links...")
                            }
                        } else if (streamLinks.isNotEmpty()) {
                            Text(
                                text = "Available Streams (${streamLinks.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            LazyColumn(
                                modifier = Modifier.height(240.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(streamLinks, key = { "${it.url}_${it.name}" }) { link ->
                                    Surface(
                                        onClick = {
                                            val playTitle = detail?.title ?: currentItem.title
                                            val playPoster = detail?.posterUrl ?: currentItem.posterUrl
                                            activeItem = null
                                            onPlayLink(playTitle, link, playPoster)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = link.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    text = listOfNotNull(
                                                        link.source.takeIf { it.isNotBlank() },
                                                        link.quality.takeIf { it.isNotBlank() },
                                                    ).joinToString(" • "),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Button(onClick = {
                                                val playTitle = detail?.title ?: currentItem.title
                                                val playPoster = detail?.posterUrl ?: currentItem.posterUrl
                                                activeItem = null
                                                onPlayLink(playTitle, link, playPoster)
                                            }) {
                                                Text("Play")
                                            }
                                        }
                                    }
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
private fun OmniPosterCard(
    item: OmniMediaItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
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
                        0.45f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.85f),
                    ),
                ),
        )
        Text(
            text = item.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp),
        )
    }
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
