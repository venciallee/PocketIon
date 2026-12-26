package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.RelayInstanceInfo
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the row on top of a conversation, and Artifacts, call the computer when they say that it is offline. */
class ConversationComputerNameTest {
    private fun computer(id: String, name: String) =
        RemoteHostInstance(instanceId = id, hostname = name, endpointUrl = "https://antigravity.google.com/r/$id")

    private val paired = ConnectionState(
        hasPairedBackend = true,
        activeHost = computer("a", "MacBook Pro"),
        availableRelayInstances = listOf(RelayInstanceInfo(uuid = "b", name = "Studio Mac")),
    )

    private fun ConnectionState.name(
        id: String? = null,
        savedName: String? = null,
        isInCloud: Boolean = false,
        language: AppLanguage = AppLanguage.ENGLISH,
    ) = conversationComputerName(isInCloud, id, savedName, language)

    @Test
    fun theOneInTheCloudIsCalledCloudAlsoWhenAComputerIsPaired() {
        assertEquals("Cloud", paired.name(isInCloud = true))
        assertEquals("云端", paired.name(isInCloud = true, language = AppLanguage.ZH_HANS))
        assertEquals("Cloud", ConnectionState().name(isInCloud = true))
    }

    @Test
    fun aRenamedComputerHasItsNewName() {
        assertEquals("Studio Mac", paired.name(id = "b", savedName = "Old Mac"))
        assertEquals("MacBook Pro", paired.name(id = "a", savedName = "Old Mac"))
    }

    @Test
    fun aComputerThatIsNotListedKeepsTheNameOfTheConversation() {
        assertEquals("Old Mac", paired.name(id = "c", savedName = "Offline · Old Mac"))
        assertEquals("MacBook Pro", paired.name())
    }

    @Test
    fun noNameIsBetterThanTheOneOfAnotherComputer() {
        assertEquals("", paired.name(id = "c"))
        assertEquals("", paired.name(id = "c", savedName = "Desktop"))
        assertEquals("", ConnectionState().name())
    }
}
