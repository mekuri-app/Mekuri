package eu.kanade.tachiyomi.ui.browse.source.custom

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.source.custom.CustomHtmlSource
import eu.kanade.tachiyomi.source.custom.CustomSourceConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream

class CustomSourceManagerScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
        val definitionsJson by sourcePreferences.customSourceDefinitions.collectAsState()
        val definitions = remember(definitionsJson) {
            runCatching { sourceJson.decodeFromString<List<CustomSourceConfig>>(definitionsJson) }
                .getOrDefault(emptyList())
        }
        var editorConfig by remember { mutableStateOf<CustomSourceConfig?>(null) }
        var editorIndex by remember { mutableStateOf<Int?>(null) }
        var deleteIndex by remember { mutableStateOf<Int?>(null) }
        var pendingImport by remember { mutableStateOf<List<CustomSourceConfig>?>(null) }
        var importPermissionConfirmed by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }

        val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                scope.launch {
                    runCatching {
                        val content = sourceJson.encodeToString(definitions)
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
                                ?: error("Unable to create the selected file.")
                        }
                    }.onFailure { message = it.message ?: "Export failed." }
                }
            }
        }
        val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    runCatching {
                        val content = withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                val output = ByteArrayOutputStream()
                                val buffer = ByteArray(8 * 1024)
                                while (true) {
                                    val count = stream.read(buffer)
                                    if (count < 0) break
                                    require(output.size() + count <= MAX_IMPORT_BYTES) { "Import file exceeds the 1 MB limit." }
                                    output.write(buffer, 0, count)
                                }
                                output.toString(Charsets.UTF_8.name())
                            } ?: error("Unable to read the selected file.")
                        }
                        val element = sourceJson.parseToJsonElement(content)
                        val incoming = if (element is JsonArray) {
                            sourceJson.decodeFromJsonElement<List<CustomSourceConfig>>(element)
                        } else {
                            listOf(sourceJson.decodeFromJsonElement<CustomSourceConfig>(element))
                        }
                        mergeCustomSourceDefinitions(definitions, incoming)
                        pendingImport = incoming
                        importPermissionConfirmed = false
                        message = null
                    }.onFailure { message = it.message ?: "Import failed." }
                }
            }
        }

        if (editorConfig != null) {
            CustomSourceEditorDialog(
                initial = editorConfig!!,
                onDismiss = { editorConfig = null },
                onSave = { config ->
                    val errors = config.validate()
                    if (errors.isNotEmpty()) {
                        errors.joinToString("\n")
                    } else {
                        val currentId = CustomHtmlSource(config).id
                        val duplicate = definitions.withIndex().any { (index, existing) ->
                            index != editorIndex && existing.validate().isEmpty() && CustomHtmlSource(existing).id == currentId
                        }
                        val addingPastLimit = editorIndex == null && definitions.size >= CustomSourceConfig.MAX_SOURCE_COUNT
                        if (addingPastLimit) {
                            "The source limit is ${CustomSourceConfig.MAX_SOURCE_COUNT} definitions."
                        } else if (duplicate) {
                            "A source with the same name and language already exists."
                        } else {
                            val updated = definitions.toMutableList()
                            val index = editorIndex
                            if (index == null) updated += config else updated[index] = config
                            sourcePreferences.customSourceDefinitions.set(sourceJson.encodeToString(updated))
                            message = "Saved ${config.name}."
                            editorConfig = null
                            editorIndex = null
                            null
                        }
                    }
                },
            )
        }

        pendingImport?.let { incoming ->
            AlertDialog(
                onDismissRequest = {
                    pendingImport = null
                    importPermissionConfirmed = false
                },
                title = { Text(stringResource(KMR.strings.custom_source_import)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(KMR.strings.custom_source_site_terms))
                        Text("${incoming.size} source definition(s) will be added. No source code or JavaScript will be run.")
                        Row {
                            Checkbox(
                                checked = importPermissionConfirmed,
                                onCheckedChange = { importPermissionConfirmed = it },
                            )
                            Text(
                                text = stringResource(KMR.strings.custom_source_permission_confirm),
                                modifier = Modifier.padding(top = 12.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = importPermissionConfirmed,
                        onClick = {
                            runCatching { mergeCustomSourceDefinitions(definitions, incoming) }
                                .onSuccess { merged ->
                                    sourcePreferences.customSourceDefinitions.set(sourceJson.encodeToString(merged))
                                    message = "Imported ${incoming.size} source definition(s)."
                                    pendingImport = null
                                    importPermissionConfirmed = false
                                }
                                .onFailure { message = it.message ?: "Import failed." }
                        },
                    ) { Text(stringResource(KMR.strings.custom_source_import)) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        pendingImport = null
                        importPermissionConfirmed = false
                    }) { Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel)) }
                },
            )
        }

        if (deleteIndex != null) {
            val index = deleteIndex!!
            AlertDialog(
                onDismissRequest = { deleteIndex = null },
                title = { Text(stringResource(KMR.strings.custom_source_delete)) },
                text = { Text(definitions.getOrNull(index)?.name.orEmpty()) },
                confirmButton = {
                    TextButton(onClick = {
                        val updated = definitions.toMutableList().apply { removeAt(index) }
                        sourcePreferences.customSourceDefinitions.set(sourceJson.encodeToString(updated))
                        deleteIndex = null
                    }) { Text(stringResource(KMR.strings.custom_source_delete)) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteIndex = null }) { Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel)) }
                },
            )
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    navigateUp = navigator::pop,
                    title = stringResource(KMR.strings.custom_source_manager),
                    scrollBehavior = scrollBehavior,
                    actions = {
                        TextButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/json", "text/plain")) }) {
                            Text(stringResource(KMR.strings.custom_source_import))
                        }
                        TextButton(onClick = { exportLauncher.launch("mekuri-custom-sources.json") }) {
                            Text(stringResource(KMR.strings.custom_source_export))
                        }
                    },
                )
            },
            floatingActionButton = {
                Button(
                    onClick = {
                        editorIndex = null
                        editorConfig = emptyConfig()
                    },
                    enabled = definitions.size < CustomSourceConfig.MAX_SOURCE_COUNT,
                ) {
                    Text(stringResource(KMR.strings.custom_source_add))
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(KMR.strings.custom_source_selector_help),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (definitions.isEmpty()) {
                    Text(
                        text = stringResource(KMR.strings.custom_source_empty),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(definitions, key = { index, config -> "${config.name}-${config.lang}-$index" }) { index, config ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(config.name, style = MaterialTheme.typography.titleMedium)
                                    Text("${config.lang} · ${config.canonicalBaseUrl}", style = MaterialTheme.typography.bodySmall)
                                    Row {
                                        Checkbox(
                                            checked = config.enabled,
                                            onCheckedChange = { enabled ->
                                                val updated = definitions.toMutableList()
                                                updated[index] = config.copy(enabled = enabled)
                                                sourcePreferences.customSourceDefinitions.set(sourceJson.encodeToString(updated))
                                            },
                                        )
                                        Text(
                                            text = stringResource(KMR.strings.custom_source_enabled),
                                            modifier = Modifier.padding(top = 12.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            enabled = config.enabled && config.validate().isEmpty(),
                                            onClick = {
                                                scope.launch {
                                                    try {
                                                        message = testCustomSource(config)
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (e: Exception) {
                                                        message = "Source test failed: ${e.message ?: "network or selector error"}"
                                                    }
                                                }
                                            },
                                        ) { Text(stringResource(KMR.strings.custom_source_test)) }
                                        TextButton(onClick = {
                                            editorIndex = index
                                            editorConfig = config
                                        }) { Text(stringResource(KMR.strings.custom_source_edit)) }
                                        TextButton(onClick = { deleteIndex = index }) {
                                            Text(stringResource(KMR.strings.custom_source_delete))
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

    private fun emptyConfig() = CustomSourceConfig(
        name = "",
        lang = "en",
        baseUrl = "",
        popularPath = "/popular?page={page}",
        searchPath = "/search?q={query}&page={page}",
        mangaListSelector = "",
        mangaTitleSelector = "",
        mangaUrlSelector = "",
        chapterListSelector = "",
        chapterTitleSelector = "",
        chapterUrlSelector = "",
        pageImageSelector = "",
    )

    @Composable
    private fun CustomSourceEditorDialog(
        initial: CustomSourceConfig,
        onDismiss: () -> Unit,
        onSave: (CustomSourceConfig) -> String?,
    ) {
        var config by remember(initial) { mutableStateOf(initial) }
        var permissionConfirmed by remember(initial) { mutableStateOf(false) }
        var saveError by remember(initial) { mutableStateOf<String?>(null) }
        val errors = remember(config) { config.validate() }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(KMR.strings.custom_source_edit)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(KMR.strings.custom_source_path_help), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(KMR.strings.custom_source_site_terms), style = MaterialTheme.typography.bodySmall)
                    Row {
                        Checkbox(checked = permissionConfirmed, onCheckedChange = { permissionConfirmed = it })
                        Text(
                            text = stringResource(KMR.strings.custom_source_permission_confirm),
                            modifier = Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    ConfigField(KMR.strings.custom_source_name, config.name) { config = config.copy(name = it) }
                    ConfigField(KMR.strings.custom_source_language, config.lang) { config = config.copy(lang = it) }
                    ConfigField(KMR.strings.custom_source_base_url, config.baseUrl) { config = config.copy(baseUrl = it) }
                    ConfigField(KMR.strings.custom_source_popular_path, config.popularPath) { config = config.copy(popularPath = it) }
                    ConfigField(KMR.strings.custom_source_search_path, config.searchPath) { config = config.copy(searchPath = it) }
                    ConfigField(KMR.strings.custom_source_latest_path, config.latestPath) { config = config.copy(latestPath = it) }
                    ConfigField(KMR.strings.custom_source_manga_list_selector, config.mangaListSelector) { config = config.copy(mangaListSelector = it) }
                    ConfigField(KMR.strings.custom_source_manga_title_selector, config.mangaTitleSelector) { config = config.copy(mangaTitleSelector = it) }
                    ConfigField(KMR.strings.custom_source_manga_url_selector, config.mangaUrlSelector) { config = config.copy(mangaUrlSelector = it) }
                    ConfigField(KMR.strings.custom_source_cover_selector, config.mangaCoverSelector) { config = config.copy(mangaCoverSelector = it) }
                    ConfigField(KMR.strings.custom_source_cover_attribute, config.mangaCoverAttribute) { config = config.copy(mangaCoverAttribute = it) }
                    ConfigField(KMR.strings.custom_source_next_selector, config.nextPageSelector) { config = config.copy(nextPageSelector = it) }
                    ConfigField(KMR.strings.custom_source_details_title_selector, config.detailTitleSelector) { config = config.copy(detailTitleSelector = it) }
                    ConfigField(KMR.strings.custom_source_description_selector, config.descriptionSelector) { config = config.copy(descriptionSelector = it) }
                    ConfigField(KMR.strings.custom_source_author_selector, config.authorSelector) { config = config.copy(authorSelector = it) }
                    ConfigField(KMR.strings.custom_source_artist_selector, config.artistSelector) { config = config.copy(artistSelector = it) }
                    ConfigField(KMR.strings.custom_source_genre_selector, config.genreSelector) { config = config.copy(genreSelector = it) }
                    ConfigField(KMR.strings.custom_source_chapter_list_selector, config.chapterListSelector) { config = config.copy(chapterListSelector = it) }
                    ConfigField(KMR.strings.custom_source_chapter_title_selector, config.chapterTitleSelector) { config = config.copy(chapterTitleSelector = it) }
                    ConfigField(KMR.strings.custom_source_chapter_url_selector, config.chapterUrlSelector) { config = config.copy(chapterUrlSelector = it) }
                    ConfigField(KMR.strings.custom_source_page_image_selector, config.pageImageSelector) { config = config.copy(pageImageSelector = it) }
                    ConfigField(KMR.strings.custom_source_page_image_attribute, config.pageImageAttribute) { config = config.copy(pageImageAttribute = it) }
                    ConfigField(KMR.strings.custom_source_image_hosts, config.allowedImageHosts.joinToString(",")) {
                        config = config.copy(allowedImageHosts = it.split(',').map(String::trim).filter(String::isNotBlank).toSet())
                    }
                    errors.forEach { error ->
                        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { saveError = onSave(config) },
                    enabled = errors.isEmpty() && permissionConfirmed,
                ) {
                    Text(stringResource(tachiyomi.i18n.MR.strings.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel)) }
            },
        )
    }

    @Composable
    private fun ConfigField(
        label: StringResource,
        value: String,
        onValueChange: (String) -> Unit,
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(label)) },
            singleLine = true,
        )
    }

    companion object {
        private const val MAX_IMPORT_BYTES = 1 * 1024 * 1024
        private val sourceJson = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }
    }
}

private suspend fun testCustomSource(config: CustomSourceConfig): String {
    val source = CustomHtmlSource(config)
    val catalog = source.getPopularManga(1)
    if (catalog.mangas.isEmpty()) {
        return "Catalog responded, but no entries matched the configured listing selectors."
    }

    val mangaUpdate = source.getMangaUpdate(
        manga = catalog.mangas.first(),
        chapters = emptyList(),
        fetchDetails = true,
        fetchChapters = true,
    )
    if (mangaUpdate.chapters.isEmpty()) {
        return "Catalog and details loaded, but no chapters matched the configured chapter selectors."
    }

    val pages = source.getPageList(mangaUpdate.chapters.first())
    if (pages.isEmpty()) {
        return "Catalog and chapters loaded, but no pages matched the configured image selectors."
    }

    return "Source test passed: ${catalog.mangas.size} catalog entries, " +
        "${mangaUpdate.chapters.size} chapters, ${pages.size} pages."
}
