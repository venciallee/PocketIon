package dev.antigravity.android

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetLastRow
import dev.antigravity.android.core.ui.components.SheetSkeleton
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.PickSheetSamples
import dev.antigravity.android.ui.PickSheetShowcase
import dev.antigravity.android.ui.home.GlobalSearchSheet
import dev.antigravity.android.ui.setUpPickSheet
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.SheetRowLine

/** Search as it opens over Home, with the made-up conversations and the projects of the pictures. */
@Composable
internal fun SampleSearchSheet(onDismiss: () -> Unit, typed: String = "", hasMany: Boolean = false) {
    val coordinator = remember {
        AntigravityCoreCoordinator.createEsddVerificationCoordinator().also { AndroidShowcaseScene.PICK_HOME.setUpPickSheet(it) }
    }
    var query by remember { mutableStateOf(typed) }
    GlobalSearchSheet(
        coordinator = coordinator,
        query = query,
        onQueryChange = { query = it },
        summaries = remember {
            val few = coordinator.syncState.value.summaries
            if (hasMany) few + few.map { it.copy(cascadeId = "${it.cascadeId}-again") } else few
        },
        projects = PickSheetSamples.projects,
        onSelectConversation = {},
        onSelectProject = {},
        onDismiss = onDismiss,
    )
}

/** Branch, Project or Model with the data of its picture. */
@Composable
internal fun SamplePickSheet(scene: AndroidShowcaseScene) {
    val coordinator = remember {
        AntigravityCoreCoordinator.createEsddVerificationCoordinator().also { scene.setUpPickSheet(it) }
    }
    PickSheetShowcase(scene, coordinator)
}

internal data class SampleBranch(val name: String, val reason: String, val age: String)

internal val sampleBranches = listOf(
    SampleBranch("main", "Default branch", "2h"),
    SampleBranch("feat/transfer-retries", "Your last branch", "1d"),
    SampleBranch("fix/rounding-in-daily-settlement", "Used by an automation", "3d"),
) + (1..20).map { SampleBranch("release/2026.$it", "ledger-svc", "${it}w") }

/** A list that is searched, with one thing pinned: the call the design package shows. */
@Composable
internal fun SampleBranchesSheet(
    onDismiss: () -> Unit,
    state: SheetContentState = SheetContentState.Content,
    lastRow: SheetLastRow? = null,
    branches: List<SampleBranch> = sampleBranches,
    onBranch: (SampleBranch) -> Unit = {},
    page: (@Composable () -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Search(query, { query = it }, tr("Search 214 branches", "搜索 214 个分支")),
        action = null,
        state = state,
        isDirty = false,
        skeleton = SheetSkeleton(sectionTitle = true, showsIcon = false, what = tr("branches", "分支")),
        lastRow = lastRow,
        onDismiss = onDismiss,
        page = page,
        pinned = {
            PocketIonListRow(
                title = tr("New worktree", "新建工作树"),
                trailingValue = tr("Off", "关"),
                segmentPosition = PocketIonSegmentedPosition.SINGLE,
                onClick = {},
            )
        },
    ) {
        section("ledger-svc") {
            items(branches.filter { query in it.name }) {
                PocketIonListRow(
                    title = it.name,
                    titleLines = 2,
                    subtitle = it.reason,
                    trailingValue = it.age,
                    selected = it.name == "main",
                    onClick = { onBranch(it) },
                )
            }
        }
    }
}

/** A few fixed things. */
@Composable
internal fun SamplePermissionsSheet(onDismiss: () -> Unit, isDirty: Boolean = false, onBack: (() -> Unit)? = null) {
    PocketIonModalSheet(
        kind = SheetKind.Short,
        header = SheetHeader.Title(
            title = tr("What it may do without asking", "哪些操作不用问你"),
            subtitle = "ledger-svc",
            onBack = onBack,
        ),
        isDirty = isDirty,
        onDismiss = onDismiss,
    ) {
        section {
            item {
                PocketIonListRow(title = tr("Ask each time", "每次都问"), subtitle = tr("Files, commands and the web", "文件、命令和网页"), selected = true, onClick = {})
            }
            item {
                PocketIonListRow(title = tr("Read files", "读取文件"), subtitle = tr("Asks before it changes one", "修改前会问你"), onClick = {})
            }
            item {
                PocketIonListRow(title = tr("Everything", "全部"), subtitle = tr("Off on this computer", "这台电脑已关闭"), enabled = false, onClick = {})
            }
        }
    }
}

/** A section that opens and closes, and second lines in pieces. */
@Composable
internal fun SampleRunsSheet(onDismiss: () -> Unit) {
    var isOpen by remember { mutableStateOf(true) }
    PocketIonModalSheet(kind = SheetKind.List, header = SheetHeader.Title(tr("Runs", "运行记录")), onDismiss = onDismiss) {
        section("Running · 1", key = "running") {
            item {
                PocketIonListRow(
                    title = "Run ledger tests",
                    line = SheetRowLine(SAMPLE_COMMAND, SheetRowLine.Tone.COMMAND),
                    lineTag = "sample-line",
                    onClick = {},
                )
            }
        }
        section(
            "Finished · 2",
            key = "finished",
            isOpen = isOpen,
            onToggle = { isOpen = !isOpen },
            tag = "sample-toggle",
        ) {
            item {
                PocketIonListRow(
                    title = "Export the ledger",
                    line = SheetRowLine(
                        listOf(
                            SheetRowLine.Part("exit 1", SheetRowLine.Tone.FAILED),
                            SheetRowLine.Part("make export", SheetRowLine.Tone.COMMAND),
                        ),
                    ),
                    onClick = {},
                )
            }
            item { PocketIonListRow(title = "Rebuild the index", onClick = {}) }
        }
        item(key = "note") { Text("Runs of the last day") }
    }
}

internal const val SAMPLE_COMMAND = "./gradlew :ledger-svc:test --tests '*TransferRetryPolicyTest*' --rerun-tasks"

internal const val SAMPLE_PROMPT = "Check the ledger every morning"

/** Something to fill in. It asks for nothing when it is closed with Back. */
@Composable
internal fun SampleFormSheet(onDismiss: () -> Unit, typed: String = SAMPLE_PROMPT) {
    var prompt by remember { mutableStateOf(typed) }
    val lang = LocalAppLanguage.current
    PocketIonModalSheet(
        kind = SheetKind.Form,
        header = SheetHeader.Title(tr("New automation", "新建自动化")),
        action = SheetAction(tr("Create", "创建"), enabled = prompt.isNotBlank(), onClick = {}),
        isDirty = prompt.isNotEmpty(),
        onDismiss = onDismiss,
    ) {
        section(lang.t("What it does", "做什么")) {
            item {
                val style = LocalPocketIonStyle.current
                BasicTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    textStyle = style.typography.bodyLarge.copy(color = style.colors.inkReading),
                    modifier = Modifier.testTag("sample-prompt").fillMaxWidth().padding(style.spacing.s16),
                )
            }
        }
        section(lang.t("Where it runs", "在哪里运行")) {
            item { PocketIonListRow(title = "MacBook Pro", trailingValue = "ledger-svc", showChevron = true, onClick = {}) }
        }
    }
}
