package dev.antigravity.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.AndroidSharePayloadParser
import dev.antigravity.android.core.platform.AntigravityPerfTrace
import dev.antigravity.android.core.platform.SharedIncomingPayload
import dev.antigravity.android.core.ui.motion.prefersReducedMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.launch.LaunchClock
import dev.antigravity.android.ui.launch.LaunchCover
import dev.antigravity.android.ui.launch.LaunchDataEffect
import dev.antigravity.android.ui.launch.LaunchMotion
import dev.antigravity.android.ui.launch.LaunchPageHost
import dev.antigravity.android.ui.launch.LaunchStart
import dev.antigravity.android.ui.launch.isLaunchScreenOfSystem
import dev.antigravity.android.ui.launch.launchPicture
import dev.antigravity.android.ui.liveprogress.AgentProgressForegroundService
import dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher
import dev.antigravity.android.ui.liveprogress.AndroidShareIntakeScreen
import dev.antigravity.android.ui.liveprogress.AntigravityAgentsGlanceWidget
import dev.antigravity.android.ui.liveprogress.defaultLiveProgressSpecSnapshot
import dev.antigravity.android.ui.liveprogress.formatSharedPayloadForDraft
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ApprovalRequestReference
import dev.antigravity.shared.model.AppAppearanceMode
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.LaunchPage
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Main edge-to-edge Android Activity hosting [AntigravityAppRoot], wiring
 * `antigravity://verify/<case>` ESDD deep links,
 * `antigravity://cascade/<id>` notification tap links, pairing URIs, and Android `ACTION_SEND` shares.
 */
class MainActivity : FragmentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Permission result is checked dynamically before posting alerts.
    }
    private var hasAutoRequestedNotificationPermission: Boolean = false

    private var activeCoordinator by mutableStateOf<AntigravityCoreCoordinator?>(null)
    private var activeVerifyScene by mutableStateOf<EsddVerifySceneCase?>(null)
    private var activeShowcaseScene by mutableStateOf<AndroidShowcaseScene?>(null)
    private var darkThemeOverride by mutableStateOf<Boolean?>(null)
    private var deepLinkCascadeId by mutableStateOf<String?>(null)
    private var deepLinkNavigationNonce by mutableStateOf(0)
    private var pendingSharedPayload by mutableStateOf<SharedIncomingPayload?>(null)
    private var hasReportedFullyDrawn: Boolean = false
    private var pendingBackgroundSuspendJob: Job? = null
    private var backgroundGraceGeneration: Long = 0L

    /** The launch picture over the first page. Null: this start shows none. */
    private var launchMotion: LaunchMotion? = null

    /** The app's own appearance, once the page has said it. Until then it is the phone's. */
    private var isAppDark by mutableStateOf<Boolean?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        AntigravityPerfTrace.begin(AntigravityPerfTrace.SECTION_APP_LAUNCH_ACTIVITY)
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        styleSystemBars()

        val isShareOpen = savedInstanceState?.getBoolean(KEY_IS_SHARE_OPEN)
        applyLaunchIntent(intent, isShareOpenAgain = isShareOpen)

        val isFromIcon = isFromIcon()
        val launchClock = LaunchClock()
        val motion = createLaunchMotion(isFromIcon, launchClock)
        launchMotion = motion
        if (motion != null) AppGraph.launchGate.launchBegins()

        setContent {
            val coordinator = activeCoordinator ?: AppGraph.coordinator(applicationContext)
            val sharedPayload = pendingSharedPayload
            Box(modifier = Modifier.fillMaxSize()) {
                LaunchPageHost(motion, isAppDark = isAppDark ?: isPhoneDark()) {
                    AntigravityAppRoot(
                        coordinator = coordinator,
                        initialVerifyScene = activeVerifyScene,
                        initialShowcaseScene = activeShowcaseScene,
                        darkThemeOverride = darkThemeOverride,
                        deepLinkCascadeId = deepLinkCascadeId,
                        deepLinkNavigationNonce = deepLinkNavigationNonce,
                        onResolvedDarkThemeChanged = { isDark ->
                            isAppDark = isDark
                            styleSystemBars()
                        },
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                        onRequestNotificationPermission = { forceFromUserToggle ->
                            requestNotificationPermissionIfNeeded(forceFromUserToggle = forceFromUserToggle)
                        },
                        onLaunchPageChanged = { page ->
                            motion?.pageChanged(if (pendingSharedPayload != null) LaunchPage.OTHER else page)
                        },
                    )
                }
                if (sharedPayload != null) {
                    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
                    val appearance = settingsState.appearance
                    val isDark = darkThemeOverride ?: when (appearance.appearanceMode) {
                        AppAppearanceMode.DARK -> true
                        AppAppearanceMode.LIGHT -> false
                        AppAppearanceMode.SYSTEM -> isSystemInDarkTheme()
                    }
                    AntigravityTheme(
                        darkTheme = isDark,
                        useDynamicColor = appearance.useDynamicColor,
                        language = appearance.language,
                    ) {
                        AndroidShareIntakeScreen(
                            coordinator = coordinator,
                            payload = sharedPayload,
                            sendScope = AppGraph.appScope,
                            onDismiss = { pendingSharedPayload = null },
                            onOpenConversation = { newCascadeId ->
                                pendingSharedPayload = null
                                deepLinkCascadeId = newCascadeId
                                deepLinkNavigationNonce += 1
                            },
                        )
                    }
                    SideEffect { motion?.pageChanged(LaunchPage.OTHER) }
                }
                if (motion != null) {
                    LaunchDataEffect(motion, coordinator)
                    LaunchedEffect(motion) {
                        try {
                            snapshotFlow { motion.isCovering }.first { !it }
                            if (isAppDark != isPhoneDark()) styleSystemBars()
                            snapshotFlow { motion.isOver }.first { it }
                        } finally {
                            AppGraph.launchGate.launchIsOver()
                        }
                    }
                    LaunchCover(motion, launchClock, isAppDark = isAppDark ?: isPhoneDark())
                }
            }
        }
        if (motion != null && isFromIcon) {
            splashScreen.setOnExitAnimationListener { provider ->
                motion.start(provider.launchPicture(page = findViewById(android.R.id.content)))
                // The next drawing already has to have all of it where the system had it. Told with the next frame of the
                // clock, which can be late now, it would jump there.
                Snapshot.sendApplyNotifications()
                provider.remove()
                // On Android 12 and later that gave the bars the look of the theme.
                styleSystemBars()
            }
        }
        window?.decorView?.post {
            if (!hasReportedFullyDrawn) {
                hasReportedFullyDrawn = true
                activeCoordinator?.markLaunchResumeMilestone("firstFrame")
                runCatching { reportFullyDrawn() }
            }
        }
        AntigravityPerfTrace.end()
    }

    private fun createLaunchMotion(isFromIcon: Boolean, clock: LaunchClock): LaunchMotion? =
        LaunchMotion.of(
            start = LaunchStart(
                isFirst = AppGraph.launchGate.claimFirstPage(),
                startedInBackground = AppGraph.launchGate.startedInBackground,
                isStaged = activeVerifyScene != null || activeShowcaseScene != null ||
                    activeCoordinator?.isVerificationMode == true,
                isFromIcon = isFromIcon,
                reduceMotion = prefersReducedMotion(this),
            ),
            // Since Android 12 the launch screen has its icon only for sure when the app is opened from its own.
            showsMark = isFromIcon || !isLaunchScreenOfSystem,
            showsWords = isFromIcon && isLaunchScreenOfSystem,
            clock = clock::ms,
        )

    /** Not from a notification, a link, a share or the widget: they have something of their own to show. */
    private fun isFromIcon(): Boolean = intent?.action == Intent.ACTION_MAIN && intent.data == null &&
        pendingSharedPayload == null && deepLinkCascadeId == null

    private fun isPhoneDark(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** The icons of the bars fit what is under them: the launch picture has the phone's appearance, the page the app's. */
    private fun styleSystemBars() {
        val isCovering = launchMotion?.isCovering == true
        val isDark = if (isCovering) isPhoneDark() else isAppDark ?: isPhoneDark()
        val barStyle = if (isDark) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle,
        )
        if (!isCovering) {
            val canvasColor = AntigravityDesignTokens.extendedColors(darkTheme = isDark).canvasObsidian.toArgb()
            window?.setBackgroundDrawable(ColorDrawable(canvasColor))
        }
    }

    override fun onResume() {
        super.onResume()
        styleSystemBars()
    }

    private fun requestNotificationPermissionIfNeeded(forceFromUserToggle: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (activeVerifyScene != null || activeShowcaseScene != null) return
        val coordinator = activeCoordinator ?: AppGraph.coordinator(applicationContext)
        if (coordinator.isVerificationMode) return
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!forceFromUserToggle) {
            if (hasAutoRequestedNotificationPermission) return
            val prefs = getSharedPreferences(NOTIFICATION_PERMISSION_PREFS_NAME, MODE_PRIVATE)
            if (prefs.getBoolean(KEY_AUTO_REQUESTED_NOTIFICATION_PERMISSION, false)) {
                hasAutoRequestedNotificationPermission = true
                return
            }
            hasAutoRequestedNotificationPermission = true
            prefs.edit().putBoolean(KEY_AUTO_REQUESTED_NOTIFICATION_PERMISSION, true).apply()
        }
        runCatching {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyLaunchIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_IS_SHARE_OPEN, pendingSharedPayload != null)
    }

    override fun onStart() {
        super.onStart()
        AppGraph.isAppInForeground = true
        backgroundGraceGeneration += 1L
        val hadPendingShortGrace = pendingBackgroundSuspendJob?.isActive == true
        pendingBackgroundSuspendJob?.cancel()
        pendingBackgroundSuspendJob = null
        val coordinator = activeCoordinator ?: return
        coordinator.setAppForeground(true)
        if (!coordinator.isVerificationMode) {
            // Once the user enters the app, clear any background Live Update / unread queue notification
            // and reset swipe-away dismissal suppression.
            AppGraph.liveQueueDismissTracker.clear()
            AppGraph.dismissTracker.clearAll()
            AgentProgressForegroundService.stop(this)
            coordinator.markLiveTasksAcknowledged()
            val triggerLabel = if (!deepLinkCascadeId.isNullOrBlank()) "deep_link" else "foreground_resume"
            lifecycleScope.launch {
                try {
                    if (hadPendingShortGrace && !coordinator.connectionState.value.isNetworkingSuspended) {
                        coordinator.beginLaunchOrResumeSession(
                            triggerLabel = "brief_active",
                            targetHostId = coordinator.connectionState.value.activeHost?.instanceId,
                            cacheState = if (coordinator.syncState.value.summaries.isNotEmpty()) "hit" else "miss",
                        )
                        coordinator.refreshAvailableRelayHostsIfStale(
                            minIntervalMs = 5_000L,
                            verifyEndToEnd = false,
                        )
                        if (coordinator.chatState.value.pendingOutboxCount > 0) {
                            coordinator.replayPendingOutbox()
                        }
                        coordinator.onForegroundLightweightCatchUp()
                    } else {
                        coordinator.onForeground(
                            requireStrongVerify = false,
                            triggerLabel = triggerLabel,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort foreground resume.
                }
            }
        }
    }

    private var publishedBackgroundLiveUpdateOnLeave: Boolean = false

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        publishedBackgroundLiveUpdateOnLeave = publishBackgroundLiveUpdateIfNeeded()
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) {
            return
        }
        launchMotion?.wentToBackground()
        AppGraph.isAppInForeground = false
        val coordinator = activeCoordinator ?: return
        coordinator.setAppForeground(false)
        if (!coordinator.isVerificationMode) {
            // What was read in the app loses its dot on the widget too.
            AntigravityAgentsGlanceWidget.updateAllWidgets(applicationContext)
            val keepingLiveSyncInService = if (publishedBackgroundLiveUpdateOnLeave) {
                publishedBackgroundLiveUpdateOnLeave = false
                true
            } else {
                publishBackgroundLiveUpdateIfNeeded()
            }
            if (!keepingLiveSyncInService) {
                pendingBackgroundSuspendJob?.cancel()
                val scheduledGraceGeneration = backgroundGraceGeneration
                pendingBackgroundSuspendJob = lifecycleScope.launch {
                    try {
                        delay(ConnectionPowerPolicy.SHORT_BACKGROUND_GRACE_MS)
                        if (backgroundGraceGeneration == scheduledGraceGeneration &&
                            !AppGraph.isAppInForeground &&
                            !coordinator.isVerificationMode
                        ) {
                            coordinator.onBackground()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort deferred background suspension.
                    }
                }
            }
        }
    }

    /**
     * Reconciles and persists the Android Live Queue when leaving the app:
     * - If active waiting/running tasks exist, starts [AgentProgressForegroundService] with live sync
     *   and returns `true` so `onStop()` keeps streams alive until tasks settle.
     * - If only unread/failed items exist, posts a normal swipeable notification directly (never
     *   starting the foreground service) and returns `false`.
     */
    private fun publishBackgroundLiveUpdateIfNeeded(): Boolean {
        val coordinator = activeCoordinator ?: return false
        if (coordinator.isVerificationMode) return false
        val nowMs = System.currentTimeMillis()
        val store = AppGraph.liveQueueStore(applicationContext)
        val previous = store.load() ?: dev.antigravity.shared.model.LiveQueueState()
        val updated = dev.antigravity.shared.model.LiveQueue.update(
            previous = previous,
            summaries = coordinator.syncState.value.summaries,
            isHostOnline = { summary -> coordinator.isHostOnlineForSummary(summary) },
            nowEpochMs = nowMs,
            requestIdOf = { step -> ApprovalRequestReference.of(step).encoded },
        )
        if (updated.isEmpty) {
            store.clear()
            return false
        }
        store.save(updated)
        return AgentProgressForegroundService.presentQueueState(
            context = this,
            state = updated,
            previousItems = previous.items,
            nowEpochMs = nowMs,
        )
    }

    /**
     * @param isShareOpenAgain null for a new intent. A page that is made again, because the phone was turned for example,
     * has the same intent, which was followed then: the page keeps its own place, and what was shared stays only if it was
     * still open.
     */
    private fun applyLaunchIntent(incomingIntent: Intent?, isShareOpenAgain: Boolean? = null) {
        val dataUri = incomingIntent?.data

        // 0. NotebookLM Google OAuth 2.0 PKCE redirect (`com.googleusercontent.apps.<id>:/oauth2redirect` or `pocketion://oauth/notebooklm`)
        if (dev.antigravity.android.ui.notebooklm.NotebookLmAuthClient.isNotebookLmOAuthCallback(dataUri) && dataUri != null) {
            lifecycleScope.launch {
                dev.antigravity.android.ui.notebooklm.NotebookLmAuthClient.handleOAuthCallback(
                    context = applicationContext,
                    uri = dataUri,
                )
            }
            return
        }

        // 1. Deterministic ESDD verification deep link (`pocketion://verify/<case>`)
        val verifyScene = resolveVerifySceneFromUri(dataUri)
        if (verifyScene != null) {
            activeCoordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
            activeVerifyScene = verifyScene
            activeShowcaseScene = null
            pendingSharedPayload = null
            darkThemeOverride = resolveAppearanceOverride(dataUri)
            return
        }

        // 1b. Extra app-local showcase deep links (`pocketion://showcase/<slug>`)
        if (isStopShowcaseNotificationUri(dataUri)) {
            AgentProgressForegroundService.stop(this)
            return
        }
        val showcaseScene = resolveShowcaseSceneFromUri(dataUri)
        if (showcaseScene != null) {
            activeCoordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
            activeVerifyScene = null
            activeShowcaseScene = showcaseScene
            pendingSharedPayload = null
            darkThemeOverride = resolveAppearanceOverride(dataUri)
            if (showcaseScene == AndroidShowcaseScene.LIVE_UPDATE_NOTIFICATION) {
                AgentProgressForegroundService.startOrUpdate(
                    context = this,
                    snapshot = defaultLiveProgressSpecSnapshot(),
                    liveSyncEnabled = false,
                )
            }
            return
        }

        // 2. Normal production coordinator
        val coordinator = AppGraph.coordinator(applicationContext)
        activeCoordinator = coordinator
        activeVerifyScene = null
        activeShowcaseScene = null
        darkThemeOverride = resolveAppearanceOverride(dataUri)

        // 3. Incoming Android Share Intent (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`)
        if (isShareOpenAgain != null) {
            pendingSharedPayload = if (isShareOpenAgain) AndroidSharePayloadParser.parse(this, incomingIntent) else null
            return
        }
        // Always route into a fresh Share-into-new-conversation intake screen (`v2-and-share.png`)
        // without hijacking or overwriting an existing open conversation's draft.
        val sharedPayload = AndroidSharePayloadParser.parse(this, incomingIntent)
        if (sharedPayload != null) {
            pendingSharedPayload = sharedPayload
            val formatted = formatSharedPayloadForDraft(sharedPayload)
            if (formatted.isNotEmpty()) {
                coordinator.chatStore.setHomeDraftInputText(formatted)
            }
            return
        }

        // 4. Notification or Deep Link targeting a specific Cascade conversation, New Conversation, or Pairing URI
        val extraCascadeId = incomingIntent?.getStringExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID)
        if (!extraCascadeId.isNullOrBlank()) {
            pendingSharedPayload = null
            AndroidNotificationDispatcher.clearAlertNotification(this, extraCascadeId)
            val conn = coordinator.connectionState.value
            val shouldMarkRefreshing = !coordinator.isVerificationMode &&
                (conn.hasPairedBackend || conn.isConnected) &&
                conn.isDeviceNetworkReachable
            coordinator.chatStore.setActiveCascade(
                cascadeId = extraCascadeId,
                markLoadingIfEmpty = shouldMarkRefreshing,
                markSyncingLatest = shouldMarkRefreshing,
            )
            deepLinkCascadeId = extraCascadeId
            deepLinkNavigationNonce += 1
            return
        }

        if (dataUri != null &&
            (dataUri.scheme.equals("pocketion", ignoreCase = true) ||
                dataUri.scheme.equals("pocketagy", ignoreCase = true) ||
                dataUri.scheme.equals("antigravity", ignoreCase = true))
        ) {
            val host = dataUri.host.orEmpty().lowercase()
            if (host == "new" || host == "new-conversation") {
                pendingSharedPayload = null
                deepLinkCascadeId = null
                coordinator.chatStore.setActiveCascade(
                    cascadeId = "",
                    markLoadingIfEmpty = false,
                    markSyncingLatest = false,
                )
            } else if (host == "cascade" || host == "c") {
                val cascadeId = dataUri.lastPathSegment.orEmpty()
                if (cascadeId.isNotEmpty()) {
                    pendingSharedPayload = null
                    AndroidNotificationDispatcher.clearAlertNotification(this, cascadeId)
                    val conn = coordinator.connectionState.value
                    val shouldMarkRefreshing = !coordinator.isVerificationMode &&
                        (conn.hasPairedBackend || conn.isConnected) &&
                        conn.isDeviceNetworkReachable
                    coordinator.chatStore.setActiveCascade(
                        cascadeId = cascadeId,
                        markLoadingIfEmpty = shouldMarkRefreshing,
                        markSyncingLatest = shouldMarkRefreshing,
                    )
                    deepLinkCascadeId = cascadeId
                    deepLinkNavigationNonce += 1
                }
            } else if (RemoteHostInstance.isDirectLanPairingUri(dataUri.toString()) ||
                RemoteHostInstance.parseRemoteControlTarget(dataUri.toString()) != null
            ) {
                receivePairingLink(incomingIntent, coordinator)
            }
        } else if (dataUri != null &&
            dataUri.scheme.equals("https", ignoreCase = true) &&
            RemoteHostInstance.parseRemoteControlTarget(dataUri.toString()) != null
        ) {
            receivePairingLink(incomingIntent, coordinator)
        }
    }

    /** Another app or a web page sent it. A page that is made again gets the same intent, which has been answered then. */
    private fun receivePairingLink(from: Intent?, coordinator: AntigravityCoreCoordinator) {
        val link = from?.dataString ?: return
        from.data = null
        lifecycleScope.launch { coordinator.receivePairingLink(link) }
    }

    companion object {
        fun resolveVerifySceneFromUri(uri: Uri?): EsddVerifySceneCase? {
            if (uri == null) return null
            if (!uri.scheme.equals("pocketion", ignoreCase = true) &&
                !uri.scheme.equals("pocketagy", ignoreCase = true) &&
                !uri.scheme.equals("antigravity", ignoreCase = true)
            ) {
                return null
            }
            if (!uri.host.equals("verify", ignoreCase = true)) return null
            val rawSlug = uri.lastPathSegment?.trim().orEmpty()
            if (rawSlug.isEmpty()) return null

            EsddVerifySceneCase.entries.firstOrNull {
                it.rawValue.equals(rawSlug, ignoreCase = true) || it.name.equals(rawSlug, ignoreCase = true)
            }?.let { return it }

            return when (rawSlug.lowercase()) {
                "ue01", "agents-home", "new-conversation" -> EsddVerifySceneCase.AGENTS_HOME
                "ue01b", "sidebar-drawer", "sidebar" -> EsddVerifySceneCase.SIDEBAR_DRAWER
                "ue02", "display-options" -> EsddVerifySceneCase.DISPLAY_OPTIONS
                "ue03", "context-menu-pin", "context-menu" -> EsddVerifySceneCase.CONTEXT_MENU_PIN
                "ue05", "create-project", "new-project" -> EsddVerifySceneCase.CREATE_PROJECT
                "ue06", "automations" -> EsddVerifySceneCase.AUTOMATIONS
                "ue06b", "automation-detail" -> EsddVerifySceneCase.AUTOMATION_DETAIL
                "ue06c", "automation-edit" -> EsddVerifySceneCase.AUTOMATION_EDIT
                "ue07", "chat-and-composer" -> EsddVerifySceneCase.CHAT_AND_COMPOSER
                "ue07b", "permissions-preset", "preset" -> EsddVerifySceneCase.PERMISSIONS_PRESET
                "ue08", "add-context" -> EsddVerifySceneCase.ADD_CONTEXT
                "ue08b", "slash-menu", "slash" -> EsddVerifySceneCase.SLASH_MENU
                "ue09", "model-and-mode", "model" -> EsddVerifySceneCase.MODEL_AND_MODE
                "ue10", "structured-question", "ask" -> EsddVerifySceneCase.STRUCTURED_QUESTION
                "ue11", "plan-review" -> EsddVerifySceneCase.PLAN_REVIEW
                "ue12", "turn-diff-review", "diff" -> EsddVerifySceneCase.TURN_DIFF_REVIEW
                "ue13", "live-activity-spec", "live-updates-spec", "live-update" -> EsddVerifySceneCase.LIVE_ACTIVITY_SPEC
                "ue14", "rules-and-skills", "customizations" -> EsddVerifySceneCase.RULES_AND_SKILLS
                "ue15", "settings" -> EsddVerifySceneCase.SETTINGS
                else -> null
            }
        }

        private fun resolveAppearanceOverride(uri: Uri?): Boolean? {
            val raw = uri?.getQueryParameter("appearance")?.trim()?.lowercase() ?: return null
            return when (raw) {
                "dark" -> true
                "light" -> false
                else -> null
            }
        }

        fun resolveShowcaseSceneFromUri(uri: Uri?): AndroidShowcaseScene? {
            if (uri == null) return null
            if (!uri.scheme.equals("pocketion", ignoreCase = true) &&
                !uri.scheme.equals("pocketagy", ignoreCase = true) &&
                !uri.scheme.equals("antigravity", ignoreCase = true)
            ) {
                return null
            }
            if (!uri.host.equals("showcase", ignoreCase = true)) return null
            val rawSlug = uri.lastPathSegment?.trim().orEmpty()
            if (rawSlug.isEmpty()) return null

            // `ue21-branch` on the iPhone is `UE21_BRANCH` here.
            val name = rawSlug.replace('-', '_')
            AndroidShowcaseScene.entries.firstOrNull {
                it.rawValue.equals(name, ignoreCase = true) || it.name.equals(name, ignoreCase = true)
            }?.let { return it }

            return when (rawSlug.lowercase()) {
                "ue00", "welcome" -> AndroidShowcaseScene.WELCOME
                "ue00b", "connect-host", "connect" -> AndroidShowcaseScene.CONNECT_HOST
                "ue01c", "global-search", "search" -> AndroidShowcaseScene.GLOBAL_SEARCH
                "ue06d", "automation-new", "new-automation" -> AndroidShowcaseScene.AUTOMATION_NEW
                "ue07c", "conversation-overview", "overview" -> AndroidShowcaseScene.CONVERSATION_OVERVIEW
                "ue09b", "model-usage", "usage" -> AndroidShowcaseScene.MODEL_USAGE
                "ue13b", "live-update-notification", "live-notification" -> AndroidShowcaseScene.LIVE_UPDATE_NOTIFICATION
                "ue07e", "steps-rail-running" -> AndroidShowcaseScene.STEPS_RAIL_RUNNING
                "ue07f", "steps-rail-done" -> AndroidShowcaseScene.STEPS_RAIL_DONE
                "ue07g", "steps-rail-open" -> AndroidShowcaseScene.STEPS_RAIL_OPEN
                "ue07h", "steps-rail-waiting" -> AndroidShowcaseScene.STEPS_RAIL_WAITING
                else -> null
            }
        }

        private fun isStopShowcaseNotificationUri(uri: Uri?): Boolean {
            if (uri == null) return false
            if (!uri.scheme.equals("pocketion", ignoreCase = true) &&
                !uri.scheme.equals("pocketagy", ignoreCase = true) &&
                !uri.scheme.equals("antigravity", ignoreCase = true)
            ) {
                return false
            }
            if (!uri.host.equals("showcase", ignoreCase = true)) return false
            val slug = uri.lastPathSegment?.trim()?.lowercase().orEmpty()
            return slug == "stop-live-notification" || slug == "stop_live_notification"
        }

        private const val KEY_IS_SHARE_OPEN = "is_share_open"
        private const val NOTIFICATION_PERMISSION_PREFS_NAME = "pocket_ion_permission_prompts"
        private const val KEY_AUTO_REQUESTED_NOTIFICATION_PERMISSION = "notification_permission_auto_requested"
    }
}
