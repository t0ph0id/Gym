package com.gym.app.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun WebPageText(url: String, onText: (String) -> Unit, modifier: Modifier) {
    var web by remember { mutableStateOf<WebView?>(null) }
    val report by rememberUpdatedState(onText)
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT) // not a black box while it loads
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // It's here to be read, not to browse: links on the page do nothing.
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        request.isForMainFrame && request.hasGesture()
                }
                loadUrl(url)
                web = this
            }
        },
        modifier = modifier,
        onRelease = { web = null; it.destroy() },
    )
    LaunchedEffect(web) {
        while (true) {
            delay(500)
            // The answer comes back as a JSON string.
            web?.evaluateJavascript("document.body ? document.body.innerText : ''") { json ->
                val text = runCatching { (Json.parseToJsonElement(json) as? JsonPrimitive)?.contentOrNull }.getOrNull()
                if (web != null && !text.isNullOrBlank()) report(text)
            }
        }
    }
}
