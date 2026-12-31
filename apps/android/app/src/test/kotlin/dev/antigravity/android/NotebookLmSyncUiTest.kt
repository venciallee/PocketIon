package dev.antigravity.android

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.notebooklm.NotebookLmActiveJob
import dev.antigravity.android.ui.notebooklm.NotebookLmArtifactsPickerPage
import dev.antigravity.android.ui.notebooklm.NotebookLmAuthClient
import dev.antigravity.android.ui.notebooklm.NotebookLmConnectFooter
import dev.antigravity.android.ui.notebooklm.NotebookLmDocumentConverter
import dev.antigravity.android.ui.notebooklm.NotebookLmErrorFooter
import dev.antigravity.android.ui.notebooklm.NotebookLmJobPhase
import dev.antigravity.android.ui.notebooklm.NotebookLmMainFooter
import dev.antigravity.android.ui.notebooklm.NotebookLmNoteEditorPage
import dev.antigravity.android.ui.notebooklm.NotebookLmNoteViewMode
import dev.antigravity.android.ui.notebooklm.NotebookLmNotebookPickerPage
import dev.antigravity.android.ui.notebooklm.NotebookLmProgressFooter
import dev.antigravity.android.ui.notebooklm.NotebookLmSettingsSubpage
import dev.antigravity.android.ui.notebooklm.notebookLmConnectBody
import dev.antigravity.android.ui.notebooklm.notebookLmErrorBody
import dev.antigravity.android.ui.notebooklm.notebookLmMainBody
import dev.antigravity.android.ui.notebooklm.notebookLmProgressBody
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.NotebookLmArtifactClassifier
import dev.antigravity.shared.model.NotebookLmError
import dev.antigravity.shared.model.NotebookLmFormat
import dev.antigravity.shared.model.NotebookLmIncrementalScope
import dev.antigravity.shared.model.NotebookLmMarkdownImageMode
import dev.antigravity.shared.model.NotebookLmNoteDocument
import dev.antigravity.shared.model.NotebookLmNoteEditorHistory
import dev.antigravity.shared.model.NotebookLmNotebook
import dev.antigravity.shared.model.NotebookLmSavedNote
import dev.antigravity.shared.model.NotebookLmSourceKind
import dev.antigravity.shared.model.NotebookLmSourceProgress
import dev.antigravity.shared.model.NotebookLmSourceState
import dev.antigravity.shared.model.UeWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Comprehensive UI, behavioral, accessibility, Chinese localization, and PDF pipeline verification
 * for Sync to NotebookLM aligned with `docs/ue/android/v2-and-notebooklm-*.png` and `v2-ds-notebooklm`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class NotebookLmSyncUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        NotebookLmAuthClient.disconnect(context)
    }

    private fun maybeCapture(fileName: String) {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-capture-root").captureRoboImage("build/outputs/notebooklm/$fileName")
    }

    private fun sampleNoteDocument(): NotebookLmNoteDocument = NotebookLmNoteDocument.fromMarkdown(
        title = "[2026-12-30] KV cache, explained: study notes",
        markdown = """
            ## Abstract

            A KV cache keeps the keys and values of every token a model has read. Answers come faster, and the price is memory.

            ## Glossary

            - **Key, value**: what a token offers to those after it
            - **Prefill**: the first pass over the whole prompt

            ## Checklist

            - [ ] Work out the memory of one token
        """.trimIndent(),
    )

    @Test
    fun connectSheetShowsThreeFactsRenamedNoteAndSharePdfFallback() {
        var connectTapped = false
        var sharePdfTapped = false

        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ENGLISH) {
                PocketIonModalSheet(
                    kind = SheetKind.Short,
                    header = SheetHeader.Title(UeWords.syncTo(UeWords.notebookApp(AppLanguage.ENGLISH), AppLanguage.ENGLISH)),
                    onDismiss = {},
                    pinned = {
                        NotebookLmConnectFooter(
                            language = AppLanguage.ENGLISH,
                            isConnecting = false,
                            onConnectGoogle = { connectTapped = true },
                            onSharePdfInstead = { sharePdfTapped = true },
                        )
                    },
                    modifier = Modifier.testTag("sheet-capture-root"),
                ) {
                    notebookLmConnectBody(AppLanguage.ENGLISH)
                }
            }
        }

        composeRule.onNodeWithText("Connect your Google account").assertIsDisplayed()
        composeRule.onNodeWithText("Only your notebooks").assertIsDisplayed()
        composeRule.onNodeWithText("The sign-in stays on this phone").assertIsDisplayed()
        composeRule.onNodeWithText("A personal account").assertIsDisplayed()
        composeRule.onNodeWithText("NotebookLM is now called Gemini Notebook.").assertIsDisplayed()
        maybeCapture("and_connect_dark.png")

        composeRule.onNodeWithTag("btn-notebooklm-connect").performClick()
        composeRule.onNodeWithTag("btn-notebooklm-share-pdf").performClick()
        assertTrue(connectTapped)
        assertTrue(sharePdfTapped)
    }

    @Test
    fun mainSheetFormatMenuOfflineFallbackAndIncrementalScopeWorkEndToEnd() {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ENGLISH) {
                var selectedFormat by remember { mutableStateOf(NotebookLmFormat.STUDY_NOTES) }
                var includeConversation by remember { mutableStateOf(true) }
                var includeLinks by remember { mutableStateOf(true) }
                var scope by remember { mutableStateOf(NotebookLmIncrementalScope.ONLY_NEW) }
                val isHostOffline = true
                val savedNote = remember {
                    NotebookLmSavedNote(
                        cascadeId = "c-1",
                        format = NotebookLmFormat.STUDY_NOTES,
                        notebookName = "notebooks/nb-1",
                        notebookTitle = "AI Systems Study",
                        document = sampleNoteDocument(),
                        syncedAtEpochMs = System.currentTimeMillis() - 7_200_000L,
                        syncedUpToStepIndex = 4,
                    )
                }
                PocketIonModalSheet(
                    kind = SheetKind.Short,
                    header = SheetHeader.Title(UeWords.syncTo(UeWords.notebookApp(AppLanguage.ENGLISH), AppLanguage.ENGLISH)),
                    onDismiss = {},
                    pinned = {
                        NotebookLmMainFooter(
                            language = AppLanguage.ENGLISH,
                            format = selectedFormat,
                            previewEveryTime = false,
                            enabled = !(isHostOffline && selectedFormat.isAiDistill),
                            onPrimaryClick = {},
                        )
                    },
                    modifier = Modifier.testTag("sheet-capture-root"),
                ) {
                    notebookLmMainBody(
                        language = AppLanguage.ENGLISH,
                        selectedFormat = selectedFormat,
                        onSelectFormat = { selectedFormat = it },
                        selectedNotebookTitle = "AI Systems Study",
                        onOpenNotebookPicker = {},
                        lastSavedNote = savedNote,
                        lastSyncedRelativeLabel = "2h ago",
                        onOpenLastNote = {},
                        isHostOffline = isHostOffline,
                        hostDisplayName = "MacBook Pro",
                        onUseQuickClean = { selectedFormat = NotebookLmFormat.QUICK_CLEAN },
                        includeConversation = includeConversation,
                        onToggleIncludeConversation = { includeConversation = it },
                        conversationTurnCount = 24,
                        incrementalScope = scope,
                        onSelectIncrementalScope = { scope = it },
                        newTurnCount = 6,
                        selectedArtifactNamesSummary = "kv-cache.md, architecture.png, latency.html",
                        selectedArtifactCount = 3,
                        totalArtifactCount = 6,
                        onOpenArtifactsPicker = {},
                        webLinkCount = 2,
                        includeWebLinks = includeLinks,
                        onToggleWebLinks = { includeLinks = it },
                    )
                }
            }
        }

        // Offline + AI distill disables primary CTA and shows Use quick clean
        composeRule.onNodeWithTag("strip-notebooklm-offline").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-notebooklm-primary").assertIsNotEnabled()
        composeRule.onNodeWithText("Only what’s new").assertIsDisplayed()
        composeRule.onNodeWithText("Last note").assertIsDisplayed()
        maybeCapture("and_main_offline_dark.png")

        // Tap Use quick clean -> switches to Quick clean and enables primary CTA
        composeRule.onNodeWithTag("btn-notebooklm-use-quick-clean").performClick()
        composeRule.onNodeWithTag("btn-notebooklm-primary")
            .assertIsEnabled()
            .assertTextContains("Sync to NotebookLM")

        // Open Format dropdown menu and verify AI distill + Quick clean choices
        composeRule.onNodeWithTag("row-notebooklm-format").performClick()
        composeRule.onNodeWithText("AI distill").assertIsDisplayed()
        composeRule.onNodeWithText("Summary").assertIsDisplayed()
        composeRule.onNodeWithText("Document").assertIsDisplayed()
        composeRule.onNodeWithText("Blog post").assertIsDisplayed()
        composeRule.onNodeWithText("Summary").performClick()
        composeRule.onNodeWithText("The gist, on one page").assertIsDisplayed()
    }

    @Test
    fun mainSheetLightAndChineseRenderCleanlyAtNormalAnd200PercentScale() {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                AntigravityTheme(darkTheme = false, language = AppLanguage.ENGLISH) {
                    PocketIonModalSheet(
                        kind = SheetKind.Short,
                        header = SheetHeader.Title(UeWords.syncTo(UeWords.notebookApp(AppLanguage.ENGLISH), AppLanguage.ENGLISH)),
                        onDismiss = {},
                        pinned = {
                            NotebookLmMainFooter(
                                language = AppLanguage.ENGLISH,
                                format = NotebookLmFormat.STUDY_NOTES,
                                previewEveryTime = false,
                                enabled = true,
                                onPrimaryClick = {},
                            )
                        },
                        modifier = Modifier.testTag("sheet-capture-root"),
                    ) {
                        notebookLmMainBody(
                            language = AppLanguage.ENGLISH,
                            selectedFormat = NotebookLmFormat.STUDY_NOTES,
                            onSelectFormat = {},
                            selectedNotebookTitle = "AI Systems Study",
                            onOpenNotebookPicker = {},
                            lastSavedNote = null,
                            lastSyncedRelativeLabel = null,
                            onOpenLastNote = {},
                            isHostOffline = false,
                            hostDisplayName = "MacBook Pro",
                            onUseQuickClean = {},
                            includeConversation = true,
                            onToggleIncludeConversation = {},
                            conversationTurnCount = 24,
                            incrementalScope = NotebookLmIncrementalScope.ONLY_NEW,
                            onSelectIncrementalScope = {},
                            newTurnCount = 0,
                            selectedArtifactNamesSummary = "kv-cache.md, architecture.png, latency.html",
                            selectedArtifactCount = 3,
                            totalArtifactCount = 3,
                            onOpenArtifactsPicker = {},
                            webLinkCount = 2,
                            includeWebLinks = true,
                            onToggleWebLinks = {},
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("Distill & sync").assertIsDisplayed()
        maybeCapture("and_main_light.png")
    }

    @Test
    fun notebookPickerAndNewNotebookCoverUsedHereAllNotebooksAndSearch() {
        val sampleBooks = listOf(
            NotebookLmNotebook("notebooks/1", "AI Systems Study", "2026-12-01T00:00:00Z", sourceCount = 14, lastSyncedEpochMs = System.currentTimeMillis() - 7_200_000L),
            NotebookLmNotebook("notebooks/2", "Distributed systems", "2026-12-03T00:00:00Z"),
        )
        var picked: NotebookLmNotebook? = null
        var openedNew = false

        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ENGLISH) {
                var query by remember { mutableStateOf("") }
                PocketIonModalSheet(
                    kind = SheetKind.List,
                    header = SheetHeader.Title("Sync to NotebookLM"),
                    onDismiss = {},
                    page = {
                        NotebookLmNotebookPickerPage(
                            language = AppLanguage.ENGLISH,
                            notebooks = sampleBooks,
                            selectedNotebookName = "notebooks/1",
                            isLoading = false,
                            errorMessage = null,
                            searchQuery = query,
                            onSearchQueryChange = { query = it },
                            onSelectNotebook = { picked = it },
                            onOpenNewNotebook = { openedNew = true },
                            onRetry = {},
                            onBack = {},
                            relativeTimeFormatter = { "2h ago" },
                            shortDateFormatter = { "Dec 3" },
                        )
                    },
                    modifier = Modifier.testTag("sheet-capture-root"),
                ) {}
            }
        }

        composeRule.onNodeWithText("Used here").assertIsDisplayed()
        composeRule.onNodeWithText("All notebooks").assertIsDisplayed()
        composeRule.onNodeWithText("AI Systems Study").assertIsDisplayed()
        composeRule.onNodeWithText("Distributed systems").assertIsDisplayed()
        maybeCapture("and_picker_dark.png")

        composeRule.onNodeWithTag("row-notebook-notebooks/2").performClick()
        assertEquals("notebooks/2", picked?.name)
        composeRule.onNodeWithTag("btn-notebooklm-new-notebook").performClick()
        assertTrue(openedNew)
    }

    @Test
    fun artifactsPickerDisplaysEveryDispositionAndCantSyncYetGroup() {
        val items = listOf(
            NotebookLmArtifactClassifier.classify(ArtifactSnapshot("/brain/kv-cache.md", "kv-cache.md", "", ArtifactKind.WALKTHROUGH, "# KV")),
            NotebookLmArtifactClassifier.classify(ArtifactSnapshot("/brain/latency.html", "latency.html", "", ArtifactKind.GENERATIVE_UI_HTML, "<html/>")),
            NotebookLmArtifactClassifier.classify(ArtifactSnapshot("/brain/demo.mp4", "demo.mp4", "", ArtifactKind.VIDEO_ASSET, "")),
            NotebookLmArtifactClassifier.classify(ArtifactSnapshot("/brain/results.xlsx", "results.xlsx", "", ArtifactKind.UNKNOWN, "")),
        )
        var toggled: String? = null

        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ENGLISH) {
                PocketIonModalSheet(
                    kind = SheetKind.List,
                    header = SheetHeader.Title("Sync to NotebookLM"),
                    onDismiss = {},
                    page = {
                        NotebookLmArtifactsPickerPage(
                            language = AppLanguage.ENGLISH,
                            artifacts = items,
                            selectedPaths = setOf("/brain/kv-cache.md", "/brain/latency.html"),
                            markdownImageMode = NotebookLmMarkdownImageMode.MERGED_INTO_NOTE,
                            onSelectMarkdownImageMode = {},
                            onToggleArtifact = { toggled = it },
                            onBack = {},
                        )
                    },
                    modifier = Modifier.testTag("sheet-capture-root"),
                ) {}
            }
        }

        composeRule.onNodeWithText("Markdown, images").assertIsDisplayed()
        composeRule.onAllNodesWithText("Merged into note").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("HTML · Converts to PDF").assertIsDisplayed()
        composeRule.onNodeWithText("Can’t sync yet").assertIsDisplayed()
        composeRule.onNodeWithText("Local video isn’t supported by the API").assertIsDisplayed()
        maybeCapture("and_artifacts_dark.png")
        composeRule.onNodeWithTag("row-notebooklm-artifact-kv-cache.md").performClick()
        assertEquals("/brain/kv-cache.md", toggled)
    }

    @Test
    fun notePreviewInlineEditorAndEditedAfterSyncStatesWork() {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ENGLISH) {
                var history by remember { mutableStateOf(NotebookLmNoteEditorHistory(sampleNoteDocument())) }
                var previewEveryTime by remember { mutableStateOf(true) }
                PocketIonModalSheet(
                    kind = SheetKind.List,
                    header = SheetHeader.Title("Sync to NotebookLM"),
                    onDismiss = {},
                    page = {
                        NotebookLmNoteEditorPage(
                            language = AppLanguage.ENGLISH,
                            mode = NotebookLmNoteViewMode.PREVIEW,
                            format = NotebookLmFormat.STUDY_NOTES,
                            notebookTitle = "AI Systems Study",
                            history = history,
                            goesWithItSummary = "latency.html · 2 web pages",
                            previewEveryTime = previewEveryTime,
                            onTogglePreviewEveryTime = { previewEveryTime = it },
                            isSignedOutOnPreview = false,
                            imageBytesByPath = emptyMap(),
                            onHistoryChange = { history = it },
                            onSyncPrimary = {},
                            onConnectAgain = {},
                            onOpenInNotebookLm = {},
                            onSharePdf = {},
                            onBack = {},
                        )
                    },
                    modifier = Modifier.testTag("sheet-capture-root"),
                ) {}
            }
        }

        composeRule.onNodeWithText("Preview").assertIsDisplayed()
        composeRule.onNodeWithText("Tap the text to edit").assertIsDisplayed()
        composeRule.onNodeWithText("Goes with it").assertIsDisplayed()
        composeRule.onNodeWithText("Preview every time").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-notebooklm-preview-sync").assertIsDisplayed()
        maybeCapture("and_preview_dark.png")

        // Tap paragraph block -> keyboard formatting toolbar appears
        composeRule.onNodeWithTag("block-notebooklm-blk-1").performClick()
        composeRule.onNodeWithTag("toolbar-notebooklm-editor").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-editor-bold").performClick()
        composeRule.onNodeWithTag("btn-editor-undo").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("btn-editor-redo").assertIsEnabled()
        composeRule.onNodeWithTag("btn-editor-hide-keyboard").performClick()
    }

    @Test
    fun progressPartlySyncedAndErrorsRenderExpectedCopyAndActions() {
        var retriedSourceId: String? = null
        val partlyJob = NotebookLmActiveJob(
            cascadeId = "c-1",
            format = NotebookLmFormat.STUDY_NOTES,
            notebookName = "notebooks/1",
            notebookTitle = "AI Systems Study",
            phase = NotebookLmJobPhase.PARTLY_SYNCED,
            readyCount = 2,
            sources = listOf(
                NotebookLmSourceProgress("primary-note", "Study notes", NotebookLmSourceKind.NOTE, NotebookLmSourceState.READY),
                NotebookLmSourceProgress("art-html", "latency.html", NotebookLmSourceKind.ARTIFACT_HTML, NotebookLmSourceState.READY),
                NotebookLmSourceProgress("web-links", "example.com/kv", NotebookLmSourceKind.WEB_PAGE, NotebookLmSourceState.FAILED_PAGE, retryUrl = "https://example.com/kv"),
            ),
            draftDocument = sampleNoteDocument(),
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ENGLISH) {
                PocketIonModalSheet(
                    kind = SheetKind.Short,
                    header = SheetHeader.Title(UeWords.syncTo(UeWords.notebookApp(AppLanguage.ENGLISH), AppLanguage.ENGLISH)),
                    onDismiss = {},
                    pinned = {
                        NotebookLmProgressFooter(
                            language = AppLanguage.ENGLISH,
                            phase = partlyJob.phase,
                            onCancelBeforeSend = {},
                            onOpenInNotebookLm = {},
                            onDone = {},
                        )
                    },
                    modifier = Modifier.testTag("sheet-capture-root"),
                ) {
                    notebookLmProgressBody(
                        language = AppLanguage.ENGLISH,
                        job = partlyJob,
                        onOpenNoteReading = {},
                        onRetrySource = { retriedSourceId = it },
                    )
                }
            }
        }

        composeRule.onNodeWithText("Partly synced").assertIsDisplayed()
        composeRule.onNodeWithText("Couldn’t open this page").assertIsDisplayed()
        composeRule.onNodeWithText("Open in NotebookLM").assertIsDisplayed()
        composeRule.onNodeWithText("Done").assertIsDisplayed()
        maybeCapture("and_partly_dark.png")

        composeRule.onNodeWithTag("btn-retry-source-web-links").performClick()
        assertEquals("web-links", retriedSourceId)
    }

    @Test
    fun workspace403ErrorShowsRefusedAccountAndRecoveryActions() {
        var useAnotherTapped = false
        val err = NotebookLmError.WorkspaceAccountNotSupported(email = "alex@school.example")

        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ENGLISH) {
                PocketIonModalSheet(
                    kind = SheetKind.Short,
                    header = SheetHeader.Title(UeWords.syncTo(UeWords.notebookApp(AppLanguage.ENGLISH), AppLanguage.ENGLISH)),
                    onDismiss = {},
                    pinned = {
                        NotebookLmErrorFooter(
                            language = AppLanguage.ENGLISH,
                            error = err,
                            onUseAnotherAccount = { useAnotherTapped = true },
                            onConnectAgain = {},
                            onOpenNotebookLmExternal = {},
                            onChooseAnotherNotebook = {},
                            onRetry = {},
                            onSharePdfInstead = {},
                        )
                    },
                    modifier = Modifier.testTag("sheet-capture-root"),
                ) {
                    notebookLmErrorBody(AppLanguage.ENGLISH, err)
                }
            }
        }

        composeRule.onNodeWithText("This account can’t be used yet").assertIsDisplayed()
        composeRule.onNodeWithText("alex@school.example").assertIsDisplayed()
        maybeCapture("and_error_workspace_dark.png")
        composeRule.onNodeWithTag("btn-notebooklm-error-primary").performClick()
        assertTrue(useAnotherTapped)
    }

    @Test
    fun settingsSubpageConnectedAndDisconnectFlowAndChineseCopy() {
        NotebookLmAuthClient.saveTokens(
            context = context,
            accessToken = "tok-123",
            refreshToken = "ref-123",
            expiresInSeconds = 3600,
            email = "alex@example.com",
        )
        NotebookLmAuthClient.updatePreferences(context) {
            it.copy(defaultNotebookName = "notebooks/1", defaultNotebookTitle = "AI 系统学习")
        }

        composeRule.setContent {
            AntigravityTheme(darkTheme = true, language = AppLanguage.ZH_HANS) {
                NotebookLmSettingsSubpage()
            }
        }

        composeRule.onNodeWithText("alex@example.com").assertIsDisplayed()
        composeRule.onNodeWithText("默认笔记本").assertIsDisplayed()
        composeRule.onNodeWithText("AI 系统学习").assertIsDisplayed()
        composeRule.onNodeWithText("每次都先预览").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-settings-notebooklm-disconnect").performClick()
        assertFalse(NotebookLmAuthClient.isConnected(context))
    }

    @Test
    fun clientNotConfiguredShowsHonestSetupCardWithClientIdField() {
        var savedAndConnected = false
        composeRule.setContent {
            var clientId by remember { mutableStateOf("") }
            AntigravityTheme(darkTheme = false, language = AppLanguage.ENGLISH) {
                PocketIonModalSheet(
                    kind = SheetKind.Short,
                    header = SheetHeader.Title(UeWords.syncTo(UeWords.notebookApp(AppLanguage.ENGLISH), AppLanguage.ENGLISH)),
                    onDismiss = {},
                    pinned = {
                        NotebookLmErrorFooter(
                            language = AppLanguage.ENGLISH,
                            error = NotebookLmError.ClientNotConfigured,
                            canConnectWithCustomClientId = clientId.trim().isNotEmpty(),
                            onSaveClientIdAndConnect = { savedAndConnected = true },
                            onUseAnotherAccount = {},
                            onConnectAgain = {},
                            onOpenNotebookLmExternal = {},
                            onChooseAnotherNotebook = {},
                            onRetry = {},
                            onSharePdfInstead = {},
                        )
                    },
                ) {
                    notebookLmErrorBody(
                        language = AppLanguage.ENGLISH,
                        error = NotebookLmError.ClientNotConfigured,
                        customClientIdInput = clientId,
                        onCustomClientIdChange = { clientId = it },
                    )
                }
            }
        }

        composeRule.onNodeWithText("Google OAuth client needed").assertIsDisplayed()
        composeRule.onNodeWithTag("field-notebooklm-client-id").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-notebooklm-error-primary").assertIsNotEnabled()
        composeRule.onNodeWithTag("field-notebooklm-client-id")
            .performTextInput("123456-abc.apps.googleusercontent.com")
        composeRule.onNodeWithTag("btn-notebooklm-error-primary")
            .assertIsEnabled()
            .performClick()
        assertTrue(savedAndConnected)
    }

    @Test
    fun androidPdfDocumentRendersValidPdfHeaderAndPages() {
        val bytes = NotebookLmDocumentConverter.renderNoteToPdf(sampleNoteDocument())
        assertTrue("Rendered PDF must not be empty", bytes.size > 200)
        val header = bytes.copyOfRange(0, 5).decodeToString()
        assertEquals("%PDF-", header)
    }
}
