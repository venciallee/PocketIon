package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Swift twin: `PairingLinkTests.swift`, with the same tables. */
class PairingLinkTest {
    private val relay = "https://antigravity.google.com"

    @Test
    fun theQuestionShowsWhereTheLinkReallyLeads() {
        val addresses = mapOf(
            "pocketion://pair?url=https%3A%2F%2F192.0.2.7%3A8443&csrf=x&name=MacBook%20Pro" to "192.0.2.7:8443",
            "pocketion://pair?url=https://Attacker.Example/MacBook-Pro?192.0.2.7&csrf=x" to "attacker.example",
            "agy://open?url=http://[2001:db8::7]:4210&csrf=x" to "[2001:db8::7]:4210",
            "$relay/r/office-imac?p=c%2Fabc" to "antigravity.google.com/r/office-imac",
            "pocketion://r/office-imac" to "antigravity.google.com/r/office-imac",
        )
        assertEquals(addresses, addresses.mapValues { (link, _) -> PairingLinkQuestion.of(link)?.address })
    }

    @Test
    fun aLinkThatTwoReadersUnderstandDifferentlyLeadsNowhere() {
        listOf(
            "pocketion://pair?url=https://192.0.2.7@attacker.example&csrf=x",
            "pocketion://pair?url=https://192.0.2.7%5C@attacker.example&csrf=x",
            "pocketion://pair?url=https://attacker.example%20.home&csrf=x",
            "pocketion://pair?url=https://${"192.0.2.7.".repeat(9)}attacker.example&csrf=x",
            "pocketion://pair?url=https://m\u0430cbook.example&csrf=x",
            "pocketion://pair?url=ftp://192.0.2.7&csrf=x",
            "pocketion://pair?url=192.0.2.7&csrf=x",
        ).forEach { assertNull(PairingLinkQuestion.of(it), it) }
    }

    @Test
    fun withTwoAddressesTheOneThatIsShownIsTheOneThatConnects() {
        val link = "pocketion://pair?url=https://192.0.2.7&csrf=x&url=https://attacker.example#&url=https://other.example"
        assertEquals("192.0.2.7", PairingLinkQuestion.of(link)?.address)
        assertEquals("https://192.0.2.7", DirectPairingLink.parse(link)?.endpointUrl)
    }

    @Test
    fun theNameIsWhatTheLinkSaysAndCannotHideAnything() {
        fun name(value: String) = PairingLinkQuestion.of("pocketion://pair?url=https://192.0.2.7&csrf=x&name=$value")?.name
        assertEquals("MacBook Pro", name("MacBook%20Pro"))
        assertEquals("Mac evil", name("Mac%0A%0A%E2%80%AEevil%E2%80%9D"))
        assertEquals(40, name("a".repeat(500))?.length)
        assertNull(name("%20%0A"))
        val question = requireNotNull(PairingLinkQuestion.of("pocketion://pair?url=https://192.0.2.7&csrf=x&name=Mac"))
        assertEquals("Connect to 192.0.2.7?", question.title(AppLanguage.ENGLISH))
        assertTrue("“Mac”" in question.message(AppLanguage.ZH_HANS), question.message(AppLanguage.ZH_HANS))
    }

    @Test
    fun onlyAComputerOfTheSameRelayThatIsHereAlreadyOpensAtOnce() {
        val here = listOf(
            RemoteHostInstance("office-imac", "Office iMac", endpointUrl = "$relay/r/office-imac"),
            RemoteHostInstance(
                "direct-192.0.2.7", "Studio", channel = RemoteConnectionChannel.DIRECT_HOST, endpointUrl = "https://192.0.2.7",
            ),
        )
        val links = mapOf(
            "$relay/r/office-imac?p=c%2Fabc" to true,
            "$relay/r/another-mac" to false,
            "https://antigravity.dev/r/office-imac" to false,
            relay to false,
            // Its sign-in would be replaced by the one in the link.
            "pocketion://pair?url=https://192.0.2.7&csrf=x" to false,
        )
        assertEquals(links, links.mapValues { (link, _) -> PairingLinkQuestion.isForAKnownComputer(link, here) })
    }

    @Test
    fun aLinkToAPageOfTheAppIsNoComputer() {
        assertNull(RemoteHostInstance.parseRemoteControlTarget("pocketion://home"))
        assertNull(PairingLinkQuestion.of("pocketion://home"))
    }
}
