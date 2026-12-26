package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The same cases as `PromptCapsuleTests` in the Swift package. */
class PromptCapsuleTest {
    private fun item(name: String, icon: SemanticIcon, category: SlashCommandCategory) =
        SlashCommandItem(command = "/$name", title = name, summary = "From the computer", icon = icon, category = category)

    /** A skill, a workflow and a prompt of a server, as the computer lists them. */
    private val known = KnownCommands.of(
        listOf(
            item("release-notes", SemanticIcon.COMMAND_CUSTOM_SKILL, SlashCommandCategory.CUSTOM_SKILL),
            item("deploy-steps", SemanticIcon.COMMAND_WORKFLOW, SlashCommandCategory.APP_AND_CLI),
            item("tracker:triage", SemanticIcon.COMMAND_PLUGIN, SlashCommandCategory.APP_AND_CLI),
        ),
    )

    @Test
    fun onlyTheGlyphSaysWhatAChipIs() {
        fun glyph(label: String, scope: ContextScopeKind? = null) =
            PromptCapsule(PromptCapsuleKind.SLASH_COMMAND, label, scopeKind = scope).glyph
        assertEquals(PromptCapsuleGlyph.AUTOMATION, glyph("/automation"))
        assertEquals(PromptCapsuleGlyph.BROWSER, glyph("/Browser"))
        assertEquals(PromptCapsuleGlyph.COMMAND, glyph("/plan"))
        assertEquals(PromptCapsuleGlyph.SKILL, glyph("/antigravity-guide"), "A skill of Antigravity")
        assertEquals(PromptCapsuleGlyph.COMMAND, glyph("/release-notes"), "Nobody said that it is a skill")
        assertEquals(PromptCapsuleGlyph.SKILL, PromptCapsule(PromptCapsuleKind.SKILL, "go-testing").glyph)
        assertEquals(PromptCapsuleGlyph.PLUGIN, PromptCapsule(PromptCapsuleKind.PLUGIN, "GitHub").glyph)
        assertEquals(PromptCapsuleGlyph.BROWSER, PromptCapsule(PromptCapsuleKind.BROWSER, "Docs").glyph)
        assertEquals(PromptCapsuleGlyph.FILE, PromptCapsule(PromptCapsuleKind.FILE, "main.go").glyph)
        assertEquals(PromptCapsuleGlyph.FILE, PromptCapsule(PromptCapsuleKind.FOLDER, "docs").glyph)
        assertEquals(PromptCapsuleGlyph.OTHER, PromptCapsule(PromptCapsuleKind.CONVERSATION, "Earlier").glyph)
    }

    @Test
    fun aChipSaysItsNameThenWhatItIs() {
        val command = PromptCapsule(PromptCapsuleKind.SLASH_COMMAND, "/automation")
        assertEquals("/automation, command", command.spokenName(AppLanguage.ENGLISH))
        assertEquals("/automation，命令", command.spokenName(AppLanguage.ZH_HANS))
        assertEquals("Remove /automation", UeWords.removeWhat("/automation", AppLanguage.ENGLISH))
        assertEquals("移除 /automation", UeWords.removeWhat("/automation", AppLanguage.ZH_HANS))
        assertEquals("Earlier", PromptCapsule(PromptCapsuleKind.CONVERSATION, "Earlier").spokenName(AppLanguage.ENGLISH))
    }

    @Test
    fun aPickedCommandIsAChipWithOrWithoutItsSlash() {
        assertEquals("/automation", PromptCapsule.ofCommand("automation")?.label)
        assertEquals("/browser", PromptCapsule.ofCommand(" /browser ")?.label)
        assertNull(PromptCapsule.ofCommand("  "))
        assertNull(PromptCapsule.ofCommand(null))

        assertEquals("/automation Every morning", PromptCapsule.messageOf("/automation", "Every morning"))
        assertEquals("/automation Every morning", PromptCapsule.messageOf("/automation", "/automation Every morning"))
        assertEquals("/browser", PromptCapsule.messageOf("/browser ", ""))
        assertEquals("Every morning", PromptCapsule.messageOf(null, "Every morning"))
    }

    @Test
    fun onlyWhatIsKnownAsASkillLooksLikeOne() {
        fun chip(name: String) = PromptCapsule.ofCommand(name, known)
        assertEquals(PromptCapsuleGlyph.SKILL, chip("/release-notes")?.glyph)
        assertEquals("release-notes", chip("/release-notes")?.label)
        assertEquals("release-notes, skill", chip("/release-notes")?.spokenName(AppLanguage.ENGLISH))
        for (name in listOf("/deploy-steps", "/tracker:triage", "/nobody-knows", "/plan")) {
            assertEquals(PromptCapsuleGlyph.COMMAND, chip(name)?.glyph, name)
            assertEquals("$name, command", chip(name)?.spokenName(AppLanguage.ENGLISH))
        }
        val workflow = ComposerAttachmentChip(id = "w", label = "deploy-steps", kind = ComposerAttachmentChip.Kind.WORKFLOW)
        assertEquals("/deploy-steps", UserPromptCapsuleParser.fromComposerChip(workflow).label)
        assertEquals(PromptCapsuleGlyph.COMMAND, UserPromptCapsuleParser.fromComposerChip(workflow).glyph)
    }

    @Test
    fun aCommandLooksTheSameBeforeAndAfterTheComputerHasTheMessage() {
        fun shown(parsed: ParsedUserPrompt) = parsed.segments.filterIsInstance<UserPromptInlineSegment.Capsule>()
            .map { it.capsule.label to it.capsule.glyph }
        fun sentBack(kind: ContextScopeKind, name: String) = UserPromptCapsuleParser.parse(
            promptText = "/$name for two",
            userInputItems = listOf(UserInputItem.scope(kind, name), UserInputItem.text(" for two")),
            known = known,
        )
        val skill = shown(UserPromptCapsuleParser.parse("/release-notes for two", known = known))
        assertEquals(listOf("release-notes" to PromptCapsuleGlyph.SKILL), skill)
        assertEquals(skill, shown(sentBack(ContextScopeKind.SKILL, "release-notes")))
        assertEquals(skill, shown(sentBack(ContextScopeKind.SLASH_COMMAND, "release-notes")))
        for (name in listOf("deploy-steps", "tracker:triage", "nobody-knows")) {
            val typed = shown(UserPromptCapsuleParser.parse("/$name for two", known = known))
            assertEquals(listOf("/$name" to PromptCapsuleGlyph.COMMAND), typed)
            assertEquals(typed, shown(sentBack(ContextScopeKind.SLASH_COMMAND, name)))
        }
    }

    @Test
    fun aCommandFurtherOnIsPartOfTheMessage() {
        fun shown(message: String) = UserPromptCapsuleParser.parse(message, known = known).segments
            .filterIsInstance<UserPromptInlineSegment.Capsule>().map { it.capsule.label }
        assertEquals(listOf("release-notes"), shown("check /release-notes"))
        assertEquals(listOf("/plan", "release-notes"), shown("/plan the release, then /release-notes."))
        assertEquals(emptyList(), shown("look in /tmp"), "Nobody knows it, so it is a path")
        assertEquals(emptyList(), shown("look in /docs/release-notes and docs/plan"))
        assertEquals(emptyList(), shown("open the list with /model"), "The app does this by itself and never sends it")

        val sent = UserPromptCapsuleParser.parse("check /release-notes, then @file:main.go", known = known)
        assertEquals("check release-notes, then main.go", sent.accessibilityText)
        assertEquals("check /release-notes, then @main.go", sent.copyText)
    }

    @Test
    fun pickedCommandsAreChipsInFrontOfTheText() {
        fun box(draft: String) = ComposerBoxText.of(draft, picked = setOf("/plan", "/release-notes"))
        assertEquals(ComposerBoxText(listOf("/plan"), "the release"), box("/plan the release"))
        assertEquals(ComposerBoxText(listOf("/plan", "/release-notes"), ""), box("/plan /release-notes "))
        assertEquals(ComposerBoxText(emptyList(), "/goal the release"), box("/goal the release"), "It was typed by hand")
        assertEquals(ComposerBoxText(emptyList(), "check /plan now"), box("check /plan now"))
        assertEquals(ComposerBoxText(listOf("/plan"), " two blanks"), box("/plan  two blanks"))
        for (draft in listOf("/plan the release", "/plan /release-notes ", "/plan", "", " /plan a", "/plan\nb")) {
            assertEquals(draft, box(draft).draft())
        }
        assertEquals("/plan next", box("/plan the release").draft("next"))
        assertEquals("/release-notes for two", box("/plan /release-notes for two").draftWithout("/plan"))
    }

    @Test
    fun whatIsPickedFromTheListBecomesAChipAtTheStartOnly() {
        val skill = item("Release-Notes", SemanticIcon.COMMAND_CUSTOM_SKILL, SlashCommandCategory.CUSTOM_SKILL)
        fun picking(draft: String, vararg picked: String) = ComposerBoxText.of(draft, picked.toSet()).picking(skill)
        assertEquals(ComposerBoxText(listOf("/Release-Notes"), ""), picking("/rel"))
        assertEquals(ComposerBoxText(listOf("/plan", "/Release-Notes"), ""), picking("/plan /rel", "/plan"))
        assertEquals(ComposerBoxText(emptyList(), "check /Release-Notes "), picking("check /rel"))
        assertEquals(ComposerBoxText(emptyList(), "/plan /Release-Notes "), picking("/plan /rel"), "/plan was typed by hand")
    }

    @Test
    fun aMessageThatComesBackGoesUnderWhatIsInTheBox() {
        val message = "/release-notes for two "
        fun restored(text: String, vararg picked: String) = ComposerBoxText(picked.toList(), text).restoring(message, known)
        assertEquals("/release-notes for two", restored("").draft())
        assertEquals("/release-notes Typed since\nfor two", restored("Typed since\n").draft())
        assertEquals(listOf("/release-notes"), restored("Typed since").picked)
        assertEquals("/plan Typed since\n/release-notes for two", restored("Typed since", "/plan").draft())
        assertEquals(listOf("/plan"), restored("Typed since", "/plan").picked, "What was picked since stays")

        for (there in listOf("for two", "for two\nand more")) {
            val box = ComposerBoxText(listOf("/release-notes"), there)
            assertEquals(box, box.restoring(message, known), "It came back into the box by itself")
        }
        assertEquals("for twofold\n/release-notes for two", restored("for twofold", "/plan").text)

        assertEquals("/tmp is full", ComposerBoxText(emptyList(), "").restoring("/tmp is full", known).text)
        val gone = ComposerBoxText(emptyList(), "").restoring("/go-lint now", known.including("/go-lint"))
        assertEquals(ComposerBoxText(listOf("/go-lint"), "now"), gone)
    }

    @Test
    fun whatIsTypedAfterSlashAndAtIsFound() {
        val cases = mapOf(
            "/" to listOf("/"),
            "/pl" to listOf("/pl"),
            "/plan /grill-me go" to listOf("/plan", "/grill-me"),
            "ask @" to listOf("@"),
            "/plan with @docs/README.md now" to listOf("/plan", "@docs/README.md"),
            "see 说明 @main.go，谢谢" to listOf("@main.go"),
            "mail me@example.com" to emptyList(),
            "either / or" to emptyList(),
            "either /" to listOf("/"),
            "check /rel" to listOf("/rel"),
            "check /release-notes now" to listOf("/release-notes"),
            "look in /tmp now" to emptyList(),
            "look in /docs/plan" to emptyList(),
            "/docs/plan" to emptyList(),
            "" to emptyList(),
        )
        cases.forEach { (draft, expected) ->
            assertEquals(expected, UserPromptCapsuleParser.typedTokenRanges(draft, known).map(draft::substring), draft)
        }
    }
}
