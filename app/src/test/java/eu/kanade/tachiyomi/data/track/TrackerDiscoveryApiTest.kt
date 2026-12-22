package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.data.track.anilist.AnilistApi
import eu.kanade.tachiyomi.data.track.anilist.AnilistInterceptor
import eu.kanade.tachiyomi.data.track.anilist.DiscoveryCategory
import eu.kanade.tachiyomi.data.track.kitsu.KitsuApi
import eu.kanade.tachiyomi.data.track.kitsu.KitsuInterceptor
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeListApi
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeListInterceptor
import eu.kanade.tachiyomi.data.track.shikimori.ShikimoriApi
import eu.kanade.tachiyomi.data.track.shikimori.ShikimoriInterceptor
import eu.kanade.tachiyomi.network.HttpException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class TrackerDiscoveryApiTest {

    private lateinit var originalInjekt: InjektScope

    @BeforeEach
    fun setUp() {
        originalInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply {
            addSingleton(Json { ignoreUnknownKeys = true })
        }
    }

    @AfterEach
    fun tearDown() {
        Injekt = originalInjekt
    }

    @Test
    fun `AniList discovery uses the public client and maps a response`() = runBlocking {
        var request: Request? = null
        val interceptor = mockk<AnilistInterceptor>(relaxed = true)
        val api = AnilistApi(
            client = responseClient(ANILIST_RESPONSE) { request = it },
            interceptor = interceptor,
        )

        val page = api.discover(DiscoveryCategory.POPULAR, page = 2)

        verify(exactly = 0) { interceptor.intercept(any()) }
        request?.url?.encodedPath shouldBe "/"
        request?.method shouldBe "POST"
        request?.body?.let(::bodyText)?.contains("POPULARITY_DESC") shouldBe true
        request?.body?.let(::bodyText)?.contains("\"page\":2") shouldBe true
        page.hasNextPage shouldBe true
        page.items.single().manga.title shouldBe "AniList title"
        page.items.single().manga.authors shouldBe listOf("Story author")
        page.items.single().genres shouldBe listOf("Action")
    }

    @Test
    fun `AniList catalog search works without tracker login`() = runBlocking {
        var request: Request? = null
        val interceptor = mockk<AnilistInterceptor>(relaxed = true)
        val api = AnilistApi(
            client = responseClient(ANILIST_SEARCH_RESPONSE) { request = it },
            interceptor = interceptor,
        )

        val results = api.search("Solo Leveling")

        verify(exactly = 0) { interceptor.intercept(any()) }
        request?.url?.host shouldBe "graphql.anilist.co"
        request?.method shouldBe "POST"
        request?.body?.let(::bodyText)?.contains("Solo Leveling") shouldBe true
        results.single().title shouldBe "AniList search title"
    }

    @Test
    fun `MyAnimeList ranking discovery maps nullable scores genres and paging`() = runBlocking {
        var request: Request? = null
        val interceptor = mockk<MyAnimeListInterceptor>(relaxed = true)
        val api = MyAnimeListApi(
            trackId = 2L,
            client = responseClient(MAL_RESPONSE) { request = it },
            interceptor = interceptor,
        )

        val page = api.discover(DiscoveryCategory.TOP_RATED, page = 2)

        verify(exactly = 0) { interceptor.intercept(any()) }
        request?.url?.encodedPath shouldBe "/v2/manga/ranking"
        request?.url?.queryParameter("ranking_type") shouldBe "all"
        request?.url?.queryParameter("offset") shouldBe "24"
        request?.header("X-MAL-CLIENT-ID") shouldBe "2be14959235191ece14eebdc2eea0466"
        page.hasNextPage shouldBe true
        page.items.single().manga.score shouldBe -1.0
        page.items.single().alternativeTitles shouldBe listOf("English title", "日本語タイトル", "Alias")
        page.items.single().genres shouldBe listOf("Drama")
    }

    @Test
    fun `Kitsu discovery maps titles and follows the provider next link`() = runBlocking {
        var request: Request? = null
        val interceptor = mockk<KitsuInterceptor>(relaxed = true)
        val api = KitsuApi(
            client = responseClient(KITSU_RESPONSE) { request = it },
            interceptor = interceptor,
        )

        val page = api.discover(DiscoveryCategory.POPULAR, page = 2)

        verify(exactly = 0) { interceptor.intercept(any()) }
        request?.url?.encodedPath shouldBe "/api/edge/manga"
        request?.url?.queryParameter("sort") shouldBe "popularityRank"
        request?.url?.queryParameter("page[offset]") shouldBe "24"
        request?.header("Accept") shouldBe "application/vnd.api+json"
        page.hasNextPage shouldBe true
        page.items.single().manga.title shouldBe "Kitsu title"
        page.items.single().alternativeTitles shouldBe
            listOf("Kitsu title", "日本語タイトル", "Short title", "Alternative")
    }

    @Test
    fun `Kitsu catalog search works without tracker login`() = runBlocking {
        val requests = mutableListOf<Request>()
        val interceptor = mockk<KitsuInterceptor>(relaxed = true)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                requests += request
                val body = if (request.url.host == "kitsu.app") {
                    KITSU_SEARCH_KEY_RESPONSE
                } else {
                    KITSU_SEARCH_RESULTS_RESPONSE
                }
                response(request, body, 200)
            }
            .build()
        val api = KitsuApi(client, interceptor)

        val results = api.search("Solo Leveling")

        verify(exactly = 0) { interceptor.intercept(any()) }
        requests.map { it.url.host } shouldBe listOf("kitsu.app", "AWQO5J657S-dsn.algolia.net")
        requests.first().header("Authorization") shouldBe null
        requests.first().url.encodedPath shouldBe "/api/edge/algolia-keys/media/"
        requests.last().method shouldBe "POST"
        results.single().title shouldBe "Kitsu search title"
    }

    @Test
    fun `Shikimori discovery maps aliases genres scores and pagination`() = runBlocking {
        var request: Request? = null
        val interceptor = mockk<ShikimoriInterceptor>(relaxed = true)
        val api = ShikimoriApi(
            trackId = 4L,
            client = responseClient(SHIKIMORI_RESPONSE) { request = it },
            interceptor = interceptor,
        )

        val page = api.discover(DiscoveryCategory.POPULAR, page = 2)

        verify(exactly = 0) { interceptor.intercept(any()) }
        request?.url?.encodedPath shouldBe "/api/mangas"
        request?.url?.queryParameter("order") shouldBe "popularity"
        request?.url?.queryParameter("page") shouldBe "2"
        request?.header("User-Agent") shouldBe "Mekuri/${eu.kanade.tachiyomi.BuildConfig.VERSION_NAME}"
        page.hasNextPage shouldBe false
        page.items.single().manga.score shouldBe 75.0
        page.items.single().alternativeTitles shouldBe listOf("Название", "English title", "日本語タイトル", "Alias")
        page.items.single().genres shouldBe listOf("Боевик")
    }

    @Test
    fun `all catalog APIs propagate HTTP failures for provider-level graceful handling`() = runBlocking {
        val errorClient = responseClient("", code = 503)

        shouldThrow<HttpException> {
            AnilistApi(errorClient, mockk<AnilistInterceptor>(relaxed = true))
                .discover(DiscoveryCategory.POPULAR, page = 1)
        }
        shouldThrow<HttpException> {
            MyAnimeListApi(1L, errorClient, mockk<MyAnimeListInterceptor>(relaxed = true))
                .discover(DiscoveryCategory.POPULAR, page = 1)
        }
        shouldThrow<HttpException> {
            KitsuApi(errorClient, mockk<KitsuInterceptor>(relaxed = true))
                .discover(DiscoveryCategory.POPULAR, page = 1)
        }
        shouldThrow<HttpException> {
            ShikimoriApi(1L, errorClient, mockk<ShikimoriInterceptor>(relaxed = true))
                .discover(DiscoveryCategory.POPULAR, page = 1)
        }
    }

    @Test
    fun `all catalog APIs propagate transport failures for provider-level graceful handling`() = runBlocking {
        val offlineClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw IOException("offline") })
            .build()

        shouldThrow<IOException> {
            AnilistApi(offlineClient, mockk<AnilistInterceptor>(relaxed = true))
                .discover(DiscoveryCategory.POPULAR, page = 1)
        }
        shouldThrow<IOException> {
            MyAnimeListApi(1L, offlineClient, mockk<MyAnimeListInterceptor>(relaxed = true))
                .discover(DiscoveryCategory.POPULAR, page = 1)
        }
        shouldThrow<IOException> {
            KitsuApi(offlineClient, mockk<KitsuInterceptor>(relaxed = true))
                .discover(DiscoveryCategory.POPULAR, page = 1)
        }
        shouldThrow<IOException> {
            ShikimoriApi(1L, offlineClient, mockk<ShikimoriInterceptor>(relaxed = true))
                .discover(DiscoveryCategory.POPULAR, page = 1)
        }
    }

    @Test
    fun `all catalog discovery calls cancel their in-flight OkHttp call`() = runBlocking {
        val discoveries: List<suspend (OkHttpClient) -> Unit> = listOf(
            { client -> AnilistApi(client, mockk(relaxed = true)).discover(DiscoveryCategory.POPULAR, 1) },
            { client -> MyAnimeListApi(1L, client, mockk(relaxed = true)).discover(DiscoveryCategory.POPULAR, 1) },
            { client -> KitsuApi(client, mockk(relaxed = true)).discover(DiscoveryCategory.POPULAR, 1) },
            { client -> ShikimoriApi(4L, client, mockk(relaxed = true)).discover(DiscoveryCategory.POPULAR, 1) },
        )

        discoveries.forEach { discovery -> assertDiscoveryCallCancels(discovery) }
    }

    private suspend fun CoroutineScope.assertDiscoveryCallCancels(discovery: suspend (OkHttpClient) -> Unit) {
        val requestStarted = CountDownLatch(1)
        val releaseResponse = CountDownLatch(1)
        val capturedCall = AtomicReference<okhttp3.Call>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                capturedCall.set(chain.call())
                requestStarted.countDown()
                releaseResponse.await(5, TimeUnit.SECONDS)
                response(chain.request(), "{}", 200)
            }
            .build()

        val request = launch { discovery(client) }
        try {
            withContext(Dispatchers.IO) {
                requestStarted.await(5, TimeUnit.SECONDS) shouldBe true
            }
            request.cancelAndJoin()
            capturedCall.get()?.isCanceled() shouldBe true
        } finally {
            request.cancelAndJoin()
            releaseResponse.countDown()
        }
    }

    private fun responseClient(
        body: String,
        code: Int = 200,
        capture: (Request) -> Unit = {},
    ): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                capture(chain.request())
                response(chain.request(), body, code)
            }
            .build()

    private fun response(request: Request, body: String, code: Int): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code == 200) "OK" else "Server Error")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private fun bodyText(requestBody: okhttp3.RequestBody): String =
        okio.Buffer().use { buffer ->
            requestBody.writeTo(buffer)
            buffer.readUtf8()
        }

    private companion object {
        const val ANILIST_RESPONSE = """
            {"data":{"Page":{"pageInfo":{"hasNextPage":true},"media":[{
              "id":1,"title":{"userPreferred":"AniList title"},"coverImage":{"large":"cover"},
              "genres":["Action"],"staff":{"edges":[{"role":"Story","node":{"name":{"userPreferred":"Story author","full":"Story author","native":null}}}]}
            }]}}}
        """

        const val ANILIST_SEARCH_RESPONSE = """
            {"data":{"Page":{"media":[{
              "id":11,"title":{"userPreferred":"AniList search title"},"coverImage":{"large":"cover"},
              "description":null,"format":"MANGA","status":"FINISHED",
              "startDate":{"year":null,"month":null,"day":null},"chapters":null,
              "averageScore":84,"staff":{"edges":[]}
            }]}}}
        """

        const val KITSU_SEARCH_KEY_RESPONSE = """
            {"media":{"key":"public-search-key"}}
        """

        const val KITSU_SEARCH_RESULTS_RESPONSE = """
            {"hits":[{"id":12,"canonicalTitle":"Kitsu search title","chapterCount":20,
              "subtype":"manga","posterImage":null,"synopsis":"Synopsis","averageRating":82.5,
              "startDate":null,"endDate":null}]}
        """

        const val MAL_RESPONSE = """
            {"data":[{"node":{
              "id":2,"title":"MAL title","num_chapters":12,"mean":null,
              "main_picture":{"large":null,"medium":"cover"},"status":"finished",
              "media_type":"manga","start_date":null,
              "alternative_titles":{"en":"English title","ja":"日本語タイトル","synonyms":["Alias"]},
              "genres":[{"id":1,"name":"Drama"}],"authors":[]
            }}],"paging":{"next":"https://api.myanimelist.net/v2/manga/ranking?offset=48"}}
        """

        const val KITSU_RESPONSE = """
            {"data":[{"id":"3","attributes":{
              "canonicalTitle":"Kitsu title","titles":{"en":"Kitsu title","ja_jp":"日本語タイトル"},
              "abbreviatedTitles":["Short title","Alternative"],"averageRating":"82.5",
              "popularityRank":4,"subtype":"manga","status":"finished"
            }}],"links":{"next":"https://kitsu.app/api/edge/manga?page%5Boffset%5D=24"}}
        """

        const val SHIKIMORI_RESPONSE = """
            [{"id":4,"name":"Shikimori title","chapters":10,
              "image":{"preview":"/cover"},"score":7.5,"url":"/mangas/4",
              "status":"released","kind":"manga","russian":"Название",
              "english":["English title"],"japanese":["日本語タイトル"],"synonyms":["Alias"],
              "genres":[{"name":"Action","russian":"Боевик"}]
            }]
        """
    }
}
