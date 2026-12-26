package moe.shizuku.manager.adb

import moe.shizuku.manager.adb.AdbProtocol.A_AUTH
import moe.shizuku.manager.adb.AdbProtocol.A_CLSE
import moe.shizuku.manager.adb.AdbProtocol.A_CNXN
import moe.shizuku.manager.adb.AdbProtocol.A_OKAY
import moe.shizuku.manager.adb.AdbProtocol.A_OPEN
import moe.shizuku.manager.adb.AdbProtocol.A_STLS
import moe.shizuku.manager.adb.AdbProtocol.A_SYNC
import moe.shizuku.manager.adb.AdbProtocol.A_WRTE
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AdbMessage(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val dataLength: Int,
    val dataCrc32: Int,
    val magic: Int,
    val data: ByteArray?
) {
    constructor(command: Int, arg0: Int, arg1: Int, data: String) : this(
        command,
        arg0,
        arg1,
        "$data\u0000".toByteArray(Charsets.UTF_8)
    )

    constructor(command: Int, arg0: Int, arg1: Int, data: ByteArray?) : this(
        command,
        arg0,
        arg1,
        data?.size ?: 0,
        checksum(data),
        command xor -1,
        data
    )

    fun validate(): Boolean {
        if (command != magic xor -1) return false
        if (dataLength < 0) return false
        if (dataLength != (data?.size ?: 0)) return false
        if (dataLength != 0 && checksum(data) != dataCrc32) return false
        return true
    }

    fun validateOrThrow() {
        if (!validate()) throw IllegalArgumentException("Invalid ADB message: ${toStringShort()}")
    }

    fun toByteArray(): ByteArray {
        val length = HEADER_LENGTH + (data?.size ?: 0)
        return ByteBuffer.allocate(length).apply {
            order(ByteOrder.LITTLE_ENDIAN)
            putInt(command)
            putInt(arg0)
            putInt(arg1)
            putInt(dataLength)
            putInt(dataCrc32)
            putInt(magic)
            if (data != null) {
                put(data)
            }
        }.array()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as AdbMessage
        if (command != other.command) return false
        if (arg0 != other.arg0) return false
        if (arg1 != other.arg1) return false
        if (dataLength != other.dataLength) return false
        if (dataCrc32 != other.dataCrc32) return false
        if (magic != other.magic) return false
        return data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = command
        result = 31 * result + arg0
        result = 31 * result + arg1
        result = 31 * result + dataLength
        result = 31 * result + dataCrc32
        result = 31 * result + magic
        result = 31 * result + (data?.contentHashCode() ?: 0)
        return result
    }

    override fun toString(): String = "AdbMessage(${toStringShort()})"

    fun toStringShort(): String {
        val commandString = when (command) {
            A_SYNC -> "A_SYNC"
            A_CNXN -> "A_CNXN"
            A_AUTH -> "A_AUTH"
            A_OPEN -> "A_OPEN"
            A_OKAY -> "A_OKAY"
            A_CLSE -> "A_CLSE"
            A_WRTE -> "A_WRTE"
            A_STLS -> "A_STLS"
            else -> "0x${command.toString(16)}"
        }
        return "command=$commandString, arg0=$arg0, arg1=$arg1, dataLength=$dataLength, crc=$dataCrc32"
    }

    companion object {
        const val HEADER_LENGTH = 24
        const val MAX_REASONABLE_PAYLOAD = 16 * 1024 * 1024

        fun checksum(data: ByteArray?): Int {
            if (data == null) return 0
            var res = 0
            for (b in data) {
                res += (b.toInt() and 0xFF)
            }
            return res
        }

        fun fromByteArray(bytes: ByteArray): AdbMessage {
            require(bytes.size >= HEADER_LENGTH) { "Packet too short: ${bytes.size}" }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val command = buffer.int
            val arg0 = buffer.int
            val arg1 = buffer.int
            val dataLength = buffer.int
            val crc = buffer.int
            val magic = buffer.int
            require(dataLength in 0..MAX_REASONABLE_PAYLOAD) { "Invalid payload length: $dataLength" }
            require(bytes.size >= HEADER_LENGTH + dataLength) {
                "Truncated payload: expected $dataLength, available ${bytes.size - HEADER_LENGTH}"
            }
            val data = if (dataLength > 0) {
                ByteArray(dataLength).also { buffer.get(it) }
            } else {
                null
            }
            return AdbMessage(command, arg0, arg1, dataLength, crc, magic, data).also {
                it.validateOrThrow()
            }
        }

        fun readFrom(input: DataInputStream): AdbMessage {
            val header = ByteArray(HEADER_LENGTH)
            input.readFully(header)
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val command = buffer.int
            val arg0 = buffer.int
            val arg1 = buffer.int
            val dataLength = buffer.int
            val crc = buffer.int
            val magic = buffer.int
            if (dataLength < 0 || dataLength > MAX_REASONABLE_PAYLOAD) {
                throw AdbException("Invalid ADB payload length: $dataLength")
            }
            val data = if (dataLength > 0) {
                ByteArray(dataLength).also { input.readFully(it) }
            } else {
                null
            }
            return AdbMessage(command, arg0, arg1, dataLength, crc, magic, data).also {
                it.validateOrThrow()
            }
        }
    }
}
