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
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.DiscoveryProvider
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.track.components.TrackLogoIcon
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
        var query by remember { mutableStateOf(initialQuery) }
        var results by remember { mutableStateOf<List<Pair<Tracker, List<TrackSearch>>>?>(null) }
        var isLoading by remember { mutableStateOf(false) }

        LaunchedEffect(query, enabledProviders, defaultProvider) {
            if (query.isBlank()) {
                results = null
                isLoading = false
                return@LaunchedEffect
            }
            delay(350)
            isLoading = true
            results = null
            // Public catalog search is useful even before linking a tracking account.
            val supportedTrackers = listOf(
                DiscoveryProvider.ANILIST.id to trackerManager.aniList,
                DiscoveryProvider.MY_ANIME_LIST.id to trackerManager.myAnimeList,
                DiscoveryProvider.KITSU.id to trackerManager.kitsu,
                DiscoveryProvider.SHIKIMORI.id to trackerManager.shikimori,
            )
                .filter { (provider, _) -> provider in enabledProviders }
                .sortedBy { (provider, _) -> if (provider == defaultProvider) 0 else 1 }
            results = coroutineScope {
                supportedTrackers.map { (_, tracker) ->
                    async(Dispatchers.IO) {
                        val matches = try {
                            tracker.search(query)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                        tracker to matches
                    }
                }.awaitAll()
            }
            isLoading = false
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
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text(stringResource(MR.strings.action_search_hint)) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { /* Searches are debounced as typed. */ }),
                        )
                    },
                    actions = {
                        IconButton(onClick = { query = query.trim() }) {
                            Icon(Icons.Outlined.Search, contentDescription = stringResource(KMR.strings.tracker_catalogue_search))
                        }
                    },
                )
            },
        ) { padding ->
            when {
                isLoading -> LoadingScreen()
                query.isNotBlank() && results != null && results.orEmpty().all { it.second.isEmpty() } -> {
                    EmptyScreen(stringRes = MR.strings.no_results_found)
                }
                else -> {
                    val nonEmpty = results.orEmpty().filter { it.second.isNotEmpty() }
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
                        nonEmpty.forEach { (tracker, matches) ->
                            item(key = "tracker-${tracker.id}") {
                                Row(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    TrackLogoIcon(tracker)
                                    Text(tracker.name, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                            items(matches, key = { "${tracker.id}-${it.remote_id}" }) { match ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { navigator.push(GlobalSearchScreen(match.title)) }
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
                                            val credits = (match.authors + match.artists).distinct().joinToString()
                                            if (credits.isNotBlank()) {
                                                Text(credits, style = MaterialTheme.typography.bodySmall)
                                            }
                                            if (match.publishing_status.isNotBlank()) {
                                                Text(match.publishing_status, style = MaterialTheme.typography.bodySmall)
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
