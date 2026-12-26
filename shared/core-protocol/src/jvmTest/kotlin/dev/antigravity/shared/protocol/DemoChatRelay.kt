package dev.antigravity.shared.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A demo Desktop chat served the way Antigravity serves it: one live tail stream that also delivers
 * requested pages, plus separate bounded streams for older pages.
 */
internal class DemoChatRelay(
    private val stepBytes: Int = 1_000,
    private val pageDelayMs: Long = 0L,
    private val bytesPerSecond: Long = 0L,
) {
    private val liveStreams = CopyOnWriteArrayList<BlackholeRelayServer.StreamWriter>()

    fun start(port: Int = 0): BlackholeRelayServer =
        BlackholeRelayServer(port = port, bytesPerSecond = bytesPerSecond, openStream = ::openStream, respond = ::respond)

    private fun openStream(call: BlackholeRelayServer.RpcCall, writer: BlackholeRelayServer.StreamWriter) {
        val bounds = call.body?.get("initialStepsPageBounds") as? JsonObject ?: return
        val start = bounds.intOrZero("startIndex")
        if (start < 0) {
            liveStreams += writer
            writer.send(frame(TOTAL_STEPS + start until TOTAL_STEPS))
        } else {
            Thread.sleep(pageDelayMs)
            writer.send(frame(start until bounds.intOrZero("endIndexExclusive")))
        }
    }

    private fun respond(call: BlackholeRelayServer.RpcCall): BlackholeRelayServer.Reply {
        if (call.rpcMethod == "RequestAgentStatePageUpdate") {
            val start = (call.body?.get("stepPageBounds") as? JsonObject)?.intOrZero("startIndex") ?: 0
            for (live in liveStreams) runCatching { live.send(frame(TOTAL_STEPS + start until TOTAL_STEPS)) }
        }
        return ZombieRelayFixture.defaultReply(call)
    }

    private fun JsonObject.intOrZero(key: String): Int = (get(key) as? JsonPrimitive)?.int ?: 0

    private fun frame(indices: IntRange): String {
        val steps = indices.joinToString(",") { index ->
            val text = "Demo reply $index ".padEnd(stepBytes, 'x')
            """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"$text"}}"""
        }
        return """{"update":{"conversationId":"$CASCADE_ID","mainTrajectoryUpdate":{"stepsUpdate":{""" +
            """"indices":[${indices.joinToString(",")}],"totalLength":$TOTAL_STEPS,"steps":[$steps]}}}}"""
    }

    companion object {
        const val CASCADE_ID = "demo-chat"
        const val TOTAL_STEPS = 400
    }
}
