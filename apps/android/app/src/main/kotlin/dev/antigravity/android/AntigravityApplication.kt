package dev.antigravity.android

import android.app.ActivityManager
import android.app.Application
import dev.antigravity.android.core.platform.AntigravityPerfTrace
import dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher
import dev.antigravity.android.ui.liveprogress.HostOfflineTimes

/**
 * Android [Application] entrypoint kicking off off-main-thread [AppGraph] prewarming,
 * notification observers, notification channel setup, and offline projection hydration
 * with zero Frame 0 blocking.
 */
class AntigravityApplication : Application() {

    override fun onCreate() {
        AntigravityPerfTrace.trace(AntigravityPerfTrace.SECTION_APP_LAUNCH_INIT) {
            super.onCreate()
            AppGraph.launchGate.processStarted(isForPage = isStartedForPage())
            AppGraph.prewarmAsync(this) { coordinator ->
                AndroidNotificationDispatcher.startObserving(this, coordinator)
                HostOfflineTimes.startObserving(this, coordinator)
            }
        }
    }

    /** A service, a widget or a notification starts the process with less than the importance of a page on screen. */
    private fun isStartedForPage(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AppGraph.handleTrimMemory(level)
    }
}
