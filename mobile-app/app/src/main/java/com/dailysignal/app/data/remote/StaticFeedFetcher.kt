package com.dailysignal.app.data.remote

import com.dailysignal.app.data.model.ArticleSlot
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.EditionsPool
import com.dailysignal.app.data.model.SignalJson
import com.dailysignal.app.data.model.SyllabusBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

interface FeedFetcher {
    suspend fun fetchDailyEdition(baseUrl: String, timeoutMs: Int = 3_000): DailyEdition?
    suspend fun fetchEditionsPool(baseUrl: String, timeoutMs: Int = 3_000): EditionsPool? = null
    suspend fun fetchSyllabus(baseUrl: String, timeoutMs: Int = 3_000): SyllabusBundle?
}

/**
 * Platform-native static HTTPS JSON fetcher for GitHub Pages artifacts.
 *
 * Enforces the Silent Fallback Rule: every network, HTTP, size, or schema error
 * returns `null` cleanly without surfacing raw errors or exceptions.
 */
class HttpStaticFeedFetcher : FeedFetcher {

    override suspend fun fetchDailyEdition(
        baseUrl: String,
        timeoutMs: Int,
    ): DailyEdition? = withContext(Dispatchers.IO) {
        val url = buildArtifactUrl(baseUrl, DAILY_EDITION_FILE) ?: return@withContext null
        val body = downloadText(url, timeoutMs) ?: return@withContext null
        runCatching {
            val edition = SignalJson.decodeFromString(DailyEdition.serializer(), body)
            if (isValidEdition(edition)) edition else null
        }.getOrNull()
    }

    override suspend fun fetchEditionsPool(
        baseUrl: String,
        timeoutMs: Int,
    ): EditionsPool? = withContext(Dispatchers.IO) {
        val url = buildArtifactUrl(baseUrl, EDITIONS_POOL_FILE) ?: return@withContext null
        val body = downloadText(url, timeoutMs) ?: return@withContext null
        runCatching {
            val pool = SignalJson.decodeFromString(EditionsPool.serializer(), body)
            if (pool.editions.isNotEmpty() && pool.editions.all(::isValidEdition)) pool else null
        }.getOrNull()
    }

    override suspend fun fetchSyllabus(
        baseUrl: String,
        timeoutMs: Int,
    ): SyllabusBundle? = withContext(Dispatchers.IO) {
        val url = buildArtifactUrl(baseUrl, SYLLABUS_FILE) ?: return@withContext null
        val body = downloadText(url, timeoutMs) ?: return@withContext null
        runCatching {
            val bundle = SignalJson.decodeFromString(SyllabusBundle.serializer(), body)
            if (isValidSyllabus(bundle)) bundle else null
        }.getOrNull()
    }

    private fun buildArtifactUrl(baseUrl: String, fileName: String): String? {
        val normalized = baseUrl.trim().trimEnd('/')
        val allowedScheme = normalized.startsWith("https://", ignoreCase = true) ||
            normalized.startsWith("http://localhost", ignoreCase = true) ||
            normalized.startsWith("http://10.0.2.2", ignoreCase = true)
        if (!allowedScheme) return null
        return "$normalized/$fileName"
    }

    private suspend fun downloadText(urlString: String, timeoutMs: Int): String? {
        val connRef = AtomicReference<HttpURLConnection?>(null)
        val cancelHandle = kotlin.coroutines.coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { connRef.get()?.disconnect() }
            }
        }
        return try {
            runCatching {
                val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "DailySignalAndroid/1.0")
                }
                connRef.set(connection)
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    runCatching { connection.errorStream?.close() }
                    return@runCatching null
                }
                connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > MAX_BYTES) {
                            return@runCatching null
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            }.getOrNull()
        } finally {
            cancelHandle?.dispose()
            runCatching { connRef.get()?.disconnect() }
        }
    }

    private fun isValidEdition(edition: DailyEdition): Boolean {
        if (edition.articles.size != 3) return false
        val slots = edition.articles.map { it.slot }.toSet()
        if (slots != setOf(ArticleSlot.TECH_HISTORY, ArticleSlot.AI_ENG, ArticleSlot.STARTUP_PROD)) {
            return false
        }
        if (edition.aiPicks.size !in 2..3) return false
        val deepOk = edition.articles.all {
            it.leadExcerpt.isNotBlank() &&
                it.contentSha256.length == 64 &&
                it.readTimeMin in 1..15
        }
        val quickOk = edition.quickReads.size <= 3 && edition.quickReads.all {
            it.leadExcerpt.isNotBlank() &&
                it.contentSha256.length == 64 &&
                it.readTimeMin in 1..6
        }
        return deepOk && quickOk
    }

    private fun isValidSyllabus(bundle: SyllabusBundle): Boolean {
        if (bundle.tracks.isEmpty()) return false
        return bundle.tracks.all { track ->
            track.lessons.isNotEmpty() && track.lessons.all {
                it.sourceUrl.isNotBlank() && it.contentSha256.length == 64
            }
        }
    }

    companion object {
        const val DAILY_EDITION_FILE = "daily_edition.json"
        const val EDITIONS_POOL_FILE = "editions_pool.json"
        const val SYLLABUS_FILE = "syllabus.json"
        private const val MAX_BYTES = 5 * 1024 * 1024 // 5 MB safety ceiling
    }
}
