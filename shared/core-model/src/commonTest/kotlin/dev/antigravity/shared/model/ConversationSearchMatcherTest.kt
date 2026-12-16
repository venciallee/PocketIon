package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConversationSearchMatcherTest {

    @Test
    fun singleTokenQueryMatchesTitleOnlyAndNeverFloodsFromProjectName() {
        assertNull(
            ConversationSearchMatcher.scoreConversation(
                title = "Empty Content Troubleshoot",
                projectDisplayName = "PocketAntigravity",
                query = "Anti",
            ),
        )
        assertNotNull(
            ConversationSearchMatcher.scoreProject(
                name = "PocketAntigravity",
                query = "Anti",
            ),
        )
        assertNotNull(
            ConversationSearchMatcher.scoreConversation(
                title = "Antigravity Developer Tools Setup",
                projectDisplayName = "PocketIon",
                query = "Anti",
            ),
        )
    }

    @Test
    fun renamedProjectStaleSlugNeverCausesFalsePositiveMatches() {
        val stableProjectId = "11111111-2222-4333-8444-555555555555"
        val renamedProject = ProjectWorkspace(
            id = stableProjectId,
            name = "PocketIon",
            pathDisplay = "~/workspace/PocketIon",
            workspaceUri = "file:///Users/dev/workspace/PocketIon",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            localProjectId = stableProjectId,
            originInstanceUuid = "mac-01",
        )
        val historicalSummary = CascadeSummary(
            cascadeId = "cas-cjk-1",
            title = "新增输入框支持 @ 吗，缺少功能",
            projectSlug = "PocketAntigravity",
            workspaceUri = "file:///Users/dev/workspace/PocketAntigravity",
            branchName = "main",
            status = CortexStepStatus.DONE,
            stepCount = 8,
            updatedAtEpochMs = 1_740_000_000_000L,
            isCloud = false,
            localProjectId = stableProjectId,
            originInstanceUuid = "mac-01",
        )

        val resolvedName = ConversationSearchMatcher.resolveProjectDisplayName(
            summary = historicalSummary,
            projects = listOf(renamedProject),
        )
        assertEquals("PocketIon", resolvedName)
        assertFalse(
            ConversationSearchMatcher.matchesConversation(
                title = historicalSummary.title,
                projectDisplayName = resolvedName,
                query = "Anti",
            ),
        )
        assertTrue(
            ConversationSearchMatcher.matchesConversation(
                title = historicalSummary.title,
                projectDisplayName = resolvedName,
                query = "PocketIon 输入框",
            ),
        )
    }

    @Test
    fun sentinelSlugsAndScopePrefixesNeverLeakIntoSearchResults() {
        val recentsSummary = CascadeSummary(
            cascadeId = "cas-recents-1",
            title = "Fix startup crash",
            projectSlug = "antigravity-cloud",
            workspaceUri = "",
            branchName = "main",
            status = CortexStepStatus.DONE,
            stepCount = 3,
            updatedAtEpochMs = 1_740_000_000_000L,
            isCloud = true,
        )
        assertNull(
            ConversationSearchMatcher.resolveProjectDisplayName(
                summary = recentsSummary,
                projects = emptyList(),
            ),
        )
        assertFalse(
            ConversationSearchMatcher.matchesConversation(
                title = recentsSummary.title,
                projectDisplayName = "antigravity-cloud",
                query = "anti",
            ),
        )
        assertFalse(
            ConversationSearchMatcher.matchesConversation(
                title = "Fix startup crash",
                projectDisplayName = "cloud:PocketIon",
                query = "cloud crash",
            ),
        )
        assertFalse(
            ConversationSearchMatcher.matchesConversation(
                title = "Fix startup crash",
                projectDisplayName = "host:antigravity-mac:PocketIon",
                query = "host crash",
            ),
        )
        assertNull(ConversationSearchMatcher.sanitizeProjectDisplayName("outside-of-project"))
        assertNull(ConversationSearchMatcher.sanitizeProjectDisplayName("11111111-2222-4333-8444-555555555555"))
    }

    @Test
    fun multiTokenAndCjkFullWidthSpaceQueriesWork() {
        assertTrue(
            ConversationSearchMatcher.matchesConversation(
                title = "Antigravity Device Binding Auth",
                projectDisplayName = "PocketIon",
                query = "device auth",
            ),
        )
        assertTrue(
            ConversationSearchMatcher.matchesConversation(
                title = "Empty Content Troubleshoot",
                projectDisplayName = "PocketAntigravity",
                query = "PocketAntigravity empty",
            ),
        )
        assertTrue(
            ConversationSearchMatcher.matchesConversation(
                title = "新增输入框支持 @ 吗，缺少功能",
                projectDisplayName = "PocketIon",
                query = "输入框\u3000@",
            ),
        )
        assertFalse(
            ConversationSearchMatcher.matchesConversation(
                title = "Empty Content Troubleshoot",
                projectDisplayName = "acme/web-console",
                query = "acme web",
            ),
        )
    }

    @Test
    fun relevanceRankingPrefersExactThenPrefixThenWordBoundaryThenSubstring() {
        val exact = ConversationSearchMatcher.scoreConversation("Anti", null, "anti")!!
        val prefix = ConversationSearchMatcher.scoreConversation("Antigravity Tools", null, "anti")!!
        val boundary = ConversationSearchMatcher.scoreConversation("Debug Antigravity sync", null, "anti")!!
        val substring = ConversationSearchMatcher.scoreConversation("PocketAntigravity migration", null, "anti")!!
        val crossField = ConversationSearchMatcher.scoreConversation(
            title = "Empty Content Troubleshoot",
            projectDisplayName = "PocketAntigravity",
            query = "anti empty",
        )!!

        assertTrue(exact > prefix)
        assertTrue(prefix > boundary)
        assertTrue(boundary > substring)
        assertTrue(substring > crossField)
    }
}
