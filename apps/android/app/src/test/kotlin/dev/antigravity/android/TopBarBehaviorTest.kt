package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.antigravity.android.core.ui.components.PAGE_BAR_SUBTITLE_TAG
import dev.antigravity.android.core.ui.components.PAGE_BAR_TITLE_TAG
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.RemoteArtifactPreviewDialog
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.chat.CHAT_TOP_STATUS_SLOT_KEY
import dev.antigravity.android.ui.chat.ConversationBarPlace
import dev.antigravity.android.ui.chat.ConversationBarTitle
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What `STANDARD.md` says about the top bar: where its parts stand, and what happens to a title without room. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class TopBarBehaviorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var fontScale by mutableFloatStateOf(1f)

    private fun show(scale: Float = 1f, content: @Composable () -> Unit) {
        fontScale = scale
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme { content() }
            }
        }
        composeRule.waitForIdle()
    }

    private fun showBar(title: String, scale: Float = 1f, subtitle: String? = null) = show(scale) {
        PocketIonTopAppBar(
            title = title,
            subtitle = subtitle,
            navigationIcon = { BarButton(BACK) },
            modifier = Modifier.testTag(BAR),
        ) {
            BarButton(MORE)
        }
    }

    @Composable
    private fun BarButton(tag: String, onClick: () -> Unit = {}) {
        PocketIonTopBarIconButton(
            icon = Icons.Rounded.MoreVert,
            contentDescription = tag,
            onClick = onClick,
            modifier = Modifier.testTag(tag),
        )
    }

    private fun bounds(tag: String): DpRect = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun layout(tag: String): TextLayoutResult = composeRule.onNodeWithTag(tag, useUnmergedTree = true).layout()

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    /** Not `hasVisualOverflow`: with a plain text that is also true when there was more width than it needs. */
    private val TextLayoutResult.isCut: Boolean get() = isLineEllipsized(lineCount - 1)

    private fun assertNear(expected: Dp, actual: Dp, what: String) =
        assertTrue("$what: expected $expected, was $actual", (expected - actual).value in -0.5f..0.5f)

    // region Where things stand

    @Test
    fun `the bar is 64 high and its buttons are 48 with their glyph on the margin`() {
        showBar("Settings")
        assertNear(UeSpec.Bar.HEIGHT.dp, bounds(BAR).height, "bar")
        listOf(BACK, MORE).forEach { button ->
            assertNear(UeSpec.Button.BAR.dp, bounds(button).width, "$button width")
            assertNear(UeSpec.Button.BAR.dp, bounds(button).height, "$button height")
        }
        assertNear(4.dp, bounds(BACK).left, "from the left edge")
        assertNear(4.dp, bounds(BAR).right - bounds(MORE).right, "from the right edge")
        assertNear(UeSpec.Bar.GAP.dp, bounds(PAGE_BAR_TITLE_TAG).left - bounds(BACK).right, "button to title")
    }

    @Test
    fun `a title without a button beside it stands on the page margin`() {
        show { PocketIonTopAppBar(title = LONG, modifier = Modifier.testTag(BAR)) }
        assertNear(UeSpec.Distance.EDGE.dp, bounds(PAGE_BAR_TITLE_TAG).left, "left")
        assertTrue(bounds(BAR).right - bounds(PAGE_BAR_TITLE_TAG).right >= UeSpec.Distance.EDGE.dp - 0.5.dp)
    }

    @Test
    fun `up to 130 percent the title is in the bar`() {
        listOf(1f, 1.15f, 1.3f).forEach { scale ->
            if (scale == 1f) showBar("Settings", scale) else setScale(scale)
            val title = bounds(PAGE_BAR_TITLE_TAG)
            assertTrue("$scale", title.top < bounds(BACK).bottom && title.left > bounds(BACK).right)
        }
    }

    @Test
    fun `from 150 percent on the title is once, under the buttons and on the page margin`() {
        showBar("Settings", scale = 1.5f, subtitle = "Add rate limiter")
        listOf(1.5f, 1.8f, 2f).forEach { scale ->
            setScale(scale)
            composeRule.onAllNodesWithTag(PAGE_BAR_TITLE_TAG, useUnmergedTree = true).assertCountEquals(1)
            composeRule.onAllNodesWithTag(PAGE_BAR_SUBTITLE_TAG, useUnmergedTree = true).assertCountEquals(1)
            val title = bounds(PAGE_BAR_TITLE_TAG)
            assertNear(UeSpec.Distance.INLINE.dp, title.top - bounds(BACK).bottom, "$scale, under the buttons")
            assertNear(UeSpec.Distance.EDGE.dp, title.left, "$scale, left")
            assertNear(title.bottom, bounds(PAGE_BAR_SUBTITLE_TAG).top, "$scale, second line")
            assertNear(
                UeSpec.Bar.UNDER.dp,
                bounds(BAR).bottom + TopBarPolicy.contentTop().dp - bounds(PAGE_BAR_SUBTITLE_TAG).bottom,
                "$scale, to the page",
            )
        }
    }

    @Test
    fun `under the bar a long title has three lines and keeps its size`() {
        showBar(LONG.repeat(3), scale = 2f)
        val layout = layout(PAGE_BAR_TITLE_TAG)
        assertEquals(UeSpec.Bar.TITLE_LINES, layout.lineCount)
        assertEquals(FULL_SIZE, layout.layoutInput.style.fontSize.value, 0.01f)
    }

    @Test
    fun `a second line that is whole at 100 percent is whole with very large text`() {
        showBar("Settings", subtitle = "src/main/kotlin/settlement/Overview.kt")
        listOf(1f, 1.5f, 2f).forEach { scale ->
            setScale(scale)
            assertFalse("$scale", layout(PAGE_BAR_SUBTITLE_TAG).isCut)
        }
        assertEquals(UeSpec.Bar.SUBTITLE_LINES, layout(PAGE_BAR_SUBTITLE_TAG).lineCount)
    }

    @Test
    fun `a control in the place of a title stays between the buttons`() {
        show(2f) {
            PocketIonTopAppBar(
                title = "",
                titleStaysInBar = true,
                navigationIcon = { BarButton(BACK) },
                titleContent = {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(width = 120.dp, height = 32.dp).testTag("capsule"))
                    }
                },
                modifier = Modifier.testTag(BAR),
            ) {
                BarButton(MORE)
            }
        }
        val capsule = bounds("capsule")
        assertTrue(capsule.top > bounds(BACK).top && capsule.bottom < bounds(BACK).bottom)
        assertNear(bounds(BAR).width / 2, (capsule.left + capsule.right) / 2, "centre")
        assertNear(UeSpec.Bar.HEIGHT.dp, bounds(BAR).height, "bar")
    }

    // endregion

    // region A title without room

    @Test
    fun `a title with room has its full size`() {
        showBar("Settings")
        assertEquals(FULL_SIZE, drawnSize("Settings"), MEASURED)
    }

    @Test
    fun `a title that nearly fits gets smaller and is not cut`() {
        showBar(NEARLY_FITS)
        val size = drawnSize(NEARLY_FITS)
        assertTrue("$size", size < FULL_SIZE - 0.5f && size > TopBarPolicy.leastTitleSize(FULL_SIZE))
        assertFalse(layout(PAGE_BAR_TITLE_TAG).isLineEllipsized(0))
    }

    @Test
    fun `a title that never fits is drawn at 80 percent and then cut`() {
        showBar(LONG)
        val layout = layout(PAGE_BAR_TITLE_TAG)
        assertEquals(1, layout.lineCount)
        assertTrue(layout.isLineEllipsized(0))
        assertEquals(TopBarPolicy.leastTitleSize(FULL_SIZE), drawnSize(LONG), MEASURED)
        assertNear(UeSpec.Bar.HEIGHT.dp, bounds(BAR).height, "bar")
    }

    @Test
    fun `a file's name is cut in the middle, and at its end where it has more than one line`() {
        show {
            PocketIonTopAppBar(
                title = FILE,
                subtitle = "docs/$FILE",
                titleOverflow = TextOverflow.MiddleEllipsis,
                navigationIcon = { BarButton(BACK) },
            ) {
                BarButton(MORE)
            }
        }
        listOf(PAGE_BAR_TITLE_TAG, PAGE_BAR_SUBTITLE_TAG).forEach { tag ->
            assertEquals(tag, TextOverflow.MiddleEllipsis, layout(tag).layoutInput.overflow)
            assertTrue(tag, layout(tag).isCut)
        }
        assertEquals(TopBarPolicy.leastTitleSize(FULL_SIZE), drawnSize(FILE), MEASURED)
        setScale(2f)
        listOf(PAGE_BAR_TITLE_TAG, PAGE_BAR_SUBTITLE_TAG).forEach { tag ->
            assertEquals(tag, TextOverflow.Ellipsis, layout(tag).layoutInput.overflow)
        }
    }

    /** The semantics name the size of the style, not the one it was drawn with, so it is taken from the width of a word. */
    private fun drawnSize(text: String): Float {
        val drawn = layout(PAGE_BAR_TITLE_TAG)
        assertEquals(text, drawn.layoutInput.text.text)
        val full = with(drawn.layoutInput) { TextMeasurer(fontFamilyResolver, density, layoutDirection).measure(text, style) }
        return FULL_SIZE * drawn.widthOfFirstWord() / full.widthOfFirstWord()
    }

    private fun TextLayoutResult.widthOfFirstWord(): Float =
        getHorizontalPosition(FIRST_WORD, true) - getHorizontalPosition(0, true)

    // endregion

    // region TalkBack

    @Test
    fun `the title is a heading`() {
        showBar("Settings")
        composeRule.onNodeWithTag(PAGE_BAR_TITLE_TAG).assert(isHeading())
        setScale(2f)
        composeRule.onNodeWithTag(PAGE_BAR_TITLE_TAG).assert(isHeading())
    }

    @Test
    fun `it is read as back, title, second line, actions at every text size`() {
        showBar("Settings", subtitle = "Add rate limiter")
        listOf(1f, 2f).forEach { scale ->
            setScale(scale)
            val order = listOf(BACK, PAGE_BAR_TITLE_TAG, PAGE_BAR_SUBTITLE_TAG, MORE).map { tag ->
                partOf(composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
            }
            assertEquals("$scale", listOf(0f, 1f, 1f, 2f), order)
            assertTrue(bounds(PAGE_BAR_TITLE_TAG).top < bounds(PAGE_BAR_SUBTITLE_TAG).top)
        }
    }

    private fun partOf(node: SemanticsNode): Float = generateSequence(node) { it.parent }
        .first { SemanticsProperties.TraversalIndex in it.config }
        .also { assertTrue(it.config[SemanticsProperties.IsTraversalGroup]) }
        .config[SemanticsProperties.TraversalIndex]

    @Test
    fun `an empty title leaves no text and nothing under the buttons`() {
        showBar("")
        listOf(1f, 2f).forEach { scale ->
            setScale(scale)
            composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).assertCountEquals(0)
            assertNear(UeSpec.Bar.HEIGHT.dp, bounds(BAR).height, "$scale")
            assertNear(4.dp, bounds(BAR).right - bounds(MORE).right, "$scale, from the right edge")
        }
    }

    // endregion

    @Test
    fun `an open menu stays open when the text size changes`() {
        show {
            var isOpen by remember { mutableStateOf(false) }
            PocketIonTopAppBar(title = "Settings", navigationIcon = { BarButton(BACK) }) {
                Box {
                    BarButton(MORE) { isOpen = true }
                    DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
                        DropdownMenuItem(text = { Text("Delete") }, onClick = {}, modifier = Modifier.testTag("menu-delete"))
                    }
                }
            }
        }
        composeRule.onNodeWithTag(MORE).performClick()
        composeRule.onNodeWithTag("menu-delete").assertIsDisplayed()
        setScale(2f)
        composeRule.onNodeWithTag("menu-delete").assertIsDisplayed()
        assertTrue(bounds(PAGE_BAR_TITLE_TAG).top >= bounds(BACK).bottom)
    }

    // region Pages

    @Test
    fun `the bar of one automation stays when the page scrolls`() {
        open(EsddVerifySceneCase.AUTOMATION_DETAIL, height = 500.dp)
        val before = bounds("btn-back")
        assertNear(UeSpec.Distance.EDGE.dp, bounds("automation-detail-title").left, "name from the edge")
        assertNear(UeSpec.Bar.UNDER.dp, bounds("automation-detail-title").top - before.bottom, "name under the buttons")
        repeat(3) { composeRule.onNodeWithTag("page").performTouchInput { swipeUp() } }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("automation-detail-title").assertIsNotDisplayed()
        listOf("btn-back", "btn-edit-automation", "btn-detail-overflow-automation").forEach { composeRule.onNodeWithTag(it).assertIsDisplayed() }
        assertEquals(before, bounds("btn-back"))
    }

    @Test
    fun `the conversation has its two lines in the bar and under it with very large text`() {
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        assertNear(UeSpec.Bar.GAP.dp, bounds("chat-nav-title").left - bounds("btn-chat-back").right, "name after back")
        assertNear(UeSpec.Bar.HEIGHT.dp, bounds("chat-nav-title").height + bounds("btn-chat-header-host-info").height + 10.dp, "two lines")
        composeRule.onNodeWithTag("chat-nav-title").assert(isHeading())
        setScale(2f)
        composeRule.onAllNodesWithTag("chat-nav-title").assertCountEquals(1)
        assertNear(UeSpec.Distance.EDGE.dp, bounds("chat-nav-title").left, "name from the edge")
        assertTrue(bounds("chat-nav-title").top >= bounds("btn-chat-back").bottom)
        // The highlight of the second line reaches out, its words are under the name
        assertNear(UeSpec.Distance.EDGE.dp - 8.dp, bounds("btn-chat-header-host-info").left, "highlight")
        assertTrue(bounds("btn-chat-header-host-info").top >= bounds("chat-nav-title").bottom - 0.5.dp)
        composeRule.onNodeWithTag("btn-chat-header-host-info").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-host-info-popover").assertIsDisplayed()
    }

    @Test
    fun `the oldest message starts under the bar like the first thing on every page`() {
        open(EsddVerifySceneCase.CHAT_AND_COMPOSER)
        listOf(1f, 2f).forEach { scale ->
            setScale(scale)
            composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(0)
            val barEnd = bounds("chat-header-divider").bottom
            assertNear(TopBarPolicy.contentTop().dp, bounds(CHAT_TOP_STATUS_SLOT_KEY).top - barEnd, "$scale, under the bar")
        }
    }

    @Test
    fun `a conversation's name has more lines under the bar than in it`() {
        showConversation(ConversationBarPlace(label = "ledger-svc · MacBook Pro", project = "ledger-svc", computer = "MacBook Pro"))
        assertEquals(1, layout("chat-nav-title").lineCount)
        assertEquals(FULL_SIZE, layout("chat-nav-title").layoutInput.style.fontSize.value, 0.01f)
        setScale(2f)
        assertEquals(UeSpec.Bar.NAME_LINES, layout("chat-nav-title").lineCount)
    }

    @Test
    fun `the name of a computer that is offline is not cut with very large text`() {
        val label = "ledger-svc · Offline · MacBook Pro"
        showConversation(ConversationBarPlace(label = label, project = "ledger-svc", computer = "MacBook Pro", state = "Offline"))
        listOf(1f, 1.5f, 2f).forEach { scale ->
            setScale(scale)
            assertFalse("$scale", composeRule.onNodeWithText(label, useUnmergedTree = true).layout().isCut)
        }
        assertArrowIsInTheBar(before = bounds(BAR).right - UeSpec.Distance.EDGE.dp)
    }

    @Test
    fun `a long project leaves room for its branch and for the arrow`() {
        val branch = "feat/rate-limit-for-transfers"
        showConversation(
            ConversationBarPlace(label = LONG_PROJECT, project = LONG_PROJECT, computer = "MacBook Pro", branch = branch),
        )
        listOf(1f, 1.3f).forEach { scale ->
            setScale(scale)
            val project = textBounds(LONG_PROJECT)
            val shownBranch = textBounds(branch)
            assertTrue("$scale, project $project", project.width > 100.dp)
            assertTrue("$scale, branch $shownBranch", shownBranch.width > 60.dp && shownBranch.left > project.right)
            assertArrowIsInTheBar(before = bounds(MORE).left)
        }
        setScale(2f)
        val line = composeRule.onNodeWithText(branch, substring = true, useUnmergedTree = true).layout()
        assertEquals(UeSpec.Bar.SUBTITLE_LINES, line.lineCount)
        assertArrowIsInTheBar(before = bounds(BAR).right - UeSpec.Distance.EDGE.dp)
    }

    @Test
    fun `a short branch leaves the rest of the line to its project`() {
        val project = "settlement-service-mobile"
        showConversation(ConversationBarPlace(label = project, project = project, computer = "MacBook Pro", branch = "main"))
        listOf(project, "main").forEach { word ->
            assertFalse(word, composeRule.onNodeWithText(word, useUnmergedTree = true).layout().isCut)
        }
        setScale(2f)
        assertFalse(composeRule.onNodeWithText(project, substring = true, useUnmergedTree = true).layout().isCut)
    }

    @Test
    fun `TalkBack says project, branch and computer without an offline state in the bar`() {
        var place by mutableStateOf(
            ConversationBarPlace(
                label = "ledger-svc · MacBook Pro",
                project = "ledger-svc",
                computer = "MacBook Pro",
                branch = "feat/rate-limit",
            ),
        )
        show { ConversationBarTitle(name = LONG, place = place, isSheetOpen = false, onPlaceClick = {}) }
        composeRule.onNodeWithTag("btn-chat-header-host-info")
            .assertContentDescriptionContains("ledger-svc, feat/rate-limit, MacBook Pro")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        composeRule.runOnIdle { place = place.copy(branch = "", state = "Offline") }
        composeRule.onNodeWithTag("btn-chat-header-host-info")
            .assertContentDescriptionContains("ledger-svc, MacBook Pro")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    @Test
    fun `opening Where it runs does not move the conversation name or its second line`() {
        var isSheetOpen by mutableStateOf(false)
        val place = ConversationBarPlace(
            label = "PocketIon · MacBook Pro",
            project = "PocketIon",
            computer = "MacBook Pro",
            branch = "main",
        )
        show {
            PocketIonTopAppBar(
                title = "",
                navigationIcon = { BarButton(BACK) },
                titleContent = {
                    ConversationBarTitle(
                        name = "Research PocketIon chat sync",
                        place = place,
                        isSheetOpen = isSheetOpen,
                        onPlaceClick = { isSheetOpen = !isSheetOpen },
                    )
                },
                modifier = Modifier.testTag(BAR),
            ) {
                BarButton(MORE)
            }
        }
        val titleClosed = bounds("chat-nav-title")
        val triggerClosed = bounds("btn-chat-header-host-info")
        val projectClosed = textBounds("PocketIon")
        val branchClosed = textBounds("main")
        val chevron = composeRule.onNodeWithContentDescription("Where it runs", useUnmergedTree = true)
        val chevronClosed = chevron.getUnclippedBoundsInRoot()

        composeRule.runOnIdle { isSheetOpen = true }
        composeRule.waitForIdle()

        assertEquals(titleClosed, bounds("chat-nav-title"))
        assertEquals(triggerClosed, bounds("btn-chat-header-host-info"))
        assertEquals(projectClosed, textBounds("PocketIon"))
        assertEquals(branchClosed, textBounds("main"))
        assertEquals(chevronClosed, chevron.getUnclippedBoundsInRoot())
        assertTrue(
            "Where it runs chevron stays pointing downward when the sheet opens",
            chevron.fetchSemanticsNode().layoutInfo.getModifierInfo().none { info ->
                val name = info.modifier.toString()
                "rotationZ" in name || "Rotate" in name
            },
        )
    }

    private fun showConversation(place: ConversationBarPlace) = show {
        PocketIonTopAppBar(
            title = "",
            navigationIcon = { BarButton(BACK) },
            titleContent = {
                ConversationBarTitle(
                    name = LONG.repeat(3),
                    place = place,
                    isSheetOpen = false,
                    onPlaceClick = {},
                )
            },
            modifier = Modifier.testTag(BAR),
        ) {
            BarButton(MORE)
        }
    }

    private fun textBounds(text: String): DpRect = composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun assertArrowIsInTheBar(before: Dp) {
        val arrow = composeRule.onNodeWithContentDescription("Where it runs", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertNear(14.dp, arrow.width, "arrow")
        assertTrue("$arrow is before $before", arrow.right <= before)
    }

    @Test
    fun `the computer on Home stays in the bar with very large text`() {
        open(EsddVerifySceneCase.AGENTS_HOME)
        val before = bounds("host-switcher-pill")
        assertNear((before.left + before.right) / 2, 206.dp, "centre")
        setScale(2f)
        val pill = bounds("host-switcher-pill")
        assertTrue(pill.left >= bounds("btn-sidebar").right && pill.right <= bounds("btn-search").left)
        assertTrue(pill.top < bounds("btn-sidebar").bottom)
        composeRule.onNodeWithTag("btn-search").assertIsDisplayed()
    }

    @Test
    fun `a web page in the viewer starts flush below the top bar`() {
        show {
            RemoteArtifactPreviewDialog(
                uri = "file:///Users/dev/ledger-svc/$FILE.html",
                initialResolved = ResolvedEmbedResource(
                    uri = "file:///Users/dev/ledger-svc/$FILE.html",
                    mimeType = "text/html",
                    textContent = "<p>Settlement</p>",
                    source = EmbedResourceSource.REMOTE_HOST,
                ),
                onDismiss = {},
            )
        }
        val barBottomPadding = ((UeSpec.Bar.HEIGHT - UeSpec.Button.BAR) / 2).dp
        assertNear(barBottomPadding, bounds("embed-full-page").top - bounds("embed-close").bottom, "page flush below top bar")
        assertEquals(TextOverflow.MiddleEllipsis, layout(PAGE_BAR_TITLE_TAG).layoutInput.overflow)
    }

    @Test
    fun `web page viewer merges Share into the overflow menu instead of a standalone top-bar button`() {
        show {
            RemoteArtifactPreviewDialog(
                uri = "file:///Users/dev/ledger-svc/$FILE.html",
                initialResolved = ResolvedEmbedResource(
                    uri = "file:///Users/dev/ledger-svc/$FILE.html",
                    mimeType = "text/html",
                    textContent = "<p>Settlement</p>",
                    source = EmbedResourceSource.REMOTE_HOST,
                ),
                onDismiss = {},
            )
        }
        composeRule.onNodeWithTag("embed-close").assertIsDisplayed()
        composeRule.onNodeWithTag("embed-more").assertIsDisplayed()
        composeRule.onNodeWithTag("embed-share").assertDoesNotExist()

        composeRule.onNodeWithTag("embed-more").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("embed-share").assertIsDisplayed()
    }

    @Test
    fun `a centered bar keeps a long title and subtitle centered even with no trailing button`() {
        show {
            PocketIonTopAppBar(
                title = FILE,
                subtitle = "Kotlin · $LONG_PROJECT-local-workstation",
                titleOverflow = TextOverflow.MiddleEllipsis,
                centerTitle = true,
                navigationIcon = { BarButton(BACK) },
                modifier = Modifier.testTag(BAR),
            )
        }
        val bar = bounds(BAR)
        val back = bounds(BACK)
        val title = bounds(PAGE_BAR_TITLE_TAG)
        val subtitle = bounds(PAGE_BAR_SUBTITLE_TAG)
        val barCenter = (bar.left + bar.right) / 2
        assertNear(barCenter, (title.left + title.right) / 2, "title center")
        assertNear(barCenter, (subtitle.left + subtitle.right) / 2, "subtitle center")
        assertTrue(title.left >= back.right + UeSpec.Bar.GAP.dp - 0.5.dp)
        assertTrue(subtitle.left >= back.right + UeSpec.Bar.GAP.dp - 0.5.dp)
    }

    @Test
    fun `a centered bar keeps the title centered with multiple trailing buttons`() {
        show {
            PocketIonTopAppBar(
                title = FILE,
                subtitle = "Kotlin · $LONG_PROJECT",
                titleOverflow = TextOverflow.MiddleEllipsis,
                centerTitle = true,
                navigationIcon = { BarButton(BACK) },
                modifier = Modifier.testTag(BAR),
            ) {
                BarButton("share")
                BarButton(MORE)
            }
        }
        val bar = bounds(BAR)
        val back = bounds(BACK)
        val share = bounds("share")
        val title = bounds(PAGE_BAR_TITLE_TAG)
        val subtitle = bounds(PAGE_BAR_SUBTITLE_TAG)
        val barCenter = (bar.left + bar.right) / 2
        assertNear(barCenter, (title.left + title.right) / 2, "title center")
        assertNear(barCenter, (subtitle.left + subtitle.right) / 2, "subtitle center")
        assertTrue(title.left >= back.right + UeSpec.Bar.GAP.dp - 0.5.dp)
        assertTrue(title.right <= share.left - UeSpec.Bar.GAP.dp + 0.5.dp)
    }

    private fun open(scene: EsddVerifySceneCase, height: Dp = 915.dp) = show {
        Box(Modifier.size(width = 412.dp, height = height).testTag("page")) {
            AntigravityAppRoot(
                coordinator = remember { AntigravityCoreCoordinator.createEsddVerificationCoordinator() },
                initialVerifyScene = scene,
            )
        }
    }

    // endregion

    private fun setScale(scale: Float) {
        composeRule.runOnIdle { fontScale = scale }
        composeRule.waitForIdle()
    }

    private companion object {
        const val BAR = "bar"
        const val BACK = "back"
        const val MORE = "more"
        const val FULL_SIZE = 22f

        /** A letter stands on a whole pixel, so a size that is measured is a little off. */
        const val MEASURED = 0.2f
        const val FIRST_WORD = 8
        const val NEARLY_FITS = "Features & What's New in this app"
        const val FILE = "settlement_overview_for_the_ledger_service_2026.md"
        const val LONG_PROJECT = "antigravity-mobile-companion"
        const val LONG = "Everything that changed in the settlement service since the last release "
    }
}
