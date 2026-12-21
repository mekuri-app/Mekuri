"""Regression checks for Mekuri's fork identity and safe build defaults."""

import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class ForkConfigurationTest(unittest.TestCase):
    def text(self, path):
        return (ROOT / path).read_text(encoding="utf-8")

    def test_application_and_benchmark_package(self):
        macrobenchmark = self.text("macrobenchmark/build.gradle.kts")
        self.assertIn('testInstrumentationRunnerArguments["androidx.benchmark.enabledRules"] = "Macrobenchmark,BaselineProfile"', macrobenchmark)
        build_config = self.text("app/build.gradle.kts")
        self.assertIn('applicationId = "app.mekka"', build_config)
        self.assertIn('val mekkaReleaseNumber = providers.gradleProperty("mekkaReleaseNumber").map(String::toInt).get()', build_config)
        self.assertIn('versionCode = mekkaReleaseNumber', build_config)
        self.assertIn('versionName = "0.1.$mekkaReleaseNumber"', build_config)
        for name in ("StartupBenchmark.kt", "BaselineProfileGenerator.kt"):
            source = self.text(f"macrobenchmark/src/main/java/tachiyomi/macrobenchmark/{name}")
            self.assertIn('packageName = "app.mekka.benchmark"', source)

    def test_r8_version_identity_uses_one_release_number_across_channels(self):
        self.assertIn("mekkaReleaseNumber=8", self.text("gradle.properties"))
        build_config = self.text("app/build.gradle.kts")
        self.assertIn('versionNameSuffix = "${debug.versionNameSuffix}-benchmark"', build_config)
        self.assertIn('versionNameSuffix = debug.versionNameSuffix', build_config)
        about = self.text("app/src/main/java/eu/kanade/presentation/more/settings/screen/about/AboutScreen.kt")
        self.assertIn('"Beta v${BuildConfig.VERSION_NAME.substringBefore(\'-\')}"', about)
        release = self.text(".github/workflows/mekka-release.yml")
        self.assertIn(' -PmekkaReleaseNumber="${RELEASE_TAG#r}"', release)
        ci = self.text(".github/workflows/mekka-ci.yml")
        self.assertIn("assembleDebug assemblePreview", ci)
        self.assertIn("verify-preview-identity.py", ci)
        identity_check = self.text(".github/scripts/verify-preview-identity.py")
        self.assertIn('package_name != "app.mekka.beta"', identity_check)
        self.assertIn('version_code != "8"', identity_check)
        self.assertIn('"0.1.8"', identity_check)
        changelog = self.text("CHANGELOG.md")
        self.assertIn("## [r8] - 2026-12-16", changelog)
        self.assertIn("Beta v${BuildConfig.VERSION_NAME.substringBefore('-')}", about)

    def test_app_label(self):
        root = ET.parse(ROOT / "app/src/main/res/values/strings.xml").getroot()
        self.assertEqual(root.find("string[@name='app_name']").text, "Mekuri")

    def test_diagnostics_are_opt_in_private_and_manual_reports_are_explicit(self):
        privacy = self.text("core/common/src/main/kotlin/eu/kanade/tachiyomi/core/security/PrivacyPreferences.kt")
        recorder = self.text("app/src/main/java/eu/kanade/tachiyomi/diagnostics/DiagnosticRecorder.kt")
        network_listener = self.text("core/common/src/main/kotlin/eu/kanade/tachiyomi/network/DiagnosticNetworkEventListener.kt")
        report = self.text("app/src/main/java/eu/kanade/tachiyomi/diagnostics/DiagnosticReportGenerator.kt")
        consent_dialog = self.text("app/src/main/java/eu/kanade/presentation/more/onboarding/DiagnosticsConsentDialog.kt")
        settings = self.text("app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsDiagnosticsScreen.kt")
        self.assertIn('getBoolean("mekuri_diagnostics_enabled", false)', privacy)
        self.assertIn("CONSENT_UNDECIDED = 0", privacy)
        self.assertIn("events.clear()", recorder)
        self.assertIn('deleteRecursively()', recorder)
        self.assertIn('if (!enabled || !isCategoryEnabled', recorder)
        self.assertIn("call.isCanceled", network_listener)
        self.assertNotIn("request.url", network_listener)
        self.assertNotIn("response.request.url", network_listener)
        self.assertIn("getHistoricalProcessExitReasons", report)
        self.assertIn("diagnostics_consent_details", consent_dialog)
        self.assertIn("diagnostics_report_generate", settings)
        self.assertIn("diagnostics_upload_unconfigured", settings)

    def test_startup_trace_marks_main_thread_migration_wait_and_ready_state(self):
        migrator = self.text("app/src/main/java/mihon/core/migration/Migrator.kt")
        activity = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt")
        self.assertIn('Trace.beginSection("Mekuri.Migration.await")', migrator)
        self.assertIn('"Mekuri.Migration.WaitComplete durationMs=$durationMs"', migrator)
        self.assertIn("System.nanoTime()", migrator)
        migration_jobs = self.text("app/src/main/java/mihon/core/migration/MigrationJobFactory.kt")
        self.assertIn('"Mekuri.Migration.Step.${migration.version}"', migration_jobs)
        self.assertIn('"Mekuri.Migration.StepComplete version=${migration.version} durationMs=$durationMs"', migration_jobs)
        self.assertIn("System.nanoTime()", migration_jobs)
        self.assertIn('"Mekuri.Migration.Step.%"', self.text("macrobenchmark/src/main/java/tachiyomi/macrobenchmark/StartupBenchmark.kt"))
        self.assertIn('Trace.beginSection("Mekuri.MainInterfaceReady")', activity)
        self.assertIn('"Mekuri.MainInterfaceReady uptimeMs=${SystemClock.elapsedRealtime()}"', activity)
        self.assertIn('Trace.beginSection("Mekuri.TimeToMainInterfaceReady")', activity)
        self.assertIn('Trace.beginSection("Mekuri.Application.onCreate")', self.text("app/src/main/java/eu/kanade/tachiyomi/App.kt"))
        self.assertIn('Trace.beginSection("Mekuri.Extensions.load")', self.text("app/src/main/java/eu/kanade/tachiyomi/extension/ExtensionManager.kt"))

    def test_splash_starts_dark_branded_without_extending_exit_time(self):
        activity = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt")
        self.assertIn("val launchColor = Color.rgb(8, 9, 11)", activity)
        self.assertIn("ValueAnimator.ofArgb(launchColor, brandColor)", activity)
        self.assertIn("SPLASH_EXIT_ANIM_DURATION = 200L", activity)
        self.assertIn("Build.VERSION.SDK_INT >= Build.VERSION_CODES.S", activity)
        self.assertIn("logoAnim.start()", activity)
        self.assertIn("@drawable/ic_komikku", self.text("app/src/main/res/drawable/ic_splash.xml"))
        splash_theme = self.text("app/src/main/res/values/themes.xml")
        self.assertIn('<item name="android:windowLightStatusBar">false</item>', splash_theme)
        self.assertIn('android:windowLightNavigationBar" tools:targetApi="o_mr1">false', splash_theme)
        for path in (
            "presentation-core/src/main/res/values/colors.xml",
            "presentation-core/src/main/res/values-night/colors.xml",
        ):
            self.assertIn('<color name="splash">#FF08090B</color>', self.text(path))

    def test_splash_background_is_user_configurable(self):
        prefs = self.text("app/src/main/java/eu/kanade/domain/ui/UiPreferences.kt")
        activity = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt")
        settings = self.text("app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsAppearanceScreen.kt")
        self.assertIn('preferenceStore.getEnum(\n        "pref_splash_appearance",\n        SplashAppearance.DARK', prefs)
        self.assertIn('preferenceStore.getInt("pref_splash_color"', prefs)
        for mode in ("AUTO", "DARK", "LIGHT", "CUSTOM"):
            self.assertIn(f"SplashAppearance.{mode}", activity)
        self.assertIn("pref_splash_appearance", settings)
        self.assertIn("SplashBackgroundColorPickerScreen", settings)

    def test_launcher_variants_use_mekuri_mark(self):
        ns = {"android": "http://schemas.android.com/apk/res/android"}
        foregrounds = []
        for variant in ("main", "debug", "beta"):
            path = ROOT / f"app/src/{variant}/res/drawable/ic_launcher_foreground.xml"
            root = ET.parse(path).getroot()
            foregrounds.append(root.find("path").get(f"{{{ns['android']}}}pathData"))
        self.assertEqual(len(set(foregrounds)), 1)
        self.assertTrue(foregrounds[0].startswith("M58.71,79.32"))

    def test_vector_variants_share_the_new_mark_and_keep_colors(self):
        ns = "{http://schemas.android.com/apk/res/android}"
        files = [
            *(f"app/src/{variant}/res/drawable/ic_launcher_foreground.xml" for variant in ("main", "debug", "beta")),
            "app/src/main/res/drawable/ic_launcher_monochrome.xml",
            "app/src/main/res/drawable/ic_komikku.xml",
            "app/src/main/res/drawable/ic_komikku_dark.xml",
        ]
        paths = []
        colors = []
        for filename in files:
            path = ET.parse(ROOT / filename).getroot().find("path")
            paths.append(path.get(f"{ns}pathData"))
            colors.append(path.get(f"{ns}fillColor"))
        self.assertEqual(len(set(paths)), 1)
        self.assertTrue(paths[0].startswith("M58.71,79.32"))
        self.assertEqual(colors, ["#FFFFFFFF"] * 5 + ["#FF263A75"])

    def test_custom_sources_are_declarative_bounded_and_host_isolated(self):
        config = self.text("app/src/main/java/eu/kanade/tachiyomi/source/custom/CustomSourceConfig.kt")
        runtime = self.text("app/src/main/java/eu/kanade/tachiyomi/source/custom/CustomHtmlSource.kt")
        address_policy = self.text("app/src/main/java/eu/kanade/tachiyomi/source/custom/InternetAddressPolicy.kt")
        manager = self.text("app/src/main/java/eu/kanade/tachiyomi/source/AndroidSourceManager.kt")
        screen = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/custom/CustomSourceManagerScreen.kt")
        import_validation = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/custom/CustomSourceImport.kt")
        self.assertIn("declarative HTML source definition", config)
        self.assertIn("followRedirects(false)", runtime)
        self.assertIn("CookieJar.NO_COOKIES", runtime)
        self.assertIn("Proxy.NO_PROXY", runtime)
        self.assertIn("isPublicInternetAddress", address_policy)
        self.assertIn("secondWord <= 0x01ff", address_policy)
        self.assertIn("isSixToFour", address_policy)
        self.assertIn("OkHttpClient.Builder()", runtime)
        self.assertNotIn("network.client.newBuilder()", runtime)
        self.assertIn("Dns { hostname -> resolvePublicHost(hostname) }", runtime)
        self.assertIn("MAX_HTML_BYTES = 5 * 1024 * 1024", runtime)
        self.assertIn("MAX_HOST_LENGTH = 253", config)
        self.assertIn("MAX_ALLOWED_IMAGE_HOSTS = 8", config)
        self.assertIn("MAX_DEFINITIONS_JSON_CHARS", config)
        self.assertIn("MAX_CONCURRENT_REQUESTS = 2", runtime)
        self.assertIn("MIN_REQUEST_INTERVAL_MS = 1_000L", runtime)
        self.assertIn("customSourceDefinitions.changes()", manager)
        self.assertIn("MAX_DEFINITIONS_JSON_CHARS", manager)
        self.assertIn("MAX_SOURCE_COUNT", manager)
        self.assertIn("customSources.filter { it.enabled }", manager)
        self.assertIn("val enabled: Boolean = true", config)
        self.assertIn("config.copy(enabled = enabled)", screen)
        self.assertIn("testCustomSource(config)", screen)
        self.assertIn("source.getPopularManga(1)", screen)
        self.assertIn("source.getMangaUpdate(", screen)
        self.assertIn("source.getPageList(mangaUpdate.chapters.first())", screen)
        selector_analyzer = self.text("app/src/main/java/eu/kanade/tachiyomi/source/custom/CustomSourceSelectorAnalyzer.kt")
        self.assertIn("CustomSourceSelectorAnalyzer.analyze(fetchDocument(url))", runtime)
        self.assertIn("MAX_CANDIDATES = 80", selector_analyzer)
        self.assertIn("safeIdentifier", selector_analyzer)
        self.assertIn("excludedTags", selector_analyzer)
        self.assertIn("SelectorConfigField", screen)
        self.assertIn("target.apply(config, candidate.selector)", screen)
        self.assertIn("autoDetectCatalog(samplePageUrl)", screen)
        self.assertIn("showAdvancedFields", screen)
        self.assertIn("custom_source_builder_advanced_mode", screen)
        self.assertIn("CustomSourceBuilderMode.entries", screen)
        self.assertIn("CustomSourceBuilderMode.MANUAL", screen)
        self.assertIn("custom_source_builder_mode_automatic_summary", screen)
        self.assertIn("custom_source_mode_hybrid_summary", screen)
        self.assertIn("CustomSourceAutoAnalyzer.analyze(fetchDocument(url))", runtime)
        self.assertIn("autoDetectDetails(detailSamplePageUrl)", screen)
        self.assertIn("autoDetectChapterList(detailSamplePageUrl)", screen)
        self.assertIn("autoDetectReaderPages(readerSamplePageUrl)", screen)
        page_analyzer = self.text("app/src/main/java/eu/kanade/tachiyomi/source/custom/CustomSourcePageAnalyzer.kt")
        self.assertIn("CustomSourcePageAnalyzer.analyzeDetails(fetchDocument(url))", runtime)
        self.assertIn("CustomSourcePageAnalyzer.analyzeChapterList(fetchDocument(url))", runtime)
        self.assertIn("CustomSourcePageAnalyzer.analyzeReaderPages(fetchDocument(url))", runtime)
        self.assertIn("pageImageAttribute", page_analyzer)
        auto_analyzer = self.text("app/src/main/java/eu/kanade/tachiyomi/source/custom/CustomSourceAutoAnalyzer.kt")
        self.assertIn("MIN_MATCHING_CARDS = 2", auto_analyzer)
        self.assertIn("custom_source_auto_detect_success", self.text("i18n-kmk/src/commonMain/moko-resources/base/strings.xml"))
        self.assertIn("enabled = permissionConfirmed && !isAnalyzing", screen)
        self.assertIn("custom_source_selector_pick_title", self.text("i18n-kmk/src/commonMain/moko-resources/base/strings.xml"))
        visual_preview = self.text("app/src/main/java/eu/kanade/tachiyomi/source/custom/CustomSourceVisualPreview.kt")
        visual_picker = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/custom/CustomSourceVisualPicker.kt")
        self.assertIn("CustomSourceVisualPreview.render(fetchDocument(url))", runtime)
        self.assertIn("connect-src 'none'", visual_preview)
        self.assertIn("script-src 'unsafe-inline'", visual_preview)
        self.assertIn("blockNetworkLoads = true", visual_picker)
        self.assertIn("allowFileAccess = false", visual_picker)
        self.assertIn("removeJavascriptInterface", visual_picker)
        self.assertIn("custom_source_visual_pick_help", screen)
        self.assertIn("decodeFromJsonElement", screen)
        self.assertIn("permissionConfirmed", screen)
        self.assertIn("enabled = errors.isEmpty() && permissionConfirmed", screen)
        self.assertIn("importPermissionConfirmed", screen)
        self.assertIn("pendingImport = incoming", screen)
        self.assertIn("mergeCustomSourceDefinitions(definitions, incoming)", screen)
        self.assertIn("incomingIds.size == incomingIds.toSet().size", import_validation)
        self.assertIn("MAX_IMPORT_BYTES = 1 * 1024 * 1024", screen)
        self.assertIn("JavaScript", self.text("i18n-kmk/src/commonMain/moko-resources/base/strings.xml"))

    def test_download_worker_does_not_busy_spin(self):
        worker = self.text("app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadJob.kt")
        self.assertIn("import kotlinx.coroutines.delay", worker)
        self.assertIn("if (active) delay(1_000)", worker)

    def test_download_progress_waits_for_pages_without_polling(self):
        download = self.text("app/src/main/java/eu/kanade/tachiyomi/data/download/model/Download.kt")
        queue = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/download/DownloadQueueScreenModel.kt")
        self.assertIn("MutableStateFlow<List<Page>?>(null)", download)
        self.assertIn("suspend fun awaitPages(): List<Page>", download)
        self.assertIn("val progressFlows = awaitPages().map(Page::progressFlow)", download)
        self.assertIn("download.awaitPages().map { it.progressFlow }", queue)
        self.assertNotIn("while (pages == null)", download)
        self.assertNotIn("while (download.pages == null)", queue)

    def test_download_storage_failures_are_recoverable_and_cached_streams_close(self):
        downloader = self.text("app/src/main/java/eu/kanade/tachiyomi/data/download/Downloader.kt")
        self.assertIn("mangaDir.createDirectory(chapterDirname + TMP_DIR_SUFFIX) ?: run", downloader)
        self.assertNotIn("mangaDir.createDirectory(chapterDirname + TMP_DIR_SUFFIX)!!", downloader)
        self.assertIn("finally {\n                response.close()", downloader)
        self.assertIn("ImageUtil.findImageType { cacheFile.inputStream() }", downloader)
        self.assertIn("storage_failed_to_create_file", downloader)
        self.assertIn("download_cached_image_invalid", downloader)
        self.assertIn("download_failed_to_finalize", downloader)
        self.assertIn("if (!tmpDir.renameTo(chapterDirname))", downloader)
        self.assertIn("distinctBy { it.chapter.id }", downloader)
        self.assertIn("queuedChapterIds.add(it.chapter.id)", downloader)
        page_loader = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/reader/loader/DownloadPageLoader.kt")
        self.assertIn("downloaded_page_unavailable", page_loader)
        self.assertNotIn("openInputStream(page.uri ?: Uri.EMPTY)!!", page_loader)
        manager = self.text("app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadManager.kt")
        self.assertNotIn("runBlocking", manager)
        self.assertIn("downloader.startDownloadNow(chapterId, ::startDownloads)", manager)
        self.assertIn("startNowMutex.withLock", downloader)
        store = self.text("app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadStore.kt")
        restore = store.split("fun restore(): List<Download>", 1)[1].split("/**\n     * Converts", 1)[0]
        self.assertIn("survive this restore attempt", restore)
        self.assertNotIn("clear()", restore)
        self.assertIn("suspend fun restore()", store)
        self.assertNotIn("runBlocking", store)
        self.assertIn("scope.launchIO {\n            addAllToQueue(store.restore())", downloader)
        download_cache = self.text("app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadCache.kt")
        renewal = download_cache.split("private fun renewCache(", 1)[1].split("private fun getSources()", 1)[0]
        completion = renewal.split("invokeOnCompletion", 1)[1]
        self.assertIn("_isInitializing.value = false", completion)
        self.assertIn("exception !is CancellationException -> {\n                        lastRenew = 0L", completion)
        self.assertNotIn("_isInitializing.emit(false)", renewal)
        self.assertNotIn("dir.name!!", renewal)
        self.assertNotIn("it.name!!", renewal)
        self.assertIn("combine(extensionManager.isInitialized, sourceManager.isInitialized)", download_cache)
        self.assertIn(".drop(1)\n            .filter { it }\n            .onEach { invalidateCache() }", download_cache)

    def test_reader_gesture_events_are_recycled_and_pan_handles_unavailable_animation(self):
        gesture = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/GestureDetectorWithLongTap.kt")
        self.assertIn("private fun recycleLastDownEvent()", gesture)
        self.assertIn("recycleLastDownEvent()", gesture)
        self.assertNotIn("lastDownEvent!!", gesture)
        image_view = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/ReaderPageImageView.kt")
        self.assertIn("view.animateCenter(target) ?: return", image_view)
        self.assertNotIn("animateCenter(target)!!", image_view)
        reader = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt")
        reading_mode = reader.split("fun setMangaReadingMode(readingMode: ReadingMode)", 1)[1].split("/**", 1)[0]
        self.assertIn("viewModelScope.launchIO", reading_mode)
        self.assertNotIn("runBlocking", reading_mode)

    def test_double_page_merge_releases_bitmaps_and_runs_android_regressions(self):
        image_util = self.text("core/common/src/main/kotlin/tachiyomi/core/common/util/system/ImageUtil.kt")
        merge = image_util.split("fun mergeBitmaps(", 1)[1].split("// SY <--", 1)[0]
        self.assertIn("finally", merge)
        self.assertIn("imageBitmap.recycle()", merge)
        self.assertIn("imageBitmap2.recycle()", merge)
        self.assertIn("result?.takeIf", merge)
        test = self.text("app/src/androidTest/java/eu/kanade/tachiyomi/util/DoublePageMergeMemoryTest.kt")
        self.assertIn("failedMergeStillRecyclesSourceBitmaps", test)
        self.assertIn("mergeEncodesImageAndRecyclesAllIntermediateBitmaps", test)
        diagnostics = self.text(".github/scripts/run-startup-diagnostics.sh")
        self.assertIn(":app:connectedDebugAndroidTest", diagnostics)

    def test_archive_reader_memory_loading_is_lazy_and_scoped(self):
        loader = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/reader/loader/ArchivePageLoader.kt")
        self.assertIn("CoroutineScope(SupervisorJob() + Dispatchers.IO)", loader)
        self.assertIn("val imageBytesDeferred by lazy", loader)
        self.assertNotIn("CoroutineScope(Dispatchers.IO).async", loader)
        self.assertIn("scope.cancel()", loader)
        self.assertNotIn("imageBytes?.copyOf()", loader)
        self.assertIn("forEachIndexed { index, entry ->", loader)
        self.assertIn('entry.name.substringAfterLast("/")', loader)
        self.assertIn("context.externalCacheDir ?: context.cacheDir", loader)

    def test_bulk_favorite_remote_updates_are_bounded(self):
        screen_model = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/BulkFavoriteScreenModel.kt")
        self.assertIn("remoteUpdatePermits = Semaphore(2)", screen_model)
        self.assertEqual(screen_model.count("remoteUpdatePermits.withPermit"), 2)
        self.assertNotIn("Should have throttle here", screen_model)

    def test_source_backed_trackers_search_installed_catalogs(self):
        helper = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/TrackSourceSearch.kt")
        self.assertIn("source.getSearchManga(1, normalizedQuery, source.getFilterList())", helper)
        self.assertIn("MAX_TRACK_SEARCH_RESULTS_PER_SOURCE = 50", helper)
        self.assertIn("catch (e: CancellationException)", helper)
        for tracker in ("komga/Komga.kt", "kavita/Kavita.kt", "suwayomi/Suwayomi.kt"):
            source = self.text(f"app/src/main/java/eu/kanade/tachiyomi/data/track/{tracker}")
            self.assertIn("searchTrackSourceCatalogs(", source)
            self.assertNotIn('TODO("Not yet implemented', source)
        suwayomi = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/suwayomi/Suwayomi.kt")
        self.assertIn("remote_id = mangaId", suwayomi)

    def test_discover_has_categorized_anilist_feed_and_source_route(self):
        api = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/anilist/AnilistApi.kt")
        categories = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/anilist/DiscoveryCategory.kt")
        screen = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/discover/MangaDiscoveryScreen.kt")
        browse = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/SourcesTab.kt")
        for category in ("TRENDING", "POPULAR", "TOP_RATED", "LATEST", "RECENTLY_UPDATED", "HIDDEN_GEMS", "GENRE"):
            self.assertIn(category, categories)
        self.assertIn("isAdult: false", api)
        self.assertIn("format_not_in: [NOVEL]", api)
        self.assertIn('put("page", page.coerceAtLeast(1))', api)
        self.assertIn("pageInfo.hasNextPage", api)
        self.assertIn("hasNextPage", screen)
        self.assertIn("discover_load_more", screen)
        self.assertIn("GENRE_NAME_PATTERN", api)
        self.assertIn("searchAliases = aliases", screen)
        self.assertIn("searchAuthors = authors", screen)
        self.assertIn("onFindInSources(alias, emptyList(), unified.authors + unified.artists)", screen)
        self.assertIn("TrackerCatalogSearchScreen(item.manga.title)", screen)
        self.assertIn("failedProviders.map { providerLabel(it) }.joinToString()", screen)
        self.assertIn('"Discovery request failed for ${provider.id}"', screen)
        self.assertIn("discover_compare_catalogs", screen)
        source_search = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/SearchScreenModel.kt")
        self.assertIn("fallbackSearchQueries(query)", source_search)
        self.assertIn("MAX_SEARCH_QUERIES_PER_SOURCE = 4", source_search)
        self.assertIn("MAX_AUTHOR_SEARCH_QUERIES_PER_SOURCE = 1", source_search)
        self.assertIn("if (matches.isNotEmpty()) break", source_search)
        self.assertIn("matchesAuthorSearchQuery(manga.author, manga.artist, authorQuery)", source_search)
        global_search_model = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/GlobalSearchScreenModel.kt")
        self.assertIn("aliasesForInitialQuery(aliasQuery, searchAliases, query)", global_search_model)
        self.assertIn("aliasesForInitialQuery(aliasQuery, searchAuthors, query)", global_search_model)
        self.assertIn("matchesAuthorSearchQuery", global_search_model)
        self.assertTrue((ROOT / "app/src/test/java/eu/kanade/tachiyomi/ui/browse/source/globalsearch/GlobalSearchScreenModelTest.kt").exists())
        self.assertIn("MangaDiscoveryScreen()", browse)
        self.assertIn("DiscoveryCategory.supportedBy(it)", screen)
        self.assertIn("trackerManager.discover(provider, category, page, genre)", screen)
        for provider_call in (
            "DiscoveryProvider.ANILIST -> aniList.discover",
            "DiscoveryProvider.MY_ANIME_LIST -> myAnimeList.discover",
            "DiscoveryProvider.KITSU -> kitsu.discover",
            "DiscoveryProvider.SHIKIMORI -> shikimori.discover",
        ):
            self.assertIn(provider_call, screen)
        self.assertIn("DiscoveryProvider.MY_ANIME_LIST -> listOf(POPULAR, TOP_RATED)", categories)
        self.assertNotIn("myAnimeListLoggedIn", screen)
        self.assertNotIn("SettingsTrackingScreen", screen)
        kitsu_api = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/kitsu/KitsuApi.kt")
        mal_api = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/myanimelist/MyAnimeListApi.kt")
        shikimori_api = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/shikimori/ShikimoriApi.kt")
        self.assertIn("parseAs<KitsuDiscoveryResponse>()", kitsu_api)
        kitsu_discover = kitsu_api.split("suspend fun discover", 1)[1].split("suspend fun getMangaDetails", 1)[0]
        self.assertIn(".toHttpUrl().newBuilder()", kitsu_discover)
        self.assertIn("parseAs<MALSearchResult>()", mal_api)
        self.assertIn("parseAs<List<SMManga>>()", shikimori_api)
        shikimori_discover = shikimori_api.split("suspend fun discover", 1)[1].split("suspend fun getMangaDetails", 1)[0]
        self.assertIn(".toHttpUrl().newBuilder()", shikimori_discover)
        mal_discover = mal_api.split("suspend fun discover", 1)[1].split("suspend fun getMangaDetails", 1)[0]
        self.assertIn('"X-MAL-CLIENT-ID", CLIENT_ID', mal_discover)
        self.assertIn(".toHttpUrl().newBuilder()", mal_discover)
        self.assertIn("client.newCall(", mal_discover)
        self.assertNotIn("authClient.newCall", mal_discover)
        self.assertIn("DISCOVERY_PAGE_SIZE = 24", api)
        discovery_dto = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/anilist/dto/ALDiscovery.kt")
        self.assertIn("val startDate: ALFuzzyDate? = null", discovery_dto)
        self.assertIn("item.startDate?.asDateString().orEmpty()", api)
        shikimori_dto = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/shikimori/dto/SMManga.kt")
        self.assertIn("val airedOn: String? = null", shikimori_dto)
        self.assertIn("val english: List<String>? = null", shikimori_dto)
        self.assertIn("val japanese: List<String>? = null", shikimori_dto)
        self.assertIn("manga.english.orEmpty() + manga.japanese.orEmpty()", shikimori_api)
        mal_api = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/myanimelist/MyAnimeListApi.kt")
        self.assertIn("alternative_titles,genres,authors", mal_api)
        self.assertIn("manga.genres.map { it.name.trim() }", mal_api)
        mal_dto = self.text("app/src/main/java/eu/kanade/tachiyomi/data/track/myanimelist/dto/MALManga.kt")
        self.assertIn("val mean: Double? = null", mal_dto)
        self.assertIn("score = searchItem.mean ?: -1.0", mal_api)
        self.assertIn("alternative_titles,genres,authors{first_name,last_name}", mal_api)
        self.assertIn("manga.alternativeTitles", mal_api)
        self.assertIn("val alternativeTitles: MALAlternativeTitles? = null", mal_dto)
        self.assertTrue((ROOT / "app/src/test/java/eu/kanade/tachiyomi/data/track/TrackerDiscoveryDtoTest.kt").exists())
        self.assertTrue((ROOT / "app/src/test/java/eu/kanade/tachiyomi/data/track/DiscoveryCategoryTest.kt").exists())

    def test_extension_updates_are_bounded_cancellable_and_release_terminal_state(self):
        installer = self.text("app/src/main/java/eu/kanade/tachiyomi/extension/util/ExtensionInstaller.kt")
        self.assertIn("Semaphore(MAX_CONCURRENT_DOWNLOADS)", installer)
        self.assertIn("MAX_CONCURRENT_DOWNLOADS = 2", installer)
        self.assertIn("val call = httpClient.newCall(request)", installer)
        self.assertIn("call.awaitSuccess()", installer)
        self.assertIn("currentCoroutineContext().ensureActive()", installer)
        self.assertIn("catch (e: CancellationException)", installer)
        self.assertIn("activeJobs.remove(pkgName, job)", installer)
        self.assertIn("activeSteps.remove(downloadId, step)", installer)
        self.assertIn("activeSteps[downloadId]?.value = InstallStep.Idle", installer)
        self.assertIn("synchronized(activeJobs)", installer)
        self.assertIn("simultaneous install taps must not", installer)
        self.assertIn("invokeOnCompletion(onCancelling = true)", installer)
        self.assertIn("activeJobs[pkgName] !== currentJob", installer)
        self.assertIn("UUID.randomUUID()", installer)
        screen_model = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/extension/ExtensionsScreenModel.kt")
        update_all = screen_model.split("fun updateAllExtensions()", 1)[1].split("fun installExtension", 1)[0]
        self.assertIn("distinctBy { it.pkgName to it.signatureHash }", update_all)
        self.assertIn("forEach(::updateExtension)", update_all)
        self.assertIn("takeWhile { installStep -> !installStep.isCompleted() }", screen_model)
        refresh = screen_model.split("fun findAvailableExtensions()", 1)[1].split("fun trustExtension", 1)[0]
        self.assertIn("extensionRefreshMutex.tryLock()", refresh)
        self.assertIn("extensionRefreshMutex.unlock()", refresh)
        self.assertNotIn("delay(1.seconds)", refresh)

    def test_discovery_provider_preferences_filter_and_order_catalog_search(self):
        preferences = self.text("app/src/main/java/eu/kanade/domain/ui/UiPreferences.kt")
        self.assertIn('getStringSet(\n        "pref_discovery_providers"', preferences)
        self.assertIn('getString(\n        "pref_default_discovery_provider"', preferences)
        settings = self.text("app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsBrowseScreen.kt")
        self.assertIn("MultiSelectListPreference(\n                        preference = uiPreferences.discoveryProviders", settings)
        self.assertIn("defaultDiscoveryProvider.set(", settings)
        self.assertIn("if (selected.isEmpty())", settings)
        screen = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/trackersearch/TrackerCatalogSearchScreen.kt")
        self.assertIn("provider in enabledProviders", screen)
        self.assertIn("results = null\n                                isLoading = it.isNotBlank()", screen)
        self.assertIn("mutableStateOf(initialQuery.isNotBlank())", screen)
        self.assertIn("provider == defaultProvider", screen)
        self.assertIn("import tachiyomi.presentation.core.util.collectAsState", screen)
        search_helper = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/trackersearch/TrackerCatalogSearch.kt")
        self.assertIn("searchTrackerCatalogs(supportedTrackers, query, myAnimeListLoggedIn)", screen)
        self.assertIn("catch (e: CancellationException)", search_helper)
        self.assertIn("catch (e: Exception)", search_helper)
        self.assertIn("Tracker catalog search failed for ${tracker.name}", search_helper)
        self.assertIn("TrackerCatalogResult(tracker, emptyList(), failed = true)", search_helper)
        self.assertIn("needsLogin = true", search_helper)
        self.assertTrue((ROOT / "app/src/test/java/eu/kanade/tachiyomi/ui/browse/trackersearch/TrackerCatalogSearchTest.kt").exists())
        self.assertIn("isLoggedInFlow.collectAsState", screen)
        self.assertIn("SettingsTrackingScreen", screen)
        self.assertIn("tracker_catalog_login_required", screen)
        self.assertIn("tracker_catalog_provider_failed", screen)
        self.assertIn("retryNonce++", screen)
        self.assertIn("unifyCatalogMatches(", screen)
        catalog_result = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/trackersearch/TrackerCatalogResult.kt")
        self.assertIn("return normalized.ifBlank", catalog_result)
        self.assertIn("getOrPut(normalizeCatalogTitle(hit.match.title))", catalog_result)
        self.assertIn("group.none { it.providerId == hit.providerId }", catalog_result)
        self.assertIn("alternativeTitles = matchingEntries", catalog_result)
        self.assertIn("preferred.providerId}:${preferred.match.remote_id}", catalog_result)
        self.assertIn("group.providerNames.joinToString", screen)
        self.assertNotIn("catch (_: Throwable)", screen)

    def test_tracker_catalog_results_route_to_configured_manga_sources(self):
        screen = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/trackersearch/TrackerCatalogSearchScreen.kt")
        self.assertIn("GlobalSearchScreen(", screen)
        self.assertIn("searchAliases = group.alternativeTitles", screen)
        self.assertIn("searchAuthors = match.authors + match.artists", screen)
        self.assertIn("context.openInBrowser(match.tracking_url)", screen)
        for provider in ("aniList", "myAnimeList", "kitsu", "shikimori"):
            self.assertIn(f"trackerManager.{provider}", screen)
        self.assertNotIn("loggedInTrackers()", screen)

    def test_launcher_aliases_offer_persistent_icon_choices(self):
        manifest = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
        ns = "{http://schemas.android.com/apk/res/android}"
        aliases = {
            alias.get(f"{ns}name"): alias
            for alias in manifest.find("application").findall("activity-alias")
        }
        expected = {
            ".ui.main.MainActivityDefaultIcon": "@mipmap/ic_launcher",
            ".ui.main.MainActivityInkIcon": "@mipmap/ic_launcher_ink",
            ".ui.main.MainActivityPaperIcon": "@mipmap/ic_launcher_paper",
        }
        self.assertEqual(set(aliases), set(expected))
        self.assertEqual(sum(alias.get(f"{ns}enabled") == "true" for alias in aliases.values()), 1)
        for name, icon in expected.items():
            self.assertEqual(aliases[name].get(f"{ns}icon"), icon)
            self.assertIsNotNone(aliases[name].find("intent-filter"))
        manager = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/main/AppIconManager.kt")
        for icon in ("DEFAULT", "INK", "PAPER"):
            self.assertIn(f"AppIcon.{icon}", manager)
        self.assertIn("pref_app_icon", self.text("app/src/main/java/eu/kanade/domain/ui/UiPreferences.kt"))
        self.assertIn("AppIconManager.apply(context, it)", self.text("app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsAppearanceScreen.kt"))
        manager = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/main/AppIconManager.kt")
        self.assertIn("if (enabledStatesMatch) return", manager)
        self.assertIn("Reconcile launcher state with the saved preference", self.text("app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt"))

    def test_about_screen_and_in_app_icons_use_mekuri(self):
        source = self.text("app/src/main/java/eu/kanade/presentation/more/settings/screen/about/AboutScreen.kt")
        self.assertIn("https://github.com/mekuri-app/Mekuri", source)
        self.assertIn('"Beta v${BuildConfig.VERSION_NAME.substringBefore(\'-\')}"', source)
        self.assertNotIn('"Beta r${BuildConfig.COMMIT_COUNT}"', source)
        self.assertNotIn("https://komikku-app.github.io/privacy/", source)
        ns = "{http://schemas.android.com/apk/res/android}"
        for name in ("ic_komikku.xml", "ic_komikku_dark.xml"):
            root = ET.parse(ROOT / f"app/src/main/res/drawable/{name}").getroot()
            self.assertTrue(root.find("path").get(f"{ns}pathData").startswith("M58.71,79.32"))

    def test_release_signing_produces_all_supported_apk_names(self):
        signing = self.text(".github/scripts/sign-release-apks.sh")
        self.assertIn("for abi in arm64-v8a x86_64 universal armeabi-v7a x86; do", signing)
        self.assertIn('Mekuri-$abi-$tag.apk', signing)
        verifier = self.text(".github/scripts/verify-apk-contents.py")
        for abi in ("arm64-v8a", "x86_64", "universal", "armeabi-v7a", "x86"):
            self.assertIn(f'"{abi}"', verifier)
        release = self.text(".github/workflows/mekka-release.yml")
        self.assertIn("${{ runner.temp }}/mekka-release/*.apk", release)
        ci = self.text(".github/workflows/mekka-ci.yml")
        self.assertIn("x86_64-release-install-smoke:", ci)
        self.assertIn("x86-32-release-install-smoke:", ci)
        x86_64_job = ci.split("x86_64-release-install-smoke:", 1)[1].split("x86-32-release-install-smoke:", 1)[0]
        self.assertIn("arch: x86_64", x86_64_job)
        self.assertIn("arm64-v8a x86_64 universal", x86_64_job)
        self.assertIn("x86 universal", ci)
        self.assertIn('"arm64-v8a"', verifier)

    def test_updater_targets_mekka_not_upstream(self):
        source = self.text("app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateChecker.kt")
        self.assertNotIn('"komikku-app/komikku', source)
        self.assertIn('"mekuri-app/Mekuri"', source)
        config = self.text("gradle/build-logic/src/main/kotlin/mihon/gradle/BuildConfig.kt")
        self.assertIn('enableUpdater: Boolean = project.hasProperty("enable-updater")', config)
        self.assertIn('includeTelemetry: Boolean = project.hasProperty("include-telemetry")', config)

    def test_mekka_workflows_are_safe_and_r6_audit_remains_available(self):
        active = ROOT / ".github/workflows"
        self.assertEqual(
            sorted(p.name for p in active.glob("*.yml")),
            ["mekka-ci.yml", "mekka-release.yml", "r6-production-apk-audit.yml"],
        )
        r6_audit = self.text(".github/workflows/r6-production-apk-audit.yml")
        self.assertIn("default: r6", r6_audit)
        self.assertIn("audit-production-apks-on-emulator.sh", r6_audit)
        workflow = self.text(".github/workflows/mekka-ci.yml")
        self.assertNotIn("-Pinclude-telemetry", workflow)
        self.assertNotIn("-Penable-updater", workflow)
        self.assertNotIn("secrets.", workflow)
        self.assertNotIn("sign-android-release", workflow)
        self.assertIn("./gradlew assembleDebug", workflow)
        self.assertIn("emulator-startup-smoke.sh", workflow)
        self.assertIn("startup-benchmark:", workflow)
        self.assertIn("R7 vs R8 startup diagnostics (Android 14 emulator)", workflow)
        self.assertIn('script: bash "$GITHUB_WORKSPACE/.github/scripts/run-r7-r8-startup-comparison.sh"', workflow)
        self.assertNotIn('script: bash "$GITHUB_WORKSPACE/.github/scripts/run-startup-benchmarks.sh"', workflow)
        diagnostics_script = self.text(".github/scripts/run-startup-diagnostics.sh")
        comparison_script = self.text(".github/scripts/run-r7-r8-startup-comparison.sh")
        self.assertIn("connectedDebugAndroidTest", comparison_script)
        self.assertIn("git worktree add --detach", comparison_script)
        self.assertIn("compare_startup_diagnostics.py", comparison_script)
        self.assertIn("analyze-perfetto-traces.sh", comparison_script)
        self.assertIn("perfetto-analysis/summary.md", comparison_script)
        trace_analysis = self.text(".github/scripts/analyze-perfetto-traces.sh")
        self.assertIn("62c848fba22e66fb870e2832f697ba0a6a7ce91305b2b16454dadf20051d8e10", trace_analysis)
        self.assertIn("actual_frame_timeline_slice", trace_analysis)
        self.assertIn("App Deadline Missed", trace_analysis)
        self.assertIn("timeline.layer_name GLOB '*mekka*'", trace_analysis)
        self.assertIn("Buffer Stuffing", trace_analysis)
        self.assertIn("r7-r8-comparison/$version/scroll-trace", trace_analysis)
        self.assertIn("frame-process-summary", trace_analysis)
        self.assertIn('output_root="$repo_root/macrobenchmark/build/startup-diagnostics"', comparison_script)
        self.assertIn("thread_cpu_ms", trace_analysis)
        self.assertIn("graphics-sync-slices", trace_analysis)
        self.assertIn("compare_populated_journey.py", comparison_script)
        self.assertIn("PerformanceJourneyTest.kt", comparison_script)
        self.assertIn('androidTestImplementation("androidx.test:runner:1.6.2")', comparison_script)
        self.assertIn("libs.androidx.test.runner", self.text("app/build.gradle.kts"))
        self.assertIn("frames_over_refresh_budget_percent", self.text("app/src/androidTest/java/eu/kanade/tachiyomi/ui/PerformanceJourneyTest.kt"))
        self.assertIn("adb shell am start -W", diagnostics_script)
        self.assertIn("atrace --list_categories", diagnostics_script)
        self.assertIn("app input sched freq idle binder_driver dalvik disk database", diagnostics_script)
        self.assertIn("atrace --async_start", diagnostics_script)
        self.assertIn("dumpsys meminfo", diagnostics_script)
        self.assertIn("dumpsys gfxinfo", diagnostics_script)
        self.assertIn("Mekuri\\.Migration\\.(StepComplete|WaitComplete)", diagnostics_script)
        self.assertIn("KEYCODE_HOME", diagnostics_script)
        self.assertIn("input tap", diagnostics_script)
        self.assertIn('MEKURI_EMIT_GITHUB_NOTICES="${MEKURI_EMIT_GITHUB_NOTICES:-1}" python3 .github/scripts/summarize_startup_diagnostics.py', diagnostics_script)
        self.assertIn("MEKURI_EMIT_GITHUB_NOTICES=0", comparison_script)
        summary_script = self.text(".github/scripts/summarize_startup_diagnostics.py")
        self.assertIn('os.environ.get("MEKURI_EMIT_GITHUB_NOTICES") == "1"', summary_script)
        self.assertNotIn('os.environ.get("GITHUB_ACTIONS")', summary_script)
        self.assertIn("Mekuri-startup-diagnostics-${{ github.sha }}", workflow)
        benchmark_script = self.text(".github/scripts/run-startup-benchmarks.sh")
        self.assertIn(":macrobenchmark:connectedBenchmarkAndroidTest", benchmark_script)
        self.assertIn("tachiyomi.macrobenchmark.ColdStartupBenchmark cold", benchmark_script)
        self.assertIn("tachiyomi.macrobenchmark.WarmStartupBenchmark warm", benchmark_script)
        self.assertIn("inspect_startup_benchmark_run.py", benchmark_script)
        self.assertIn("androidx.benchmark.output.enable=true", benchmark_script)
        self.assertIn("runner-managed copies", benchmark_script)
        startup_benchmark = self.text("macrobenchmark/src/main/java/tachiyomi/macrobenchmark/StartupBenchmark.kt")
        self.assertIn("StartupTimingMetric()", startup_benchmark)
        self.assertIn("Mekuri.TimeToMainInterfaceReady", startup_benchmark)
        self.assertIn("Mekuri.Application.onCreate", startup_benchmark)
        self.assertIn("Mekuri.Migration.await", startup_benchmark)
        self.assertIn("Mekuri.Extensions.load", startup_benchmark)
        self.assertIn("Mekuri.CoverMetadata.load", startup_benchmark)
        self.assertIn("FrameTimingMetric()", startup_benchmark)
        self.assertIn("MemoryUsageMetric(mode = MemoryUsageMetric.Mode.Max)", startup_benchmark)
        release = self.text(".github/workflows/mekka-release.yml")
        self.assertIn('Mekka-universal-$previous.apk', release)
        self.assertIn('Mekuri-universal-$previous.apk', release)


if __name__ == "__main__":
    unittest.main()
