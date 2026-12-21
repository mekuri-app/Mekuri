package eu.kanade.tachiyomi.ui.library

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category.Companion.UNCATEGORIZED_ID

class LibraryCategoryFilterTest {

    @Test
    fun `uncategorized manga only matches when no categories are included`() {
        matchesLibraryCategoryFilter(
            mangaCategories = listOf(UNCATEGORIZED_ID),
            includedCategories = emptySet(),
            excludedCategories = setOf(UNCATEGORIZED_ID, 4L),
        ) shouldBe true

        matchesLibraryCategoryFilter(
            mangaCategories = emptyList(),
            includedCategories = setOf(4L),
            excludedCategories = emptySet(),
        ) shouldBe false
    }

    @Test
    fun `included categories must all match and excluded categories always reject`() {
        matchesLibraryCategoryFilter(
            mangaCategories = listOf(UNCATEGORIZED_ID, 4L, 8L),
            includedCategories = setOf(4L, 8L),
            excludedCategories = emptySet(),
        ) shouldBe true

        matchesLibraryCategoryFilter(
            mangaCategories = listOf(4L, 8L),
            includedCategories = setOf(4L, 9L),
            excludedCategories = emptySet(),
        ) shouldBe false

        matchesLibraryCategoryFilter(
            mangaCategories = listOf(4L, 8L),
            includedCategories = emptySet(),
            excludedCategories = setOf(8L),
        ) shouldBe false
    }

    @Test
    fun `uncategorized sentinel is not treated as an included real category`() {
        matchesLibraryCategoryFilter(
            mangaCategories = listOf(UNCATEGORIZED_ID, 4L),
            includedCategories = setOf(UNCATEGORIZED_ID),
            excludedCategories = emptySet(),
        ) shouldBe false
    }
}
