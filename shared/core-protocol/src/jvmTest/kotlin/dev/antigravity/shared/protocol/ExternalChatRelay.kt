package dev.antigravity.shared.protocol

import java.util.concurrent.TimeUnit

/**
 * Serves the demo chat to a client in another process, such as `DarwinHistoryPageBenchmark` in an iOS Simulator.
 * Arguments: seconds to stay up, then one `port` or `port:bytesPerSecond` per relay.
 */
fun main(args: Array<String>) {
    val relays = args.drop(1).map { spec ->
        val (port, bytesPerSecond) = (spec.split(':') + "0").map { it.toLong() }
        DemoChatRelay(stepBytes = if (bytesPerSecond > 0L) 8_000 else 1_000, bytesPerSecond = bytesPerSecond).start(port.toInt())
    }
    println("READY ${relays.map { it.port }}")
    TimeUnit.SECONDS.sleep(args.first().toLong())
    relays.forEach { println("RELAY ${it.port} connections=${it.connectionCount} pings=${it.pingCount} sentKB=${it.sentBytes / 1_000}") }
}
