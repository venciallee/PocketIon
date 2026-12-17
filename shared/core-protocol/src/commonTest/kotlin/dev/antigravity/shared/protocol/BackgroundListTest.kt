package dev.antigravity.shared.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class BackgroundListTest {
    @Test
    fun scopeBeforeDeduplication() {
        val response = Json.parseToJsonElement("""{"tasks":[
            {"conversationId":"other","task":{"taskId":"same","description":"other"}},
            {"conversationId":"demo","task":{"taskId":"same","toolSummary":"Watching checks"}},
            {"conversationId":"demo","task":{"taskId":"same","description":"duplicate"}},
            {"conversationId":"demo","task":{"description":"missing ID"}}
        ]}""").jsonObject
        val result = V233RpcPayloadCodec.runningTasks(response, "demo")
        assertEquals("Watching checks", result.single().title)
        assertEquals("", result.single().commandOrKind)
        assertEquals(emptyList(), V233RpcPayloadCodec.runningTasks(response, ""))
    }
}
