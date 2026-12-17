package eu.kanade.domain.ui

import eu.kanade.domain.ui.model.AppIcon
import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.domain.ui.model.ThemeMode
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore

// KMK -->
class UiPreferencesDefaultsTest {

    @Test
    fun `new installs use Mekuri dark default appearance`() {
        val preferences = UiPreferences(InMemoryPreferenceStore())

        preferences.themeMode.get() shouldBe ThemeMode.DARK
        preferences.appTheme.get() shouldBe AppTheme.DEFAULT
        preferences.colorTheme.get() shouldBe 0xFFE5E5E5.toInt()
        preferences.appIcon.get() shouldBe AppIcon.DEFAULT
        preferences.startupBackgroundColor.get() shouldBe 0xFF121212.toInt()
    }
}
// KMK <--
