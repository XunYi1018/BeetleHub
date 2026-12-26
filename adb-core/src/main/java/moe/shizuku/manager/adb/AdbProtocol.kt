package moe.shizuku.manager.adb

object AdbProtocol {
    const val A_SYNC = 0x434e5953
    const val A_CNXN = 0x4e584e43
    const val A_AUTH = 0x48545541
    const val A_OPEN = 0x4e45504f
    const val A_OKAY = 0x59414b4f
    const val A_CLSE = 0x45534c43
    const val A_WRTE = 0x45545257
    const val A_STLS = 0x534C5453

    const val A_VERSION = 0x01000000
    const val A_MAXDATA = 256 * 1024

    const val A_STLS_VERSION = 0x01000000

    const val ADB_AUTH_TOKEN = 1
    const val ADB_AUTH_SIGNATURE = 2
    const val ADB_AUTH_RSAPUBLICKEY = 3

    // Sync protocol sub-commands (little-endian 4-char IDs)
    const val ID_SEND = 0x444e4553 // "SEND"
    const val ID_RECV = 0x56434552 // "RECV"
    const val ID_DATA = 0x41544144 // "DATA"
    const val ID_DONE = 0x454e4f44 // "DONE"
    const val ID_OKAY = 0x59414b4f // "OKAY"
    const val ID_FAIL = 0x4c494146 // "FAIL"
    const val ID_QUIT = 0x54495551 // "QUIT"
    const val SYNC_DATA_MAX = 64 * 1024
}
