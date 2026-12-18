package eu.kanade.tachiyomi.source.custom

import java.net.Inet4Address
import java.net.InetAddress

/** True only for routable public internet addresses; used before custom-source HTTPS connections. */
internal fun InetAddress.isPublicInternetAddress(): Boolean {
    if (isAnyLocalAddress || isLoopbackAddress || isLinkLocalAddress || isSiteLocalAddress || isMulticastAddress) return false
    if (this !is Inet4Address) {
        val bytes = address.map { it.toInt() and 0xff }
        val first = bytes[0]
        val second = bytes[1]
        val secondWord = bytes[2] * 256 + bytes[3]
        val isReserved2001 = first == 0x20 && second == 0x01 && secondWord <= 0x01ff
        val isDocumentation =
            (first == 0x20 && second == 0x01 && bytes[2] == 0x0d && bytes[3] == 0xb8) ||
                (first == 0x3f && second == 0xff && (bytes[2] and 0xf0) == 0)
        val isSixToFour = first == 0x20 && second == 0x02
        // Only global unicast IPv6 is accepted; special, documentation, and 6to4 ranges are excluded.
        return first in 0x20..0x3f && !isReserved2001 && !isDocumentation && !isSixToFour
    }

    val bytes = address.map { it.toInt() and 0xff }
    val first = bytes[0]
    val second = bytes[1]
    return when {
        first == 0 || first == 10 || first == 127 || first >= 224 -> false
        first == 100 && second in 64..127 -> false // Shared address space (RFC 6598)
        first == 169 && second == 254 -> false
        first == 172 && second in 16..31 -> false
        first == 192 && (second == 0 || second == 168) -> false
        first == 198 && second in 18..19 -> false
        first == 192 && second == 88 && bytes[2] == 99 -> false
        first == 198 && second == 51 && bytes[2] == 100 -> false
        first == 203 && second == 0 && bytes[2] == 113 -> false
        else -> true
    }
}
