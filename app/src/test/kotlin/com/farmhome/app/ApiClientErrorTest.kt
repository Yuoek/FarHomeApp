package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiClientErrorTest {
    @Test
    fun htmlErrorIsReducedToReadableText() {
        val message = readableHttpError(
            """
            <!doctype html>
            <html><body>
              <h1>Not Found</h1>
              <p>The requested URL was not found on the server.</p>
            </body></html>
            """.trimIndent(),
            404,
        )
        assertEquals("Not Found The requested URL was not found on the server.", message)
    }

    @Test
    fun emptyErrorUsesHttpStatus() {
        assertTrue(readableHttpError("  \n\t", 404).contains("404"))
    }
}
