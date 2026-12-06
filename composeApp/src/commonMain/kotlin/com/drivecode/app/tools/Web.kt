package com.drivecode.app.tools

import com.drivecode.app.provider.httpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** A page longer than this is cut before it reaches the model. */
private const val MAX_PAGE_CHARS = 40_000

/** Hard stop for a server that accepts the connection and then never answers. */
private const val PAGE_TIMEOUT_MS = 25_000L

private const val USER_AGENT = "Mozilla/5.0 (compatible; DriveCode/1.0; +read_url)"

/**
 * Fetches one public page and returns it as readable text. Links are outside the
 * project, so the caller asks the user first; this function only reports what it got.
 */
suspend fun readUrlPage(rawUrl: String): ToolResult {
    val url = normalizeUrl(rawUrl)
        ?: return ToolResult("Only http and https links can be opened: $rawUrl", true)

    val page = try {
        withTimeout(PAGE_TIMEOUT_MS) { load(url) }
    } catch (timeout: TimeoutCancellationException) {
        return ToolResult("$url did not answer within ${PAGE_TIMEOUT_MS / 1000} seconds.", true)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        val reason = error.message?.take(300) ?: error::class.simpleName ?: "request failed"
        return ToolResult("Could not open $url: $reason", true)
    }

    return when (val body = page) {
        is PageResult.Text -> ToolResult(body.text)
        is PageResult.Failure -> ToolResult(body.reason, true)
    }
}

private sealed interface PageResult {
    data class Text(val text: String) : PageResult
    data class Failure(val reason: String) : PageResult
}

private suspend fun load(url: String): PageResult {
    val response = httpClient.get(url) {
        header(HttpHeaders.UserAgent, USER_AGENT)
        header(HttpHeaders.Accept, "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.5")
    }
    if (response.status.value !in 200..299) {
        return PageResult.Failure("$url answered HTTP ${response.status.value}.")
    }

    val type = response.headers[HttpHeaders.ContentType].orEmpty().lowercase()
    val textual = type.isEmpty() ||
        type.contains("text/") ||
        type.contains("json") ||
        type.contains("xml") ||
        type.contains("javascript")
    if (!textual) {
        return PageResult.Failure("$url is ${type.substringBefore(';')}, which is not a text page.")
    }

    val body = response.bodyAsText()
    val text = if (type.contains("html") || body.trimStart().startsWith("<")) {
        htmlToText(body)
    } else {
        body.trim()
    }
    if (text.isBlank()) return PageResult.Failure("$url returned no readable text.")
    val capped = if (text.length > MAX_PAGE_CHARS) {
        text.take(MAX_PAGE_CHARS) + "\n...(stopped at $MAX_PAGE_CHARS characters)"
    } else {
        text
    }
    return PageResult.Text(capped)
}

/** Adds a scheme when the model forgets one and refuses anything but a web address. */
internal fun normalizeUrl(raw: String): String? {
    val trimmed = raw.trim().trim('"', '\'', '<', '>')
    if (trimmed.isEmpty()) return null
    val withScheme = when {
        trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
        trimmed.contains("://") -> return null
        else -> "https://$trimmed"
    }
    val host = withScheme.substringAfter("://").substringBefore('/').substringBefore('?')
    if (host.isEmpty() || host.contains(' ') || !host.contains('.')) return null
    if (isPrivateHost(host)) return null
    return withScheme
}

/** The agent reads the open web, not the machine or the local network. */
private fun isPrivateHost(host: String): Boolean {
    val name = host.substringBefore(':').trim('[', ']').lowercase()
    if (name == "localhost" || name.endsWith(".localhost") || name == "::1") return true
    val octets = name.split('.').mapNotNull { it.toIntOrNull() }
    if (octets.size != 4 || octets.any { it !in 0..255 }) return false
    return octets[0] == 0 ||
        octets[0] == 10 ||
        octets[0] == 127 ||
        (octets[0] == 192 && octets[1] == 168) ||
        (octets[0] == 172 && octets[1] in 16..31) ||
        (octets[0] == 169 && octets[1] == 254)
}

private val BLOCK_BREAK = Regex(
    "</?(p|div|section|article|header|footer|nav|main|aside|h[1-6]|li|tr|table|ul|ol|dl|dt|dd|pre|blockquote|figure|figcaption|form|hr|br)\\b[^>]*>",
    RegexOption.IGNORE_CASE,
)

private val TAG = Regex("<[^>]*>")

private val INLINE_SPACE = Regex("[ \\t\\u00A0]+")

/** Drops tags, scripts and repeated blank lines so a docs page fits the window. */
internal fun htmlToText(html: String): String {
    val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { decodeEntities(it).replace(INLINE_SPACE, " ").trim() }
        .orEmpty()

    var text = html
    text = text.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ")
    listOf("script", "style", "noscript", "svg", "template", "iframe").forEach { tag ->
        text = text.replace(
            Regex("<$tag\\b[^>]*>.*?</$tag>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            " ",
        )
    }
    text = text.replace(Regex("<head\\b[^>]*>.*?</head>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "\n")
    text = text.replace(Regex("<li\\b[^>]*>", RegexOption.IGNORE_CASE), "\n- ")
    text = text.replace(BLOCK_BREAK, "\n")
    text = text.replace(TAG, "")
    text = decodeEntities(text)

    val lines = text.split('\n').map { line -> line.replace(INLINE_SPACE, " ").trim() }
    val kept = mutableListOf<String>()
    for (line in lines) {
        if (line.isEmpty()) {
            // One blank line between blocks is enough; runs come from table markup.
            if (kept.isNotEmpty() && kept.last().isNotEmpty()) kept += ""
        } else {
            kept += line
        }
    }
    val body = kept.joinToString("\n").trim()
    return when {
        title.isEmpty() -> body
        body.isEmpty() -> "# $title"
        else -> "# $title\n\n$body"
    }
}

/** Strips tags and entities from one fragment of page HTML. */
internal fun plainText(fragment: String): String =
    decodeEntities(fragment.replace(TAG, " ")).replace(INLINE_SPACE, " ").trim()

private fun decodeEntities(input: String): String {
    if (!input.contains('&')) return input
    var text = input
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&mdash;", "—")
        .replace("&ndash;", "–")
        .replace("&hellip;", "…")
        .replace("&rsquo;", "’")
        .replace("&lsquo;", "‘")
        .replace("&ldquo;", "“")
        .replace("&rdquo;", "”")
    // Numeric forms left over from most generators.
    text = Regex("&#(\\d{1,6});").replace(text) { match ->
        val code = match.groupValues[1].toIntOrNull() ?: return@replace match.value
        if (code in 1..0x10FFFF) code.toChar().toString() else match.value
    }
    text = Regex("&#[xX]([0-9a-fA-F]{1,6});").replace(text) { match ->
        val code = match.groupValues[1].toIntOrNull(16) ?: return@replace match.value
        if (code in 1..0x10FFFF) code.toChar().toString() else match.value
    }
    return text
}

/** Keeps the plain host and path, since a long query string tells the user nothing. */
internal fun urlLabel(url: String): String {
    val withoutScheme = url.substringAfter("://")
    val host = withoutScheme.substringBefore('/')
    val path = withoutScheme.removePrefix(host).substringBefore('?')
    return host + path.ifEmpty { "" }
}
