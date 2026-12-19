package eu.kanade.tachiyomi.ui.browse.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.DiscoveryProvider
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.more.settings.screen.SettingsTrackingScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.DiscoveryCategory
import eu.kanade.tachiyomi.data.track.anilist.DiscoveryPage
import eu.kanade.tachiyomi.data.track.anilist.DiscoveryProviderHit
import eu.kanade.tachiyomi.data.track.anilist.UnifiedDiscoveryItem
import eu.kanade.tachiyomi.data.track.anilist.unifyDiscoveryItems
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.browse.trackersearch.TrackerCatalogSearchScreen
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaDiscoveryScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val trackerManager = remember { Injekt.get<TrackerManager>() }
        val uiPreferences = remember { Injekt.get<UiPreferences>() }
        val enabledProviders by uiPreferences.discoveryProviders.collectAsState()
        val defaultProvider by uiPreferences.defaultDiscoveryProvider.collectAsState()
        val myAnimeListLoggedIn by trackerManager.myAnimeList.isLoggedInFlow.collectAsState(
            initial = trackerManager.myAnimeList.isLoggedIn,
        )
        val availableProviders = DiscoveryProvider.entries.filter { it.id in enabledProviders }
        var selectedProviderId by remember(defaultProvider, enabledProviders) {
            mutableStateOf(
                defaultProvider.takeIf { id -> availableProviders.any { it.id == id } }
                    ?: availableProviders.firstOrNull()?.id.orEmpty(),
            )
        }
        val isAllEnabledSelected = selectedProviderId == ALL_ENABLED_PROVIDERS_ID
        val selectedProvider = DiscoveryProvider.entries.firstOrNull { it.id == selectedProviderId }
        val categories = if (isAllEnabledSelected) {
            DiscoveryCategory.supportedAcrossProviders()
        } else {
            selectedProvider?.let { DiscoveryCategory.supportedBy(it) }.orEmpty()
        }
        var category by remember(selectedProviderId) {
            mutableStateOf(categories.firstOrNull() ?: DiscoveryCategory.TRENDING)
        }
        var genreDraft by remember { mutableStateOf("") }
        var selectedGenre by remember { mutableStateOf("") }
        var providerItems by remember { mutableStateOf<List<DiscoveryProviderHit>>(emptyList()) }
        var page by remember { mutableIntStateOf(1) }
        var hasNextPage by remember { mutableStateOf(false) }
        var nextPageProviders by remember { mutableStateOf<Set<DiscoveryProvider>>(emptySet()) }
        var isLoading by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var failedProviders by remember { mutableStateOf<Set<DiscoveryProvider>>(emptySet()) }
        var loginRequiredProviders by remember { mutableStateOf<Set<DiscoveryProvider>>(emptySet()) }
        var needsLogin by remember { mutableStateOf(false) }
        var retryNonce by remember { mutableIntStateOf(0) }
        val items = remember(providerItems, defaultProvider) {
            unifyDiscoveryItems(providerItems, defaultProvider)
        }

        LaunchedEffect(availableProviders, selectedProviderId) {
            if (!isAllEnabledSelected && availableProviders.none { it.id == selectedProviderId }) {
                selectedProviderId = availableProviders.firstOrNull()?.id.orEmpty()
            }
        }
        LaunchedEffect(selectedProviderId) {
            page = 1
            selectedGenre = ""
            genreDraft = ""
        }

        LaunchedEffect(
            availableProviders,
            selectedProviderId,
            category,
            selectedGenre,
            retryNonce,
            page,
            myAnimeListLoggedIn,
        ) {
            val providersToLoad = when {
                isAllEnabledSelected -> availableProviders.sortedBy { if (it.id == defaultProvider) 0 else 1 }
                selectedProvider != null -> listOf(selectedProvider)
                else -> emptyList()
            }
            if (providersToLoad.isEmpty() || category !in categories) {
                providerItems = emptyList()
                hasNextPage = false
                nextPageProviders = emptySet()
                isLoading = false
                failed = false
                failedProviders = emptySet()
                loginRequiredProviders = emptySet()
                needsLogin = false
                return@LaunchedEffect
            }
            if (!isAllEnabledSelected && selectedProvider == DiscoveryProvider.MY_ANIME_LIST && !myAnimeListLoggedIn) {
                providerItems = emptyList()
                hasNextPage = false
                nextPageProviders = emptySet()
                isLoading = false
                failed = false
                failedProviders = emptySet()
                loginRequiredProviders = emptySet()
                needsLogin = true
                return@LaunchedEffect
            }
            needsLogin = false
            if (category == DiscoveryCategory.GENRE && selectedGenre.isBlank()) {
                providerItems = emptyList()
                hasNextPage = false
                nextPageProviders = emptySet()
                isLoading = false
                failed = false
                failedProviders = emptySet()
                loginRequiredProviders = emptySet()
                return@LaunchedEffect
            }
            val pageProviders = if (page == 1) {
                providersToLoad
            } else {
                providersToLoad.filter { it in nextPageProviders }
            }
            if (pageProviders.isEmpty()) {
                hasNextPage = false
                isLoading = false
                return@LaunchedEffect
            }
            isLoading = true
            failed = false
            failedProviders = emptySet()
            loginRequiredProviders = emptySet()
            if (page == 1) {
                providerItems = emptyList()
                hasNextPage = false
                nextPageProviders = emptySet()
            }
            try {
                val genre = selectedGenre.takeIf { category == DiscoveryCategory.GENRE }
                val results = coroutineScope {
                    pageProviders.map { provider ->
                        async(Dispatchers.IO) {
                            if (provider == DiscoveryProvider.MY_ANIME_LIST && !myAnimeListLoggedIn) {
                                ProviderDiscoveryResult(provider = provider, needsLogin = true)
                            } else {
                                try {
                                    ProviderDiscoveryResult(
                                        provider = provider,
                                        page = trackerManager.discover(provider, category, page, genre),
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    ProviderDiscoveryResult(provider = provider, failed = true)
                                }
                            }
                        }
                    }.awaitAll()
                }
                val fetchedItems = results.flatMap { result ->
                    result.page?.items.orEmpty().map { DiscoveryProviderHit(result.provider, it) }
                }
                providerItems = ((if (page == 1) emptyList() else providerItems) + fetchedItems)
                    .distinctBy { "${it.provider.id}:${it.item.stableKey}" }
                failedProviders = results.filter { it.failed }.map { it.provider }.toSet()
                loginRequiredProviders = results.filter { it.needsLogin }.map { it.provider }.toSet()
                nextPageProviders = results
                    .filter { it.page?.hasNextPage == true || it.failed }
                    .map { it.provider }
                    .toSet()
                hasNextPage = nextPageProviders.isNotEmpty()
                failed = fetchedItems.isEmpty() && failedProviders.isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (page == 1) providerItems = emptyList()
                failed = true
            } finally {
                isLoading = false
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = navigator::pop) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                        }
                    },
                    title = { Text(stringResource(KMR.strings.discover_title)) },
                    actions = {
                        IconButton(onClick = { navigator.push(TrackerCatalogSearchScreen()) }) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = stringResource(KMR.strings.tracker_catalogue_search),
                            )
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding()),
            ) {
                Text(
                    text = stringResource(KMR.strings.discover_provider_notice),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = ALL_ENABLED_PROVIDERS_ID) {
                        FilterChip(
                            selected = isAllEnabledSelected,
                            onClick = {
                                if (!isAllEnabledSelected) {
                                    selectedProviderId = ALL_ENABLED_PROVIDERS_ID
                                    page = 1
                                    selectedGenre = ""
                                    genreDraft = ""
                                }
                            },
                            label = { Text(stringResource(KMR.strings.discover_all_enabled_providers)) },
                        )
                    }
                    items(availableProviders, key = DiscoveryProvider::id) { provider ->
                        FilterChip(
                            selected = provider.id == selectedProviderId,
                            onClick = {
                                if (provider.id != selectedProviderId) {
                                    selectedProviderId = provider.id
                                    page = 1
                                    selectedGenre = ""
                                    genreDraft = ""
                                }
                            },
                            label = { Text(providerLabel(provider)) },
                        )
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(categories) { item ->
                        FilterChip(
                            selected = category == item,
                            onClick = {
                                if (category != item) {
                                    category = item
                                    page = 1
                                }
                            },
                            label = { Text(categoryLabel(item)) },
                        )
                    }
                }

                if (category == DiscoveryCategory.GENRE) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = genreDraft,
                            onValueChange = { genreDraft = it.take(40) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text(stringResource(KMR.strings.discover_genre_hint)) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    selectedGenre = genreDraft.trim()
                                    page = 1
                                },
                            ),
                        )
                        Button(
                            onClick = {
                                selectedGenre = genreDraft.trim()
                                page = 1
                            },
                            enabled = genreDraft.isNotBlank() && !isLoading,
                        ) {
                            Text(stringResource(KMR.strings.discover_apply_genre))
                        }
                    }
                }

                when {
                    availableProviders.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(stringResource(KMR.strings.discover_no_providers))
                        }
                    }
                    isLoading && items.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    needsLogin || (items.isEmpty() && loginRequiredProviders.isNotEmpty()) -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(stringResource(KMR.strings.discover_provider_login_required))
                            Button(onClick = { navigator.push(SettingsTrackingScreen) }) {
                                Text(stringResource(KMR.strings.discover_connect_account))
                            }
                            if (failedProviders.isNotEmpty()) {
                                TextButton(onClick = { retryNonce++ }) {
                                    Text(stringResource(KMR.strings.discover_retry))
                                }
                            }
                        }
                    }
                    failed && items.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(stringResource(KMR.strings.discover_load_failed))
                            TextButton(onClick = { retryNonce++ }) {
                                Text(stringResource(KMR.strings.discover_retry))
                            }
                        }
                    }
                    items.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                stringResource(
                                    if (category == DiscoveryCategory.GENRE && selectedGenre.isBlank()) {
                                        KMR.strings.discover_genre_hint
                                    } else {
                                        KMR.strings.discover_no_results
                                    },
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = padding.calculateBottomPadding() + 16.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (loginRequiredProviders.isNotEmpty()) {
                                item(key = "discover-provider-login") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            stringResource(KMR.strings.discover_provider_login_required),
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        Button(onClick = { navigator.push(SettingsTrackingScreen) }) {
                                            Text(stringResource(KMR.strings.discover_connect_account))
                                        }
                                    }
                                }
                            }
                            if (failedProviders.isNotEmpty()) {
                                item(key = "discover-provider-failures") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            stringResource(KMR.strings.discover_provider_partial_failure),
                                            modifier = Modifier.weight(1f),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        TextButton(onClick = { retryNonce++ }) {
                                            Text(stringResource(KMR.strings.discover_retry))
                                        }
                                    }
                                }
                            }
                            items(items, key = UnifiedDiscoveryItem::stableKey) { unified ->
                                val item = unified.item
                                DiscoveryCard(
                                    unified = unified,
                                    onFindInSources = { title, aliases, authors ->
                                        navigator.push(
                                            GlobalSearchScreen(
                                                title,
                                                searchAliases = aliases,
                                                searchAuthors = authors,
                                            ),
                                        )
                                    },
                                    onOpenCatalog = { context.openInBrowser(item.manga.tracking_url) },
                                    onCompareCatalogs = {
                                        navigator.push(TrackerCatalogSearchScreen(item.manga.title))
                                    },
                                )
                            }
                            item(key = "discover-page-control") {
                                when {
                                    isLoading -> {
                                        CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                                    }
                                    failed -> {
                                        TextButton(onClick = { retryNonce++ }) {
                                            Text(stringResource(KMR.strings.discover_retry))
                                        }
                                    }
                                    hasNextPage -> {
                                        TextButton(
                                            onClick = { page++ },
                                            enabled = !isLoading,
                                        ) {
                                            Text(stringResource(KMR.strings.discover_load_more))
                                        }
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
    private fun providerLabel(provider: DiscoveryProvider): String = stringResource(
        when (provider) {
            DiscoveryProvider.ANILIST -> KMR.strings.discovery_provider_anilist
            DiscoveryProvider.MY_ANIME_LIST -> KMR.strings.discovery_provider_mal
            DiscoveryProvider.KITSU -> KMR.strings.discovery_provider_kitsu
            DiscoveryProvider.SHIKIMORI -> KMR.strings.discovery_provider_shikimori
        },
    )

    @Composable
    private fun categoryLabel(category: DiscoveryCategory): String = when (category) {
        DiscoveryCategory.TRENDING -> stringResource(KMR.strings.discover_trending)
        DiscoveryCategory.POPULAR -> stringResource(KMR.strings.discover_popular)
        DiscoveryCategory.TOP_RATED -> stringResource(KMR.strings.discover_top_rated)
        DiscoveryCategory.LATEST -> stringResource(KMR.strings.discover_latest)
        DiscoveryCategory.RECENTLY_UPDATED -> stringResource(KMR.strings.discover_recently_updated)
        DiscoveryCategory.HIDDEN_GEMS -> stringResource(KMR.strings.discover_hidden_gems)
        DiscoveryCategory.GENRE -> stringResource(KMR.strings.discover_genre)
    }

    @Composable
    private fun DiscoveryCard(
        unified: UnifiedDiscoveryItem,
        onFindInSources: (String, List<String>, List<String>) -> Unit,
        onOpenCatalog: () -> Unit,
        onCompareCatalogs: () -> Unit,
    ) {
        val item = unified.item
        val aliases = unified.alternativeTitles.take(3)
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MangaCover.Book(
                    data = item.manga.cover_url,
                    modifier = Modifier.width(76.dp),
                    contentDescription = item.manga.title,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = item.manga.title,
                        modifier = Modifier.clickable {
                            onFindInSources(item.manga.title, aliases, unified.authors + unified.artists)
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        unified.providers.forEach { provider ->
                            Text(
                                providerLabel(provider),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    aliases.take(2).forEach { alias ->
                        Text(
                            text = alias,
                            modifier = Modifier.clickable {
                                onFindInSources(alias, emptyList(), unified.authors + unified.artists)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                    val byline = (unified.authors + unified.artists).distinct().joinToString()
                    if (byline.isNotBlank()) Text(byline, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    if (unified.genres.isNotEmpty()) {
                        Text(
                            unified.genres.take(3).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    if (item.manga.score >= 0) {
                        Text(
                            stringResource(KMR.strings.discover_score, (item.manga.score / 10).toString()),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    TextButton(
                        onClick = {
                            onFindInSources(item.manga.title, aliases, unified.authors + unified.artists)
                        },
                    ) {
                        Text(stringResource(KMR.strings.discover_find_reading_sources))
                    }
                    TextButton(onClick = onCompareCatalogs) {
                        Text(stringResource(KMR.strings.discover_compare_catalogs))
                    }
                }
                IconButton(onClick = onOpenCatalog) {
                    Icon(Icons.Outlined.Search, contentDescription = stringResource(MR.strings.action_open_in_browser))
                }
            }
        }
    }
}

private data class ProviderDiscoveryResult(
    val provider: DiscoveryProvider,
    val page: DiscoveryPage? = null,
    val failed: Boolean = false,
    val needsLogin: Boolean = false,
)

private suspend fun TrackerManager.discover(
    provider: DiscoveryProvider,
    category: DiscoveryCategory,
    page: Int,
    genre: String?,
): DiscoveryPage = when (provider) {
    DiscoveryProvider.ANILIST -> aniList.discover(category, page, genre)
    DiscoveryProvider.MY_ANIME_LIST -> myAnimeList.discover(category, page)
    DiscoveryProvider.KITSU -> kitsu.discover(category, page, genre)
    DiscoveryProvider.SHIKIMORI -> shikimori.discover(category, page)
}

private const val ALL_ENABLED_PROVIDERS_ID = "all-enabled"
