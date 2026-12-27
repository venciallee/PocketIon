package dev.antigravity.android

import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.AndroidPreferencesStore
import dev.antigravity.android.core.platform.AndroidProjectionStorage
import dev.antigravity.android.core.platform.AndroidSharePayloadParser
import dev.antigravity.android.core.platform.LiveUpdateDismissTracker
import dev.antigravity.android.core.ui.components.AntigravityFileIconHelpers
import dev.antigravity.android.core.ui.components.BRAND_TILE_MARK_SHARE
import dev.antigravity.android.core.ui.components.PocketIonHostMark
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.icons.toAccentSlot
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import java.io.File
import kotlin.math.pow
import dev.antigravity.android.ui.chat.formatPlanQuotaLabel
import dev.antigravity.android.ui.connectionLostText
import dev.antigravity.android.ui.hostPillMark
import dev.antigravity.android.ui.hostPillWord
import dev.antigravity.android.ui.hostStatusSlot
import dev.antigravity.android.ui.hostStatusText
import dev.antigravity.android.ui.hostStatusWord
import dev.antigravity.android.ui.selectedHostStatusText
import dev.antigravity.android.ui.text
import dev.antigravity.shared.domain.ApprovalCheckFailure
import dev.antigravity.shared.domain.ApprovalCheckProgress
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusReason
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.android.ui.home.hostDeviceMenuGlyphColor
import dev.antigravity.android.ui.home.hostScopeMenuIconTint
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SemanticIcon
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DesignSystemAndPlatformUnitTest {

    @Test
    fun allSemanticIconsMapToMaterialSymbolsWithoutException() {
        for (icon in SemanticIcon.entries) {
            val vector = icon.toMaterialIcon()
            assertNotNull("Missing Material icon mapping for $icon", vector)
        }
    }

    /** A file of the repository, wherever Gradle starts the tests. */
    private fun repositoryFile(path: String): File =
        generateSequence(File("").absoluteFile) { it.parentFile }.map { it.resolve(path) }.first { it.isFile }

    @Test
    fun theRingHasTheStopsOfTheIconSpec() {
        val mark = JSONObject(repositoryFile("assets/brand/icon-spec.json").readText()).getJSONObject("mark")
        val ring = mark.getJSONObject("ring")
        for ((appearance, isDark) in listOf("light" to false, "dark" to true)) {
            val wanted = (0 until ring.getJSONArray("offsets").length()).map { i ->
                ring.getJSONArray("offsets").getDouble(i).toFloat() to ring.getJSONArray(appearance).getString(i)
            }
            val stops = AntigravityDesignTokens.extendedColors(darkTheme = isDark).brandRingStops
                .map { (offset, color) -> offset to "#%06X".format(color.toArgb() and 0xFFFFFF) }
            assertEquals(appearance, wanted, stops)
        }
        assertEquals(mark.getDouble("androidMarkScale").toFloat(), BRAND_TILE_MARK_SHARE, 0f)
    }

    @Test
    fun iconsTheSystemColoursHaveOneColour() {
        for (path in listOf(
            "apps/android/core-platform/src/main/res/drawable/ic_stat_brand.xml",
            "apps/android/app/src/main/res/drawable/ic_launcher_monochrome.xml",
        )) {
            val xml = repositoryFile(path).readText()
            val colours = Regex("android:(?:fill|stroke)Color=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toSet() - "#00000000"
            assertEquals("$path: $colours", 1, colours.size)
            assertFalse(path, xml.contains("<gradient"))
        }
    }

    @Test
    fun concretePermissionPresetsMapToDistinctMaterialIcons() {
        assertEquals(SolidGlyphs.Eye, AgentPermissionPreset.REQUEST_REVIEW.semanticIcon.toMaterialIcon())
        assertEquals(Icons.Rounded.Lock, AgentPermissionPreset.DEFAULT_POLICY.semanticIcon.toMaterialIcon())
        assertEquals(SolidGlyphs.ShieldCheck, AgentPermissionPreset.AUTO.semanticIcon.toMaterialIcon())
        assertEquals(SolidGlyphs.ShieldAlert, AgentPermissionPreset.TURBO.semanticIcon.toMaterialIcon())
        val uniqueIcons = listOf(
            AgentPermissionPreset.REQUEST_REVIEW,
            AgentPermissionPreset.DEFAULT_POLICY,
            AgentPermissionPreset.AUTO,
            AgentPermissionPreset.TURBO,
        ).map { it.semanticIcon.toMaterialIcon() }.toSet()
        assertEquals(4, uniqueIcons.size)
    }

    @Test
    fun themeTokensPreserveLockedSemanticStatusAcrossDarkAndLight() {
        val darkObsidian = AntigravityDesignTokens.extendedColors(
            darkTheme = true,
        )
        val lightObsidian = AntigravityDesignTokens.extendedColors(
            darkTheme = false,
        )
        assertEquals(0xFF08090A.toInt(), darkObsidian.canvasBackgroundHex)
        assertEquals(0xFF8EB4FF.toInt(), darkObsidian.accentPeriwinkleHex)
        assertEquals(0xFFF2B866.toInt(), darkObsidian.statusWaitingHex)
        assertEquals(0xFF6FD8A6.toInt(), darkObsidian.statusDoneHex)
        assertEquals(0xFFF07167.toInt(), darkObsidian.statusErrorHex)
        assertEquals(0xFF808288.toInt(), darkObsidian.inkMuted.toArgb())

        // Light mode maintains high-contrast WCAG AA tokens (Porcelain #F4F5F7 + Ion Blue #255CE6)
        assertEquals(0xFFF4F5F7.toInt(), lightObsidian.canvasBackgroundHex)
        assertEquals(0xFF255CE6.toInt(), lightObsidian.accentPeriwinkleHex)
        assertEquals(0xFF8F5600.toInt(), lightObsidian.statusWaitingHex)
        assertEquals(0xFF157347.toInt(), lightObsidian.statusDoneHex)
        assertEquals(0xFFC2352C.toInt(), lightObsidian.statusErrorHex)
        assertEquals(0xFF686B72.toInt(), lightObsidian.inkMuted.toArgb())
        assertEquals(48, AntigravityDesignTokens.MIN_TOUCH_TARGET_DP)

        // v2 7-slot palette replaces Indigo -> Violet and Teal -> Cyan
        assertEquals(0xFFB794F6.toInt(), darkObsidian.slotViolet.toArgb())
        assertEquals(0xFFC4A9F8.toInt(), darkObsidian.slotVioletText.toArgb())
        assertEquals(0xFF7C3AED.toInt(), lightObsidian.slotVioletText.toArgb())
        assertEquals(0xFF5FD4E8.toInt(), darkObsidian.slotCyan.toArgb())
        assertEquals(0xFF0E7490.toInt(), lightObsidian.slotCyanText.toArgb())

        // Dark mode surface elevation ladder stays strictly monotonic, pure neutral carbon (B-R <= 4),
        // and hairline borders stay subtle.
        assertTrue(darkObsidian.canvasObsidian.red < darkObsidian.surfaceObsidian.red)
        assertTrue(darkObsidian.surfaceObsidian.red < darkObsidian.surfaceCard.red)
        assertTrue(darkObsidian.surfaceCard.red < darkObsidian.surfaceBubble.red)
        assertTrue(darkObsidian.surfaceBubble.red < darkObsidian.surfaceElevated.red)
        assertTrue(darkObsidian.surfaceElevated.red < darkObsidian.surfaceWell.red)
        assertTrue(darkObsidian.surfaceWell.red < darkObsidian.surfacePopover.red)
        listOf(
            darkObsidian.canvasObsidian,
            darkObsidian.surfaceObsidian,
            darkObsidian.surfaceCard,
            darkObsidian.composerUserBubble,
            darkObsidian.surfaceElevated,
            darkObsidian.composerStopBackground,
            darkObsidian.surfacePopover,
        ).forEach { surface ->
            val blueDelta = ((surface.blue - surface.red) * 255f)
            assertTrue("Dark obsidian surface must stay pure neutral carbon (B-R <= 4), got $blueDelta", blueDelta <= 4.1f)
        }
        assertEquals(0xFFF4F5F6.toInt(), darkObsidian.monochromeCtaBackground.toArgb())
        assertEquals(0xFF08090A.toInt(), darkObsidian.monochromeCtaForeground.toArgb())
        assertEquals(UeSpec.Palette.INK_LIGHT.toInt(), lightObsidian.monochromeCtaBackground.toArgb())
        assertEquals(0xFFFFFFFF.toInt(), lightObsidian.monochromeCtaForeground.toArgb())
        assertTrue(darkObsidian.cardBorder.alpha <= 0.12f)
        assertTrue(darkObsidian.subtleDivider.alpha <= 0.12f)

        // WCAG AA >= 4.5:1 contrast invariant across all Board 001 text & 7-slot tokens
        fun relativeLuminance(c: androidx.compose.ui.graphics.Color): Double {
            fun ch(v: Float): Double = if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
            return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
        }
        fun contrastRatio(fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color): Double {
            val l1 = relativeLuminance(fg)
            val l2 = relativeLuminance(bg)
            return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
        }
        listOf(
            darkObsidian.inkReading to darkObsidian.canvasObsidian,
            darkObsidian.inkBody to darkObsidian.surfaceCard,
            darkObsidian.inkSecondary to darkObsidian.surfaceCard,
            darkObsidian.inkMuted to darkObsidian.canvasObsidian,
            darkObsidian.inkMuted to darkObsidian.surfaceCard,
            lightObsidian.inkReading to lightObsidian.canvasObsidian,
            lightObsidian.inkBody to lightObsidian.surfaceCard,
            lightObsidian.inkSecondary to lightObsidian.canvasObsidian,
            lightObsidian.inkMuted to lightObsidian.canvasObsidian,
            lightObsidian.inkMuted to lightObsidian.surfaceCard,
        ).forEach { (fg, bg) ->
            val ratio = contrastRatio(fg, bg)
            assertTrue("Expected WCAG AA >= 4.5:1, got $ratio", ratio >= 4.5)
        }
        PocketIonAccentSlot.entries.forEach { slot ->
            val darkRatio = contrastRatio(slot.textColor(darkObsidian), darkObsidian.surfaceCard)
            val lightRatio = contrastRatio(slot.textColor(lightObsidian), lightObsidian.canvasObsidian)
            assertTrue("Slot $slot dark text contrast < 4.5:1 ($darkRatio)", darkRatio >= 4.5)
            assertTrue("Slot $slot light text contrast < 4.5:1 ($lightRatio)", lightRatio >= 4.5)
        }

        // Board 005 row spacing & alignment arithmetic invariants
        val spacing = AntigravityDesignTokens.Spacing
        assertEquals(
            spacing.androidRowTextStartX,
            spacing.androidRowLeadingInset + spacing.androidRowLeadSlotWidth + spacing.androidRowLeadToTextGap,
        )
        assertEquals(
            spacing.compactRowDividerInset,
            spacing.compactRowLeadingInset + spacing.compactRowLeadSlotWidth + spacing.compactRowLeadToTextGap,
        )

        // Board 004 MIT file helpers & Board 001 Permission Risk Ramp slots
        assertTrue(AntigravityFileIconHelpers.isGoModuleFile("services/ledger/go.mod"))
        assertFalse(AntigravityFileIconHelpers.isGoModuleFile("internal/ratelimit.go"))
        assertTrue(AntigravityFileIconHelpers.isTestFile("middleware/ratelimit_test.go"))
        assertEquals(PocketIonAccentSlot.EMERALD, AgentPermissionPreset.REQUEST_REVIEW.toAccentSlot())
        assertEquals(PocketIonAccentSlot.ION_BLUE, AgentPermissionPreset.AUTO.toAccentSlot())
        assertEquals(PocketIonAccentSlot.AMBER, AgentPermissionPreset.TURBO.toAccentSlot())
        for (icon in SemanticIcon.entries) {
            assertNotNull("Missing accent slot mapping for $icon", icon.toAccentSlot())
        }

        // Boards 153-160 + v2-ds-standard Android M3 Expressive springs resolve cleanly
        val expressive = AntigravityDesignProfile.forSdkInt(36)
        assertEquals(1400f, AntigravityMotion.Springs.FAST_SPATIAL_STIFFNESS)
        assertEquals(700f, AntigravityMotion.Springs.DEFAULT_SPATIAL_STIFFNESS)
        assertEquals(300f, AntigravityMotion.Springs.SLOW_SPATIAL_STIFFNESS)
        assertEquals(3800f, AntigravityMotion.Springs.FAST_EFFECTS_STIFFNESS)
        assertEquals(1600f, AntigravityMotion.Springs.DEFAULT_EFFECTS_STIFFNESS)
        assertEquals(800f, AntigravityMotion.Springs.SLOW_EFFECTS_STIFFNESS)
        assertNotNull(AntigravityMotion.Springs.defaultSpatial<Float>(reducedMotion = false))
        assertNotNull(AntigravityMotion.Springs.defaultSpatial<Float>(reducedMotion = true))
        assertEquals(UeSpec.Button.FULL, AntigravityDesignTokens.Metrics.buttonMediumHeight.value.toInt())
        assertEquals(UeSpec.Button.ROW, AntigravityDesignTokens.Metrics.buttonSmallHeight.value.toInt())
        assertEquals(UeSpec.Button.CHIP, AntigravityDesignTokens.Metrics.filterPillHeight.value.toInt())
        assertEquals(36, AntigravityDesignTokens.Metrics.toolbarPillHeight.value.toInt())
        assertEquals(24, AntigravityDesignTokens.IconSizes.androidBar.value.toInt())
        assertEquals(UeSpec.Wait.SHOW, AntigravityMotion.Loading.SHOW_DELAY_MS.toLong())
        assertEquals(300, AntigravityMotion.Navigation.SHARED_AXIS_DURATION_MS)
        assertNotNull(AntigravityMotion.LiveUpdate.oneShotChipPulseSpec(reducedMotion = false))
        assertNotNull(AntigravityMotion.Disclosure.expandEnterTransition(expressive))
        assertNotNull(AntigravityMotion.Composer.actionSlotTransition(reducedMotion = false))
        assertEquals(30, AntigravityMotion.Voice.WAVEFORM_FPS)
        assertNotNull(AntigravityMotion.ModelSwitch.effortThumbSpring(expressive))

        // Plan quota footer never duplicates trailing "Quota" / "额度"
        assertEquals(
            "Antigravity Starter Quota",
            formatPlanQuotaLabel("Antigravity Starter Quota", AppLanguage.ENGLISH),
        )
        assertEquals(
            "Google AI Pro Quota",
            formatPlanQuotaLabel("Google AI Pro", AppLanguage.ENGLISH),
        )
        assertEquals(
            "Antigravity Starter 额度",
            formatPlanQuotaLabel("Antigravity Starter Quota", AppLanguage.ZH_HANS),
        )
    }

    @Test
    fun android16LiveUpdateBuilderEnforcesPromotionAndSuppressionRules() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val running = LiveProgressSnapshot(
            cascadeId = "cas-rate-limiter",
            cascadeTitle = "Add rate limiter to /transfers",
            hostName = "MacBook Pro",
            workspaceName = "ledger-svc",
            branchName = "main",
            phase = LiveProgressPhase.RUNNING,
            currentStepIndex = 4,
            totalSteps = 7,
            activeToolAction = "go test ./internal/...",
            elapsedSeconds = 161,
            additions = 128,
            deletions = 14,
        )

        val runningSpec = AndroidLiveUpdateBuilder.buildRenderSpec(running)
        assertEquals("4/7", runningSpec.shortCriticalText)
        assertEquals(7, runningSpec.totalSegments)
        assertEquals(4, runningSpec.completedSegments)
        assertTrue(runningSpec.requestPromotedOngoing)
        assertFalse("Must never use custom RemoteViews for Android 16 promotion", runningSpec.usesCustomRemoteViews)
        assertFalse("Must never set colorized=true for Android 16 promotion", runningSpec.isColorized)

        val waiting = running.copy(
            phase = LiveProgressPhase.WAITING_APPROVAL,
            pendingApprovalCommand = "vegeta attack -rate=2000/s -duration=30s",
            pendingApprovalRequestId = "request-1",
        )
        val waitingSpec = AndroidLiveUpdateBuilder.buildRenderSpec(waiting)
        assertEquals("Needs you", waitingSpec.shortCriticalText)
        assertTrue(waitingSpec.requiresBiometricApprovalAction)
        assertTrue(waitingSpec.hasDenyAction)
        assertFalse(AndroidLiveUpdateBuilder.buildRenderSpec(waiting.copy(pendingApprovalRequestId = null)).hasDenyAction)

        val done = running.copy(phase = LiveProgressPhase.COMPLETED)
        val doneSpec = AndroidLiveUpdateBuilder.buildRenderSpec(done)
        assertEquals("+128 -14", doneSpec.shortCriticalText)

        val doneZeroDiff = running.copy(phase = LiveProgressPhase.COMPLETED, additions = 0, deletions = 0)
        assertEquals("Done", AndroidLiveUpdateBuilder.buildRenderSpec(doneZeroDiff).shortCriticalText)

        // Open-ended single run (totalSteps == 0) and legacy 53/53 snapshot must NEVER show 53/53 or Step 53
        val openEnded = running.copy(currentStepIndex = 53, totalSteps = 0, startedAtEpochMs = 1_700_000_000_000L)
        val openEndedSpec = AndroidLiveUpdateBuilder.buildRenderSpec(openEnded)
        assertEquals("Running", openEndedSpec.shortCriticalText)
        assertEquals(7, openEndedSpec.totalSegments)

        val legacy53 = running.copy(currentStepIndex = 53, totalSteps = 53)
        val legacy53Spec = AndroidLiveUpdateBuilder.buildRenderSpec(legacy53)
        assertEquals("Running", legacy53Spec.shortCriticalText)

        // Mixed batch: 1 completed + 2 running shows clear 1/3 done ratio and real 1/3 progress segments
        val mixedBatch = openEnded.copy(runningTaskCount = 2, completedTaskCount = 1)
        val mixedSpec = AndroidLiveUpdateBuilder.buildRenderSpec(mixedBatch)
        assertEquals("1/3 done", mixedSpec.shortCriticalText)
        assertEquals(3, mixedSpec.totalSegments)
        assertEquals(1, mixedSpec.completedSegments)
        assertTrue(mixedSpec.subtitle.contains("2 running · 1 done"))

        val mixedZhSpec = AndroidLiveUpdateBuilder.buildRenderSpec(mixedBatch, isChinese = true)
        assertEquals("已完成 1/3", mixedZhSpec.shortCriticalText)
        assertTrue(mixedZhSpec.subtitle.contains("2 项运行中 · 1 项已完成"))

        // Multiple running tasks (e.g. 13 running): always includes clear semantic status word
        val multiRunning = openEnded.copy(runningTaskCount = 13, activeToolAction = "Running")
        assertEquals("13 running", AndroidLiveUpdateBuilder.buildRenderSpec(multiRunning).shortCriticalText)
        val multiRunningZh = AndroidLiveUpdateBuilder.buildRenderSpec(multiRunning, isChinese = true)
        assertEquals("13 项运行中", multiRunningZh.shortCriticalText)
        assertTrue(multiRunningZh.subtitle.contains("13 项运行中"))
        assertTrue(multiRunningZh.subtitle.contains("正在处理…"))
        // The computer's line names only the state and the step: the card says it in the app's language.
        val stepOnly = openEnded.copy(runningTaskCount = 1, activeToolAction = "Running · Step 3")
        assertEquals("正在处理…", AndroidLiveUpdateBuilder.buildRenderSpec(stepOnly, isChinese = true).subtitle)
        assertEquals(UeWords.nowWorking(AppLanguage.ENGLISH), AndroidLiveUpdateBuilder.buildRenderSpec(stepOnly).subtitle)
        val queued = stepOnly.copy(activeToolAction = "Queued · Will send when back online")
        assertEquals("已排队", AndroidLiveUpdateBuilder.buildRenderSpec(queued, isChinese = true).subtitle)

        // Multiple waiting confirmations & multiple completed tasks (EN + ZH)
        val multiWaiting = waiting.copy(waitingTaskCount = 2, runningTaskCount = 1)
        assertEquals("2 need you", AndroidLiveUpdateBuilder.buildRenderSpec(multiWaiting).shortCriticalText)
        assertEquals("2 项等你处理", AndroidLiveUpdateBuilder.buildRenderSpec(multiWaiting, isChinese = true).shortCriticalText)
        assertEquals("需要确认", AndroidLiveUpdateBuilder.buildRenderSpec(waiting, isChinese = true).shortCriticalText)

        val multiDone = doneZeroDiff.copy(completedTaskCount = 3)
        assertEquals("3 done", AndroidLiveUpdateBuilder.buildRenderSpec(multiDone).shortCriticalText)
        assertEquals("3 项已完成", AndroidLiveUpdateBuilder.buildRenderSpec(multiDone, isChinese = true).shortCriticalText)
        assertEquals("已完成", AndroidLiveUpdateBuilder.buildRenderSpec(doneZeroDiff, isChinese = true).shortCriticalText)

        // Build real Android notification without crashing on Robolectric API 35
        // and verify it uses PocketIon's single-source monochrome status-bar icon.
        val notification = AndroidLiveUpdateBuilder.buildNotification(context, waiting)
        assertNotNull(notification)
        assertEquals(
            dev.antigravity.android.core.platform.R.drawable.ic_stat_brand,
            notification.smallIcon?.resId,
        )
        val openEndedNotification = AndroidLiveUpdateBuilder.buildNotification(context, openEnded)
        assertNotNull(openEndedNotification)
        assertFalse(
            "Running Live Update notification must not display a confusing local chronometer timer",
            openEndedNotification.extras.getBoolean(android.app.Notification.EXTRA_SHOW_CHRONOMETER, false),
        )
        assertNotNull(AndroidLiveUpdateBuilder.buildNotification(context, mixedBatch))

        // Stale snapshot stops timer/actions and shows calm task count + non-live hint (EN + ZH)
        val staleRunning = running.copy(
            startedAtEpochMs = 1_700_000_000_000L,
            lastUpdatedAtEpochMs = 1_700_000_000_000L,
        )
        val staleSpecEn = AndroidLiveUpdateBuilder.buildRenderSpec(
            staleRunning,
            isChinese = false,
            nowEpochMs = 1_700_000_000_000L + LiveProgressSnapshot.DEFAULT_STALE_TIMEOUT_MS,
        )
        assertTrue(staleSpecEn.isStale)
        assertEquals("1 task", staleSpecEn.shortCriticalText)
        assertEquals("Not live in background · Tap to check", staleSpecEn.subtitle)
        assertFalse(staleSpecEn.hasStopAction)
        assertFalse(staleSpecEn.requestPromotedOngoing)

        val staleMultiEn = AndroidLiveUpdateBuilder.buildRenderSpec(
            staleRunning.copy(isStale = true, runningTaskCount = 2, waitingTaskCount = 1),
            isChinese = false,
        )
        assertEquals("3 tasks", staleMultiEn.shortCriticalText)

        val staleSpecZh = AndroidLiveUpdateBuilder.buildRenderSpec(
            staleRunning.copy(isStale = true, runningTaskCount = 2),
            isChinese = true,
        )
        assertTrue(staleSpecZh.isStale)
        assertEquals("2 项任务", staleSpecZh.shortCriticalText)
        assertEquals("后台未实时同步 · 点击查看", staleSpecZh.subtitle)
        val staleNotificationZh = AndroidLiveUpdateBuilder.buildNotification(
            context,
            staleRunning.copy(isStale = true),
            isChineseOverride = true,
        )
        assertNotNull(staleNotificationZh)
        assertEquals(
            "后台未实时同步 · 点击查看",
            staleNotificationZh.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString(),
        )

        // Active live sync interval stays strictly faster than idle full sync on both channels
        assertEquals(
            10.0,
            dev.antigravity.shared.protocol.ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                isLowPowerMode = false,
            ),
            0.001,
        )
        assertEquals(
            5.0,
            dev.antigravity.shared.protocol.ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
                isLowPowerMode = false,
            ),
            0.001,
        )

        // Dismiss tracker suppresses re-posting for the same turn until next turn starts
        val dismissTracker = LiveUpdateDismissTracker()
        assertFalse(dismissTracker.isSuppressed("cas-rate-limiter", stepIndex = 4))
        dismissTracker.markUserDismissed("cas-rate-limiter", stepIndex = 4)
        assertTrue(dismissTracker.isSuppressed("cas-rate-limiter", stepIndex = 4))
        assertFalse(dismissTracker.isSuppressed("cas-rate-limiter", stepIndex = 5))

        // Manual cancel must suppress completion alert (matching desktop v2.22+ & iOS)
        assertFalse(
            AndroidLiveUpdateBuilder.shouldNotifyOnStatusTransition(
                previousStatus = CortexStepStatus.IN_PROGRESS,
                nextStatus = CortexStepStatus.CANCELLED,
                wasManuallyCancelled = true,
            )
        )
        assertTrue(
            AndroidLiveUpdateBuilder.shouldNotifyOnStatusTransition(
                previousStatus = CortexStepStatus.IN_PROGRESS,
                nextStatus = CortexStepStatus.WAITING,
                wasManuallyCancelled = false,
            )
        )
    }

    /** Android draws the circle of the icon in the notification's colour, and since 16 the bar in the segments' colours. */
    @Test
    fun theCardHasTheColourOfItsState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
        val running = LiveProgressSnapshot(
            cascadeId = "cas-1",
            cascadeTitle = "Fix flaky CI retry",
            hostName = "MacBook Pro",
            workspaceName = "pocketion",
            branchName = "main",
            phase = LiveProgressPhase.RUNNING,
            currentStepIndex = 7,
            totalSteps = 7,
            activeToolAction = "",
        )
        fun colorOf(phase: LiveProgressPhase, isJustRead: Boolean = false) = AndroidLiveUpdateBuilder
            .buildNotification(context, running.copy(phase = phase, isJustRead = isJustRead)).color
        assertEquals(colors.slotEmerald.toArgb(), colorOf(LiveProgressPhase.UNREAD))
        assertEquals(colors.slotEmerald.toArgb(), colorOf(LiveProgressPhase.COMPLETED, isJustRead = true))
        assertEquals(colors.slotCoral.toArgb(), colorOf(LiveProgressPhase.FAILED))
        assertEquals(colors.slotAmber.toArgb(), colorOf(LiveProgressPhase.WAITING_APPROVAL))
        assertEquals(colors.slotIonBlue.toArgb(), colorOf(LiveProgressPhase.RUNNING))

        fun segmentsOf(phase: LiveProgressPhase) =
            AndroidLiveUpdateBuilder.buildRenderSpec(running.copy(phase = phase), isChinese = false).segmentColors
        assertEquals(List(7) { colors.slotEmerald.toArgb() }, segmentsOf(LiveProgressPhase.UNREAD))
        assertEquals(
            List(6) { colors.slotIonBlue.toArgb() } + colors.slotCoral.toArgb(),
            segmentsOf(LiveProgressPhase.FAILED),
        )
    }

    /** Up to Android 15 a bar takes the place of the line, closed and on the lock screen. While somebody is needed the line says so. */
    @Test
    @Config(sdk = [33, 35])
    fun aCardThatNeedsSomebodyHasNoBarInPlaceOfItsLine() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val waiting = LiveProgressSnapshot(
            cascadeId = "cas-1",
            cascadeTitle = "Fix flaky CI retry",
            hostName = "MacBook Pro",
            workspaceName = "pocketion",
            branchName = "main",
            phase = LiveProgressPhase.WAITING_APPROVAL,
            currentStepIndex = 3,
            totalSteps = 7,
            activeToolAction = "",
        )
        fun barsOf(snapshot: LiveProgressSnapshot): List<Int> {
            val card = AndroidLiveUpdateBuilder.buildNotification(context, snapshot)
            return listOf(card, card.publicVersion).map { it.extras.getInt(android.app.Notification.EXTRA_PROGRESS_MAX) }
        }
        assertEquals(listOf(0, 0), barsOf(waiting))
        assertEquals(listOf(7, 7), barsOf(waiting.copy(phase = LiveProgressPhase.RUNNING)))

        val line = AndroidLiveUpdateBuilder.buildNotification(context, waiting).extras
            .getCharSequence(android.app.Notification.EXTRA_TEXT).toString()
        assertEquals(AndroidLiveUpdateBuilder.buildRenderSpec(waiting).subtitle, line)
        assertTrue(line.isNotBlank())
    }

    @Test
    fun statusAlertNotificationSpecAndActionsMatchPlatformPolicy() {
        // Standalone status alert specs & deterministic per-cascade notification IDs
        val approvalEvent = ConversationNotificationEvent(
            id = "notif-cas-1-1",
            cascadeId = "cas-approval-1",
            title = "Merge release PR",
            previousStatus = CortexStepStatus.IN_PROGRESS,
            newStatus = CortexStepStatus.WAITING,
            stepIndex = 5,
            totalSteps = 7,
            pendingActionPreview = "gh pr merge 42 --squash",
            isApproval = true,
        )
        val approvalSpecEn = AndroidLiveUpdateBuilder.buildStatusAlertSpec(approvalEvent, isChinese = false)
        assertEquals(AndroidLiveUpdateBuilder.CHANNEL_WAITING_ALERTS, approvalSpecEn.channelId)
        assertTrue(approvalSpecEn.isApproval)
        assertTrue(approvalSpecEn.requiresBiometricApprovalAction)
        assertTrue(approvalSpecEn.hasDenyAction)
        assertTrue(approvalSpecEn.body.contains("gh pr merge 42 --squash"))
        assertTrue(approvalSpecEn.notificationId >= 50_000)
        assertTrue(approvalSpecEn.notificationId != 4091)

        val approvalSpecZh = AndroidLiveUpdateBuilder.buildStatusAlertSpec(approvalEvent, isChinese = true)
        assertTrue(approvalSpecZh.body.startsWith("需要确认："))

        val doneEvent = ConversationNotificationEvent(
            id = "notif-cas-2-2",
            cascadeId = "cas-done-2",
            title = "Refactor parser",
            previousStatus = CortexStepStatus.IN_PROGRESS,
            newStatus = CortexStepStatus.DONE,
            isApproval = false,
        )
        val doneAlertSpec = AndroidLiveUpdateBuilder.buildStatusAlertSpec(doneEvent, isChinese = false)
        assertEquals(AndroidLiveUpdateBuilder.CHANNEL_STATUS_ALERTS, doneAlertSpec.channelId)
        assertFalse(doneAlertSpec.requiresBiometricApprovalAction)
        assertFalse(doneAlertSpec.hasDenyAction)
        assertTrue(doneAlertSpec.notificationId != approvalSpecEn.notificationId)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val contentPi = android.app.PendingIntent.getActivity(
            context,
            1,
            Intent("test.open"),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val approvePi = android.app.PendingIntent.getActivity(
            context,
            2,
            Intent("test.approve"),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val denyPi = android.app.PendingIntent.getBroadcast(
            context,
            3,
            Intent("test.deny"),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val builtApproval = AndroidLiveUpdateBuilder.buildStatusAlertNotification(
            context = context,
            event = approvalEvent,
            contentIntent = contentPi,
            approveIntent = approvePi,
            denyIntent = denyPi,
            isChinese = false,
        )
        assertEquals(2, builtApproval.actions?.size ?: 0)
        assertEquals(
            dev.antigravity.android.core.platform.R.drawable.ic_stat_brand,
            builtApproval.smallIcon?.resId,
        )
        // Board 142 Lock Screen privacy: VISIBILITY_PRIVATE + redacted publicVersion (zero command text)
        assertEquals(android.app.Notification.VISIBILITY_PRIVATE, builtApproval.visibility)
        val publicApprovalText = builtApproval.publicVersion?.extras
            ?.getCharSequence(android.app.Notification.EXTRA_TEXT)
            ?.toString()
            .orEmpty()
        assertFalse(
            "Lock screen publicVersion must never leak raw command text: $publicApprovalText",
            publicApprovalText.contains("gh pr merge"),
        )
        val builtDone = AndroidLiveUpdateBuilder.buildStatusAlertNotification(
            context = context,
            event = doneEvent,
            contentIntent = contentPi,
            approveIntent = null,
            denyIntent = null,
            isChinese = false,
        )
        assertEquals(0, builtDone.actions?.size ?: 0)
    }

    @Test
    fun denyOnAnOlderNotificationKeepsRefusingTheRequestItShowed() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun denyIntent(requestId: String, shownAt: Long, alert: Boolean): android.app.PendingIntent {
            fun build(requestCode: Int) = AndroidLiveUpdateBuilder.createActionPendingIntent(
                context = context,
                receiverClass = dev.antigravity.android.ui.liveprogress.LiveProgressActionReceiver::class.java,
                action = AndroidLiveUpdateBuilder.ACTION_DENY,
                cascadeId = "cas-1",
                stepIndex = 4,
                shownAtEpochMs = shownAt,
                approvalRequestId = requestId,
                requestCode = requestCode,
            )
            return build(
                if (alert) {
                    AndroidLiveUpdateBuilder.alertNotificationId("cas-1")
                } else {
                    AndroidLiveUpdateBuilder.actionRequestCode(AndroidLiveUpdateBuilder.ACTION_DENY, "cas-1")
                },
            )
        }
        fun sentBy(pending: android.app.PendingIntent): Pair<String?, Long> =
            org.robolectric.Shadows.shadowOf(pending).savedIntent.let {
                it.getStringExtra(AndroidLiveUpdateBuilder.EXTRA_APPROVAL_REQUEST_ID) to
                    it.getLongExtra(AndroidLiveUpdateBuilder.EXTRA_SHOWN_AT_EPOCH_MS, -1L)
            }

        val card = denyIntent(requestId = "request-1", shownAt = 1_000L, alert = false)
        val alertForTheSameRequest = denyIntent(requestId = "request-1", shownAt = 0L, alert = true)
        val cardForTheNextRequest = denyIntent(requestId = "request-2", shownAt = 2_000L, alert = false)

        assertEquals("request-1" to 1_000L, sentBy(card))
        assertEquals("request-1" to 0L, sentBy(alertForTheSameRequest))
        assertEquals("request-2" to 2_000L, sentBy(cardForTheNextRequest))
    }

    @Test
    fun shareParserAndPlatformStoresWorkCorrectly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Share intent extraction (text + URL)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Production Error Stack")
            putExtra(Intent.EXTRA_TEXT, "See https://github.com/acme/ledger-svc/pull/42")
        }
        val parsedShare = AndroidSharePayloadParser.parse(context, shareIntent)
        assertNotNull(parsedShare)
        assertEquals("Production Error Stack", parsedShare!!.subject)
        assertTrue(parsedShare.text.contains("pull/42"))

        // Preferences & Projection storage round-trip
        val prefs = AndroidPreferencesStore(context, prefsName = "test_prefs_unit")
        prefs.putString("theme", "OBSIDIAN")
        assertEquals("OBSIDIAN", prefs.getString("theme"))
        prefs.putString("theme", null)
        assertNull(prefs.getString("theme"))

        val storage = AndroidProjectionStorage(context)
        storage.writeText("unit-test.json", """{"ok":true}""")
        assertEquals("""{"ok":true}""", storage.readText("unit-test.json"))
        storage.delete("unit-test.json")
        assertNull(storage.readText("unit-test.json"))
    }

    @Test
    fun cloudRelayCookieBridgeNormalizesShortDomainAndSanitizesWebViewUserAgent() {
        val urls = dev.antigravity.android.core.platform.CloudRelayCookieBridge.urlsForHost("antigravity.google")
        assertTrue(urls.contains("https://antigravity.google"))
        assertTrue(urls.contains("https://antigravity.google.com"))
        assertTrue(urls.contains("https://google.com"))

        val normalized = dev.antigravity.android.ui.pairing.normalizeRelayStartUrl("https://antigravity.google/r/test-id")
        assertEquals("https://antigravity.google.com/r/test-id", normalized)
        val normalizedSubdomain = dev.antigravity.android.ui.pairing.normalizeRelayStartUrl("https://staging.antigravity.google/r/test-id")
        assertEquals("https://staging.antigravity.google.com/r/test-id", normalizedSubdomain)
        assertTrue(dev.antigravity.android.ui.pairing.isRelayHostUrl("https://antigravity.google.com/r/test-id"))
        assertTrue(dev.antigravity.android.ui.pairing.isRelayHostUrl("https://antigravity.google/r/test-id"))
        assertFalse(dev.antigravity.android.ui.pairing.isRelayHostUrl("https://accounts.google.com/signin"))

        val captured = dev.antigravity.android.ui.pairing.CloudRelayCapturedSession(
            cookieHeader = "SAPISID=test; SID=test",
            relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            authUser = "0",
            finalUrl = "https://antigravity.google.com/r/test-id",
        )
        assertEquals(
            "https://antigravity.google.com/r/test-id",
            dev.antigravity.shared.model.RemoteHostInstance.resolveEffectiveRelayTarget(
                scannedInput = "https://antigravity.google/r/test-id",
                webViewFinalUrl = captured.finalUrl,
            ),
        )

        val sanitizedUa = dev.antigravity.android.ui.pairing.sanitizeGoogleOAuthUserAgent(
            "Mozilla/5.0 (Linux; Android 15; Pixel 9; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36",
        )
        assertFalse("WebView `; wv)` marker must be stripped for Google OAuth", sanitizedUa.contains("; wv)"))
        assertFalse(sanitizedUa.contains("Version/4.0"))
        assertTrue(sanitizedUa.contains("Chrome/131.0.0.0"))

        // Android evaluateJavascript result decoding (JSON-quoted string vs null/empty/short)
        val fakeKey = "AI" + "zaSyANDROIDWIZKEY00000000000000000000"
        assertEquals(fakeKey, dev.antigravity.android.ui.pairing.parseEvaluateJsStringResult("\"$fakeKey\""))
        assertNull(dev.antigravity.android.ui.pairing.parseEvaluateJsStringResult("null"))
        assertNull(dev.antigravity.android.ui.pairing.parseEvaluateJsStringResult("\"\""))
        assertNull(dev.antigravity.android.ui.pairing.parseEvaluateJsStringResult("\"short\""))

        // DOM inspection script covers ConfigService.API_KEY + WIZ_global_data + inline scripts,
        // excludes Firebase/Feedback third-party keys, and never hardcodes any AIza literal
        val inspectJs = dev.antigravity.android.ui.pairing.ANDROID_API_KEY_INSPECT_JS
        assertTrue(inspectJs.contains("WIZ_global_data"))
        assertTrue(inspectJs.contains("WIu0Nc"))
        assertTrue(inspectJs.contains("antigravity-relay-api-key"))
        assertTrue(inspectJs.contains("ConfigService"))
        assertTrue(inspectJs.contains("feedback_oneplatform_api_key"))
        assertTrue(inspectJs.contains("authdomain"))
        assertFalse("Inspect script must split prefix instead of hardcoding AIza literal", inspectJs.contains("AI" + "za"))

        // XHR/fetch capture hook uses strict allowlist rejecting Firebase, Feedback, and non-Antigravity /$rpc/ hosts
        val captureJs = dev.antigravity.android.ui.pairing.ANDROID_API_KEY_CAPTURE_JS
        assertTrue(captureJs.contains("isAllowedRelayFallbackUrl"))
        assertTrue(
            "isApiServiceUrl must enforce isAllowedRelayFallbackUrl before matching /\$rpc/ paths",
            captureJs.contains("function isApiServiceUrl(rawUrl) {\n    if (!isAllowedRelayFallbackUrl(rawUrl)) { return false; }"),
        )
        assertTrue(captureJs.contains("jetskiremoteagentproxyservice"))
        assertTrue(captureJs.contains("firebase"))
        assertTrue(captureJs.contains("fcmregistrations"))
        assertTrue(captureJs.contains("feedback-pa"))
        assertTrue(captureJs.contains("notifications-pa"))
        assertTrue(captureJs.contains("addons-pa"))
        assertTrue(captureJs.contains("onebar"))
        assertTrue(captureJs.contains("clearcut"))
        assertTrue(captureJs.contains("aicode.clients6.google.com"))

        // Effective relay target resolves WebView finalUrl and canonicalizes vanity host
        val resolved = dev.antigravity.shared.model.RemoteHostInstance.resolveEffectiveRelayTarget(
            scannedInput = "https://antigravity.google/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            webViewFinalUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2?authuser=1",
        )
        assertEquals("https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2?authuser=1", resolved)
        val resolvedNoFinal = dev.antigravity.shared.model.RemoteHostInstance.resolveEffectiveRelayTarget(
            scannedInput = "https://antigravity.google/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            webViewFinalUrl = null,
        )
        assertEquals("https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2", resolvedNoFinal)
    }

    @Test
    fun projectionStorageCachesStepsInMemoryLruAndClearsCleanly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = AndroidProjectionStorage(context)
        val cid = "cas-lru-unit-test"
        val steps = listOf(
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Check LRU cache",
            ),
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = dev.antigravity.shared.model.CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Cached in RAM + disk"),
            ),
        )

        storage.saveSteps(cid, steps)
        val loaded = storage.loadSteps(cid)
        assertEquals(2, loaded.size)
        assertEquals("Check LRU cache", loaded[0].userInput)
        assertEquals("Cached in RAM + disk", loaded[1].plannerResponse?.response)

        storage.clearAll()
        assertTrue(storage.loadSteps(cid).isEmpty())

        // Bounded disk LRU eviction caps persisted steps_*.json files while retaining newest entries
        val boundedStorage = AndroidProjectionStorage(
            context = context,
            maxPersistedStepFiles = 4,
            maxPersistedStepsBytes = 1024L * 1024L,
        )
        boundedStorage.clearAll()
        for (idx in 1..6) {
            val lruCid = "cas-disk-lru-$idx"
            boundedStorage.saveSteps(
                lruCid,
                listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = lruCid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Disk LRU entry $idx",
                    ),
                ),
            )
            Thread.sleep(15L)
        }
        val projectionsDir = java.io.File(context.applicationContext.filesDir, "projections")
        val remainingStepFiles = projectionsDir.listFiles { f ->
            f.isFile && f.name.startsWith("steps_") && f.name.endsWith(".json")
        }.orEmpty()
        assertTrue(
            "Expected at most 4 persisted step files after LRU eviction, got ${remainingStepFiles.size}",
            remainingStepFiles.size <= 4,
        )
        val freshReader = AndroidProjectionStorage(context = context, maxPersistedStepFiles = 4)
        assertEquals(1, freshReader.loadSteps("cas-disk-lru-6").size)
        boundedStorage.clearAll()
    }

    @Test
    fun projectionStorageHardDiskTtlPurgesExpiredStepFilesWhilePreservingFreshOnes() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ttlStorage = AndroidProjectionStorage(
            context = context,
            maxStepCacheAgeMs = 60_000L,
        )
        ttlStorage.clearAll()

        val expiredCid = "ttl-expired-chat"
        val freshCid = "ttl-fresh-chat"
        val expiredSteps = listOf(
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = expiredCid,
                stepIndex = 0,
                type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Old prompt",
            ),
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = expiredCid,
                stepIndex = 1,
                type = dev.antigravity.shared.model.CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Old reply"),
            ),
        )
        val freshSteps = listOf(
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = freshCid,
                stepIndex = 0,
                type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Fresh prompt",
            ),
        )
        ttlStorage.saveSteps(expiredCid, expiredSteps)
        ttlStorage.saveSteps(freshCid, freshSteps)

        // Backdate expired step file past the 60s hard TTL.
        val projectionsDir = java.io.File(context.applicationContext.filesDir, "projections")
        val expiredFile = java.io.File(projectionsDir, "steps_$expiredCid.json")
        assertTrue(expiredFile.exists())
        assertTrue(expiredFile.setLastModified(System.currentTimeMillis() - 120_000L))

        val freshReader = AndroidProjectionStorage(
            context = context,
            maxStepCacheAgeMs = 60_000L,
        )
        assertTrue(
            "Expired disk step cache file must be purged on load",
            freshReader.loadSteps(expiredCid).isEmpty(),
        )
        assertFalse(
            "Expired disk step cache file must be deleted from disk",
            expiredFile.exists(),
        )
        assertEquals(1, freshReader.loadSteps(freshCid).size)
        ttlStorage.clearAll()
    }

    @Test
    fun scrollOcclusionMetricsDetectsContentCoveredByComposer() {
        val thresholdPx = 48

        // Empty list is never occluded
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 0,
                lastVisibleItemIndex = -1,
                lastVisibleItemBottomPx = 0,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // Short list fitting well above composer is not occluded
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 3,
                lastVisibleItemIndex = 2,
                lastVisibleItemBottomPx = 420,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // Long list resting at the exact bottom (0px past viewportEnd - afterContentPadding) is not occluded
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 20,
                lastVisibleItemIndex = 19,
                lastVisibleItemBottomPx = 982,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // Small jitter within threshold (30px <= 48px) does not trigger spuriously
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 20,
                lastVisibleItemIndex = 19,
                lastVisibleItemBottomPx = 1012,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // Scrolling up so the last item extends > threshold below the unobscured bottom edge IS occluded
        assertTrue(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 20,
                lastVisibleItemIndex = 19,
                lastVisibleItemBottomPx = 1040,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // When newer items are completely off-screen below the composer, it is always occluded
        assertTrue(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 20,
                lastVisibleItemIndex = 17,
                lastVisibleItemBottomPx = 960,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // ScrollState: unmeasured (Int.MAX_VALUE), non-scrollable (0), at bottom, and scrolled up
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = 0,
                maxValuePx = Int.MAX_VALUE,
                thresholdPx = thresholdPx,
            ),
        )
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = 0,
                maxValuePx = 0,
                thresholdPx = thresholdPx,
            ),
        )
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = 800,
                maxValuePx = 800,
                thresholdPx = thresholdPx,
            ),
        )
        assertTrue(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = 700,
                maxValuePx = 800,
                thresholdPx = thresholdPx,
            ),
        )
    }

    @Test
    fun androidSecretStoreStripsCloudRelayTokensPurgesLegacyPlaintextAndGuardsWebViewJs() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "test_secret_hygiene_prefs"
        val rawPrefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        rawPrefs.edit().clear().commit()

        val secretStore = dev.antigravity.android.core.platform.AndroidSecretStore(
            context = context,
            prefsName = prefsName,
        )
        val relayKey = "AI" + "zaSyANDROIDSECRET0000000000000000000"
        secretStore.saveCredentials(
            dev.antigravity.shared.platform.SavedBackendCredentials(
                endpointUrlString = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                hostname = "MacBook Pro",
                csrfToken = "should-be-stripped",
                sessionCookie = "SAPISID=raw_secret_cookie; SID=raw_sid; _ga=drop_analytics; NID=drop_ad",
                authUser = "0",
                resolvedInstanceUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                relayApiKey = relayKey,
            ),
        )

        val loaded = secretStore.loadCredentials()
        assertNotNull(loaded)
        assertNull(
            "AndroidSecretStore must keep Cloud Relay cookies exclusively in CookieManager (never duplicated in Encrypted Keystore)",
            loaded!!.sessionCookie,
        )
        assertNull("AndroidSecretStore must strip csrfToken on Cloud Relay credentials", loaded.csrfToken)
        assertEquals(relayKey, loaded.relayApiKey)

        // OAuth Bearer / ya29.* tokens are completely rejected and scrubbed to null
        secretStore.saveCredentials(loaded.copy(sessionCookie = "Bearer ya29.a0AfH6SM_oauth"))
        assertNull(secretStore.loadCredentials()?.sessionCookie)

        // Verify headless renewer distinguishes interactive Google Sign-In pages from passive cookie bounces & relay pages
        assertTrue(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://accounts.google.com/v3/signin/identifier?continue=https%3A%2F%2Fantigravity.google.com",
            ),
        )
        assertTrue(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fantigravity.google.com",
            ),
        )
        assertFalse(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://accounts.google.com/CheckCookie?continue=https%3A%2F%2Fantigravity.google.com",
            ),
        )
        assertFalse(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://accounts.google.com/RotateCookiesPage?origin=https://antigravity.google.com",
            ),
        )
        assertFalse(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://antigravity.google.com/",
            ),
        )

        // Verify SharedPreferences NEVER contains unencrypted `v1:b64:` or raw cookie values on disk
        for ((_, rawVal) in rawPrefs.all) {
            val strVal = rawVal?.toString().orEmpty()
            assertFalse("SharedPreferences must never write v1:b64: plaintext fallback", strVal.startsWith("v1:b64:"))
            assertFalse("SharedPreferences must never contain raw SAPISID cookie", strVal.contains("raw_secret_cookie"))
        }

        // Legacy `v1:b64:` entry is migrated/purged off disk immediately upon read
        val legacyB64 = "v1:b64:" + android.util.Base64.encodeToString(
            "legacy-secret-payload".toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP,
        )
        rawPrefs.edit().putString("legacy_key", legacyB64).commit()
        assertEquals("legacy-secret-payload", secretStore.readSecret("legacy_key"))
        val postMigrateRaw = rawPrefs.getString("legacy_key", null).orEmpty()
        assertFalse("Legacy v1:b64: entry must be purged or re-encrypted on first read", postMigrateRaw.startsWith("v1:b64:"))

        // Verify ANDROID_API_KEY_CAPTURE_JS exits on non-relay hosts BEFORE setting window globals or wrapping XHR/fetch
        val captureJs = dev.antigravity.android.ui.pairing.ANDROID_API_KEY_CAPTURE_JS
        val guardIdx = captureJs.indexOf("if (!onRelayOrigin) { return; }")
        val hookFlagIdx = captureJs.indexOf("window.__agRelayApiKeyHookInstalled = true")
        val xhrWrapIdx = captureJs.indexOf("XMLHttpRequest.prototype.open =")
        val fetchWrapIdx = captureJs.indexOf("window.fetch =")
        assertTrue("Relay origin guard must exist in ANDROID_API_KEY_CAPTURE_JS", guardIdx > 0)
        assertTrue("Relay origin guard must execute before setting window globals", guardIdx < hookFlagIdx)
        assertTrue("Relay origin guard must execute before wrapping XMLHttpRequest", guardIdx < xhrWrapIdx)
        assertTrue("Relay origin guard must execute before wrapping fetch", guardIdx < fetchWrapIdx)
    }

    @Test
    fun voiceDictationControllerCancelsSessionOnUserDeleteAndNeverRestoresStaleTranscript() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = dev.antigravity.android.ui.chat.VoiceDictationController(context)
        var draft = ""

        // Simulate a shared callback like ChatComposerCard (where onDraftChange invokes handleUserDraftChanged)
        val onDraftChange: (String) -> Unit = { updated ->
            controller.handleUserDraftChanged(updated)
            draft = updated
        }

        val (gen1, sid1) = controller.simulateActiveSessionForTest(
            existingDraft = draft,
            onDraftUpdated = onDraftChange,
        )
        assertTrue(controller.isRecording)
        assertTrue(controller.hasActiveSession)

        // Programmatic partial transcript updates draft without self-cancelling via re-entrant callback
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen1,
                draftSessionId = sid1,
                transcript = "帮我查一下登录日志",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("帮我查一下登录日志", draft)
        assertTrue(controller.isRecording)

        // No-op IME callback with identical text keeps dictation active
        controller.handleUserDraftChanged("帮我查一下登录日志")
        assertTrue(controller.isRecording)

        // User deletes all text -> active dictation cancels immediately
        onDraftChange("")
        assertEquals("", draft)
        assertFalse(controller.isRecording)
        assertFalse(controller.hasActiveSession)

        // Late cumulative partial or final result from the cancelled session MUST be ignored
        assertFalse(
            controller.dispatchTranscriptUpdate(
                generation = gen1,
                draftSessionId = sid1,
                transcript = "帮我查一下登录日志 顺便看下超时",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("", draft)

        // Starting a fresh dictation session after deletion uses empty prefix and never restores old speech
        val (gen2, sid2) = controller.simulateActiveSessionForTest(
            existingDraft = draft,
            onDraftUpdated = onDraftChange,
        )
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen2,
                draftSessionId = sid2,
                transcript = "只跑一下单元测试",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("只跑一下单元测试", draft)
        controller.stopRecording()
        assertFalse(controller.hasActiveSession)
    }

    @Test
    fun voiceDictationControllerCancelRestoresPrefixWaveformShiftsAndDirectSendWorks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = dev.antigravity.android.ui.chat.VoiceDictationController(context)
        var draft = "Keep typed prefix"
        val onDraftChange: (String) -> Unit = { updated ->
            controller.handleUserDraftChanged(updated)
            draft = updated
        }

        // 1. Start session with pre-existing draft, stream partial words + RMS waveform ticks
        val (gen1, sid1) = controller.simulateActiveSessionForTest(
            existingDraft = draft,
            onDraftUpdated = onDraftChange,
        )
        assertTrue(controller.isVoiceSessionUiActive)
        controller.pushRmsDbForTest(6.0f)
        assertEquals(
            dev.antigravity.shared.model.VoiceWaveformNormalizer.DEFAULT_BAR_COUNT,
            controller.waveformSamples.size,
        )
        assertTrue(controller.waveformSamples.last() > 0.2f)
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen1,
                draftSessionId = sid1,
                transcript = "and misspoken words",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("Keep typed prefix and misspoken words", draft)

        // 2. Cancel (`×`) restores exact original prefix, resets waveform, and blocks stale updates
        controller.cancelRecordingAndRestoreDraft()
        assertEquals("Keep typed prefix", draft)
        assertFalse(controller.isVoiceSessionUiActive)
        assertFalse(controller.hasActiveSession)
        assertTrue(controller.waveformSamples.all { it == 0f })
        assertFalse(
            controller.dispatchTranscriptUpdate(
                generation = gen1,
                draftSessionId = sid1,
                transcript = "late words after cancel",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("Keep typed prefix", draft)

        // 3. Stop-to-Edit (`■`) keeps dictated text intact and collapses recording UI
        val (gen2, sid2) = controller.simulateActiveSessionForTest(
            existingDraft = draft,
            onDraftUpdated = onDraftChange,
        )
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen2,
                draftSessionId = sid2,
                transcript = "plus fix",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("Keep typed prefix plus fix", draft)
        controller.stopRecordingAndKeepDraft()
        assertFalse(controller.isRecording)
        assertFalse(controller.isVoiceSessionUiActive)
        assertEquals("Keep typed prefix plus fix", draft)

        // 4. Direct-Send (`→`) completes cleanly with the latest draft
        var sendInvokedCount = 0
        val (gen3, sid3) = controller.simulateActiveSessionForTest(
            existingDraft = "",
            onDraftUpdated = onDraftChange,
        )
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen3,
                draftSessionId = sid3,
                transcript = "run unit tests",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("run unit tests", draft)
        controller.finishRecordingAndSend {
            sendInvokedCount += 1
        }
        assertEquals(1, sendInvokedCount)
        assertFalse(controller.isVoiceSessionUiActive)
        assertFalse(controller.isFinishingForSend)
    }

    @Test
    fun voiceWaveformFeedScrollsContinuouslyAndPreservesBarsForCollapse() {
        val feed = dev.antigravity.android.ui.chat.VoiceWaveformFeed(capacity = 12)
        feed.resetForNewSession(isStarting = true)
        assertEquals(1f, feed.currentStartingBlend(), 0.0001f)

        // 1. Sub-slot scroll advances smoothly at 120Hz (~8.33ms frames) while crossfading out of starting shimmer
        val baseNanos = 1_000_000_000L
        feed.pushNormalizedRms(0.85f, nowNanos = baseNanos)
        feed.advance(
            frameTimeNanos = baseNanos,
            isStarting = false,
            isRecording = true,
            isFlushing = false,
            nowNanos = baseNanos,
        )
        feed.advance(
            frameTimeNanos = baseNanos + 25_000_000L,
            isStarting = false,
            isRecording = true,
            isFlushing = false,
            nowNanos = baseNanos + 25_000_000L,
        )
        assertTrue(feed.currentScrollFraction(isRecording = true) in 0.40f..0.55f)
        assertTrue(feed.currentLiveLevel() > 0.25f)
        assertTrue(feed.currentStartingBlend() < 1f)

        // 2. Crossing 55ms commits the smoothed live level into the rightmost ring slot
        feed.advance(
            frameTimeNanos = baseNanos + 60_000_000L,
            isStarting = false,
            isRecording = true,
            isFlushing = false,
            nowNanos = baseNanos + 60_000_000L,
        )
        val committedRightmost = feed.sampleAtLogicalIndex(11)
        assertTrue("Expected committed bar > 0.35f, got $committedRightmost", committedRightmost > 0.35f)
        assertTrue(feed.currentScrollFraction(isRecording = true) < 0.2f)

        // 3. Freezing for collapse preserves active bar heights so exit spring collapses smoothly
        feed.freezeForCollapse()
        assertEquals(committedRightmost, feed.sampleAtLogicalIndex(11), 0.0001f)
        assertEquals(0f, feed.currentScrollFraction(isRecording = false), 0.0001f)

        // 4. Starting a new session resets all bars cleanly to baseline dots
        feed.resetForNewSession(isStarting = true)
        assertEquals(0f, feed.sampleAtLogicalIndex(11), 0.0001f)
        assertEquals(0f, feed.currentLiveLevel(), 0.0001f)
    }

    @Test
    fun connectionStabilityPolicyAndDiagnosticsRedactionParity() {
        val policy = dev.antigravity.shared.protocol.ConnectionPowerPolicy
        assertEquals(
            listOf(2.0, 4.0, 8.0, 16.0, 32.0, 60.0),
            (0..5).map { policy.offlineBackoffBaseDelaySeconds(it, isLowPowerMode = false) },
        )
        assertEquals(
            listOf(4.0, 8.0, 16.0, 32.0, 64.0, 120.0),
            (0..5).map { policy.offlineBackoffBaseDelaySeconds(it, isLowPowerMode = true) },
        )
        assertEquals(3_000L, policy.NETWORK_UNSATISFIED_DEBOUNCE_MS)
        assertEquals(12_000L, policy.SHORT_BACKGROUND_GRACE_MS)
        assertEquals(2_500L, policy.SOFT_OFFLINE_RECHECK_DELAY_MS)
        assertEquals(3, policy.STREAM_SHORT_POLL_DEGRADATION_THRESHOLD)

        val coordinator = dev.antigravity.shared.domain.AntigravityCoreCoordinator()
        coordinator.connectionStore.recordDiagnosticEvent(
            code = "android-diag",
            detail = "SAPISID=secret_cookie Bearer tok_abc AI" + "zaSyANDROIDSECRET0000000000000000000",
        )
        val report = coordinator.connectionDiagnosticsReport()
        assertTrue(report.contains("android-diag"))
        assertFalse(report.contains("secret_cookie"))
        assertFalse(report.contains("tok_abc"))
        assertFalse(report.contains("ANDROIDSECRET"))
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun markdownInlinePillSpacingAvoidsDoubleGapAroundFullWidthCjkPunctuation() {
        val policy = dev.antigravity.android.core.ui.components.MarkdownPillSpacingPolicy

        // Full-width punctuation with built-in trailing whitespace must NOT get extra leading kern before a pill
        for (ch in listOf('：', '，', '。', '、', '；', '）', '】', '」')) {
            assertFalse("Expected no extra leading kern after '$ch'", policy.shouldAddLeadingSpacing(ch))
        }
        // Opening brackets and normal CJK/Latin glyphs DO need leading breathing room before a pill
        for (ch in listOf('（', '【', '库', 'a', '1', '(')) {
            assertTrue("Expected leading kern after '$ch'", policy.shouldAddLeadingSpacing(ch))
        }

        // Full-width opening punctuation with built-in leading whitespace must NOT get extra trailing kern after a pill
        for (ch in listOf('（', '【', '「', '《', '“')) {
            assertFalse("Expected no extra trailing kern before '$ch'", policy.shouldAddTrailingSpacing(ch))
        }
        // Closing punctuation and normal CJK/Latin glyphs DO need trailing breathing room after a pill
        for (ch in listOf('）', '，', '。', '中', 'a', ')')) {
            assertTrue("Expected trailing kern before '$ch'", policy.shouldAddTrailingSpacing(ch))
        }
    }

    @Test
    fun hostSwitcherMenuIconsUseBrandPeriwinkleWhenSelectedAcrossThemes() {
        for (darkTheme in listOf(true, false)) {
            val colors = AntigravityDesignTokens.extendedColors(darkTheme = darkTheme)
            assertEquals(colors.accentPeriwinkle, hostScopeMenuIconTint(colors, isSelected = true))
            assertEquals(colors.inkSecondary, hostScopeMenuIconTint(colors, isSelected = false))

            assertEquals(
                colors.accentPeriwinkle.copy(alpha = 1.0f),
                hostDeviceMenuGlyphColor(colors, isOnline = true, isSelected = true),
            )
            assertEquals(
                colors.accentPeriwinkle.copy(alpha = 0.82f),
                hostDeviceMenuGlyphColor(colors, isOnline = false, isSelected = true),
            )
            assertEquals(
                colors.inkReading.copy(alpha = 0.90f),
                hostDeviceMenuGlyphColor(colors, isOnline = true, isSelected = false),
            )
            assertEquals(
                colors.inkReading.copy(alpha = 0.48f),
                hostDeviceMenuGlyphColor(colors, isOnline = false, isSelected = false),
            )
        }
    }

    @Test
    fun hostStatusSlotUsesOnlineGreenForOnlineAndSyncingAmberForDelayedAndCoralForOffline() {
        for (state in listOf(HostShown.ONLINE, HostShown.CATCHING_UP, HostShown.SYNCING, HostShown.TRYING)) {
            assertEquals(PocketIonAccentSlot.EMERALD, HostStatusShown(state).hostStatusSlot())
        }
        assertEquals(PocketIonAccentSlot.AMBER, HostStatusShown(HostShown.DELAYED).hostStatusSlot())
        assertEquals(PocketIonAccentSlot.CORAL, HostStatusShown(HostShown.OFFLINE).hostStatusSlot())
    }

    @Test
    fun theCapsuleShowsOneWordOrNoneAndSaysEveryStateAloud() {
        val connecting = HostStatusShown(HostShown.TRYING)
        val reconnecting = HostStatusShown(HostShown.TRYING, HostStatusReason.RECONNECTING)
        val noNetwork = HostStatusShown(HostShown.OFFLINE, HostStatusReason.NO_NETWORK)
        val signIn = HostStatusShown(HostShown.OFFLINE, HostStatusReason.SIGN_IN)
        val cases = listOf(
            Triple(HostStatusShown(HostShown.ONLINE), null, "Online" to "在线"),
            Triple(HostStatusShown(HostShown.CATCHING_UP), null, "Syncing" to "正在同步"),
            Triple(HostStatusShown(HostShown.SYNCING), "Syncing", "Syncing" to "正在同步"),
            Triple(HostStatusShown(HostShown.DELAYED), "Delayed", "Delayed" to "同步延迟"),
            Triple(connecting, null, "Connecting" to "正在连接"),
            Triple(reconnecting, null, "Reconnecting" to "正在重连"),
            Triple(HostStatusShown(HostShown.OFFLINE), "Offline", "Offline" to "离线"),
            Triple(noNetwork, null, "No Network" to "无网络"),
            Triple(signIn, "Sign in needed", "Sign in needed" to "需要重新登录"),
        )
        for ((shown, word, aloud) in cases) {
            assertEquals(word, shown.hostPillWord(AppLanguage.ENGLISH))
            assertEquals(aloud.first, shown.selectedHostStatusText(AppLanguage.ENGLISH))
            assertEquals(aloud.second, shown.selectedHostStatusText(AppLanguage.ZH_HANS))
        }
        assertEquals(PocketIonHostMark.RING, connecting.hostPillMark)
        assertEquals(PocketIonHostMark.HALO, HostStatusShown(HostShown.CATCHING_UP).hostPillMark)
        assertEquals(PocketIonHostMark.HALO, HostStatusShown(HostShown.SYNCING).hostPillMark)
        assertEquals(PocketIonHostMark.DOT, HostStatusShown(HostShown.DELAYED).hostPillMark)
    }

    @Test
    fun listsSayAStateOnlyOnceItsWaitIsOver() {
        assertNull(HostStatusShown(HostShown.ONLINE).hostStatusWord(AppLanguage.ENGLISH))
        assertNull(HostStatusShown(HostShown.CATCHING_UP).hostStatusWord(AppLanguage.ENGLISH))
        assertEquals("Syncing", HostStatusShown(HostShown.SYNCING).hostStatusWord(AppLanguage.ENGLISH))
        assertEquals("Delayed", HostStatusShown(HostShown.DELAYED).hostStatusWord(AppLanguage.ENGLISH))
        assertEquals("Connecting", HostStatusShown(HostShown.TRYING).hostStatusWord(AppLanguage.ENGLISH))
        assertEquals("Offline", HostStatusShown(HostShown.OFFLINE, HostStatusReason.NO_NETWORK).hostStatusWord(AppLanguage.ENGLISH))
    }

    @Test
    fun droppedTunnelReadsReconnectingInAmberOnTheHeaderAndOnTheApprovalCard() {
        val lost = HostBusinessSyncState.RECONNECTING
        val shown = HostStatusShown(HostShown.TRYING, HostStatusReason.RECONNECTING)
        assertEquals(PocketIonAccentSlot.AMBER, shown.hostStatusSlot())
        assertEquals("Reconnecting", shown.hostStatusText(AppLanguage.ENGLISH))
        val zh = AppLanguage.ZH_HANS
        val mac = "MacBook Pro"
        val online = ConnectionState(hasPairedBackend = true)
        assertEquals("正在重连", lost.connectionLostText(zh, online, null, mac))

        val offline = HostBusinessSyncState.UNAVAILABLE
        assertEquals("MacBook Pro 已离线", offline.connectionLostText(zh, online, null, mac))
        assertEquals("Your computer is offline", offline.connectionLostText(AppLanguage.ENGLISH, online, null, null))
        assertEquals("无网络", offline.connectionLostText(zh, online.copy(isDeviceNetworkReachable = false), null, mac))
        val relayMac = RemoteHostInstance(instanceId = "a", hostname = "Desktop A", channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://example.invalid/r/a", isOnline = true)
        val expired = online.copy(activeHost = relayMac, requiresCloudSignIn = true)
        assertEquals("需要重新登录", offline.connectionLostText(zh, expired, null, mac))
        val directMac = relayMac.copy(channel = RemoteConnectionChannel.DIRECT_HOST)
        assertEquals("MacBook Pro 已离线", offline.connectionLostText(zh, expired.copy(activeHost = directMac), null, mac))
        assertEquals("需要重新登录", offline.connectionLostText(zh, online, HostSyncHealth("a", authInvalidated = true), mac))
        assertNull(HostBusinessSyncState.DEGRADED.connectionLostText(zh, online, null, mac))
    }

    @Test
    fun approvalCheckSaysThatItRunsAndWhyItFailed() {
        val unknown: ApprovalCheckProgress? = null
        assertEquals("审批结果待核对", unknown.text(AppLanguage.ZH_HANS, "MacBook Pro"))
        assertEquals("正在核对审批结果…", ApprovalCheckProgress(isChecking = true).text(AppLanguage.ZH_HANS, "MacBook Pro"))
        fun reasons(language: AppLanguage, computer: String?) =
            ApprovalCheckFailure.entries.associateWith { ApprovalCheckProgress(failure = it).text(language, computer) }
        val chinese = reasons(AppLanguage.ZH_HANS, "MacBook Pro")
        assertEquals(chinese.size, chinese.values.toSet().size)
        assertTrue(chinese.values.all { it.startsWith("无法核对") })
        assertEquals("无法核对 · 连不上 MacBook Pro", chinese[ApprovalCheckFailure.HOST_UNREACHABLE])
        val english = reasons(AppLanguage.ENGLISH, null)
        assertEquals("Couldn’t check · Your computer can’t be reached", english[ApprovalCheckFailure.HOST_UNREACHABLE])
        assertEquals("Couldn’t check · No answer from your computer yet", english[ApprovalCheckFailure.NO_RESULT])
        assertEquals("Couldn’t check", english[ApprovalCheckFailure.OTHER])
    }
}
