package com.drivecode.app.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WebSearchTest {

    private val page = """
        <div class="result results_links web-result">
          <h2 class="result__title">
            <a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fdocs%3Fpage%3D1&amp;rut=abc">Example <b>Docs</b></a>
          </h2>
          <a class="result__snippet" href="#">Read the <b>docs</b> here &amp; there.</a>
        </div>
        <div class="result results_links web-result">
          <h2 class="result__title">
            <a rel="nofollow" class="result__a" href="https://kotlinlang.org/docs/">Kotlin docs</a>
          </h2>
          <a class="result__snippet" href="#">Language reference.</a>
        </div>
    """.trimIndent()

    @Test
    fun readsTitlesLinksAndSnippets() {
        val hits = parseSearchResults(page, 6)
        assertEquals(2, hits.size)

        assertEquals("Example Docs", hits[0].title)
        assertEquals("https://example.com/docs?page=1", hits[0].url)
        assertEquals("Read the docs here & there.", hits[0].snippet)

        assertEquals("Kotlin docs", hits[1].title)
        assertEquals("https://kotlinlang.org/docs/", hits[1].url)
        assertEquals("Language reference.", hits[1].snippet)
    }

    @Test
    fun honorsTheLimit() {
        assertEquals(1, parseSearchResults(page, 1).size)
    }

    @Test
    fun aPageWithoutResultsIsEmpty() {
        assertTrue(parseSearchResults("<html><body>blocked</body></html>", 6).isEmpty())
    }
}
