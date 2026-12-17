package dev.antigravity.shared.protocol

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Local diagnostics only. Never sent to the relay. Only emit fixed labels, counts and host tags. */
public class ScopedRefreshTrace(private val sink: (String) -> Unit) :
    AbstractCoroutineContextElement(Key) {
    public companion object Key : CoroutineContext.Key<ScopedRefreshTrace>

    internal fun record(event: String) {
        runCatching { sink(event) }
    }

    internal fun read(method: String): ((String, String) -> Unit)? {
        val label = when (method) {
            "GetAllCascadeTrajectories" -> "summaries"
            "GetWorkspaceInfos" -> "workspaces"
            else -> return null
        }
        return { target, stage ->
            record("$label ${SmartHeartbeatCoordinator.anonymizeHostTag(target)} $stage")
        }
    }
}
