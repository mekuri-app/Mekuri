package eu.kanade.presentation.more.settings.screen.appearance

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.github.skydoves.colorpicker.compose.rememberColorPickerController
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.widget.ThemeColorPickerWidget
import eu.kanade.presentation.util.Screen
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class SplashBackgroundColorPickerScreen : Screen() {

    @Composable
    override fun Content() {
        val uiPreferences: UiPreferences = Injekt.get()
        val navigator = LocalNavigator.currentOrThrow
        val controller = rememberColorPickerController()
        val splashColor by uiPreferences.splashColor.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.pref_splash_background_color),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            Column(modifier = Modifier.padding(contentPadding)) {
                ThemeColorPickerWidget(
                    controller = controller,
                    initialColor = Color(splashColor),
                    onItemClick = { color, _ ->
                        uiPreferences.splashColor.set(color.toArgb())
                        navigator.pop()
                    },
                )
            }
        }
    }
}
