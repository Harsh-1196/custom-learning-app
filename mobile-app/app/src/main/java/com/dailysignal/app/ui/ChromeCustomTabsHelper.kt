package com.dailysignal.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent

/** Opens original articles cleanly inside a theme-matched Chrome Custom Tab. */
fun openInCustomTab(
    context: Context,
    url: String,
    toolbarColorArgb: Int,
) {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return
    }
    val uri = Uri.parse(trimmed)
    val launched = runCatching {
        val colorParams = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(toolbarColorArgb)
            .build()
        val intent = CustomTabsIntent.Builder()
            .setShowTitle(true)
            .setDefaultColorSchemeParams(colorParams)
            .build()
        intent.launchUrl(context, uri)
    }.isSuccess

    if (!launched) {
        runCatching {
            val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            context.startActivity(fallback)
        }
    }
}

/** Shares an article/tool link via the native Android share sheet. */
fun shareLink(
    context: Context,
    title: String,
    url: String,
) {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return
    runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, "$title\n$trimmed")
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share link"))
    }
}
