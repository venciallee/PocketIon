package dev.antigravity.shared.protocol

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal actual class TrackerLock actual constructor() {
    private val lock = ReentrantLock()

    actual inline fun <T> withLock(block: () -> T): T = lock.withLock(block)
}
