package dev.shizukuhub.adb

import moe.shizuku.manager.adb.AdbException
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbMessage
import moe.shizuku.manager.adb.AdbProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class AdbProtocolTest {

    private class FakeAdbTransport(
        private val autoCloseOnEmpty: Boolean = false
    ) : AdbTransport {
        override val label: String = "fake"
        private val openFlag = AtomicBoolean(false)
        override val isOpen: Boolean get() = openFlag.get()

        val incoming = LinkedBlockingQueue<AdbMessage>()
        val outgoing = CopyOnWriteArrayList<AdbMessage>()
        val readTimeouts = CopyOnWriteArrayList<Int>()
        @Volatile var failNextWrite: Boolean = false

        override fun open() {
            openFlag.set(true)
        }

        override fun setReadTimeout(timeoutMs: Int) {
            readTimeouts.add(timeoutMs)
        }

        override fun readMessage(): AdbMessage {
            if (!openFlag.get()) throw AdbException("closed")
            val next = incoming.poll(5, TimeUnit.SECONDS)
                ?: throw AdbException(if (autoCloseOnEmpty) "EOF" else "read timeout")
            return next
        }

        override fun writeMessage(message: AdbMessage) {
            if (failNextWrite) {
                failNextWrite = false
                throw AdbException("simulated write failure")
            }
            outgoing.add(message)
        }

        override fun close() {
            openFlag.set(false)
        }
    }

    private fun allocateDummyAdbKey(): AdbKey {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val theUnsafeField = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = theUnsafeField.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return allocateInstance.invoke(unsafe, AdbKey::class.java) as AdbKey
    }

    @Test
    fun roundTrip_openMessage_withNullTerminatedString() {
        val original = AdbMessage(AdbProtocol.A_OPEN, 7, 0, "shell:id")
        assertTrue(original.validate())

        val raw = original.toByteArray()
        assertEquals(AdbMessage.HEADER_LENGTH + "shell:id\u0000".toByteArray().size, raw.size)

        val decoded = AdbMessage.fromByteArray(raw)
        assertEquals(original, decoded)
        assertEquals("shell:id\u0000", decoded.data?.toString(Charsets.UTF_8))
    }

    @Test
    fun roundTrip_cnxnViaDataInputStream() {
        val original = AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, AdbProtocol.A_MAXDATA, "host::")
        val input = DataInputStream(ByteArrayInputStream(original.toByteArray()))
        val decoded = AdbMessage.readFrom(input)
        assertEquals(AdbProtocol.A_CNXN, decoded.command)
        assertEquals(AdbProtocol.A_VERSION, decoded.arg0)
        assertEquals(AdbProtocol.A_MAXDATA, decoded.arg1)
        assertArrayEquals(original.data, decoded.data)
    }

    @Test
    fun validate_detectsCorruptedChecksumOrMagic() {
        val payload = byteArrayOf(0x01, 0x02, 0x7F.toByte(), 0xFF.toByte())
        val good = AdbMessage(AdbProtocol.A_WRTE, 1, 2, payload)
        assertTrue(good.validate())

        val badCrc = AdbMessage(good.command, good.arg0, good.arg1, good.dataLength, good.dataCrc32 + 1, good.magic, good.data)
        assertFalse(badCrc.validate())

        val badMagic = AdbMessage(good.command, good.arg0, good.arg1, good.dataLength, good.dataCrc32, good.magic xor 1, good.data)
        assertFalse(badMagic.validate())
    }

    @Test
    fun checksum_treatsBytesAsUnsigned() {
        val bytes = byteArrayOf(0xFF.toByte(), 0x80.toByte(), 0x01)
        assertEquals(255 + 128 + 1, AdbMessage.checksum(bytes))
    }

    @Test
    fun roundTrip_tcpIpServiceOpenMessage() {
        val original = AdbMessage(AdbProtocol.A_OPEN, 1, 0, "tcpip:5555")
        assertTrue(original.validate())
        val decoded = AdbMessage.fromByteArray(original.toByteArray())
        assertEquals(AdbProtocol.A_OPEN, decoded.command)
        assertEquals("tcpip:5555\u0000", decoded.data?.toString(Charsets.UTF_8))
    }

    @Test
    fun connection_appliesHandshakeTimeoutAndRestoresZero() {
        val transport = FakeAdbTransport()
        transport.incoming.offer(
            AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, 65536, "device::ro.product.name=test")
        )
        AdbConnection(transport, allocateDummyAdbKey()).use { conn ->
            conn.connect(timeoutMs = 3_500L)
            assertTrue(conn.isConnected)
            assertEquals("device::ro.product.name=test", conn.peerBanner)
            assertEquals(65536, conn.maxDataPayload)
            assertEquals(listOf(3_500, 0), transport.readTimeouts)
        }
    }

    @Test
    fun connection_closesTransportWhenHandshakeFails() {
        val transport = FakeAdbTransport()
        transport.incoming.offer(AdbMessage(AdbProtocol.A_CLSE, 0, 0, null as ByteArray?))
        val conn = AdbConnection(transport, allocateDummyAdbKey())
        try {
            conn.connect(timeoutMs = 2_000L)
            fail("Expected AdbException on handshake failure")
        } catch (_: AdbException) {
            assertFalse(transport.isOpen)
            assertFalse(conn.isConnected)
        }
    }

    @Test
    fun connection_repliesCloseOnLateOkayForUnknownStream() {
        val transport = FakeAdbTransport()
        transport.incoming.offer(
            AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, 65536, "device::ok")
        )
        AdbConnection(transport, allocateDummyAdbKey()).use { conn ->
            conn.connect(timeoutMs = 2_000L)
            // 模拟 openStream 超时已移除后迟到的 A_OKAY
            transport.incoming.offer(AdbMessage(AdbProtocol.A_OKAY, 99, 777, null as ByteArray?))
            val deadline = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < deadline) {
                if (transport.outgoing.any { it.command == AdbProtocol.A_CLSE && it.arg0 == 777 && it.arg1 == 99 }) {
                    return
                }
                Thread.sleep(10)
            }
            fail("Expected A_CLSE reply for late A_OKAY, outgoing=${transport.outgoing.map { it.toStringShort() }}")
        }
    }

    @Test
    fun connection_execCommandAndWriteFailureDoesNotWedgeLatch() {
        val transport = FakeAdbTransport()
        val openedStreamCount = AtomicInteger(0)
        transport.incoming.offer(
            AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, 65536, "device::ok")
        )
        AdbConnection(transport, allocateDummyAdbKey()).use { conn ->
            conn.connect(timeoutMs = 2_000L)
            val openThread = Thread {
                val stream = conn.openStream("shell:test", timeoutMs = 2_000L)
                openedStreamCount.incrementAndGet()
                // 第一次写入抛异常，不应把 writeReadyLatch 永久卡死在 false
                transport.failNextWrite = true
                try {
                    stream.writeString("fail-once\n")
                    fail("Expected write failure")
                } catch (_: AdbException) {
                }
                val start = System.currentTimeMillis()
                stream.writeString("retry-ok\n")
                val elapsed = System.currentTimeMillis() - start
                assertTrue("Expected immediate retry without 5s wait, took ${elapsed}ms", elapsed < 2_000L)
                stream.close()
            }
            openThread.start()
            val deadline = System.currentTimeMillis() + 2_000L
            var localId = -1
            while (System.currentTimeMillis() < deadline && localId < 0) {
                val openMsg = transport.outgoing.firstOrNull { it.command == AdbProtocol.A_OPEN }
                if (openMsg != null) localId = openMsg.arg0 else Thread.sleep(10)
            }
            assertTrue(localId > 0)
            transport.incoming.offer(AdbMessage(AdbProtocol.A_OKAY, 55, localId, null as ByteArray?))
            openThread.join(3_000L)
            assertFalse(openThread.isAlive)
            assertEquals(1, openedStreamCount.get())
            assertTrue(transport.outgoing.any {
                it.command == AdbProtocol.A_WRTE && it.data?.toString(Charsets.UTF_8) == "retry-ok\n"
            })
        }
    }
    @Test(timeout = 4000)
    fun reviewTimeout() {
        val stream = AdbStream(AdbConnection(FakeAdbTransport(), allocateDummyAdbKey()), 1, 4096)
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Unit } }
        val release = kotlin.concurrent.thread(isDaemon=true) {
            Thread.sleep(650)
            stream.onRemoteClosed()
        }
        val start = System.nanoTime()
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(80L) { stream.readChunk() } }
        val elapsed = (System.nanoTime()-start)/1000000
        println("deadline=80ms actual=" + elapsed + "ms")
        release.join()
        assertTrue("deadline=80ms actual=" + elapsed + "ms", elapsed < 400)
    }

    @Test
    fun pairingConnectsToSelectedPort() {
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            java.net.Socket().use { client ->
                moe.shizuku.manager.adb.connectPairingSocket(client, "127.0.0.1", server.localPort)
                assertEquals(server.localPort, client.port)
            }
        }
    }

    @Test(timeout = 4000)
    fun execCommand_decodesSplitUtf8AndThrowsOnTimeout() {
        val transport = FakeAdbTransport()
        transport.incoming.offer(
            AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, 65536, "device::ok")
        )
        AdbConnection(transport, allocateDummyAdbKey()).use { conn ->
            conn.connect(timeoutMs = 2_000L)
            val utf8 = "中文测试OK".toByteArray(Charsets.UTF_8)
            val splitAt = 2 // 截断首个中文字符的 3 字节序列
            val responder = kotlin.concurrent.thread(isDaemon = true) {
                val deadline = System.currentTimeMillis() + 2_000L
                while (System.currentTimeMillis() < deadline) {
                    val openMsg = transport.outgoing.firstOrNull { it.command == AdbProtocol.A_OPEN }
                    if (openMsg != null) {
                        val localId = openMsg.arg0
                        transport.incoming.offer(AdbMessage(AdbProtocol.A_OKAY, 10, localId, null as ByteArray?))
                        transport.incoming.offer(AdbMessage(AdbProtocol.A_WRTE, 10, localId, utf8.copyOfRange(0, splitAt)))
                        transport.incoming.offer(AdbMessage(AdbProtocol.A_WRTE, 10, localId, utf8.copyOfRange(splitAt, utf8.size)))
                        transport.incoming.offer(AdbMessage(AdbProtocol.A_CLSE, 10, localId, null as ByteArray?))
                        return@thread
                    }
                    Thread.sleep(10)
                }
            }
            val result = conn.execCommand("echo test", timeoutMs = 2_000L)
            responder.join(2_000L)
            assertEquals("中文测试OK", result)

            val hangResponder = kotlin.concurrent.thread(isDaemon = true) {
                val deadline = System.currentTimeMillis() + 2_000L
                while (System.currentTimeMillis() < deadline) {
                    val openMsg = transport.outgoing.lastOrNull { it.command == AdbProtocol.A_OPEN }
                    if (openMsg != null && openMsg.arg0 >= 2) {
                        transport.incoming.offer(AdbMessage(AdbProtocol.A_OKAY, 11, openMsg.arg0, null as ByteArray?))
                        return@thread
                    }
                    Thread.sleep(10)
                }
            }
            try {
                conn.execCommand("sleep 10", timeoutMs = 200L)
                fail("Expected AdbException on command timeout")
            } catch (e: AdbException) {
                assertTrue(e.message.orEmpty().contains("超时"))
            } finally {
                hangResponder.join(1_000L)
            }
        }
    }
}
