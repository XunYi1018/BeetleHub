package dev.shizukuhub.adb

import moe.shizuku.manager.adb.AdbMessage
import moe.shizuku.manager.adb.AdbProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream

class AdbProtocolTest {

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
}
