package eu.kanade.tachiyomi.ui

// KMK -->
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.core.security.PrivacyPreferences
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibrarySort
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.FileInputStream
import java.util.Collections
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

@RunWith(AndroidJUnit4::class)
class PerformanceJourneyTest {

    @Test(timeout = 240_000)
    fun repeatedMangaDetailsBackNavigationKeepsLibraryTaskAlive() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val mangaRepository = Injekt.get<MangaRepository>()
        val basePreferences = Injekt.get<BasePreferences>()
        val privacyPreferences = Injekt.get<PrivacyPreferences>()
        val libraryPreferences = Injekt.get<LibraryPreferences>()
        val previousOnboarding = basePreferences.shownOnboardingFlow.get()
        val previousConsent = privacyPreferences.diagnosticsConsent.get()
        val previousSorting = libraryPreferences.sortingMode.get()
        val previousDisplayMode = libraryPreferences.displayMode.get()
        val runId = UUID.randomUUID().toString()
        var fixtureId: Long? = null
        val activityEvents = Collections.synchronizedList(mutableListOf<String>())
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity is MainActivity) activityEvents += "created"
            }

            override fun onActivityStarted(activity: Activity) = Unit

            override fun onActivityResumed(activity: Activity) {
                if (activity is MainActivity) activityEvents += "resumed"
            }

            override fun onActivityPaused(activity: Activity) {
                if (activity is MainActivity) activityEvents += "paused"
            }

            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) {
                if (activity is MainActivity) activityEvents += "destroyed"
            }
        }

        basePreferences.shownOnboardingFlow.set(true)
        privacyPreferences.diagnosticsConsent.set(PrivacyPreferences.CONSENT_DECLINED)
        libraryPreferences.sortingMode.set(LibrarySort.default)
        libraryPreferences.displayMode.set(LibraryDisplayMode.CompactGrid)
        val application = context.applicationContext as Application
        application.registerActivityLifecycleCallbacks(callbacks)

        try {
            runBlocking(Dispatchers.IO) {
                mangaRepository.insertNetworkManga(
                    listOf(
                        Manga.create().copy(
                            source = FIXTURE_SOURCE_ID,
                            url = "r8-nav-stress://$runId/manga",
                            favorite = true,
                            dateAdded = System.currentTimeMillis(),
                            ogTitle = "$TITLE_PREFIX-NAV-$runId",
                            initialized = true,
                        ),
                    ),
                    updateInfo = false,
                ).single().also { fixtureId = it.id }
            }

            val device = UiDevice.getInstance(instrumentation)
            val scenario = ActivityScenario.launch(MainActivity::class.java)
            try {
                device.waitForIdle()
                val fixtureTitle = "$TITLE_PREFIX-NAV-$runId"
                repeat(NAVIGATION_STRESS_REPETITIONS) { index ->
                    val fixture = device.findObject(UiSelector().text(fixtureTitle))
                    if (!fixture.waitForExists(10_000)) {
                        throw AssertionError(
                            "Fixture missing before navigation cycle $index. " +
                                navigationFailureContext(instrumentation, context, activityEvents),
                        )
                    }
                    fixture.click()
                    // The details title is identical to the tapped library item, so waiting for that
                    // text can succeed before navigation has happened. Wait for the details-only
                    // toolbar Up action before sending Back, otherwise a slow click can exit Home.
                    val detailsUp = device.findObject(UiSelector().description("Navigate up"))
                    if (!detailsUp.waitForExists(10_000)) {
                        throw AssertionError(
                            "Details toolbar did not open on navigation cycle $index. " +
                                navigationFailureContext(instrumentation, context, activityEvents),
                        )
                    }
                    device.waitForIdle()
                    device.pressBack()
                    device.waitForIdle()
                    try {
                        assertTrue("Details toolbar remained after back", detailsUp.waitUntilGone(10_000))
                        val restored = device.findObject(UiSelector().text(fixtureTitle))
                        assertTrue("Library item not restored after back", restored.waitForExists(10_000))
                    } catch (failure: Throwable) {
                        throw AssertionError(
                            "Repeated details/back navigation failed at cycle " +
                                "${index + 1}/$NAVIGATION_STRESS_REPETITIONS. " +
                                navigationFailureContext(instrumentation, context, activityEvents),
                            failure,
                        )
                    }
                    logStage("navigation_stress_cycle_complete index=${index + 1} package=${device.currentPackageName}")
                }
            } finally {
                scenario.close()
            }
        } finally {
            application.unregisterActivityLifecycleCallbacks(callbacks)
            fixtureId?.let { id -> runBlocking(Dispatchers.IO) { mangaRepository.deleteManga(id) } }
            basePreferences.shownOnboardingFlow.set(previousOnboarding)
            privacyPreferences.diagnosticsConsent.set(previousConsent)
            libraryPreferences.sortingMode.set(previousSorting)
            libraryPreferences.displayMode.set(previousDisplayMode)
        }
    }

    @Test(timeout = 900_000)
    fun populatedLibraryScrollDetailsNavigationAndResume() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val mangaRepository = Injekt.get<MangaRepository>()
        val chapterRepository = Injekt.get<ChapterRepository>()
        val basePreferences = Injekt.get<BasePreferences>()
        val privacyPreferences = Injekt.get<PrivacyPreferences>()
        val libraryPreferences = Injekt.get<LibraryPreferences>()
        val previousOnboarding = basePreferences.shownOnboardingFlow.get()
        val previousConsent = privacyPreferences.diagnosticsConsent.get()
        val previousLibrarySorting = libraryPreferences.sortingMode.get()
        val previousLibraryDisplayMode = libraryPreferences.displayMode.get()
        val runId = UUID.randomUUID().toString()
        val fixtureFiles = mutableListOf<File>()
        var fixtureIds = emptyList<Long>()
        val activityEvents = Collections.synchronizedList(mutableListOf<String>())

        basePreferences.shownOnboardingFlow.set(true)
        privacyPreferences.diagnosticsConsent.set(PrivacyPreferences.CONSENT_DECLINED)
        libraryPreferences.sortingMode.set(LibrarySort.default)
        libraryPreferences.displayMode.set(LibraryDisplayMode.CompactGrid)

        try {
            val coverUrls = createCoverFixtures(context.cacheDir, runId, fixtureFiles)
            val fixtureManga = runBlocking(Dispatchers.IO) {
                val manga = List(MANGA_COUNT) { index ->
                    Manga.create().copy(
                        source = FIXTURE_SOURCE_ID,
                        url = "r8-perf-fixture://$runId/manga/$index",
                        favorite = true,
                        dateAdded = System.currentTimeMillis() + index,
                        ogTitle = "$TITLE_PREFIX${index.toString().padStart(3, '0')}",
                        ogThumbnailUrl = coverUrls[index % coverUrls.size],
                        initialized = true,
                    )
                }
                mangaRepository.insertNetworkManga(manga, updateInfo = false).also { inserted ->
                    fixtureIds = inserted.map { it.id }
                    val chapters = inserted.flatMapIndexed { mangaIndex, item ->
                        List(CHAPTERS_PER_MANGA) { chapterIndex ->
                            Chapter.create().copy(
                                mangaId = item.id,
                                url = "r8-perf-fixture://$runId/chapter/$mangaIndex/$chapterIndex",
                                name = "Fixture manga ${mangaIndex.toString().padStart(3, '0')} chapter ${chapterIndex.toString().padStart(2, '0')}",
                                chapterNumber = chapterIndex.toDouble() + 1,
                                sourceOrder = chapterIndex.toLong(),
                                dateUpload = System.currentTimeMillis() - chapterIndex * 86_400_000L,
                            )
                        }
                    }
                    chapterRepository.addAll(chapters)
                }
            }
            assertTrue("Fixture mangas were not inserted", fixtureManga.size == MANGA_COUNT)
            val fixtureTitleSet = fixtureManga.map { it.title }.toSet()
            val libraryTitles = runBlocking(Dispatchers.IO) {
                mangaRepository.getLibraryManga().map { it.manga.title }.toSet()
            }
            assertTrue(
                "Inserted fixtures were absent from the library database",
                libraryTitles.containsAll(fixtureTitleSet),
            )
            logStage("fixtures_ready manga=${fixtureManga.size} chapters=${fixtureManga.size * CHAPTERS_PER_MANGA}")

            val device = UiDevice.getInstance(instrumentation)
            val handlerThread = HandlerThread("r8-frame-metrics").apply { start() }
            val frameSamples = Collections.synchronizedList(mutableListOf<FrameSample>())
            val droppedFrames = intArrayOf(0)
            val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropCount ->
                val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                if (duration > 0L) {
                    val deadline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        metrics.getMetric(FrameMetrics.DEADLINE).takeIf { it > 0L }
                    } else {
                        null
                    }
                    frameSamples += FrameSample(
                        totalDurationNs = duration,
                        deadlineNs = deadline,
                        unknownDelayNs = metrics.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION),
                        inputHandlingNs = metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION),
                        animationNs = metrics.getMetric(FrameMetrics.ANIMATION_DURATION),
                        layoutMeasureNs = metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION),
                        drawNs = metrics.getMetric(FrameMetrics.DRAW_DURATION),
                        syncNs = metrics.getMetric(FrameMetrics.SYNC_DURATION),
                        commandIssueNs = metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION),
                        swapBuffersNs = metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION),
                    )
                }
                synchronized(droppedFrames) { droppedFrames[0] += dropCount }
            }
            val refreshRate = FloatArray(1)
            val trackedWindows = Collections.synchronizedSet(mutableSetOf<Window>())
            val application = context.applicationContext as Application
            val frameMetricsLifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                    if (activity is MainActivity) {
                        activityEvents += "created task=${activity.taskId} root=${activity.isTaskRoot}"
                    }
                }

                override fun onActivityStarted(activity: Activity) {
                    if (activity is MainActivity) activityEvents += "started task=${activity.taskId}"
                }

                override fun onActivityResumed(activity: Activity) {
                    if (activity is MainActivity) {
                        activityEvents += "resumed task=${activity.taskId} root=${activity.isTaskRoot}"
                        if (trackedWindows.add(activity.window)) {
                            activity.window.addOnFrameMetricsAvailableListener(listener, Handler(handlerThread.looper))
                        }
                    }
                }

                override fun onActivityPaused(activity: Activity) {
                    if (activity is MainActivity) activityEvents += "paused finishing=${activity.isFinishing}"
                }

                override fun onActivityStopped(activity: Activity) {
                    if (activity is MainActivity) activityEvents += "stopped finishing=${activity.isFinishing}"
                }

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) {
                    if (activity is MainActivity) activityEvents += "destroyed finishing=${activity.isFinishing}"
                }
            }

            application.registerActivityLifecycleCallbacks(frameMetricsLifecycleCallbacks)
            val scenario = ActivityScenario.launch(MainActivity::class.java)
            logStage("main_activity_resumed")
            try {
                scenario.onActivity { activity ->
                    refreshRate[0] = activity.window.decorView.display?.refreshRate ?: 60f
                }
                device.waitForIdle()
                waitForFixture(device, activityEvents)
                val traceOnly = InstrumentationRegistry.getArguments().getString("traceOnly") == "true"
                logStage("library_visible; starting_interaction_measurements traceOnly=$traceOnly")
                flushFrameCallbacks(handlerThread)
                frameSamples.clear()
                synchronized(droppedFrames) { droppedFrames[0] = 0 }

                val phaseWallTimes = mutableMapOf<String, MutableList<Long>>()
                val phaseSamples = mutableMapOf<String, MutableList<FrameSample>>()
                val journeyStartedAt = android.os.SystemClock.elapsedRealtimeNanos()
                val x = device.displayWidth / 2
                repeat(JOURNEY_REPETITIONS) { repetition ->
                    measurePhase("library_scroll", handlerThread, frameSamples, phaseWallTimes, phaseSamples) {
                        repeat(7) {
                            device.swipe(x, device.displayHeight * 4 / 5, x, device.displayHeight / 4, 18)
                        }
                        repeat(9) {
                            device.swipe(x, device.displayHeight / 4, x, device.displayHeight * 4 / 5, 18)
                        }
                        device.waitForIdle()
                    }
                    if (device.currentPackageName != context.packageName) {
                        throw AssertionError(
                            "App left foreground during library_scroll repetition $repetition; " +
                                navigationFailureContext(instrumentation, context, activityEvents),
                        )
                    }
                    if (!traceOnly && repetition == 0) {
                        measurePhase("details", handlerThread, frameSamples, phaseWallTimes, phaseSamples) {
                            val firstTitle = waitForFixture(device, activityEvents)
                            val selectedTitle = firstTitle.text
                            val selectedMangaIndex = selectedTitle.removePrefix(TITLE_PREFIX).toIntOrNull()
                                ?: throw AssertionError("Unexpected performance fixture title: $selectedTitle")
                            val expectedDetailsChapter =
                                "Fixture manga ${selectedMangaIndex.toString().padStart(3, '0')} chapter "
                            device.waitForIdle()
                            var stableTitleBounds = firstTitle.bounds
                            var stableBoundsSamples = 0
                            repeat(10) {
                                android.os.SystemClock.sleep(100)
                                val currentTitle = device.findObject(UiSelector().text(selectedTitle))
                                if (currentTitle.waitForExists(1_000)) {
                                    val currentBounds = currentTitle.bounds
                                    if (currentBounds == stableTitleBounds) {
                                        stableBoundsSamples++
                                    } else {
                                        stableTitleBounds = currentBounds
                                        stableBoundsSamples = 0
                                    }
                                }
                            }
                            assertTrue(
                                "Library card did not settle before tap for '$selectedTitle' (bounds=$stableTitleBounds)",
                                stableBoundsSamples >= 2,
                            )
                            val clickAccepted = device.click(stableTitleBounds.centerX(), stableTitleBounds.centerY())
                            val detailsUp = device.findObject(UiSelector().description("Navigate up"))
                            val detailsChapter = device.findObject(UiSelector().textStartsWith(expectedDetailsChapter))
                            val detailsToolbarOpened = detailsUp.waitForExists(15_000)
                            val expectedChapterShown = detailsChapter.waitForExists(15_000)
                            if (!detailsToolbarOpened || !expectedChapterShown) {
                                val hierarchyFile = File(
                                    InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                                    "r8-details-open-failure.xml",
                                )
                                device.dumpWindowHierarchy(hierarchyFile)
                                val visibleTexts = Regex("""text="([^"]*)"""")
                                    .findAll(hierarchyFile.readText())
                                    .map { it.groupValues[1] }
                                    .filter(String::isNotBlank)
                                    .distinct()
                                    .take(50)
                                    .joinToString(" | ")
                                throw AssertionError(
                                    "Manga details destination did not open after tapping selectedTitle=" +
                                        "'$selectedTitle' (clickAccepted=$clickAccepted, stableBounds=$stableTitleBounds, " +
                                        "toolbarOpened=$detailsToolbarOpened, expectedChapterShown=$expectedChapterShown, " +
                                        "expectedChapterPrefix='$expectedDetailsChapter', package=${device.currentPackageName}). " +
                                        "Visible text: $visibleTexts; " +
                                        navigationFailureContext(
                                            InstrumentationRegistry.getInstrumentation(),
                                            context,
                                            activityEvents,
                                        ),
                                )
                            }
                            assertTrue("Manga details title is missing", waitForText(device, selectedTitle).exists())
                            device.swipe(x, device.displayHeight * 4 / 5, x, device.displayHeight / 3, 16)
                            device.pressBack()
                            device.waitForIdle()
                            assertTrue("Library was not restored after manga details", waitForFixture(device, activityEvents).exists())
                        }
                    }
                    if (!traceOnly) {
                        measurePhase("navigation", handlerThread, frameSamples, phaseWallTimes, phaseSamples) {
                            device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight / 3, 16)
                            device.waitForIdle()
                            tapTab(device, "Updates")
                            tapTab(device, "Browse")
                            tapTab(device, "More")
                            tapTab(device, "Library")
                            repeat(4) {
                                device.swipe(x, device.displayHeight * 4 / 5, x, device.displayHeight / 3, 16)
                            }
                            device.waitForIdle()
                        }
                        measurePhase("background_resume", handlerThread, frameSamples, phaseWallTimes, phaseSamples) {
                            device.pressHome()
                            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                            assertTrue("Launcher activity was not found", launchIntent != null)
                            launchIntent!!.addFlags(
                                android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                    android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP,
                            )
                            context.startActivity(launchIntent)
                            device.waitForIdle()
                            assertTrue("Library was not restored after background resume", waitForFixture(device, activityEvents).exists())
                        }
                        measurePhase("activity_recreation", handlerThread, frameSamples, phaseWallTimes, phaseSamples) {
                            scenario.recreate()
                            device.waitForIdle()
                            assertTrue("Library state was lost after recreation", waitForFixture(device, activityEvents).exists())
                        }
                    }
                    logStage("journey_repetition_complete index=${repetition + 1}")
                }
                flushFrameCallbacks(handlerThread)
                val elapsedMs = (android.os.SystemClock.elapsedRealtimeNanos() - journeyStartedAt) / 1_000_000
                val samples = synchronized(frameSamples) { frameSamples.toList() }
                val durations = samples.map { it.totalDurationNs }.sorted()
                assertTrue("No usable Android FrameMetrics were collected", durations.size >= MIN_FRAME_SAMPLES)
                val phaseTimings = JSONObject()
                val phaseFrameMetrics = JSONObject()
                phaseWallTimes.forEach { (name, timings) ->
                    phaseTimings.put("${name}_ms", percentile(timings, 0.50))
                    phaseFrameMetrics.put(name, summarizeFrames(phaseSamples.getValue(name), refreshRate[0]))
                }
                val frameBudgetNs = (1_000_000_000.0 / refreshRate[0]).toLong()
                val overallFrameMetrics = summarizeFrames(samples, refreshRate[0])
                val result = JSONObject()
                    .put("scenario", "populated_library_scroll_detail_navigation_background_recreate")
                    .put("phase_timings_ms", phaseTimings)
                    .put("fixture_manga_count", fixtureManga.size)
                    .put("fixture_chapter_count", fixtureManga.size * CHAPTERS_PER_MANGA)
                    .put("journey_repetitions", JOURNEY_REPETITIONS)
                    .put("phase_frame_metrics", phaseFrameMetrics)
                    .put("refresh_rate_hz", refreshRate[0].toDouble())
                    .put("frame_count", durations.size)
                    .put("frames_over_refresh_budget", durations.count { it > frameBudgetNs })
                    .put(
                        "android_deadline_sample_count",
                        overallFrameMetrics.getInt("android_deadline_sample_count"),
                    )
                    .put(
                        "frames_over_nominal_budget_within_android_deadline",
                        overallFrameMetrics.opt("frames_over_nominal_budget_within_android_deadline"),
                    )
                    .put(
                        "frames_over_nominal_budget_within_android_deadline_percent",
                        overallFrameMetrics.opt("frames_over_nominal_budget_within_android_deadline_percent"),
                    )
                    .put(
                        "frame_android_deadline_p50_ms",
                        overallFrameMetrics.opt("frame_android_deadline_p50_ms"),
                    )
                    .put(
                        "frame_android_deadline_p95_ms",
                        overallFrameMetrics.opt("frame_android_deadline_p95_ms"),
                    )
                    .put(
                        "android_deadline_janky_frames",
                        overallFrameMetrics.opt("android_deadline_janky_frames"),
                    )
                    .put(
                        "android_deadline_janky_percent",
                        overallFrameMetrics.opt("android_deadline_janky_percent"),
                    )
                    .put(
                        "frames_over_refresh_budget_percent",
                        if (durations.isEmpty()) {
                            null
                        } else {
                            durations.count { it > frameBudgetNs } * 100.0 / durations.size
                        },
                    )
                    .put("frame_p50_ms", percentileMs(durations, 0.50))
                    .put("frame_p90_ms", percentileMs(durations, 0.90))
                    .put("frame_p95_ms", percentileMs(durations, 0.95))
                    .put("frame_p99_ms", percentileMs(durations, 0.99))
                    .put("frame_max_ms", durations.lastOrNull()?.div(1_000_000.0))
                    .put("dropped_frame_metric_callbacks", synchronized(droppedFrames) { droppedFrames[0] })
                    .put("elapsed_ms", elapsedMs)
                    .put("process_pss_kb", Debug.getPss())
                    .put("native_heap_allocated_bytes", Debug.getNativeHeapAllocatedSize())
                val outputDirectory = File(context.getExternalFilesDir(null), "r8-performance").apply { mkdirs() }
                File(outputDirectory, "library-journey.json").writeText(result.toString(2))
                val encodedResult = android.util.Base64.encodeToString(
                    result.toString().toByteArray(Charsets.UTF_8),
                    android.util.Base64.NO_WRAP,
                )
                val resultId = System.nanoTime()
                val resultChunks = encodedResult.chunked(2_000)
                resultChunks.forEachIndexed { index, chunk ->
                    logStage("R8_PERF_RESULT_PART:$resultId:$index:${resultChunks.size}:$chunk")
                }
            } finally {
                application.unregisterActivityLifecycleCallbacks(frameMetricsLifecycleCallbacks)
                synchronized(trackedWindows) {
                    trackedWindows.forEach { it.removeOnFrameMetricsAvailableListener(listener) }
                    trackedWindows.clear()
                }
                scenario.close()
                handlerThread.quitSafely()
            }
        } finally {
            runBlocking(Dispatchers.IO) {
                fixtureIds.forEach { mangaId ->
                    chapterRepository.getChapterByMangaId(mangaId).map { it.id }
                        .takeIf { it.isNotEmpty() }
                        ?.let { chapterRepository.removeChaptersWithIds(it) }
                    mangaRepository.deleteManga(mangaId)
                }
            }
            fixtureFiles.forEach { it.delete() }
            basePreferences.shownOnboardingFlow.set(previousOnboarding)
            privacyPreferences.diagnosticsConsent.set(previousConsent)
            libraryPreferences.sortingMode.set(previousLibrarySorting)
            libraryPreferences.displayMode.set(previousLibraryDisplayMode)
        }
    }

    private fun createCoverFixtures(cacheDir: File, runId: String, output: MutableList<File>): List<String> {
        return List(COVER_COUNT) { index ->
            val file = File(cacheDir, "r8-perf-$runId-$index.jpg")
            val bitmap = Bitmap.createBitmap(360, 540, Bitmap.Config.RGB_565)
            bitmap.eraseColor(Color.rgb(35 + index * 7 % 180, 50 + index * 11 % 170, 65 + index * 13 % 160))
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 86, it) }
            bitmap.recycle()
            output += file
            android.net.Uri.fromFile(file).toString()
        }
    }

    private fun navigationFailureContext(
        instrumentation: android.app.Instrumentation,
        context: android.content.Context,
        activityEvents: List<String>,
    ): String {
        val processes = context.getSystemService(ActivityManager::class.java)
            .runningAppProcesses
            .orEmpty()
            .filter { it.processName == context.packageName }
            .joinToString { "${it.processName}(pid=${it.pid}, importance=${it.importance})" }
            .ifEmpty { "application process not present in ActivityManager" }
        val activities = readShellOutput(instrumentation, "dumpsys activity activities")
            .lineSequence()
            .filter { line ->
                context.packageName in line || "ResumedActivity" in line || "topResumedActivity" in line
            }
            .toList()
            .takeLast(40)
            .joinToString("\n")
            .ifEmpty { "no matching activity records" }
        val runtimeErrors = readShellOutput(
            instrumentation,
            "logcat -d -t 120 -s AndroidRuntime:E ActivityTaskManager:W ActivityManager:W WindowManager:W",
        ).takeLast(6_000)
            .ifEmpty { "no matching runtime errors in logcat" }
        val activityEventsSnapshot = synchronized(activityEvents) { activityEvents.toList() }
        return "currentPackage=${UiDevice.getInstance(instrumentation).currentPackageName}; " +
            "processes=[$processes]; activityEvents=$activityEventsSnapshot; " +
            "activityDump=[$activities]; runtimeLog=[$runtimeErrors]"
    }

    private fun readShellOutput(instrumentation: android.app.Instrumentation, command: String): String =
        runCatching {
            instrumentation.uiAutomation.executeShellCommand(command).use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).bufferedReader().use { it.readText() }
            }
        }.getOrElse { "shell command failed: ${it.javaClass.simpleName}: ${it.message}" }

    private fun waitForText(device: UiDevice, text: String) = device.findObject(UiSelector().text(text)).also {
        assertTrue("Timed out waiting for accessible text: $text", it.waitForExists(15_000))
    }

    private fun waitForFixture(device: UiDevice, activityEvents: List<String>) =
        device.findObject(UiSelector().textStartsWith(TITLE_PREFIX)).also {
            if (!it.waitForExists(15_000)) {
                val hierarchyFile = File(
                    InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                    "r8-window-hierarchy.xml",
                )
                device.dumpWindowHierarchy(hierarchyFile)
                val visibleTexts = Regex("""text="([^"]*)"""")
                    .findAll(hierarchyFile.readText())
                    .map { match -> match.groupValues[1] }
                    .filter(String::isNotBlank)
                    .distinct()
                    .take(50)
                    .joinToString(" | ")
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val context = instrumentation.targetContext
                throw AssertionError(
                    "Timed out waiting for a visible fixture manga. Visible text: $visibleTexts; " +
                        navigationFailureContext(instrumentation, context, activityEvents),
                )
            }
        }

    private fun tapTab(device: UiDevice, title: String) {
        val tab = device.findObject(UiSelector().text(title))
        if (!tab.waitForExists(10_000)) {
            val hierarchyFile = File(
                InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                "r8-window-hierarchy.xml",
            )
            device.dumpWindowHierarchy(hierarchyFile)
            val visibleTexts = Regex("""text="([^"]*)"""")
                .findAll(hierarchyFile.readText())
                .map { it.groupValues[1] }
                .filter(String::isNotBlank)
                .distinct()
                .take(50)
                .joinToString(" | ")
            throw AssertionError("Could not find bottom navigation tab $title. Visible text: $visibleTexts")
        }
        tab.click()
        device.waitForIdle()
    }

    private fun logStage(message: String) {
        android.util.Log.i("R8PerformanceJourney", message)
    }

    private fun measurePhase(
        name: String,
        handlerThread: HandlerThread,
        allSamples: MutableList<FrameSample>,
        wallTimes: MutableMap<String, MutableList<Long>>,
        phaseSamples: MutableMap<String, MutableList<FrameSample>>,
        block: () -> Unit,
    ) {
        flushFrameCallbacks(handlerThread)
        val sampleStart = synchronized(allSamples) { allSamples.size }
        val startedAt = android.os.SystemClock.elapsedRealtimeNanos()
        block()
        val elapsedMs = (android.os.SystemClock.elapsedRealtimeNanos() - startedAt) / 1_000_000
        flushFrameCallbacks(handlerThread)
        val newSamples = synchronized(allSamples) { allSamples.drop(sampleStart) }
        wallTimes.getOrPut(name) { mutableListOf() } += elapsedMs
        phaseSamples.getOrPut(name) { mutableListOf() }.addAll(newSamples)
    }

    private fun summarizeFrames(samples: List<FrameSample>, refreshRateHz: Float): JSONObject {
        val durations = samples.map { it.totalDurationNs }.sorted()
        val deadlineSamples = samples.filter { it.deadlineNs != null }
        val deadlines = deadlineSamples.mapNotNull { it.deadlineNs }.sorted()
        val jankyFrames = deadlineSamples.count { it.totalDurationNs > it.deadlineNs!! }
        val nominalBudgetNs = (1_000_000_000.0 / refreshRateHz).toLong()
        val nominalOverrunWithinDeadlineFrames = deadlineSamples.count {
            it.totalDurationNs > nominalBudgetNs && it.totalDurationNs <= it.deadlineNs!!
        }
        fun stageP95(selector: (FrameSample) -> Long) =
            percentileMs(samples.map(selector).sorted(), 0.95)

        return JSONObject()
            .put("frame_count", durations.size)
            .put("frame_p50_ms", percentileMs(durations, 0.50))
            .put("frame_p90_ms", percentileMs(durations, 0.90))
            .put("frame_p95_ms", percentileMs(durations, 0.95))
            .put("frame_p99_ms", percentileMs(durations, 0.99))
            .put("frame_android_deadline_p50_ms", percentileMs(deadlines, 0.50))
            .put("frame_android_deadline_p95_ms", percentileMs(deadlines, 0.95))
            .put("frame_unknown_delay_p95_ms", stageP95(FrameSample::unknownDelayNs))
            .put("frame_input_handling_p95_ms", stageP95(FrameSample::inputHandlingNs))
            .put("frame_animation_p95_ms", stageP95(FrameSample::animationNs))
            .put("frame_layout_measure_p95_ms", stageP95(FrameSample::layoutMeasureNs))
            .put("frame_draw_p95_ms", stageP95(FrameSample::drawNs))
            .put("frame_sync_p95_ms", stageP95(FrameSample::syncNs))
            .put("frame_command_issue_p95_ms", stageP95(FrameSample::commandIssueNs))
            .put("frame_swap_buffers_p95_ms", stageP95(FrameSample::swapBuffersNs))
            .put("frames_over_nominal_refresh_budget", durations.count { it > nominalBudgetNs })
            .put(
                "frames_over_nominal_refresh_budget_percent",
                if (durations.isEmpty()) {
                    JSONObject.NULL
                } else {
                    durations.count { it > nominalBudgetNs } * 100.0 / durations.size
                },
            )
            .put("android_deadline_sample_count", deadlineSamples.size)
            .put(
                "frames_over_nominal_budget_within_android_deadline",
                if (deadlineSamples.isEmpty()) JSONObject.NULL else nominalOverrunWithinDeadlineFrames,
            )
            .put(
                "frames_over_nominal_budget_within_android_deadline_percent",
                if (deadlineSamples.isEmpty()) {
                    JSONObject.NULL
                } else {
                    nominalOverrunWithinDeadlineFrames * 100.0 / deadlineSamples.size
                },
            )
            .put("android_deadline_janky_frames", if (deadlineSamples.isEmpty()) JSONObject.NULL else jankyFrames)
            .put(
                "android_deadline_janky_percent",
                if (deadlineSamples.isEmpty()) JSONObject.NULL else jankyFrames * 100.0 / deadlineSamples.size,
            )
    }

    private fun percentile(values: List<Long>, percentile: Double): Long {
        if (values.isEmpty()) return 0L
        val index = (ceil(values.size * percentile).toInt() - 1).coerceIn(0, values.lastIndex)
        return values.sorted()[index]
    }

    private fun flushFrameCallbacks(handlerThread: HandlerThread) {
        val flushed = CountDownLatch(1)
        Handler(handlerThread.looper).post { flushed.countDown() }
        assertTrue("Timed out waiting for frame metric callbacks", flushed.await(5, TimeUnit.SECONDS))
    }

    private fun percentileMs(values: List<Long>, percentile: Double): Double? {
        if (values.isEmpty()) return null
        val index = (ceil(values.size * percentile).toInt() - 1).coerceIn(0, values.lastIndex)
        return values[index] / 1_000_000.0
    }

    private data class FrameSample(
        val totalDurationNs: Long,
        val deadlineNs: Long?,
        val unknownDelayNs: Long,
        val inputHandlingNs: Long,
        val animationNs: Long,
        val layoutMeasureNs: Long,
        val drawNs: Long,
        val syncNs: Long,
        val commandIssueNs: Long,
        val swapBuffersNs: Long,
    )

    private companion object {
        const val MIN_FRAME_SAMPLES = 10
        const val JOURNEY_REPETITIONS = 3
        const val NAVIGATION_STRESS_REPETITIONS = 10
        const val FIXTURE_SOURCE_ID = 8_880_001L
        const val MANGA_COUNT = 160
        const val CHAPTERS_PER_MANGA = 14
        const val COVER_COUNT = 24
        const val TITLE_PREFIX = "MEKURI-PERF-MANGA-"
    }
}
// KMK <--
