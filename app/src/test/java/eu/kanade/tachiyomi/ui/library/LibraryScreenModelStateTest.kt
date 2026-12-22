package eu.kanade.tachiyomi.ui.library

import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.util.concurrent.Executors

class LibraryScreenModelStateTest {

    private val categoryA = Category(1L, "A", 0L, 0L, false)
    private val categoryB = Category(2L, "B", 1L, 0L, false)
    private val sourceManager = mockk<SourceManager>(relaxed = true)

    @Test
    fun categoryItemsAreMemoizedAndRespectCategorySwitching() {
        val first = item(1L)
        val second = item(2L)
        val state = state(
            items = listOf(first, second),
            groups = mapOf(categoryA to listOf(first.id, second.id), categoryB to emptyList()),
        )

        val categoryItems = state.getItemsForCategory(categoryA)
        assertEquals(listOf(first, second), categoryItems)
        assertSame(categoryItems, state.getItemsForCategory(categoryA))
        assertEquals(emptyList<LibraryItem>(), state.getItemsForCategoryId(categoryB.id))
        assertEquals(categoryItems, state.getItemsForCategoryId(categoryA.id))
    }

    @Test
    fun copiedStateReflectsAddedRemovedMovedSortedAndUpdatedLibraryItems() {
        val first = item(1L)
        val second = item(2L)
        val removed = item(4L)
        val previous = state(
            items = listOf(first, second, removed),
            groups = mapOf(categoryA to listOf(first.id, second.id, removed.id), categoryB to emptyList()),
        )
        val updatedFirst = item(1L, unreadCount = 0L, downloadCount = 4L)
        val added = item(3L, categoryId = categoryB.id, unreadCount = 2L, downloadCount = 1L)
        val updated = previous.copy(
            libraryData = LibraryScreenModel.LibraryData(
                isInitialized = true,
                categories = listOf(categoryA, categoryB),
                favorites = listOf(second, updatedFirst, added),
            ),
            groupedFavorites = mapOf(
                categoryA to listOf(second.id),
                categoryB to listOf(added.id, updatedFirst.id),
            ),
        )

        assertEquals(listOf(added, updatedFirst), updated.getItemsForCategory(categoryB))
        assertEquals(listOf(second), updated.getItemsForCategory(categoryA))
        assertEquals(listOf(first, second, removed), previous.getItemsForCategory(categoryA))
        assertNotSame(previous.getItemsForCategory(categoryA), updated.getItemsForCategory(categoryA))
        assertEquals(0L, updated.getItemsForCategory(categoryB).last().unreadCount)
        assertEquals(4L, updated.getItemsForCategory(categoryB).last().downloadCount)
    }

    @Test
    fun categoryItemCacheSupportsLargeLibraryAndConcurrentReaders() {
        val items = (1L..2_000L).map { item(it) }
        val state = state(items, mapOf(categoryA to items.map { it.id }))
        val executor = Executors.newFixedThreadPool(8)
        try {
            val ids = items.map { it.id }
            val results = (0..31).map { index ->
                val category = if (index % 2 == 0) categoryA else categoryB
                val expected = if (index % 2 == 0) ids else ids.reversed()
                val grouped = mapOf(category to expected)
                expected to executor.submit<List<Long>> {
                    state.copy(groupedFavorites = grouped)
                        .getItemsForCategoryId(category.id)
                        .map { item -> item.id }
                }
            }
            results.forEach { (expected, future) -> assertEquals(expected, future.get()) }
            assertSame(state.getItemsForCategory(categoryA), state.getItemsForCategory(categoryA))
            assertEquals(2_000, state.getItemsForCategory(categoryA).size)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun state(
        items: List<LibraryItem>,
        groups: Map<Category, List<Long>>,
    ) = LibraryScreenModel.State(
        libraryData = LibraryScreenModel.LibraryData(
            isInitialized = true,
            categories = groups.keys.toList(),
            favorites = items,
        ),
        groupedFavorites = groups,
    )

    private fun item(
        id: Long,
        categoryId: Long = categoryA.id,
        unreadCount: Long = 3L,
        downloadCount: Long = 0L,
    ): LibraryItem {
        val manga = Manga.create().copy(id = id, ogTitle = "Manga $id")
        val libraryManga = LibraryManga(
            manga = manga,
            categories = listOf(categoryId),
            totalChapters = 10L,
            readCount = 10L - unreadCount,
            bookmarkCount = 0L,
            bookmarkReadCount = 0L,
            chapterFlags = 0L,
            latestUpload = 0L,
            chapterFetchedAt = 0L,
            lastRead = 0L,
        )
        return LibraryItem(
            libraryManga = libraryManga,
            downloadCount = downloadCount,
            unreadCount = unreadCount,
            sourceManager = sourceManager,
        )
    }
}
