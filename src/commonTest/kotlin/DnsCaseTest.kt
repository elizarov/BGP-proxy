import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.InetSocketAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds

class DnsCaseTest {
    @Test
    fun testConfigNamesAreLowercase() {
        val (items, errors) = parseConfigFile("src/commonTest/resources/dns-case.cfg")
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf(
            ConfigItem(ConfigOp.PLUS, DnsHostName("*.apple.com")),
            ConfigItem(ConfigOp.MINUS, DnsHostName("api-spotlight.smoot.apple.com")),
            ConfigItem(ConfigOp.PLUS, BgpRemoteSource("uplink.example.org"))
        ), items)
    }

    @Test
    fun testDeepWildcardAndCachedReply() = runBlocking {
        val selector = SelectorManager(Dispatchers.Default)
        try {
            val client = DnsClient(listOf("127.0.0.1"), selector)
            val updates = Channel<ResolveResult>(Channel.CONFLATED)
            client.cache.addPrefixFlowChannel("apple.com".toDnsName(), updates)
            val name = "API-Spotlight.Smoot.Apple.COM".toDnsName()!!
            val question = DnsQuestion(name, DnsType.A.code, DnsClass.IN.code)
            val request = question.lowercase()
            assertEquals("api-spotlight.smoot.apple.com", request.qName.toString())
            val ip = IpAddress("192.0.2.9")
            val answer = DnsAnswer(request.qName, request.qType, request.qClass, 60u, ip)
            client.cache.putResolveAnswer(request.qName, listOf(answer), ResolveResult.Ok(setOf(ip), 60.seconds))
            val update = assertIs<ResolveResult.Ok>(updates.tryReceive().getOrNull())
            assertEquals(setOf(ip), update.addresses.toSet())

            val src = DnsQuerySource("UDP", InetSocketAddress("127.0.0.1", 12345))
            val flags = DnsFlag.RD.value(1).toUShort()
            val reply = assertNotNull(client.query(42u, flags, question, src)).buildMessagePacket().readDnsMessage()
            assertEquals("API-Spotlight.Smoot.Apple.COM", reply.question?.qName.toString())
            assertEquals(ip, reply.answer.single().rData)
        } finally {
            selector.close()
        }
    }

    @Test
    fun testOnlyAsciiLettersChange() {
        val name = DnsName(byteArrayOf(65, 90, 45, 48, 0, -1))
        assertContentEquals(byteArrayOf(97, 122, 45, 48, 0, -1), name.lowercase().label)
        assertContentEquals(byteArrayOf(65, 90, 45, 48, 0, -1), name.label)
    }
}
