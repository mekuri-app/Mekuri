package eu.kanade.tachiyomi.ui.browse.trackersearch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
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
import eu.kanade.presentation.track.components.TrackLogoIcon
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class TrackerCatalogSearchScreen(
    private val initialQuery: String = "",
) : Screen() {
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
        var query by remember { mutableStateOf(initialQuery) }
        var results by remember { mutableStateOf<List<TrackerCatalogResult>?>(null) }
        var isLoading by remember { mutableStateOf(initialQuery.isNotBlank()) }
        var retryNonce by remember { mutableIntStateOf(0) }

        LaunchedEffect(query, enabledProviders, defaultProvider, myAnimeListLoggedIn, retryNonce) {
            if (query.isBlank()) {
                results = null
                isLoading = false
                return@LaunchedEffect
            }
            results = null
            isLoading = true
            delay(350)
            try {
                val supportedTrackers = listOf(
                    DiscoveryProvider.ANILIST.id to trackerManager.aniList,
                    DiscoveryProvider.MY_ANIME_LIST.id to trackerManager.myAnimeList,
                    DiscoveryProvider.KITSU.id to trackerManager.kitsu,
                    DiscoveryProvider.SHIKIMORI.id to trackerManager.shikimori,
                )
                    .filter { (provider, _) -> provider in enabledProviders }
                    .sortedBy { (provider, _) -> if (provider == defaultProvider) 0 else 1 }
                val searchResults = coroutineScope {
                    supportedTrackers.map { (provider, tracker) ->
                        async(Dispatchers.IO) {
                            if (provider == DiscoveryProvider.MY_ANIME_LIST.id && !myAnimeListLoggedIn) {
                                TrackerCatalogResult(
                                    tracker = tracker,
                                    matches = emptyList(),
                                    failed = false,
                                    needsLogin = true,
                                )
                            } else {
                                try {
                                    TrackerCatalogResult(tracker, tracker.search(query), failed = false)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    logcat(LogPriority.WARN, e) {
                                        "Tracker catalog search failed for ${tracker.name}"
                                    }
                                    TrackerCatalogResult(tracker, emptyList(), failed = true)
                                }
                            }
                        }
                    }.awaitAll()
                }
                results = searchResults
            } finally {
                isLoading = false
            }
        }

        val providerResults = results.orEmpty()
        val unifiedResults = remember(results) {
            unifyCatalogMatches(
                providerResults.flatMap { result ->
                    result.matches.map { match ->
                        CatalogSearchHit(result.tracker.id, result.tracker.name, match)
                    }
                },
            )
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = navigator::pop) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                        }
                    },
                    title = {
                        TextField(
                            value = query,
                            onValueChange = {
                                query = it
                                results = null
                                isLoading = it.isNotBlank()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text(stringResource(MR.strings.action_search_hint)) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { /* Searches are debounced as typed. */ }),
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            query = query.trim()
                            retryNonce++
                        }) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = stringResource(KMR.strings.tracker_catalogue_search),
                            )
                        }
                    },
                )
            },
        ) { padding ->
            when {
                isLoading -> LoadingScreen()
                query.isNotBlank() && results != null && results.orEmpty().all {
                    it.matches.isEmpty() && !it.failed && !it.needsLogin
                } -> {
                    EmptyScreen(stringRes = MR.strings.no_results_found)
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = padding.calculateBottomPadding() + 8.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        providerResults
                            .filter { it.matches.isEmpty() && (it.failed || it.needsLogin) }
                            .forEach { result ->
                                item(key = "tracker-failed-${result.tracker.id}") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        TrackLogoIcon(result.tracker)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(result.tracker.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                stringResource(
                                                    if (result.needsLogin) {
                                                        KMR.strings.tracker_catalog_login_required
                                                    } else {
                                                        KMR.strings.tracker_catalog_provider_failed
                                                    },
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (result.failed) {
                                                    MaterialTheme.colorScheme.error
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                        if (result.needsLogin) {
                                            Button(onClick = { navigator.push(SettingsTrackingScreen) }) {
                                                Text(stringResource(KMR.strings.discover_connect_account))
                                            }
                                        }
                                    }
                                }
                            }
                        unifiedResults.forEach { group ->
                            val match = group.preferred.match
                            item(key = "catalog-${group.stableKey}") {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                navigator.push(
                                                    GlobalSearchScreen(
                                                        match.title,
                                                        searchAliases = group.alternativeTitles,
                                                        searchAuthors = match.authors + match.artists,
                                                    ),
                                                )
                                            }
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        MangaCover.Book(
                                            data = match.cover_url,
                                            modifier = Modifier.width(76.dp),
                                            contentDescription = match.title,
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(match.title, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                group.providerNames.joinToString(" · "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            val credits = (match.authors + match.artists).distinct().joinToString()
                                            if (credits.isNotBlank()) {
                                                Text(credits, style = MaterialTheme.typography.bodySmall)
                                            }
                                            if (match.publishing_status.isNotBlank()) {
                                                Text(
                                                    match.publishing_status,
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        }
                                        IconButton(
                                            enabled = match.tracking_url.isNotBlank(),
                                            onClick = { context.openInBrowser(match.tracking_url) },
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.OpenInNew,
                                                contentDescription = stringResource(MR.strings.action_open_in_browser),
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
    }
}
