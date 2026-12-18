package eu.kanade.tachiyomi.ui.browse.source.custom

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import eu.kanade.tachiyomi.source.custom.CustomSourceConfig

internal data class VisualSelectorResult(
    val selector: String,
    val tagName: String,
    val sampleText: String,
    val matchCount: Int,
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CustomSourceVisualPicker(
    html: String,
    contentDescription: String,
    onSelected: (VisualSelectorResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.apply {
                    javaScriptEnabled = true
                    javaScriptCanOpenWindowsAutomatically = false
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    allowFileAccessFromFileURLs = false
                    allowUniversalAccessFromFileURLs = false
                    blockNetworkLoads = true
                    loadsImagesAutomatically = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    setSupportMultipleWindows(false)
                }
                this.contentDescription = contentDescription
                setBackgroundColor(android.graphics.Color.WHITE)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

                    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true
                }
                val bridge = VisualSelectorJavascriptBridge(this, onSelected)
                addJavascriptInterface(bridge, BRIDGE_NAME)
                tag = PreviewState(html, bridge)
                loadPreview(html)
            }
        },
        update = { webView ->
            val state = webView.tag as PreviewState
            state.bridge.onResult = onSelected
            if (state.html != html) {
                state.html = html
                webView.loadPreview(html)
            }
            webView.contentDescription = contentDescription
        },
        onRelease = { webView ->
            webView.removeJavascriptInterface(BRIDGE_NAME)
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        },
    )
}

private fun WebView.loadPreview(html: String) {
    loadDataWithBaseURL(
        "https://selector.invalid/",
        html,
        "text/html",
        "UTF-8",
        null,
    )
}

private data class PreviewState(
    var html: String,
    val bridge: VisualSelectorJavascriptBridge,
)

private class VisualSelectorJavascriptBridge(
    private val webView: WebView,
    var onResult: (VisualSelectorResult) -> Unit,
) {
    @JavascriptInterface
    fun onSelected(selector: String?, tagName: String?, sampleText: String?, matchCount: Int) {
        val safeSelector = selector.orEmpty().takeIf(::isSafeVisualSelector).orEmpty()
        webView.post {
            onResult(
                VisualSelectorResult(
                    selector = safeSelector,
                    tagName = tagName.orEmpty().take(MAX_TAG_NAME_LENGTH),
                    sampleText = sampleText.orEmpty().take(MAX_SAMPLE_TEXT_LENGTH),
                    matchCount = matchCount.coerceIn(0, MAX_MATCH_COUNT),
                ),
            )
        }
    }

    private companion object {
        const val MAX_TAG_NAME_LENGTH = 48
        const val MAX_SAMPLE_TEXT_LENGTH = 120
        const val MAX_MATCH_COUNT = 100_000
    }
}

private const val BRIDGE_NAME = "MekuriSelector"
private val SAFE_VISUAL_SELECTOR_SEGMENT = Regex(
    "^[a-z][a-z0-9-]*(?:\\.[A-Za-z_-][A-Za-z0-9_-]{0,63}){0,2}:nth-of-type\\([1-9][0-9]*\\)$",
)

private fun isSafeVisualSelector(selector: String): Boolean {
    if (selector.length > CustomSourceConfig.MAX_SELECTOR_LENGTH) return false
    val segments = selector.split(" > ")
    return segments.size in 1..12 && segments.all(SAFE_VISUAL_SELECTOR_SEGMENT::matches)
}
