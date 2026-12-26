package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The same cases as `ProjectSheetTests.swift`. */
class ProjectSheetTest {
    private fun project(id: String, name: String, path: String, host: String = "MacBook Pro", runtime: ProjectRuntimeTarget = ProjectRuntimeTarget.MAC_BOOK_PRO) =
        ProjectWorkspace(id = id, name = name, pathDisplay = path, workspaceUri = "file://$path", runtime = runtime, hostName = host)

    private val projects = listOf(
        project("1", "ledger-svc", "/Users/alex/code/ledger-svc"),
        project("2", "payments-gateway", "/Users/alex/code/payments-gateway"),
        project("3", "web-console", "cloud://acme/web-console", runtime = ProjectRuntimeTarget.CLOUD),
        project("4", "Payments-Gateway ", "~/archive/payments-gateway/"),
        project("no-project", "Recents", "Recents · MacBook Pro"),
    )

    @Test
    fun sectionsAndPaths() {
        val sheet = ProjectSheet.of(projects, "")
        assertTrue(sheet.showsNoProject)
        assertEquals(4, sheet.total, "No project isn't one")
        assertEquals(listOf("1", "2", "4"), sheet.local.map { it.project.id })
        assertEquals(listOf(null, "~/code/payments-gateway", "~/archive/payments-gateway"), sheet.local.map { it.path })
        assertEquals(listOf("3"), sheet.cloud.map { it.project.id })
        assertEquals(listOf(null), sheet.cloud.map { it.path })
    }

    @Test
    fun theSameFolderOnTwoComputersNamesTheComputer() {
        val sheet = ProjectSheet.of(
            listOf(project("a", "api", "/Users/alex/code/api"), project("b", "api", "/home/alex/code/api", host = "build-box.local")),
            "",
        )
        assertEquals(listOf<String?>("MacBook Pro · ~/code/api", "build-box · ~/code/api"), sheet.local.map { it.path })
    }

    @Test
    fun whatSyncsInComesAfterTheRowsThatAreThere() {
        val shown = listOf(projects[1], projects[0])
        assertEquals(listOf("2", "1", "3", "4"), ProjectSheet.adding(projects.take(4), shown).map { it.id })
        assertEquals(listOf("2", "1"), ProjectSheet.adding(emptyList(), shown).map { it.id }, "Nothing leaves")
        assertEquals(projects, ProjectSheet.adding(projects, emptyList()))
    }

    @Test
    fun aQueryNarrowsWithoutMoving() {
        val sheet = ProjectSheet.of(projects, " Gate pay")
        assertFalse(sheet.showsNoProject)
        assertEquals(listOf("2", "4"), sheet.local.map { it.project.id })
        assertEquals("~/code/payments-gateway", sheet.local.first().path)
        assertEquals(4, sheet.total)
        assertFalse(ProjectSheet.of(projects, "payroll").hasMatches)
        assertEquals("~/code/payments-gateway", ProjectSheet.of(projects, "payments").local.first().path)
        assertTrue(ProjectSheet.of(emptyList(), "").showsNoProject)
    }
}
