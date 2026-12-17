package dev.antigravity.shared.protocol

import platform.Foundation.NSRecursiveLock

internal actual class TrackerLock actual constructor() {
    private val lock = NSRecursiveLock()

    actual inline fun <T> withLock(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}
