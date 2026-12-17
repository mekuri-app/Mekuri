package eu.kanade.domain.ui.model

import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.kmk.KMR

// KMK -->
enum class AppIcon(
    val componentAlias: String,
    val titleRes: StringResource,
) {
    DEFAULT("eu.kanade.tachiyomi.ui.main.MainActivityDefaultIcon", KMR.strings.app_icon_default),
    MANGA("eu.kanade.tachiyomi.ui.main.MainActivityMangaIcon", KMR.strings.app_icon_manga),
}
// KMK <--
