package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MentionContextEngineTest {

    @Test
    fun activeMentionContext_triggersOnBareAtAndKeywords_ignoresEmailsAndTrailingSpace() {
        val bare = MentionContextEngine.activeMentionContext("@")
        assertNotNull(bare)
        assertEquals("", bare.query)
        assertEquals(0, bare.tokenStartIndex)
        assertTrue(bare.isBareTrigger)

        val midSentence = MentionContextEngine.activeMentionContext("please check @read")
        assertNotNull(midSentence)
        assertEquals("read", midSentence.query)
        assertEquals(13, midSentence.tokenStartIndex)
        assertFalse(midSentence.isBareTrigger)

        assertNull(MentionContextEngine.activeMentionContext("contact dev@example.com"))
        assertNull(MentionContextEngine.activeMentionContext("check @read "))
        assertNull(MentionContextEngine.activeMentionContext("hello world"))
    }

    @Test
    fun applySelection_removesOnlyActiveMentionToken() {
        assertEquals("please check ", MentionContextEngine.applySelection("please check @read"))
        assertEquals("", MentionContextEngine.applySelection("@"))
        assertEquals("unchanged text ", MentionContextEngine.applySelection("unchanged text "))
    }

    @Test
    fun buildCandidates_filtersCloudVsRemoteControlProperly() {
        val hostFiles = listOf(
            WorkspaceFileSearchItem(
                path = "README.md",
                displayName = "README.md",
                uri = "file:///Users/dev/app/README.md",
                isRecent = true,
            ),
            WorkspaceFileSearchItem(
                path = "src/ratelimit.go",
                displayName = "ratelimit.go",
                uri = "file:///Users/dev/app/src/ratelimit.go",
                isRecent = false,
            ),
        )
        val rules = listOf(
            RuleSummary(name = "go-conventions", scope = "Workspace", preview = "Table-driven tests"),
        )
        val conversations = listOf(
            CascadeSummary(
                cascadeId = "cas-123",
                title = "Rate limiter design",
                workspaceUri = "file:///Users/dev/app",
                projectSlug = "app",
                status = CortexStepStatus.DONE,
                stepCount = 3,
            ),
        )
        val plugins = listOf(
            PluginCatalogItem(
                id = "chrome-devtools",
                name = "Chrome DevTools",
                summary = "Inspect live browser tabs",
                isInstalled = true,
                isEnabled = true,
            ),
        )

        val remoteAll = MentionContextEngine.buildCandidates(
            query = "",
            isCloudSession = false,
            hostSearchFiles = hostFiles,
            rules = rules,
            conversations = conversations,
            plugins = plugins,
        )
        assertTrue(remoteAll.any { it.category == ContextCandidateCategory.FILES && it.isRecent })
        assertTrue(remoteAll.any { it.category == ContextCandidateCategory.RULES })
        assertTrue(remoteAll.any { it.category == ContextCandidateCategory.MENTIONS })
        assertTrue(remoteAll.any { it.category == ContextCandidateCategory.PLUGINS })

        val cloudAll = MentionContextEngine.buildCandidates(
            query = "",
            isCloudSession = true,
            hostSearchFiles = hostFiles,
            rules = rules,
            conversations = conversations,
            plugins = plugins,
        )
        assertTrue(cloudAll.none { it.category == ContextCandidateCategory.FILES })
        assertTrue(cloudAll.none { it.category == ContextCandidateCategory.FOLDER })
        assertTrue(cloudAll.none { it.category == ContextCandidateCategory.PLUGINS })
        assertTrue(cloudAll.any { it.category == ContextCandidateCategory.RULES })
        assertTrue(cloudAll.any { it.category == ContextCandidateCategory.MENTIONS })
    }

    @Test
    fun toAttachmentChip_preservesTrueKindAndTargetUri() {
        val convItem = ContextCandidateItem(
            id = "conv:cas-42",
            category = ContextCandidateCategory.MENTIONS,
            title = "Auth refactor",
            subtitle = "Conversation · core",
            chipLabel = "@Auth refactor",
            targetUri = "cas-42",
        )
        val convChip = MentionContextEngine.toAttachmentChip(convItem, workspaceUri = "file:///Users/dev/core")
        assertEquals(ComposerAttachmentChip.Kind.CONVERSATION_MENTION, convChip.kind)
        assertEquals("cas-42", convChip.targetUri)

        val ruleItem = ContextCandidateItem(
            id = "rule:swift-style",
            category = ContextCandidateCategory.RULES,
            title = "swift-style",
            subtitle = "Workspace rule",
            chipLabel = "@rule:swift-style",
            targetUri = "rule://workspace/swift-style",
        )
        val ruleChip = MentionContextEngine.toAttachmentChip(ruleItem, workspaceUri = "file:///Users/dev/core")
        assertEquals(ComposerAttachmentChip.Kind.RULE_MENTION, ruleChip.kind)
        assertEquals("rule://workspace/swift-style", ruleChip.targetUri)

        val pluginItem = ContextCandidateItem(
            id = "plugin:swarm",
            category = ContextCandidateCategory.PLUGINS,
            title = "Swarm",
            subtitle = "Multi-agent plugin",
            chipLabel = "@Swarm",
            targetUri = "plugin://swarm",
        )
        val pluginChip = MentionContextEngine.toAttachmentChip(pluginItem, workspaceUri = "file:///Users/dev/core")
        assertEquals(ComposerAttachmentChip.Kind.PLUGIN_MENTION, pluginChip.kind)
        assertEquals("plugin://swarm", pluginChip.targetUri)
    }

    @Test
    fun addContextTriggersAndGoogleDrivePluginDetection() {
        assertEquals("@", MentionContextEngine.appendMentionTrigger(""))
        assertEquals("Fix bug @", MentionContextEngine.appendMentionTrigger("Fix bug"))
        assertEquals("Fix bug @", MentionContextEngine.appendMentionTrigger("Fix bug "))
        assertEquals("Fix bug @", MentionContextEngine.appendMentionTrigger("Fix bug @"))
        assertEquals("@drive:", MentionContextEngine.appendMentionTrigger("", token = "@drive:"))
        assertEquals("Check @drive:", MentionContextEngine.appendMentionTrigger("Check", token = "@drive:"))

        assertEquals("/", MentionContextEngine.prepareSlashTriggerDraft(""))
        assertEquals("/", MentionContextEngine.prepareSlashTriggerDraft("   "))
        assertEquals("/pl", MentionContextEngine.prepareSlashTriggerDraft("/pl"))
        assertEquals("/plan /", MentionContextEngine.prepareSlashTriggerDraft("/plan "))
        assertNull(MentionContextEngine.prepareSlashTriggerDraft("Fix auth timeout"))

        val disabledDrive = PluginCatalogItem(
            id = "antigravity-plugins-official/plugin/gdrive",
            name = "Google Drive",
            summary = "Search, upload, download, and share files.",
            isInstalled = true,
            isEnabled = false,
            directoryName = "gdrive",
        )
        assertTrue(MentionContextEngine.isGoogleDrivePlugin(disabledDrive))
        assertFalse(MentionContextEngine.hasGoogleDrivePluginEnabled(listOf(disabledDrive)))

        val enabledDrive = disabledDrive.copy(isEnabled = true)
        assertTrue(MentionContextEngine.hasGoogleDrivePluginEnabled(listOf(enabledDrive)))

        val unrelated = PluginCatalogItem(
            id = "plugin-github",
            name = "GitHub",
            summary = "PRs and Issues",
            isInstalled = true,
            isEnabled = true,
        )
        assertFalse(MentionContextEngine.isGoogleDrivePlugin(unrelated))
        assertFalse(MentionContextEngine.hasGoogleDrivePluginEnabled(listOf(unrelated)))
    }

    @Test
    fun formatHostNotice_plainWordsAndNeverLeaksRawHttp() {
        val offlineEn = MentionContextEngine.formatHostNotice(
            hostDisplayName = "Offline · MacBook Pro.local",
            unsupportedMessage = null,
            errorMessage = "HTTP 503: Selected Antigravity Desktop host is offline",
            language = AppLanguage.ENGLISH,
        )
        assertNotNull(offlineEn)
        assertEquals("MacBook Pro is offline · files and rules aren’t searchable", offlineEn.message)
        assertTrue(offlineEn.isRetryable)
        assertFalse(offlineEn.isUnsupported)
        assertFalse(offlineEn.message.contains("HTTP"))
        assertFalse(offlineEn.message.contains("503"))

        val offlineZh = MentionContextEngine.formatHostNotice(
            hostDisplayName = "MacBook Pro",
            unsupportedMessage = null,
            errorMessage = "HTTP 503: Selected Antigravity Desktop host is offline",
            language = AppLanguage.ZH_HANS,
        )
        assertEquals("MacBook Pro 已离线 · 无法搜索文件和规则", offlineZh?.message)
        assertTrue(offlineZh?.isRetryable == true)

        val unsupportedEn = MentionContextEngine.formatHostNotice(
            hostDisplayName = "MacBook Pro",
            unsupportedMessage = "SearchWorkspaceFiles UNIMPLEMENTED (404)",
            errorMessage = null,
            language = AppLanguage.ENGLISH,
        )
        assertEquals("Update Antigravity on MacBook Pro to search files", unsupportedEn?.message)
        assertFalse(unsupportedEn?.isRetryable == true)
        assertTrue(unsupportedEn?.isUnsupported == true)

        val genericErr = MentionContextEngine.formatHostNotice(
            hostDisplayName = "MacBook Pro",
            unsupportedMessage = null,
            errorMessage = "HTTP 500: internal rpc timeout",
            language = AppLanguage.ENGLISH,
        )
        assertEquals("Couldn’t search files on MacBook Pro", genericErr?.message)
        assertTrue(genericErr?.isRetryable == true)

        // Without a name it is your computer, never a host.
        fun unnamed(unsupported: String?, error: String?, language: AppLanguage) =
            MentionContextEngine.formatHostNotice("Desktop", unsupported, error, language)?.message
        assertEquals("Your computer is offline · files and rules aren’t searchable", unnamed(null, "offline", AppLanguage.ENGLISH))
        assertEquals("你的电脑已离线 · 无法搜索文件和规则", unnamed(null, "offline", AppLanguage.ZH_HANS))
        assertEquals("Couldn’t search files on your computer", unnamed(null, "HTTP 500", AppLanguage.ENGLISH))
        assertEquals("无法搜索你的电脑上的文件", unnamed(null, "HTTP 500", AppLanguage.ZH_HANS))
        assertEquals("Update Antigravity on your computer to search files", unnamed("UNIMPLEMENTED", null, AppLanguage.ENGLISH))
        assertEquals("更新你的电脑上的 Antigravity 以搜索文件", unnamed("UNIMPLEMENTED", null, AppLanguage.ZH_HANS))
        assertFalse(genericErr?.message?.contains("500") == true)

        assertNull(
            MentionContextEngine.formatHostNotice(
                hostDisplayName = "MacBook Pro",
                unsupportedMessage = null,
                errorMessage = null,
                language = AppLanguage.ENGLISH,
            ),
        )
    }

    @Test
    fun autocompleteReturnInsertionAndCleanConversationSubtitles() {
        assertTrue(MentionContextEngine.isAutocompleteReturnInsertion("@rate", "@rate\n"))
        assertTrue(MentionContextEngine.isAutocompleteReturnInsertion("/pl", "/pl\n"))
        assertFalse(MentionContextEngine.isAutocompleteReturnInsertion("@rate", "@rate\nmore"))
        assertFalse(MentionContextEngine.isAutocompleteReturnInsertion("@rate", "@rat"))

        val conv = CascadeSummary(
            cascadeId = "cas-sub-1",
            title = "Add rate limiter",
            workspaceUri = "file:///Users/dev/ledger-svc",
            projectSlug = "ledger-svc",
            status = CortexStepStatus.DONE,
            stepCount = 4,
            updatedAtEpochMs = 1_773_127_800_000L,
        )
        val built = MentionContextEngine.buildCandidates(
            query = "",
            isCloudSession = false,
            conversations = listOf(conv),
        )
        val row = built.firstOrNull { it.id == "conv:cas-sub-1" }
        assertEquals("ledger-svc", row?.subtitle)
        assertEquals(conv.updatedAtEpochMs, row?.updatedAtEpochMs)
    }

    @Test
    fun browseOrderPutsFilesThatArrivedLateBelowRowsAlreadyOnScreen() {
        fun file(path: String, isRecent: Boolean = false, late: Boolean = false) = WorkspaceFileSearchItem(
            path = path,
            displayName = path.substringAfterLast('/'),
            uri = "file:///Users/dev/app/$path",
            isRecent = isRecent,
            arrivedLate = late,
        )
        val rule = RuleSummary(name = "style", preview = "Use tabs")
        fun rows(files: List<WorkspaceFileSearchItem>) = MentionContextEngine.orderForBrowse(
            MentionContextEngine.buildCandidates(
                query = "",
                isCloudSession = false,
                hostSearchFiles = files,
                rules = listOf(rule),
            ),
        ).map { it.id }

        val before = rows(listOf(file("README.md")))
        val after = rows(listOf(file("README.md"), file("src/Late.kt", isRecent = true, late = true)))
        assertEquals(listOf("file:README.md", "rule:style"), before)
        assertEquals(before, after.take(before.size), "Rows on screen must not move")
        assertEquals("file:src/Late.kt", after.last())

        // The next time the list opens, the same file is a normal recent file again.
        assertEquals("file:src/Late.kt", rows(listOf(file("README.md"), file("src/Late.kt", isRecent = true))).first())
    }

    @Test
    fun searchFileMergeDeduplicatesByPathAndRankingDropsNonMatches() {
        fun file(path: String) = WorkspaceFileSearchItem(path = path, displayName = path.substringAfterLast('/'), uri = "")
        val merged = MentionContextEngine.mergeSearchFiles(
            shown = listOf(file("a.kt"), file("b.kt")),
            incoming = listOf(file("B.kt"), file("c.kt")),
        )
        assertEquals(listOf("a.kt", "b.kt", "c.kt"), merged.map { it.path })
        assertEquals(
            listOf("App.kt", "src/MyApp.kt"),
            MentionContextEngine.rankSearchFiles("app", listOf(file("src/MyApp.kt"), file("zz.md"), file("App.kt")))
                .map { it.path },
        )
        assertEquals(merged, MentionContextEngine.rankSearchFiles(" ", merged))
    }

    @Test
    fun lettersSpreadOverANameCountOnlyWhereNothingHasTheWord() {
        fun found(query: String, vararg paths: String) = MentionContextEngine.rankSearchFiles(
            query,
            paths.map { WorkspaceFileSearchItem(path = it, displayName = it.substringAfterLast('/'), uri = "") },
        ).map { it.path }
        assertEquals(listOf("src/ratelimit.go"), found("rate", "Terminal last test run", "src/ratelimit.go"))
        assertEquals(listOf("src/ratelimit.go"), found("rlgo", "README.md", "src/ratelimit.go"))
    }
}
