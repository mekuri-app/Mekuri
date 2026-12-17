package eu.kanade.tachiyomi.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.delay
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
@Composable
internal fun MekuriStartupAnimation(onFinished: () -> Unit) {
    val preferences: UiPreferences = remember { Injekt.get() }
    val startupColor by preferences.startupBackgroundColor.collectAsState()
    val targetBackground = Color(startupColor).copy(alpha = 1f)
    var backgroundTransitionStarted by remember { mutableStateOf(false) }
    var logoVisible by remember { mutableStateOf(false) }
    var nameVisible by remember { mutableStateOf(false) }
    var exitStarted by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        targetValue = if (backgroundTransitionStarted) targetBackground else Color.White,
        animationSpec = tween(BACKGROUND_TRANSITION_MILLIS, easing = FastOutSlowInEasing),
        label = "startup-background",
    )

    LaunchedEffect(targetBackground) {
        logoVisible = true
        delay(LOGO_REVEAL_MILLIS)
        backgroundTransitionStarted = true
        delay(BACKGROUND_TRANSITION_MILLIS.toLong())
        nameVisible = true
        delay(NAME_HOLD_MILLIS)
        exitStarted = true
        delay(EXIT_FADE_MILLIS.toLong())
        onFinished()
    }

    val logoAlpha by animateFloatAsState(
        targetValue = if (logoVisible) 1f else 0f,
        animationSpec = tween(LOGO_REVEAL_MILLIS),
        label = "startup-logo-alpha",
    )
    val logoScale by animateFloatAsState(
        targetValue = if (logoVisible) 1f else 0.86f,
        animationSpec = tween(LOGO_REVEAL_MILLIS, easing = FastOutSlowInEasing),
        label = "startup-logo-scale",
    )
    val nameAlpha by animateFloatAsState(
        targetValue = if (nameVisible) 1f else 0f,
        animationSpec = tween(NAME_REVEAL_MILLIS),
        label = "startup-name-alpha",
    )
    val overlayAlpha by animateFloatAsState(
        targetValue = if (exitStarted) 0f else 1f,
        animationSpec = tween(EXIT_FADE_MILLIS),
        label = "startup-exit-alpha",
    )
    val foreground = if (background.luminance() < 0.5f) Color.White else Color.Black
    val logoTint by animateColorAsState(
        targetValue = if (logoVisible) foreground else Color.Black,
        animationSpec = tween(BACKGROUND_TRANSITION_MILLIS),
        label = "startup-logo-tint",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .alpha(overlayAlpha)
            .pointerInput(Unit) { detectTapGestures(onTap = {}) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = stringResource(R.string.app_name),
                colorFilter = ColorFilter.tint(logoTint),
                modifier = Modifier
                    .size(112.dp)
                    .graphicsLayer {
                        alpha = logoAlpha
                        scaleX = logoScale
                        scaleY = logoScale
                    },
            )
            Text(
                text = stringResource(R.string.app_name),
                color = foreground,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.alpha(nameAlpha),
            )
        }
    }
}

private const val LOGO_REVEAL_MILLIS = 280
private const val BACKGROUND_TRANSITION_MILLIS = 480
private const val NAME_REVEAL_MILLIS = 260
private const val NAME_HOLD_MILLIS = 240
private const val EXIT_FADE_MILLIS = 180
// KMK <--
