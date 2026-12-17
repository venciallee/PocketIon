package dev.antigravity.shared.protocol

internal expect class TrackerLock() {
    inline fun <T> withLock(block: () -> T): T
}
