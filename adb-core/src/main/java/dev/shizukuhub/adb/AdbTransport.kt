package dev.shizukuhub.adb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import moe.shizuku.manager.adb.AdbException
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbMessage
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket

/**
 * 统一的 ADB 物理/网络传输层抽象（TCP、TLS、USB OTG）。
 */
interface AdbTransport : Closeable {
    val label: String
    val isOpen: Boolean
    val supportsTlsUpgrade: Boolean get() = false

    fun open()
    fun readMessage(): AdbMessage
    fun writeMessage(message: AdbMessage)
    fun setReadTimeout(timeoutMs: Int) {}
    fun upgradeToTls(key: AdbKey, host: String, port: Int) {
        throw UnsupportedOperationException("TLS upgrade not supported by $label")
    }
}

/**
 * 标准 TCP 明文 ADB 传输（支持按需升级到 TLS 1.3 用于 Android 11+ 无线调试）。
 */
class TcpAdbTransport(
    private val host: String,
    private val port: Int,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 0
) : AdbTransport {

    override val label: String = "tcp:$host:$port"
    override val supportsTlsUpgrade: Boolean = true

    private val writeLock = Any()

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var tlsSocket: SSLSocket? = null

    @Volatile
    private var input: DataInputStream? = null

    @Volatile
    private var output: DataOutputStream? = null

    override val isOpen: Boolean
        get() = (tlsSocket ?: socket)?.let { !it.isClosed && it.isConnected } == true

    override fun open() {
        val sock = Socket()
        sock.tcpNoDelay = true
        sock.connect(InetSocketAddress(host, port), connectTimeoutMs)
        if (readTimeoutMs > 0) sock.soTimeout = readTimeoutMs
        synchronized(writeLock) {
            socket = sock
            input = DataInputStream(sock.getInputStream())
            output = DataOutputStream(sock.getOutputStream())
        }
    }

    override fun setReadTimeout(timeoutMs: Int) {
        val safeTimeout = timeoutMs.coerceAtLeast(0)
        runCatching { socket?.soTimeout = safeTimeout }
        runCatching { tlsSocket?.soTimeout = safeTimeout }
    }

    override fun upgradeToTls(key: AdbKey, host: String, port: Int) {
        val base = socket ?: throw AdbException("Socket not connected")
        val ssl = key.sslContext.socketFactory.createSocket(base, host, port, true) as SSLSocket
        if (base.soTimeout > 0) ssl.soTimeout = base.soTimeout
        try {
            ssl.startHandshake()
            key.verifyOrPinPeerCertificate(ssl, host, port)
        } catch (t: Throwable) {
            runCatching { ssl.close() }
            throw t
        }
        synchronized(writeLock) {
            tlsSocket = ssl
            input = DataInputStream(ssl.inputStream)
            output = DataOutputStream(ssl.outputStream)
        }
    }

    override fun readMessage(): AdbMessage {
        val stream = input ?: throw AdbException("Transport $label not open")
        return AdbMessage.readFrom(stream)
    }

    override fun writeMessage(message: AdbMessage) {
        synchronized(writeLock) {
            val stream = output ?: throw AdbException("Transport $label not open")
            stream.write(message.toByteArray())
            stream.flush()
        }
    }

    override fun close() {
        val inRef: DataInputStream?
        val outRef: DataOutputStream?
        val tlsRef: SSLSocket?
        val sockRef: Socket?
        synchronized(writeLock) {
            inRef = input
            outRef = output
            tlsRef = tlsSocket
            sockRef = socket
            input = null
            output = null
            tlsSocket = null
            socket = null
        }
        runCatching { inRef?.close() }
        runCatching { outRef?.close() }
        runCatching { tlsRef?.close() }
        runCatching { sockRef?.close() }
    }
}

/**
 * 直连 TLS ADB 传输（封装 TcpAdbTransport 并在 open 后标记等待 A_STLS 握手）。
 */
class TlsAdbTransport(
    private val host: String,
    private val port: Int,
    connectTimeoutMs: Int = 8_000
) : AdbTransport by TcpAdbTransport(host, port, connectTimeoutMs)

/**
 * USB OTG Bulk Endpoint ADB 传输骨架（Phase 2 真机兼容性打磨入口）。
 * ADB USB 接口识别规则：class=0xFF (VENDOR_SPEC), subclass=0x42, protocol=0x01。
 */
class UsbOtgAdbTransport(
    private val usbManager: UsbManager,
    private val device: UsbDevice,
    private val transferTimeoutMs: Int = 5_000
) : AdbTransport {

    companion object {
        const val ADB_CLASS = UsbConstants.USB_CLASS_VENDOR_SPEC
        const val ADB_SUBCLASS = 0x42
        const val ADB_PROTOCOL = 0x01

        fun findAdbInterface(device: UsbDevice): UsbInterface? {
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                if (iface.interfaceClass == ADB_CLASS &&
                    iface.interfaceSubclass == ADB_SUBCLASS &&
                    iface.interfaceProtocol == ADB_PROTOCOL
                ) {
                    return iface
                }
            }
            return null
        }
    }

    override val label: String = "usb:${device.deviceName}"

    private var connection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var endpointIn: UsbEndpoint? = null
    private var endpointOut: UsbEndpoint? = null

    override val isOpen: Boolean
        get() = connection != null && endpointIn != null && endpointOut != null

    override fun open() {
        val iface = findAdbInterface(device)
            ?: throw AdbException("USB device ${device.deviceName} does not expose an ADB interface")
        var inEp: UsbEndpoint? = null
        var outEp: UsbEndpoint? = null
        for (i in 0 until iface.endpointCount) {
            val ep = iface.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep else outEp = ep
            }
        }
        if (inEp == null || outEp == null) {
            throw AdbException("ADB USB interface missing bulk IN/OUT endpoints")
        }
        val conn = usbManager.openDevice(device)
            ?: throw AdbException("Failed to open USB device (permission granted?)")
        if (!conn.claimInterface(iface, true)) {
            conn.close()
            throw AdbException("Failed to claim ADB USB interface")
        }
        connection = conn
        usbInterface = iface
        endpointIn = inEp
        endpointOut = outEp
    }

    override fun readMessage(): AdbMessage {
        val conn = connection ?: throw AdbException("USB transport not open")
        val epIn = endpointIn ?: throw AdbException("USB IN endpoint missing")
        val header = ByteArray(AdbMessage.HEADER_LENGTH)
        readExact(conn, epIn, header)
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buf.int
        val arg0 = buf.int
        val arg1 = buf.int
        val dataLength = buf.int
        val crc = buf.int
        val magic = buf.int
        if (dataLength < 0 || dataLength > AdbMessage.MAX_REASONABLE_PAYLOAD) {
            throw AdbException("Invalid USB ADB payload length: $dataLength")
        }
        val data = if (dataLength > 0) {
            ByteArray(dataLength).also { readExact(conn, epIn, it) }
        } else {
            null
        }
        return AdbMessage(command, arg0, arg1, dataLength, crc, magic, data).also {
            it.validateOrThrow()
        }
    }

    @Synchronized
    override fun writeMessage(message: AdbMessage) {
        val conn = connection ?: throw AdbException("USB transport not open")
        val epOut = endpointOut ?: throw AdbException("USB OUT endpoint missing")
        val header = ByteBuffer.allocate(AdbMessage.HEADER_LENGTH).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(message.command)
            putInt(message.arg0)
            putInt(message.arg1)
            putInt(message.dataLength)
            putInt(message.dataCrc32)
            putInt(message.magic)
        }.array()
        val sentHeader = conn.bulkTransfer(epOut, header, header.size, transferTimeoutMs)
        if (sentHeader != header.size) {
            throw AdbException("USB bulk header write failed: sent=$sentHeader")
        }
        val payload = message.data
        if (payload != null && payload.isNotEmpty()) {
            val sentPayload = conn.bulkTransfer(epOut, payload, payload.size, transferTimeoutMs)
            if (sentPayload != payload.size) {
                throw AdbException("USB bulk payload write failed: sent=$sentPayload/${payload.size}")
            }
        }
    }

    private fun readExact(conn: UsbDeviceConnection, epIn: UsbEndpoint, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val n = conn.bulkTransfer(epIn, target, offset, target.size - offset, transferTimeoutMs)
            if (n <= 0) {
                throw AdbException("USB bulk read failed at $offset/${target.size}: ret=$n")
            }
            offset += n
        }
    }

    override fun close() {
        usbInterface?.let { iface -> runCatching { connection?.releaseInterface(iface) } }
        runCatching { connection?.close() }
        connection = null
        usbInterface = null
        endpointIn = null
        endpointOut = null
    }
}
