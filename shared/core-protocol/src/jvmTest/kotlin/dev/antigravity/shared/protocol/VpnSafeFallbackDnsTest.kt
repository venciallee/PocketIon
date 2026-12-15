package dev.antigravity.shared.protocol

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VpnSafeFallbackDnsTest {

    @Test
    fun ordersIpv4BeforeIpv6AndAlwaysPrefersFreshSystemDns() {
        val ipv6 = InetAddress.getByName("2001:db8::1")
        val ipv4First = InetAddress.getByName("203.0.113.10")
        val ipv4Second = InetAddress.getByName("203.0.113.20")
        var currentAnswers: List<InetAddress> = listOf(ipv6, ipv4First)
        var delegateCalls = 0
        var nowMs = 1_000L

        val dns = VpnSafeFallbackDns(
            delegate = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    delegateCalls += 1
                    return currentAnswers
                }
            },
            clockMs = { nowMs },
        )

        val first = dns.lookup("relay.example.test")
        assertEquals(listOf(ipv4First, ipv6), first, "IPv4 addresses must be ordered ahead of IPv6")
        assertEquals(1, delegateCalls)

        // When VPN switches exit nodes and system DNS returns a new IP, fresh system answer must win immediately.
        currentAnswers = listOf(ipv4Second)
        nowMs += 5_000L
        val second = dns.lookup("relay.example.test")
        assertEquals(listOf(ipv4Second), second, "Fresh system DNS answer must always override cached fallback")
        assertEquals(2, delegateCalls)

        // IPv6-only hostnames remain intact.
        currentAnswers = listOf(ipv6)
        val ipv6Only = dns.lookup("ipv6-only.example.test")
        assertEquals(listOf(ipv6), ipv6Only)
    }

    @Test
    fun fallsBackToRecentNonFakeIpOnTransientDnsFailureUntilTtlOrPoolClear() {
        val realIp = InetAddress.getByName("203.0.113.55")
        var shouldFail = false
        var nowMs = 10_000L

        val dns = VpnSafeFallbackDns(
            delegate = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (shouldFail) throw UnknownHostException("Transient VPN DNS drop for $hostname")
                    return listOf(realIp)
                }
            },
            fallbackTtlMs = 60_000L,
            clockMs = { nowMs },
        )

        assertEquals(listOf(realIp), dns.lookup("relay.example.test"))
        assertEquals(1, dns.cachedHostCount())

        // Transient DNS drop within 60s TTL serves stale fallback.
        shouldFail = true
        nowMs += 30_000L
        assertEquals(listOf(realIp), dns.lookup("relay.example.test"))

        // Pool reset / VPN switch clears fallback cache immediately.
        dns.clearCache()
        assertEquals(0, dns.cachedHostCount())
        assertFailsWith<UnknownHostException> {
            dns.lookup("relay.example.test")
        }

        // Re-populate and verify TTL expiration purges stale answer.
        shouldFail = false
        assertEquals(listOf(realIp), dns.lookup("relay.example.test"))
        shouldFail = true
        nowMs += 60_001L
        assertFailsWith<UnknownHostException> {
            dns.lookup("relay.example.test")
        }
        assertEquals(0, dns.cachedHostCount())
    }

    @Test
    fun neverCachesFakeIpAddressesAndEvictsPreVpnRealIpWhenFakeIpAppears() {
        val realIp = InetAddress.getByName("203.0.113.77")
        val fakeIp18 = InetAddress.getByName("198.18.0.42")
        val fakeIp19 = InetAddress.getByName("198.19.255.1")
        val nonFake198 = InetAddress.getByName("198.20.0.1")

        assertTrue(VpnSafeFallbackDns.isFakeIpAddress(fakeIp18))
        assertTrue(VpnSafeFallbackDns.isFakeIpAddress(fakeIp19))
        assertFalse(VpnSafeFallbackDns.isFakeIpAddress(realIp))
        assertFalse(VpnSafeFallbackDns.isFakeIpAddress(nonFake198))

        var answers: List<InetAddress>? = listOf(realIp)
        val dns = VpnSafeFallbackDns(
            delegate = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    answers ?: throw UnknownHostException("DNS failed for $hostname")
            },
        )

        // 1. Pre-VPN real IP gets cached.
        assertEquals(listOf(realIp), dns.lookup("relay.example.test"))
        assertEquals(1, dns.cachedHostCount())

        // 2. VPN turns on with FakeIP: lookup returns FakeIP and MUST evict the pre-VPN real IP.
        answers = listOf(fakeIp18)
        assertEquals(listOf(fakeIp18), dns.lookup("relay.example.test"))
        assertEquals(0, dns.cachedHostCount())

        // 3. Subsequent DNS error while VPN FakeIP is active MUST throw rather than replaying stale IP.
        answers = null
        assertFailsWith<UnknownHostException> {
            dns.lookup("relay.example.test")
        }
    }
}
