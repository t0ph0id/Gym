package com.gym.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Shows the web page at [url] and, about twice a second while it's on screen, reports the text it
 * currently shows. For pages that only fill in their text once their scripts have run.
 */
@Composable
expect fun WebPageText(url: String, onText: (String) -> Unit, modifier: Modifier = Modifier)
