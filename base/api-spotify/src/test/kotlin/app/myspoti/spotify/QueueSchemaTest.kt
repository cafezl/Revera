package app.myspoti.spotify

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class QueueSchemaTest {
    private fun parse(raw: String) = queue(Json.parseToJsonElement(raw))
    @Test fun unknownIsNotEmpty() {
        listOf("null", "[]", "{}", """{"current":null,"queued":[]}""",
            """{"current":null,"queued":{},"nextUp":[]}""",
            """{"current":{},"queued":[],"nextUp":[]}""",
            """{"current":null,"queued":[null],"nextUp":[]}""",
            """{"current":null,"queued":[],"nextUp":[{"uri":""}]}""",
            """{"current":null,"queued":[{"uri":"spotify:track:a","uid":1}],"nextUp":[]}""").forEach { assertNull(parse(it), it) }
    }
    @Test fun emptyAndDuplicateOccurrencesAreValid() {
        assertTrue(parse("""{"current":null,"queued":[],"nextUp":[]}""")!!.nextUp.isEmpty())
        val q = parse("""{"current":{"uri":"spotify:track:a","uid":"1"},"queued":[],"nextUp":[{"uri":"spotify:track:a","uid":"2"},{"uri":"spotify:track:a","uid":"3"}]}""")!!
        assertEquals(listOf("2", "3"), q.nextUp.map { it.uid })
    }
}
