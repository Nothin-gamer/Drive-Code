package com.drivecode.app.update

import com.drivecode.app.APP_VERSION
import com.drivecode.app.provider.httpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Result of asking the release feed for the newest published version. */
sealed interface UpdateCheck {
    data class UpToDate(val version: String) : UpdateCheck
    data class Available(val version: String, val url: String, val notes: String) : UpdateCheck
    data class Failed(val message: String) : UpdateCheck
}

/**
 * Compares the newest published release with the version stamped into this
 * build. The repository is private, so a read-only token is used when the user
 * stored one; without it GitHub answers 404 to the anonymous request.
 */
suspend fun checkForUpdates(token: String = ""): UpdateCheck {
    val clean = token.trim()
    return try {
        val response = httpClient.get(RELEASE_FEED) {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header("X-GitHub-Api-Version", "2022-11-28")
            header(HttpHeaders.UserAgent, "DriveCode/$APP_VERSION")
            if (clean.isNotEmpty()) header(HttpHeaders.Authorization, "Bearer $clean")
            timeout {
                requestTimeoutMillis = 20_000
            }
        }
        if (!response.status.isSuccess()) {
            return UpdateCheck.Failed(feedError(response.status.value, clean.isNotEmpty()))
        }
        val release = releaseFrom(response.bodyAsText())
            ?: return UpdateCheck.Failed("The release feed did not name a version.")
        if (isNewer(release.version, APP_VERSION)) {
            UpdateCheck.Available(release.version, release.url, release.notes)
        } else {
            UpdateCheck.UpToDate(APP_VERSION)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        UpdateCheck.Failed(error.message ?: error::class.simpleName ?: "Could not reach the release feed")
    }
}

/** True when [latest] is a higher dotted version than [current]. */
internal fun isNewer(latest: String, current: String): Boolean {
    val left = numbersOf(latest)
    val right = numbersOf(current)
    val size = maxOf(left.size, right.size)
    for (index in 0 until size) {
        val a = left.getOrElse(index) { 0 }
        val b = right.getOrElse(index) { 0 }
        if (a != b) return a > b
    }
    return false
}

private fun numbersOf(version: String): List<Int> =
    Regex("[0-9]+").findAll(version).mapNotNull { it.value.toIntOrNull() }.toList()

private data class Release(val version: String, val url: String, val notes: String)

private fun releaseFrom(body: String): Release? {
    val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
    val tag = root.text("tag_name").orEmpty().trim()
    val version = tag.removePrefix("v").removePrefix("V").takeIf { it.isNotEmpty() && numbersOf(it).isNotEmpty() }
        ?: return null
    val url = root.text("html_url").orEmpty()
        .ifBlank { "https://github.com/Nothin-gamer/Drive-Code/releases/latest" }
    return Release(version, url, root.text("body").orEmpty().trim().take(2_000))
}

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun feedError(status: Int, hasToken: Boolean): String = when (status) {
    401 -> "GitHub rejected the token."
    403 -> "GitHub refused the check. The token may lack read access, or the rate limit was hit."
    404 -> if (hasToken) {
        "No release feed at that address. Check that the token can read the repository."
    } else {
        "The release feed needs a read-only token; add one below."
    }

    else -> "The release feed answered HTTP $status."
}

private const val RELEASE_FEED = "https://api.github.com/repos/Nothin-gamer/Drive-Code/releases/latest"