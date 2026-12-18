package eu.kanade.tachiyomi.ui.browse.source.custom

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import eu.kanade.tachiyomi.source.custom.CustomSourceAutoDetection
import eu.kanade.tachiyomi.source.custom.CustomSourceConfig
import eu.kanade.tachiyomi.source.custom.CustomSourceSelectorCandidate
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

private enum class CustomSourceBuilderMode {
    AUTOMATIC,
    MANUAL,
    HYBRID,
}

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
        var builderMode by remember(initial) { mutableStateOf(CustomSourceBuilderMode.HYBRID) }
        var saveError by remember(initial) { mutableStateOf<String?>(null) }
        var samplePageUrl by remember(initial) {
            mutableStateOf(
                initial.popularPath
                    .replace("{page}", "1")
                    .replace("{query}", "sample"),
            )
        }
        var detailSamplePageUrl by remember(initial) { mutableStateOf("") }
        var readerSamplePageUrl by remember(initial) { mutableStateOf("") }
        var isAnalyzingPageFields by remember(initial) { mutableStateOf(false) }
        var pageAnalysisStatus by remember(initial) { mutableStateOf<String?>(null) }
        var selectorTarget by remember(initial) { mutableStateOf<SelectorTarget?>(null) }
        var selectorCandidates by remember(initial) { mutableStateOf<List<CustomSourceSelectorCandidate>>(emptyList()) }
        var selectorApplied by remember(initial) { mutableStateOf(false) }
        var isAnalyzing by remember(initial) { mutableStateOf(false) }
        var analysisError by remember(initial) { mutableStateOf<String?>(null) }
        var isAutoDetecting by remember(initial) { mutableStateOf(false) }
        var autoDetection by remember(initial) { mutableStateOf<CustomSourceAutoDetection?>(null) }
        var noAutoDetection by remember(initial) { mutableStateOf(false) }
        var autoDetectionError by remember(initial) { mutableStateOf<String?>(null) }
        var showAdvancedFields by remember(initial) { mutableStateOf(false) }
        var visualPreviewHtml by remember(initial) { mutableStateOf<String?>(null) }
        var isLoadingVisualPreview by remember(initial) { mutableStateOf(false) }
        var showVisualPreview by remember(initial) { mutableStateOf(false) }
        var visualSelection by remember(initial) { mutableStateOf<VisualSelectorResult?>(null) }
        var visualError by remember(initial) { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val invalidVisualSelectorMessage = stringResource(KMR.strings.custom_source_visual_invalid)
        val noDetailDetectionMessage = stringResource(KMR.strings.custom_source_detail_detection_none)
        val detailDetectionSuccessMessage = stringResource(KMR.strings.custom_source_detail_detection_success)
        val noChapterDetectionMessage = stringResource(KMR.strings.custom_source_chapter_detection_none)
        val chapterDetectionSuccessMessage = stringResource(KMR.strings.custom_source_chapter_detection_success)
        val noReaderDetectionMessage = stringResource(KMR.strings.custom_source_reader_detection_none)
        val readerDetectionSuccessMessage = stringResource(KMR.strings.custom_source_reader_detection_success)
        val detailDetectionFailureMessage = stringResource(KMR.strings.custom_source_detail_detection_failed)
        val chapterDetectionFailureMessage = stringResource(KMR.strings.custom_source_chapter_detection_failed)
        val readerDetectionFailureMessage = stringResource(KMR.strings.custom_source_reader_detection_failed)
        val errors = remember(config) { config.validate() }

        fun clearPagePreview() {
            selectorCandidates = emptyList()
            analysisError = null
            autoDetection = null
            noAutoDetection = false
            autoDetectionError = null
            visualPreviewHtml = null
            showVisualPreview = false
            visualSelection = null
            visualError = null
        }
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
                    Text(
                        stringResource(KMR.strings.custom_source_builder_mode_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    CustomSourceBuilderMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { builderMode = mode },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = builderMode == mode, onClick = { builderMode = mode })
                            Text(
                                stringResource(
                                    when (mode) {
                                        CustomSourceBuilderMode.AUTOMATIC -> KMR.strings.custom_source_builder_mode_automatic
                                        CustomSourceBuilderMode.MANUAL -> KMR.strings.custom_source_builder_mode_manual
                                        CustomSourceBuilderMode.HYBRID -> KMR.strings.custom_source_mode_hybrid
                                    },
                                ),
                            )
                        }
                    }
                    Text(
                        stringResource(
                            when (builderMode) {
                                CustomSourceBuilderMode.AUTOMATIC -> KMR.strings.custom_source_builder_mode_automatic_summary
                                CustomSourceBuilderMode.MANUAL -> KMR.strings.custom_source_builder_mode_manual_summary
                                CustomSourceBuilderMode.HYBRID -> KMR.strings.custom_source_mode_hybrid_summary
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row {
                        Checkbox(checked = permissionConfirmed, onCheckedChange = { permissionConfirmed = it })
                        Text(
                            text = stringResource(KMR.strings.custom_source_permission_confirm),
                            modifier = Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    ConfigField(KMR.strings.custom_source_sample_page_url, samplePageUrl) {
                        samplePageUrl = it
                        clearPagePreview()
                    }
                    Text(
                        stringResource(KMR.strings.custom_source_selector_url_help),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (selectorApplied) {
                        Text(
                            stringResource(KMR.strings.custom_source_selector_selected),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (builderMode != CustomSourceBuilderMode.MANUAL) {
                        Button(
                            enabled = permissionConfirmed && !isAutoDetecting && config.baseUrl.isNotBlank() && samplePageUrl.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    isAutoDetecting = true
                                    autoDetection = null
                                    noAutoDetection = false
                                    autoDetectionError = null
                                    try {
                                        val result = CustomHtmlSource(config).autoDetectCatalog(samplePageUrl)
                                        autoDetection = result
                                        noAutoDetection = result == null
                                        if (result != null) {
                                            config = config.copy(
                                                mangaListSelector = result.mangaListSelector,
                                                mangaTitleSelector = result.mangaTitleSelector,
                                                mangaUrlSelector = result.mangaUrlSelector,
                                                mangaCoverSelector = result.mangaCoverSelector ?: config.mangaCoverSelector,
                                                mangaCoverAttribute = result.mangaCoverAttribute ?: config.mangaCoverAttribute,
                                                nextPageSelector = result.nextPageSelector ?: config.nextPageSelector,
                                            )
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        autoDetectionError = e.message ?: "Catalog detection failed. Check the sample page and try again."
                                    } finally {
                                        isAutoDetecting = false
                                    }
                                }
                            },
                        ) {
                            Text(
                                stringResource(
                                    if (isAutoDetecting) {
                                        KMR.strings.custom_source_auto_detecting
                                    } else {
                                        KMR.strings.custom_source_auto_detect_catalog
                                    },
                                ),
                            )
                        }
                        autoDetection?.let { detection ->
                            Text(
                                stringResource(
                                    KMR.strings.custom_source_auto_detect_success,
                                    detection.matchingCards,
                                    detection.detectedSelectorCount,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (noAutoDetection) {
                            Text(
                                stringResource(KMR.strings.custom_source_auto_detect_none),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        autoDetectionError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    ConfigField(KMR.strings.custom_source_name, config.name) { config = config.copy(name = it) }
                    ConfigField(KMR.strings.custom_source_language, config.lang) { config = config.copy(lang = it) }
                    ConfigField(KMR.strings.custom_source_base_url, config.baseUrl) {
                        config = config.copy(baseUrl = it)
                        clearPagePreview()
                    }
                    ConfigField(KMR.strings.custom_source_popular_path, config.popularPath) { config = config.copy(popularPath = it) }
                    ConfigField(KMR.strings.custom_source_search_path, config.searchPath) { config = config.copy(searchPath = it) }
                    ConfigField(KMR.strings.custom_source_latest_path, config.latestPath) { config = config.copy(latestPath = it) }
                    SelectorConfigField(
                        label = KMR.strings.custom_source_manga_list_selector,
                        value = config.mangaListSelector,
                        onValueChange = { config = config.copy(mangaListSelector = it) },
                        onPick = { selectorTarget = SelectorTarget.MANGA_LIST },
                    )
                    SelectorConfigField(
                        label = KMR.strings.custom_source_manga_title_selector,
                        value = config.mangaTitleSelector,
                        onValueChange = { config = config.copy(mangaTitleSelector = it) },
                        onPick = { selectorTarget = SelectorTarget.MANGA_TITLE },
                    )
                    SelectorConfigField(
                        label = KMR.strings.custom_source_manga_url_selector,
                        value = config.mangaUrlSelector,
                        onValueChange = { config = config.copy(mangaUrlSelector = it) },
                        onPick = { selectorTarget = SelectorTarget.MANGA_URL },
                    )
                    SelectorConfigField(
                        label = KMR.strings.custom_source_cover_selector,
                        value = config.mangaCoverSelector,
                        onValueChange = { config = config.copy(mangaCoverSelector = it) },
                        onPick = { selectorTarget = SelectorTarget.COVER },
                    )
                    ConfigField(KMR.strings.custom_source_cover_attribute, config.mangaCoverAttribute) { config = config.copy(mangaCoverAttribute = it) }
                    SelectorConfigField(
                        label = KMR.strings.custom_source_next_selector,
                        value = config.nextPageSelector,
                        onValueChange = { config = config.copy(nextPageSelector = it) },
                        onPick = { selectorTarget = SelectorTarget.NEXT_PAGE },
                    )
                    TextButton(onClick = { showAdvancedFields = !showAdvancedFields }) {
                        Text(
                            stringResource(
                                if (showAdvancedFields) {
                                    KMR.strings.custom_source_builder_basic_mode
                                } else {
                                    KMR.strings.custom_source_builder_advanced_mode
                                },
                            ),
                        )
                    }
                    if (showAdvancedFields) {
                        ConfigField(KMR.strings.custom_source_detail_sample_url, detailSamplePageUrl) {
                            detailSamplePageUrl = it
                            pageAnalysisStatus = null
                        }
                        Button(
                            enabled = permissionConfirmed && !isAnalyzingPageFields && detailSamplePageUrl.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    isAnalyzingPageFields = true
                                    pageAnalysisStatus = null
                                    try {
                                        val result = CustomHtmlSource(config).autoDetectDetails(detailSamplePageUrl)
                                        if (result == null) {
                                            pageAnalysisStatus = noDetailDetectionMessage
                                        } else {
                                            config = config.copy(
                                                detailTitleSelector = result.detailTitleSelector ?: config.detailTitleSelector,
                                                descriptionSelector = result.descriptionSelector ?: config.descriptionSelector,
                                                authorSelector = result.authorSelector ?: config.authorSelector,
                                                artistSelector = result.artistSelector ?: config.artistSelector,
                                                genreSelector = result.genreSelector ?: config.genreSelector,
                                            )
                                            pageAnalysisStatus = detailDetectionSuccessMessage
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        pageAnalysisStatus = e.message ?: detailDetectionFailureMessage
                                    } finally {
                                        isAnalyzingPageFields = false
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(KMR.strings.custom_source_auto_detect_details))
                        }
                        Button(
                            enabled = permissionConfirmed && !isAnalyzingPageFields && detailSamplePageUrl.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    isAnalyzingPageFields = true
                                    pageAnalysisStatus = null
                                    try {
                                        val result = CustomHtmlSource(config).autoDetectChapterList(detailSamplePageUrl)
                                        if (result == null) {
                                            pageAnalysisStatus = noChapterDetectionMessage
                                        } else {
                                            config = config.copy(
                                                chapterListSelector = result.chapterListSelector,
                                                chapterTitleSelector = result.chapterTitleSelector,
                                                chapterUrlSelector = result.chapterUrlSelector,
                                            )
                                            pageAnalysisStatus = chapterDetectionSuccessMessage
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        pageAnalysisStatus = e.message ?: chapterDetectionFailureMessage
                                    } finally {
                                        isAnalyzingPageFields = false
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(KMR.strings.custom_source_auto_detect_chapters))
                        }
                        ConfigField(KMR.strings.custom_source_reader_sample_url, readerSamplePageUrl) {
                            readerSamplePageUrl = it
                            pageAnalysisStatus = null
                        }
                        Button(
                            enabled = permissionConfirmed && !isAnalyzingPageFields && readerSamplePageUrl.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    isAnalyzingPageFields = true
                                    pageAnalysisStatus = null
                                    try {
                                        val result = CustomHtmlSource(config).autoDetectReaderPages(readerSamplePageUrl)
                                        if (result == null) {
                                            pageAnalysisStatus = noReaderDetectionMessage
                                        } else {
                                            config = config.copy(
                                                pageImageSelector = result.pageImageSelector,
                                                pageImageAttribute = result.pageImageAttribute,
                                            )
                                            pageAnalysisStatus = readerDetectionSuccessMessage
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        pageAnalysisStatus = e.message ?: readerDetectionFailureMessage
                                    } finally {
                                        isAnalyzingPageFields = false
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(KMR.strings.custom_source_auto_detect_reader_pages))
                        }
                        pageAnalysisStatus?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                        SelectorConfigField(
                            label = KMR.strings.custom_source_details_title_selector,
                            value = config.detailTitleSelector,
                            onValueChange = { config = config.copy(detailTitleSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.DETAIL_TITLE },
                        )
                        SelectorConfigField(
                            label = KMR.strings.custom_source_description_selector,
                            value = config.descriptionSelector,
                            onValueChange = { config = config.copy(descriptionSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.DESCRIPTION },
                        )
                        SelectorConfigField(
                            label = KMR.strings.custom_source_author_selector,
                            value = config.authorSelector,
                            onValueChange = { config = config.copy(authorSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.AUTHOR },
                        )
                        SelectorConfigField(
                            label = KMR.strings.custom_source_artist_selector,
                            value = config.artistSelector,
                            onValueChange = { config = config.copy(artistSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.ARTIST },
                        )
                        SelectorConfigField(
                            label = KMR.strings.custom_source_genre_selector,
                            value = config.genreSelector,
                            onValueChange = { config = config.copy(genreSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.GENRE },
                        )
                        SelectorConfigField(
                            label = KMR.strings.custom_source_chapter_list_selector,
                            value = config.chapterListSelector,
                            onValueChange = { config = config.copy(chapterListSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.CHAPTER_LIST },
                        )
                        SelectorConfigField(
                            label = KMR.strings.custom_source_chapter_title_selector,
                            value = config.chapterTitleSelector,
                            onValueChange = { config = config.copy(chapterTitleSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.CHAPTER_TITLE },
                        )
                        SelectorConfigField(
                            label = KMR.strings.custom_source_chapter_url_selector,
                            value = config.chapterUrlSelector,
                            onValueChange = { config = config.copy(chapterUrlSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.CHAPTER_URL },
                        )
                        SelectorConfigField(
                            label = KMR.strings.custom_source_page_image_selector,
                            value = config.pageImageSelector,
                            onValueChange = { config = config.copy(pageImageSelector = it) },
                            onPick = { selectorTarget = SelectorTarget.PAGE_IMAGE },
                        )
                        ConfigField(KMR.strings.custom_source_page_image_attribute, config.pageImageAttribute) {
                            config = config.copy(pageImageAttribute = it)
                        }
                        ConfigField(KMR.strings.custom_source_image_hosts, config.allowedImageHosts.joinToString(",")) {
                            config = config.copy(allowedImageHosts = it.split(',').map(String::trim).filter(String::isNotBlank).toSet())
                        }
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

        selectorTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { selectorTarget = null },
                title = {
                    Text(
                        stringResource(KMR.strings.custom_source_selector_pick_title) +
                            " · " + stringResource(target.label),
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = samplePageUrl,
                            onValueChange = {
                                samplePageUrl = it
                                clearPagePreview()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(KMR.strings.custom_source_sample_page_url)) },
                            singleLine = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(
                                modifier = Modifier.weight(1f),
                                enabled = permissionConfirmed && !isAnalyzing && !isLoadingVisualPreview &&
                                    config.baseUrl.isNotBlank() && samplePageUrl.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        isAnalyzing = true
                                        analysisError = null
                                        showVisualPreview = false
                                        visualPreviewHtml = null
                                        visualSelection = null
                                        visualError = null
                                        selectorCandidates = emptyList()
                                        try {
                                            selectorCandidates = CustomHtmlSource(config).analyzeSelectors(samplePageUrl)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            analysisError = e.message ?: "Page analysis failed. Check the URL and try again."
                                        } finally {
                                            isAnalyzing = false
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    stringResource(
                                        if (isAnalyzing) KMR.strings.custom_source_analyzing else KMR.strings.custom_source_analyze_page,
                                    ),
                                )
                            }
                            TextButton(
                                enabled = permissionConfirmed && !isAnalyzing && !isLoadingVisualPreview &&
                                    config.baseUrl.isNotBlank() && samplePageUrl.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        isLoadingVisualPreview = true
                                        visualError = null
                                        visualSelection = null
                                        selectorCandidates = emptyList()
                                        showVisualPreview = false
                                        visualPreviewHtml = null
                                        try {
                                            visualPreviewHtml = CustomHtmlSource(config).fetchVisualPreview(samplePageUrl)
                                            showVisualPreview = true
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            visualError = e.message ?: "Page preview failed. Check the URL and try again."
                                        } finally {
                                            isLoadingVisualPreview = false
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    stringResource(
                                        if (isLoadingVisualPreview) {
                                            KMR.strings.custom_source_visual_loading
                                        } else {
                                            KMR.strings.custom_source_visual_open
                                        },
                                    ),
                                )
                            }
                        }
                        if (showVisualPreview && visualPreviewHtml != null) {
                            Text(
                                stringResource(KMR.strings.custom_source_visual_pick_help),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            CustomSourceVisualPicker(
                                html = visualPreviewHtml!!,
                                contentDescription = stringResource(KMR.strings.custom_source_visual_accessibility),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 300.dp),
                                onSelected = { result ->
                                    visualSelection = result.takeIf { it.selector.isNotBlank() }
                                    visualError = if (result.selector.isBlank()) invalidVisualSelectorMessage else null
                                },
                            )
                            visualError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                            visualSelection?.let { selected ->
                                Text(selected.selector, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(
                                        KMR.strings.custom_source_selector_match_count,
                                        selected.matchCount,
                                        selected.tagName,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Button(
                                    onClick = {
                                        config = target.apply(config, selected.selector)
                                        selectorApplied = true
                                        selectorTarget = null
                                        showVisualPreview = false
                                        visualSelection = null
                                    },
                                ) {
                                    Text(stringResource(KMR.strings.custom_source_visual_apply))
                                }
                            }
                        }
                        if (!showVisualPreview) {
                            analysisError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                            visualError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (
                            !showVisualPreview &&
                            selectorCandidates.isEmpty() &&
                            !isAnalyzing &&
                            !isLoadingVisualPreview &&
                            analysisError == null &&
                            visualError == null
                        ) {
                            Text(
                                stringResource(KMR.strings.custom_source_selector_empty),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (!showVisualPreview) {
                            LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                                items(selectorCandidates, key = { it.selector }) { candidate ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                config = target.apply(config, candidate.selector)
                                                selectorApplied = true
                                                selectorTarget = null
                                                analysisError = null
                                            },
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(candidate.selector, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                stringResource(
                                                    KMR.strings.custom_source_selector_match_count,
                                                    candidate.matchCount,
                                                    candidate.tagName,
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                            if (candidate.sampleText.isNotBlank()) {
                                                Text(candidate.sampleText, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { selectorTarget = null }) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                    }
                },
            )
        }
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

    @Composable
    private fun SelectorConfigField(
        label: StringResource,
        value: String,
        onValueChange: (String) -> Unit,
        onPick: () -> Unit,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(label)) },
                singleLine = true,
            )
            TextButton(onClick = onPick) {
                Text(stringResource(KMR.strings.custom_source_pick_selector))
            }
        }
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

private enum class SelectorTarget(val label: StringResource) {
    MANGA_LIST(KMR.strings.custom_source_manga_list_selector),
    MANGA_TITLE(KMR.strings.custom_source_manga_title_selector),
    MANGA_URL(KMR.strings.custom_source_manga_url_selector),
    COVER(KMR.strings.custom_source_cover_selector),
    NEXT_PAGE(KMR.strings.custom_source_next_selector),
    DETAIL_TITLE(KMR.strings.custom_source_details_title_selector),
    DESCRIPTION(KMR.strings.custom_source_description_selector),
    AUTHOR(KMR.strings.custom_source_author_selector),
    ARTIST(KMR.strings.custom_source_artist_selector),
    GENRE(KMR.strings.custom_source_genre_selector),
    CHAPTER_LIST(KMR.strings.custom_source_chapter_list_selector),
    CHAPTER_TITLE(KMR.strings.custom_source_chapter_title_selector),
    CHAPTER_URL(KMR.strings.custom_source_chapter_url_selector),
    PAGE_IMAGE(KMR.strings.custom_source_page_image_selector),
    ;

    fun apply(config: CustomSourceConfig, selector: String): CustomSourceConfig = when (this) {
        MANGA_LIST -> config.copy(mangaListSelector = selector)
        MANGA_TITLE -> config.copy(mangaTitleSelector = selector)
        MANGA_URL -> config.copy(mangaUrlSelector = selector)
        COVER -> config.copy(mangaCoverSelector = selector)
        NEXT_PAGE -> config.copy(nextPageSelector = selector)
        DETAIL_TITLE -> config.copy(detailTitleSelector = selector)
        DESCRIPTION -> config.copy(descriptionSelector = selector)
        AUTHOR -> config.copy(authorSelector = selector)
        ARTIST -> config.copy(artistSelector = selector)
        GENRE -> config.copy(genreSelector = selector)
        CHAPTER_LIST -> config.copy(chapterListSelector = selector)
        CHAPTER_TITLE -> config.copy(chapterTitleSelector = selector)
        CHAPTER_URL -> config.copy(chapterUrlSelector = selector)
        PAGE_IMAGE -> config.copy(pageImageSelector = selector)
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
