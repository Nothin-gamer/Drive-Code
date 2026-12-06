package com.drivecode.app.tools

import com.drivecode.app.provider.httpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** One result of a web search. */
data class SearchHit(val title: String, val url: String, val snippet: String)

private const val SEARCH_ENDPOINT = "https://html.duckduckgo.com/html/"
private const val SEARCH_TIMEOUT_MS = 20_000L
private const val MAX_SEARCH_HTML = 600_000
private const val DEFAULT_RESULTS = 6

private const val SEARCH_AGENT =
    "Mozilla/5.0 (compatible; DriveCode/1.0; +web_search)"

/**
 * Searches the open web and returns titles, links and one-line snippets.
 *
 * The caller asks the user first, like [readUrlPage]: this leaves the project.
 * A blocked or changed result page comes back as an error telling the model to
 * open a known address with read_url instead, so a failed search costs one step.
 */
suspend fun webSearch(query: String, limit: Int = DEFAULT_RESULTS): ToolResult {
    val cleaned = query.trim().take(300)
    if (cleaned.isEmpty()) return ToolResult("Missing query argument.", true)
    val wanted = limit.coerceIn(1, 8)

    val html = try {
        withTimeout(SEARCH_TIMEOUT_MS) {
            val response = httpClient.get(SEARCH_ENDPOINT) {
                parameter("q", cleaned)
                header(HttpHeaders.UserAgent, SEARCH_AGENT)
                header(HttpHeaders.Accept, "text/html")
            }
            if (response.status.value !in 200..299) return@withTimeout null
            response.bodyAsText().take(MAX_SEARCH_HTML)
        }
    } catch (timeout: TimeoutCancellationException) {
        return ToolResult(
            "The search service did not answer within ${SEARCH_TIMEOUT_MS / 1000} seconds. " +
                "Open a known page with read_url instead.",
            true,
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        val reason = error.message?.take(200) ?: error::class.simpleName ?: "request failed"
        return ToolResult("Search failed: $reason Open a known page with read_url instead.", true)
    } ?: return ToolResult(
        "The search service refused the request. Open a known page with read_url instead.",
        true,
    )

    val hits = parseSearchResults(html, wanted)
    if (hits.isEmpty()) {
        return ToolResult(
            "No results for \"$cleaned\". Try different words, or open a known page with read_url.",
            true,
        )
    }

    return ToolResult(
        buildString {
            append("Results for \"").append(cleaned).append("\":\n")
            hits.forEachIndexed { index, hit ->
                append("\n").append(index + 1).append(". ").append(hit.title).append('\n')
                append(hit.url).append('\n')
                if (hit.snippet.isNotBlank()) append(hit.snippet).append('\n')
            }
        }.trim(),
    )
}

/** Result anchors and their snippets from a result page, in page order. */
internal fun parseSearchResults(html: String, limit: Int): List<SearchHit> {
    val anchors = LINK_ANCHOR.findAll(html).toList()
    if (anchors.isEmpty()) return emptyList()

    val snippetPattern = Regex(
        "<a[^>]*result__snippet[^>]*>(.*?)</a>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    return anchors.mapIndexedNotNull { index, match ->
        val href = match.groupValues.getOrNull(1).orEmpty()
        val title = plainText(match.groupValues.getOrNull(2).orEmpty())
        val url = targetUrl(href)
        if (title.isEmpty() || url.isEmpty()) return@mapIndexedNotNull null

        val from = match.range.last + 1
        val to = anchors.getOrNull(index + 1)?.range?.first ?: html.length
        val segment = if (to > from) html.substring(from, to.coerceAtMost(html.length)) else ""
        val snippet = snippetPattern.find(segment)
            ?.groupValues
            ?.getOrNull(1)
            ?.let { plainText(it) }
            .orEmpty()
        SearchHit(title = title, url = url, snippet = snippet)
    }.take(limit)
}

private val LINK_ANCHOR = Regex(
    "<a[^>]*result__a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)

/** Turns the redirect wrapper back into the site address. */
private fun targetUrl(href: String): String {
    val raw = if (href.startsWith("//")) "https:$href" else href
    val target = Regex("[?&]uddg=([^&]+)").find(raw)?.groupValues?.getOrNull(1)
    val url = if (target != null) percentDecode(target) else raw
    return url.trim()
}

/** Decodes %XX escapes carried in the result links as UTF-8. */
private fun percentDecode(value: String): String {
    val builder = StringBuilder(value.length)
    val bytes = mutableListOf<Byte>()

    fun flush() {
        if (bytes.isEmpty()) return
        builder.append(bytes.toByteArray().decodeToString())
        bytes.clear()
    }

    var index = 0
    while (index < value.length) {
        val character = value[index]
        if (character == '%' && index + 2 < value.length) {
            val code = value.substring(index + 1, index + 3).toIntOrNull(16)
            if (code != null) {
                bytes += code.toByte()
                index += 3
                continue
            }
        }
        flush()
        builder.append(character)
        index++
    }
    flush()
    return builder.toString()
}
