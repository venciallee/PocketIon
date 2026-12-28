package dev.antigravity.android

import android.content.Context
import android.webkit.WebSettings
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.AndroidLiveCookieProvider
import dev.antigravity.android.core.platform.AndroidNetworkReachabilityMonitor
import dev.antigravity.android.core.platform.AndroidPowerStateProvider
import dev.antigravity.android.core.platform.AndroidPreferencesStore
import dev.antigravity.android.core.platform.AndroidProjectionStorage
import dev.antigravity.android.core.platform.AndroidSecretStore
import dev.antigravity.android.core.platform.CloudRelayCookieBridge
import dev.antigravity.android.core.platform.LiveUpdateDismissTracker
import dev.antigravity.android.ui.launch.LaunchGate
import dev.antigravity.android.ui.liveprogress.AntigravityAgentsGlanceWidget
import dev.antigravity.android.ui.pairing.detectAndroidDistributionChannel
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.protocol.PlatformRelayUserAgentRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pure Kotlin application dependency graph wiring `:shared:core-domain` ([AntigravityCoreCoordinator])
 * to native Android platform ports in `:apps:android:core-platform`.
 */
object AppGraph {
    private val lock = Any()

    private val appExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        // Prevent uncaught background coroutine failures from terminating the Android process
        // while preserving anonymized diagnostic visibility.
        val (category, httpStatus) = dev.antigravity.shared.protocol.OperationDiagnosticTrace.classifyThrowable(throwable)
        dev.antigravity.shared.protocol.OperationDiagnosticTrace.shared.record(
            dev.antigravity.shared.protocol.DiagnosticEventRecord(
                opId = dev.antigravity.shared.protocol.OperationDiagnosticTrace.shared.nextOperationId(),
                timestampEpochMs = System.currentTimeMillis(),
                operationKind = dev.antigravity.shared.protocol.DiagnosticOperationKind.RECONNECT,
                channel = dev.antigravity.shared.protocol.DiagnosticChannel.LOCAL,
                method = "AppGraph.uncaught",
                failureCategory = category,
                httpStatus = httpStatus,
                stateTransition = throwable::class.simpleName ?: "Throwable",
            ),
        )
    }

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + appExceptionHandler)
    val dismissTracker: LiveUpdateDismissTracker = LiveUpdateDismissTracker()
    val liveQueueDismissTracker: dev.antigravity.android.core.platform.LiveQueueDismissTracker =
        dev.antigravity.android.core.platform.LiveQueueDismissTracker()
    val liveQueueDecisionTracker: dev.antigravity.android.core.platform.LiveQueueDecisionTracker =
        dev.antigravity.android.core.platform.LiveQueueDecisionTracker()

    /** Outlives every Activity: the launch picture is shown once in the life of the process. */
    internal val launchGate = LaunchGate()

    @Volatile
    var isAppInForeground: Boolean = false

    @Volatile
    var isLiveQueueCardActive: Boolean = false

    @Volatile
    var isLiveProgressForegroundServiceRunning: Boolean = false

    /**
     * Maps Android `ComponentCallbacks2.onTrimMemory` levels into KMP + Android image/projection
     * cache trimming without evicting Running, Waiting, Unread, Active, or Outbox sessions.
     */
    fun handleTrimMemory(level: Int) {
        val pressureCode = when {
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> 2
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> 1
            else -> return
        }
        dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.trimMemory(
            clearAll = pressureCode >= 2,
        )
        dev.antigravity.android.core.ui.components.AndroidInlineWebViewPool.trimMemory(
            clearAll = pressureCode >= 2,
        )
        if (pressureCode >= 1) {
            dev.antigravity.android.core.ui.components.AndroidMarkdownAstCache.clearAll()
            dev.antigravity.android.core.ui.components.AndroidMarkdownReplyPlanCache.clearAll()
            dev.antigravity.android.core.ui.components.AndroidMarkdownTableWidthCache.clearAll()
            dev.antigravity.android.core.ui.components.AndroidHighlightedCodeCache.clearAll()
            dev.antigravity.android.core.ui.components.AndroidPdfThumbnailCache.clearAll()
            dev.antigravity.android.core.ui.components.AndroidInlineEmbedHeightCache.clearAll()
            dev.antigravity.android.ui.chat.AndroidAutomationMentionsCache.clearAll()
            dev.antigravity.android.ui.review.AndroidDiffLineHighlightCache.clearAll()
        }
        coordinatorInstance?.handleMemoryPressure(pressureCode)
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var coordinatorInstance: AntigravityCoreCoordinator? = null

    private class SavedConversations(val coordinator: AntigravityCoreCoordinator, val loading: Job)

    /** Guarded by [lock]. They are loaded once for each coordinator. */
    private var savedConversations: SavedConversations? = null

    @Volatile
    private var secretStoreInstance: AndroidSecretStore? = null

    @Volatile
    private var preferencesStoreInstance: AndroidPreferencesStore? = null

    @Volatile
    private var projectionStorageInstance: AndroidProjectionStorage? = null

    @Volatile
    private var liveQueueStoreInstance: dev.antigravity.android.core.platform.AndroidLiveQueueStore? = null

    fun init(context: Context) {
        val ctx = context.applicationContext
        if (appContext != null && coordinatorInstance != null) return
        synchronized(lock) {
            if (appContext == null) {
                appContext = ctx
            }
            if (PlatformRelayUserAgentRegistry.overrideUserAgent.isNullOrBlank()) {
                PlatformRelayUserAgentRegistry.overrideUserAgent =
                    CloudRelayCookieBridge.defaultAndroidChromeUserAgent()
                appScope.launch(Dispatchers.IO) {
                    try {
                        // Defer Chromium WebView classloading past Frame 0 Compose inflation;
                        // defaultAndroidChromeUserAgent() already serves initial requests cleanly.
                        delay(1_500L)
                        // Chromium takes the main thread for 100 ms and more: not while the launch picture opens.
                        withTimeoutOrNull(5_000L) { launchGate.isMoving.first { !it } }
                        val nativeUa = WebSettings.getDefaultUserAgent(ctx)
                        if (!nativeUa.isNullOrBlank()) {
                            PlatformRelayUserAgentRegistry.overrideUserAgent =
                                CloudRelayCookieBridge.sanitizeUserAgentForGoogleOAuth(nativeUa)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Keep non-blocking Android Chrome fallback User-Agent.
                    }
                }
            }
            if (coordinatorInstance == null) {
                val secrets = AndroidSecretStore(ctx).also { secretStoreInstance = it }
                val prefs = (preferencesStoreInstance ?: AndroidPreferencesStore(ctx).also {
                    preferencesStoreInstance = it
                })
                val storage = AndroidProjectionStorage(ctx).also { projectionStorageInstance = it }
                val network = AndroidNetworkReachabilityMonitor(ctx)
                val power = AndroidPowerStateProvider(ctx)
                val liveCookies = AndroidLiveCookieProvider(ctx)

                coordinatorInstance = AntigravityCoreCoordinator(
                    secretStore = secrets,
                    networkMonitor = network,
                    powerStateProvider = power,
                    preferencesStore = prefs,
                    projectionStorage = storage,
                    scope = appScope,
                    liveCookieProvider = liveCookies,
                ).apply {
                    onMarkReadNotificationClear = { cascadeId ->
                        dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher
                            .clearAlertNotification(ctx, cascadeId)
                        // The app isn't open then, so nothing else would put out the dot on the widget.
                        AntigravityAgentsGlanceWidget.updateAllWidgets(ctx)
                    }
                    onMarkReadRefused = { AntigravityAgentsGlanceWidget.updateAllWidgets(ctx) }
                }
            }
        }
    }

    /**
     * Off-main-thread cold-start prewarm invoked from [AntigravityApplication.onCreate] so
     * `SharedPreferences` XML loading, persisted JSON decoding, notification channel creation,
     * and offline projection hydration never block Frame 0 on the main thread.
     */
    fun prewarmAsync(
        context: Context,
        onCoordinatorReady: ((AntigravityCoreCoordinator) -> Unit)? = null,
    ) {
        val ctx = context.applicationContext
        if (appContext == null) {
            appContext = ctx
        }
        appScope.launch(Dispatchers.IO) {
            try {
                val prefs = synchronized(lock) {
                    preferencesStoreInstance ?: AndroidPreferencesStore(ctx).also {
                        preferencesStoreInstance = it
                    }
                }
                prefs.prewarm()
                // Also prewarm voice dictation SharedPreferences XML off the main thread.
                runCatching {
                    ctx.getSharedPreferences("antigravity_voice_prefs", Context.MODE_PRIVATE).all
                }
                init(ctx)
                val coordinator = coordinatorInstance ?: return@launch
                // Segment diagnostics send up to three extra read-only requests after a slow request, so it stays off on Play builds.
                coordinator.setRelaySegmentProbeEnabled(
                    detectAndroidDistributionChannel(ctx) != AppDistributionChannel.ANDROID_GOOGLE_PLAY,
                )
                onCoordinatorReady?.invoke(coordinator)
                awaitSavedConversations(ctx)
                try {
                    AndroidLiveUpdateBuilder.ensureChannels(ctx)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort notification channel setup off the main startup thread.
                }
                if (!coordinator.isVerificationMode) {
                    val hasCachedContent = coordinator.syncState.value.summaries.isNotEmpty() ||
                        coordinator.connectionState.value.knownHosts.isNotEmpty()
                    coordinator.beginLaunchOrResumeSession(
                        triggerLabel = "cold_launch",
                        targetHostId = coordinator.connectionState.value.activeHost?.instanceId,
                        cacheState = if (hasCachedContent) "hit" else "miss",
                    )
                    if (hasCachedContent) {
                        coordinator.markLaunchResumeMilestone("firstContent")
                    }
                    try {
                        coordinator.restoreSavedSession()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // Handshake failure is reflected in ConnectionState; never crash startup.
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Best-effort off-main startup prewarm; synchronous fallback remains available.
            } finally {
                // The coordinator says so itself as soon as it has read the stored data. An error on the way must not
                // keep the launch picture up.
                coordinatorInstance?.endLaunchDataWait()
            }
        }
    }

    /**
     * Returns when the conversations saved on the phone are loaded, or could not be. A process that was only started for
     * the widget or a tap in a notification would otherwise take an empty list for the truth.
     */
    suspend fun awaitSavedConversations(context: Context) {
        val coordinator = coordinator(context)
        val loading = synchronized(lock) {
            savedConversations?.takeIf { it.coordinator === coordinator }
                ?: SavedConversations(
                    coordinator = coordinator,
                    // A failure is recorded by the scope, and the app goes on without them.
                    loading = appScope.launch(Dispatchers.IO) { coordinator.hydrateOfflineCache() },
                ).also { savedConversations = it }
        }.loading
        loading.join()
    }

    fun coordinator(context: Context): AntigravityCoreCoordinator {
        coordinatorInstance?.let { return it }
        init(context)
        return requireNotNull(coordinatorInstance)
    }

    fun secretStore(context: Context): AndroidSecretStore {
        secretStoreInstance?.let { return it }
        init(context)
        return requireNotNull(secretStoreInstance)
    }

    fun preferencesStore(context: Context): AndroidPreferencesStore {
        preferencesStoreInstance?.let { return it }
        init(context)
        return requireNotNull(preferencesStoreInstance)
    }

    fun projectionStorage(context: Context): AndroidProjectionStorage {
        projectionStorageInstance?.let { return it }
        init(context)
        return requireNotNull(projectionStorageInstance)
    }

    fun liveQueueStore(context: Context): dev.antigravity.android.core.platform.AndroidLiveQueueStore {
        liveQueueStoreInstance?.let { return it }
        synchronized(lock) {
            liveQueueStoreInstance?.let { return it }
            return dev.antigravity.android.core.platform.AndroidLiveQueueStore(context.applicationContext).also {
                liveQueueStoreInstance = it
            }
        }
    }
}
