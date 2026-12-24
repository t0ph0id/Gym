package com.gym.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.coroutines.delay
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun WebPageText(url: String, onText: (String) -> Unit, modifier: Modifier) {
    val web = remember { WKWebView(frame = CGRectZero.readValue(), configuration = WKWebViewConfiguration()) }
    val report by rememberUpdatedState(onText)
    UIKitView(factory = { web }, modifier = modifier, onRelease = { it.stopLoading() })
    LaunchedEffect(url) {
        NSURL.URLWithString(url)?.let { web.loadRequest(NSURLRequest.requestWithURL(it)) }
        while (true) {
            delay(500)
            web.evaluateJavaScript("document.body ? document.body.innerText : ''") { result, _ ->
                (result as? String)?.takeIf { it.isNotBlank() }?.let { report(it) }
            }
        }
    }
}
