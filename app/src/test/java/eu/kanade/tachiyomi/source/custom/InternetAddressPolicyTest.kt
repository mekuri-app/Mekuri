package eu.kanade.tachiyomi.source.custom

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.InetAddress

class InternetAddressPolicyTest {

    @Test
    fun `accepts public IPv4 and IPv6 addresses`() {
        isPublic("1.1.1.1") shouldBe true
        isPublic("2606:4700:4700::1111") shouldBe true
    }

    @Test
    fun `rejects private shared link-local loopback and reserved IPv4 ranges`() {
        listOf(
            "0.0.0.1",
            "10.0.0.1",
            "100.64.0.1",
            "127.0.0.1",
            "169.254.1.1",
            "172.16.0.1",
            "192.0.2.1",
            "192.168.1.1",
            "192.88.99.1",
            "198.18.0.1",
            "198.51.100.1",
            "203.0.113.1",
            "224.0.0.1",
        ).forEach { address ->
            isPublic(address) shouldBe false
        }
    }

    @Test
    fun `rejects non-global IPv6 ranges`() {
        listOf(
            "::1",
            "fc00::1",
            "fe80::1",
            "ff02::1",
            "2001:0:1::1",
            "2001:2::1",
            "2001:20::1",
            "2001:db8::1",
            "2002:c000:0201::1",
            "3fff::1",
        ).forEach { address ->
            isPublic(address) shouldBe false
        }
    }

    private fun isPublic(address: String): Boolean =
        InetAddress.getByName(address).isPublicInternetAddress()
}
