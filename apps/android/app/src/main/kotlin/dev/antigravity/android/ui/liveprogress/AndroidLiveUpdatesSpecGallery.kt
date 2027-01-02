package dev.antigravity.android.ui.liveprogress

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.LiveProgressAgentSummary
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot

/**
 * Board 142 (`142_Android_16_Live_Updates.html` / `v2-and-live-updates.png`):
 * Android 16 Lock Screen Live Updates surface showcasing:
 * - Promoted Status Bar Chip (open-ring mark + amber gap dot + mono step count, 1x pulse)
 * - Lock Screen clock & date
 * - Waiting approval Live Update card (public version: zero command text, 7-segment ProgressStyle
 *   bar with amber current step, neutral tonal Deny + monochrome Fingerprint Allow + Open)
 * - Running Cloud Live Update card (5-segment ProgressStyle bar)
 * - Compact completed row (`Done` in emerald + file count + timestamp)
 */
@Composable
fun AndroidLiveUpdatesSpecGallery(
    snapshot: LiveProgressSnapshot = defaultLiveProgressSpecSnapshot(),
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val type = style.typography
    val reducedMotion = style.reducedMotion

    val chipScale = remember { Animatable(1f) }
    LaunchedEffect(reducedMotion) {
        if (!reducedMotion) {
            chipScale.snapTo(1f)
            chipScale.animateTo(
                targetValue = 1f,
                animationSpec = AntigravityMotion.LiveUpdate.oneShotChipPulseSpec(reducedMotion = false),
            )
        }
    }

    val totalSteps = snapshot.totalSteps.coerceIn(1, 7)
    val completedSteps = snapshot.currentStepIndex.coerceIn(0, totalSteps)
    val waitingStepNumber = (completedSteps + 1).coerceAtMost(totalSteps)
    val hostName = snapshot.hostName.ifBlank { "Desktop" }
    val primaryTitle = remember(snapshot.cascadeTitle) {
        val raw = snapshot.cascadeTitle.trim()
        when {
            raw.isEmpty() -> "Add rate limiter"
            raw.length > 22 && raw.startsWith("Add rate limiter", ignoreCase = true) -> "Add rate limiter"
            else -> raw
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(colors.surfaceElevated, colors.canvasObsidian),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .testTag("android-live-updates-shade"),
    ) {
        // 1. Android 16 Promoted Status Bar Chip + Time
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s20, vertical = spacing.s16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                modifier = Modifier
                    .height(28.dp)
                    .graphicsLayer {
                        scaleX = chipScale.value
                        scaleY = chipScale.value
                    }
                    .testTag("live-status-chip"),
                shape = RoundedCornerShape(radii.iconCapsule),
                color = colors.tonalButtonBackground,
            ) {
                Row(
                    modifier = Modifier.padding(start = spacing.s6, end = spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                ) {
                    // The system draws the chip's icon in one colour, so the mark has no dot here.
                    PocketIonBrandMark(size = style.iconSizes.row, ringStops = null)
                    Text(
                        text = "$completedSteps/$totalSteps",
                        style = type.mono12.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                        maxLines = 1,
                    )
                }
            }

            Text(
                text = "9:41",
                style = type.mono12.copy(fontWeight = FontWeight.SemiBold),
                color = colors.inkReading,
                maxLines = 1,
            )
        }

        // 2. Lock Screen Clock & Date Header
        Spacer(modifier = Modifier.height(spacing.s16))
        Text(
            text = "9:41",
            style = type.headlineMedium.copy(
                // ui-standard-allow: android-text-size simulated Android lock screen clock in spec gallery
                fontSize = 64.sp,
                lineHeight = 72.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-1.2).sp,
            ),
            color = colors.inkReading,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(spacing.s4))
        Text(
            text = "Tuesday, 15 December",
            style = type.bodyMedium,
            color = colors.inkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(28.dp))

        // 3. Lock Screen Live Update Notification Stack (3 neutral cards, zero raw command text)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s12),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            // Card 1: Waiting Approval ("Needs you") — Public Lock Screen Version
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live-card-approval"),
                shape = RoundedCornerShape(radii.drawer),
                color = colors.surfaceWell,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s16, vertical = spacing.s16),
                    verticalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    NotificationHeaderRow(
                        meta = "PocketIon · $hostName · now",
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
                        Text(
                            text = "$primaryTitle · needs you",
                            style = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Run a command? · step $waitingStepNumber of $totalSteps",
                            style = type.bodyMedium,
                            color = colors.inkBody,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    LiveUpdateSegmentBar(
                        totalSegments = totalSteps,
                        completedSegments = completedSteps,
                        waitingSegmentIndex = completedSteps.takeIf { it < totalSteps },
                    )

                    Row(
                        modifier = Modifier.padding(top = spacing.s2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        PocketIonSecondaryButton(
                            text = "Deny",
                            onClick = {},
                            size = PocketIonButtonSize.SMALL_40,
                            modifier = Modifier.testTag("live-action-deny"),
                        )
                        PocketIonPrimaryButton(
                            text = "Allow",
                            onClick = {},
                            size = PocketIonButtonSize.SMALL_40,
                            leadingIcon = Icons.Rounded.Fingerprint,
                            modifier = Modifier.testTag("live-action-allow"),
                        )
                        PocketIonTextActionButton(
                            text = "Open",
                            onClick = {},
                            size = PocketIonButtonSize.SMALL_40,
                            tint = colors.inkSecondary,
                            modifier = Modifier.testTag("live-action-open"),
                        )
                    }
                }
            }

            // Card 2: Running Cloud Live Update (5-segment ProgressStyle)
            // Outer wrapper retains `live-card-running` tag for backward test compatibility alongside `live-card-cloud`.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live-card-running"),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("live-card-cloud"),
                    shape = RoundedCornerShape(radii.drawer),
                    color = colors.surfaceWell,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.s16, vertical = spacing.s16),
                        verticalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        NotificationHeaderRow(
                            meta = "PocketIon · $hostName · 2m",
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
                            Text(
                                text = "Dark mode for settings",
                                style = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Cloud · 2 of 5 done · 1:12",
                                style = type.bodyMedium,
                                color = colors.inkBody,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        LiveUpdateSegmentBar(
                            totalSegments = 5,
                            completedSegments = 2,
                            waitingSegmentIndex = null,
                        )
                    }
                }
            }

            // Card 3: Compact Completed Notification Row
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live-card-done"),
                shape = RoundedCornerShape(radii.drawer),
                color = colors.surfaceWell,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s16, vertical = spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    NotificationMiniBrandCircle()
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.inkReading)) { append("Fix flaky test · ") }
                            withStyle(SpanStyle(color = colors.statusDone)) { append("Done") }
                            withStyle(SpanStyle(color = colors.inkReading)) { append(" · 2 files") }
                        },
                        style = type.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "12m",
                        style = type.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                    )
                }
            }

            // Card 4-7: Not live & Syncing normal notifications (`v2-ds-live-queue` section 5:
            // grey icon, no chip, no progress bar, system time in head, Next button only).
            NotLiveNotificationCard(
                meta = "PocketIon · pocketion · Cloud · 9m",
                title = "Dark mode for settings",
                body = "Not live · 4 of 7",
                actionLabel = "Next (3/6)",
                tag = "live-card-not-live-running",
            )
            NotLiveNotificationCard(
                meta = "PocketIon · ledger-svc · $hostName · 9m",
                title = "Rotate the audit logs",
                body = "Not live",
                actionLabel = "Next (4/6)",
                tag = "live-card-not-live-no-steps",
            )
            NotLiveNotificationCard(
                meta = "PocketIon · ledger-svc · $hostName · 9m",
                title = "Add rate limiter",
                body = "Not live · Needs approval",
                actionLabel = "Next (1/6)",
                tag = "live-card-not-live-waiting",
            )
            NotLiveNotificationCard(
                meta = "PocketIon · pocketion · Cloud · 9m",
                title = "Dark mode for settings",
                body = "Syncing",
                actionLabel = "Next (3/6)",
                tag = "live-card-syncing",
            )
        }

        Spacer(modifier = Modifier.height(spacing.s32))

        // 4. Board 142 Lock Screen Spec Footnotes
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s16),
            verticalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            LiveSpecFootnote(
                lead = "Status chip",
                detail = " — the mark in the one colour the system gives it, and the step.",
            )
            LiveSpecFootnote(
                lead = "ProgressStyle",
                detail = " — one segment per plan step; the current step is amber only while it waits for you.",
            )
            LiveSpecFootnote(
                lead = "Not live",
                detail = " — normal swipeable notification, grey icon, no chip and no bar; Next wakes background sync into Syncing.",
            )
            LiveSpecFootnote(
                lead = "Lock screen",
                detail = " shows the public version — no command text; Allow needs unlock (fingerprint / PIN) before it reaches the host.",
            )
        }
    }
}

@Composable
private fun NotLiveNotificationCard(
    meta: String,
    title: String,
    body: String,
    actionLabel: String,
    tag: String,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val type = style.typography
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = RoundedCornerShape(style.radii.drawer),
        color = colors.surfaceWell,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s16),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            NotificationHeaderRow(meta = meta, isStale = true)
            Column(verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
                Text(
                    text = title,
                    style = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = body,
                    style = type.bodyMedium,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PocketIonTextActionButton(
                text = actionLabel,
                onClick = {},
                size = PocketIonButtonSize.SMALL_40,
                tint = colors.inkSecondary,
            )
        }
    }
}

@Composable
private fun NotificationHeaderRow(
    meta: String,
    isStale: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
    ) {
        NotificationMiniBrandCircle(isStale = isStale)
        Text(
            text = meta,
            style = style.typography.bodySmall,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = LineGlyphs.ChevronUp,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun NotificationMiniBrandCircle(isStale: Boolean = false) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Box(
        modifier = Modifier
            .size(style.spacing.s20)
            .clip(CircleShape)
            .background(colors.tonalButtonBackground),
        contentAlignment = Alignment.Center,
    ) {
        PocketIonBrandMark(
            size = style.iconSizes.inline,
            tint = if (isStale) colors.inkSecondary else colors.inkReading,
            ringStops = if (isStale) null else colors.brandRingStops,
        )
    }
}

@Composable
private fun LiveUpdateSegmentBar(
    totalSegments: Int,
    completedSegments: Int,
    waitingSegmentIndex: Int?,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(style.metrics.progressSegmentGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until totalSegments) {
            val segmentColor = when {
                i < completedSegments -> colors.statusRunning
                waitingSegmentIndex != null && i == waitingSegmentIndex -> colors.statusWaiting
                else -> colors.tonalButtonBackground
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(style.spacing.s6)
                    .clip(RoundedCornerShape(style.radii.xs4))
                    .background(segmentColor),
            )
        }
    }
}

@Composable
private fun LiveSpecFootnote(
    lead: String,
    detail: String,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = colors.inkReading, fontWeight = FontWeight.SemiBold)) {
                append(lead)
            }
            withStyle(SpanStyle(color = colors.inkSecondary)) {
                append(detail)
            }
        },
        style = style.typography.bodySmall,
    )
}

fun defaultLiveProgressSpecSnapshot(): LiveProgressSnapshot = LiveProgressSnapshot(
    cascadeId = "cas-rate-limiter",
    cascadeTitle = "Add rate limiter",
    hostName = "MacBook Pro",
    workspaceName = "ledger-svc",
    branchName = "main",
    phase = LiveProgressPhase.WAITING_APPROVAL,
    currentStepIndex = 4,
    totalSteps = 7,
    activeToolAction = "Run a command?",
    pendingApprovalCommand = "vegeta attack -rate=2000/s -duration=30s",
    elapsedSeconds = 161,
    additions = 128,
    deletions = 14,
    waitingTaskCount = 1,
    runningTaskCount = 1,
    completedTaskCount = 1,
    multiAgentItems = listOf(
        LiveProgressAgentSummary(
            id = "cas-rate-limiter",
            title = "Add rate limiter",
            subtitle = "Needs approval",
            phase = LiveProgressPhase.WAITING_APPROVAL,
            trailingLabel = "Review",
        ),
        LiveProgressAgentSummary(
            id = "cas-dark-mode-cloud",
            title = "Dark mode for settings",
            subtitle = "2/5 · Cloud",
            phase = LiveProgressPhase.RUNNING,
            trailingLabel = "2/5",
        ),
        LiveProgressAgentSummary(
            id = "cas-fix-flaky-test",
            title = "Fix flaky test",
            subtitle = "New reply",
            phase = LiveProgressPhase.UNREAD,
            trailingLabel = "New reply",
        ),
    ),
)
