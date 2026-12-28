package rattleoff

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.NetworkInterface

/** Where phones should go to join, and the QR code for it. */
object JoinAddress {
    private val VIRTUAL = listOf("tun", "tap", "ppp", "docker", "br-", "veth", "virbr", "vmnet", "vbox", "rmnet", "utun")

    fun url(port: Int) = "http://${localAddress() ?: "localhost"}:$port"

    /** This device's address on the home network. VPNs and virtual networks are skipped, as phones can't reach them. */
    private fun localAddress(): String? = NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback && VIRTUAL.none(it.name::startsWith) }
        .flatMap { it.inetAddresses.asSequence() }
        .filterIsInstance<Inet4Address>()
        .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
        .sortedByDescending { it.isSiteLocalAddress }
        .firstOrNull()?.hostAddress

    fun qrSvg(text: String): String {
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
        val squares = buildString {
            for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) append("M$x ${y}h1v1h-1z")
        }
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${code.width} ${code.height}" shape-rendering="crispEdges">""" +
            """<path fill="#fff" d="M0 0h${code.width}v${code.height}H0z"/><path d="$squares"/></svg>"""
    }
}
